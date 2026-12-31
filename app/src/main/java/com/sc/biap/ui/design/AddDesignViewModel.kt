/**
 * @file AddDesignViewModel.kt
 * @description State and actions behind the New design screen.
 */
package com.sc.biap.ui.design

import android.util.Log
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sc.biap.data.AttributeValue
import com.sc.biap.data.DataRepository
import com.sc.biap.data.Design
import com.sc.biap.data.DesignPhoto
import com.sc.biap.data.DuplicateCheck
import com.sc.biap.data.Karigar
import com.sc.biap.data.PhotoThresholds
import com.sc.biap.data.ReuseMode
import com.sc.biap.data.ReuseResult
import com.sc.biap.data.SizeInventory
import com.sc.biap.data.attributeVocabulary
import com.sc.biap.data.karigarsForWork
import com.sc.biap.scan.PhotoScores
import com.sc.biap.scan.PhotoSearch
import com.sc.biap.util.SizeUtils
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class AddDesignUiState(
    val name: String = "",
    val category: String = "",
    /**
     * Local paths of the photographs chosen so far, cover first, capped at
     * [Design.MAX_PHOTOS].
     *
     * Paths rather than [com.sc.biap.data.DesignPhoto]: nothing on this screen has been
     * uploaded yet, so every entry is local by definition and a ref field would only ever
     * hold null until the design is saved.
     */
    val photoPaths: List<String> = emptyList(),
    val sizes: List<SizeInventory> = emptyList(),
    /** The sizes set in Business Hub › Settings. */
    val availableSizes: List<String> = com.sc.biap.data.HouseSizes.sizes,
    val customFields: Map<String, String> = emptyMap(),
    val globalCustomFields: Set<String> = emptySet(),
    val karigars: List<String> = emptyList(),
    val isSaved: Boolean = false,
    /** Designs that look like the one being typed, while the sheet asking about them is up. */
    val duplicates: DuplicatePrompt? = null,
    /** Designs whose photos come closest, listed under the photos; never a question. */
    val similar: List<Design> = emptyList(),
    /** Designs with no photo on this phone, so the photo check could not look at them. */
    val notCompared: Int = 0,
    /** Save is waiting for the photo check, long enough to show it. */
    val saving: Boolean = false,
    /** The photo check did not finish in time, so Save asks before going on without it. */
    val uncompared: Boolean = false,
    val reusing: Boolean = false,
    val reuseError: String? = null,
    /** Set once the typed details went to an existing design instead. */
    /** Which matches are in the bin, to say so and offer Restore. */
    val binnedIds: Set<String> = emptySet(),
    val reused: Reused? = null
)

/** [fromSave] when Save raised it, so "create" then saves; [picked] when tapped in the similar list. */
data class DuplicatePrompt(val matches: List<Design>, val fromSave: Boolean, val picked: Boolean = false)

data class Reused(val designId: String, val notice: String)

private const val MAX_CATEGORIES_OFFERED = 6

/** The categories on [designs], most used first. */
internal fun usedCategories(designs: List<Design>): List<String> = designs.map { it.category.trim() }.filter { it.isNotEmpty() }
    .groupingBy { it }.eachCount().entries
    .sortedByDescending { it.value }.map { it.key }.take(MAX_CATEGORIES_OFFERED)

class AddDesignViewModel(
    private val repository: DataRepository,
    private val photos: PhotoSearch? = null,
    private val thresholds: () -> PhotoThresholds? = { null }
) : ViewModel() {
    companion object {
        private const val SAVE_WAIT_MS = 2_000L
        private const val SPINNER_AFTER_MS = 200L
    }

    /** Each design's score against the photos held now. */
    private var photoScores: Map<String, Float> = emptyMap()
    private var photoJob: Job? = null
    private var saveWaiting = false

    private val _uiState = MutableStateFlow(AddDesignUiState())
    val uiState: StateFlow<AddDesignUiState> = _uiState.asStateFlow()

    /** The name and category fields' own text; [uiState] mirrors them. */
    val nameField = TextFieldState()

    /** Starts empty: a category filled in for you is easily left wrong. [categories] are one tap. */
    val categoryField = TextFieldState()
    private val sizeCache = mutableMapOf<String, SizeInventory>()

    /** Matches already shown, so leaving the name field again does not reopen the sheet. */
    private val prompted = mutableSetOf<String>()

    /** Matches the person said are different designs: never asked about again in this form. */
    private val keptApart = mutableSetOf<String>()

    init {
        // Fingerprint the catalogue while the form is being filled, so the first photo is quick.
        refreshPhotos(warmUp = true)
        viewModelScope.launch {
            snapshotFlow { nameField.text.toString() }
                .collect { name -> _uiState.update { it.copy(name = name) } }
        }
        viewModelScope.launch {
            snapshotFlow { categoryField.text.toString() }
                .collect { category -> _uiState.update { it.copy(category = category) } }
        }
        viewModelScope.launch {
            repository.biData.collect { biData ->
                _uiState.update { current ->
                    val updatedFields = current.customFields.toMutableMap()
                    biData.globalCustomFields.forEach { key ->
                        if (!updatedFields.containsKey(key)) {
                            updatedFields[key] = ""
                        }
                    }
                    // What is being shown follows the catalogue, so a sync is never hidden.
                    val asked = current.duplicates?.let { it.copy(matches = DuplicateCheck.current(it.matches, biData.withBinned)) }
                    current.copy(
                        globalCustomFields = biData.globalCustomFields,
                        customFields = updatedFields,
                        similar = DuplicateCheck.current(current.similar, biData.withBinned),
                        binnedIds = biData.binned.map { it.id }.toSet(),
                        duplicates = asked?.takeIf { it.matches.isNotEmpty() }
                    )
                }
            }
        }
    }

    fun onNameChange(name: String) {
        nameField.setTextAndPlaceCursorAtEnd(name)
    }

    fun onCategoryChange(category: String) {
        categoryField.setTextAndPlaceCursorAtEnd(category)
    }

    /** Append a photograph. Silently ignored once [Design.MAX_PHOTOS] are held. */
    fun onImageSelected(path: String?) {
        if (path.isNullOrBlank()) return
        _uiState.update { current ->
            if (current.photoPaths.size >= Design.MAX_PHOTOS || path in current.photoPaths) {
                current
            } else {
                current.copy(photoPaths = current.photoPaths + path)
            }
        }
        refreshPhotos()
        checkDuplicates()
    }

    /**
     * Drop one photograph. Removing the first promotes the next to cover, which is simply
     * what being first means - no separate cover field to keep in step.
     */
    fun onImageRemoved(index: Int) {
        _uiState.update { current ->
            if (index !in current.photoPaths.indices) {
                current
            } else {
                current.copy(
                    photoPaths = current.photoPaths.filterIndexed { i, _ -> i != index }
                )
            }
        }
        refreshPhotos()
    }

    /** Undo of [onImageRemoved]: back in its old place. */
    fun restorePhoto(index: Int, path: String) {
        _uiState.update { current ->
            if (current.photoPaths.size >= Design.MAX_PHOTOS || path in current.photoPaths) {
                current
            } else {
                current.copy(photoPaths = current.photoPaths.toMutableList().apply { add(index.coerceIn(0, size), path) })
            }
        }
        refreshPhotos()
    }

    fun makeCover(index: Int) {
        _uiState.update { it.copy(photoPaths = it.photoPaths.withCover(index)) }
    }

    fun restoreCustomField(key: String, value: String, index: Int) {
        _uiState.update { it.copy(customFields = it.customFields.withFieldAt(key, value, index)) }
    }

    fun updateSizeInventory(size: String, stock: Int, price: Long, enabled: Boolean, restoreFromCache: Boolean = false) {
        _uiState.update { current ->
            val updated = current.sizes.toMutableList()
            val existing = updated.find { it.size == size }
            updated.removeAll { it.size == size }
            if (enabled) {
                // Restore cached stock/price ONLY on an explicit chip re-enable — never while
                // the user is typing (BUG-18: clearing both fields to 0 must stay 0).
                val cached = sizeCache[size]
                val newItem = if (restoreFromCache && cached != null) cached else SizeInventory(size, stock, price)
                updated.add(newItem)
                if (newItem.stock > 0 || newItem.price > 0L) {
                    sizeCache[size] = newItem
                }
            } else {
                existing?.let { sizeCache[size] = it }
            }
            current.copy(sizes = updated)
        }
    }
    fun addAvailableSize(size: String) {
        if (size.isBlank()) return
        val trimmed = size.trim().uppercase()
        _uiState.update { current ->
            if (current.availableSizes.contains(trimmed)) {
                current
            } else {
                current.copy(availableSizes = SizeUtils.sortSizes(current.availableSizes + trimmed))
            }
        }
    }

    /**
     * What has already been typed into each attribute across the catalogue.
     *
     * Rebuilt from the designs rather than stored, so a fabric used for the first time today
     * is offered on every design tomorrow with nothing to maintain.
     */
    val vocabulary: StateFlow<Map<String, List<AttributeValue>>> = repository.biData
        .map { attributeVocabulary(it.designs) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Categories already used, most used first, to pick instead of retype. */
    val categories: StateFlow<List<String>> = repository.biData
        .map { usedCategories(it.designs) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun updateCustomFieldValue(key: String, value: String) {
        _uiState.update { current ->
            val updated = current.customFields.toMutableMap()
            updated[key] = value
            // As when editing: work written here puts its karigars on, and never takes one off.
            val implied = karigarsForWork(updated, hubKarigarsNow())
                .filterNot { name -> current.karigars.any { it.equals(name, ignoreCase = true) } }
            current.copy(customFields = updated, karigars = current.karigars + implied)
        }
    }

    fun addCustomField(key: String, makeGlobal: Boolean) {
        if (key.isBlank()) return
        val trimmed = key.trim()
        _uiState.update { current ->
            val updated = current.customFields.toMutableMap()
            if (!updated.containsKey(trimmed)) {
                updated[trimmed] = ""
            }
            current.copy(customFields = updated)
        }
        if (makeGlobal) {
            repository.addGlobalCustomField(trimmed)
        }
    }

    fun setPiece(piece: com.sc.biap.data.GarmentPiece, on: Boolean) {
        _uiState.update { it.copy(customFields = com.sc.biap.data.GarmentPieces.toggle(it.customFields, piece, on)) }
    }

    fun removeCustomField(key: String) {
        _uiState.update { current ->
            val updated = current.customFields.toMutableMap()
            updated.remove(key)
            current.copy(customFields = updated)
        }
    }

    /** Compare the photos held now with every design, on this phone. A failure only leaves it quiet. */
    private fun refreshPhotos(warmUp: Boolean = false) {
        val search = photos ?: return
        photoJob?.cancel()
        val paths = _uiState.value.photoPaths
        if (paths.isEmpty()) {
            photoScores = emptyMap()
            namesakes()
            if (!warmUp) return
        }
        val job = viewModelScope.launch {
            repository.isDatabaseReady.first { it }
            val result = try {
                search.similar(paths, repository.biData.value.withBinned)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("AddDesign", "photo check failed", e)
                PhotoScores(emptyMap())
            }
            if (paths.isNotEmpty()) {
                photoScores = result.byDesign
                _uiState.update { it.copy(notCompared = result.notCompared) }
                checkDuplicates()
            }
        }
        if (paths.isNotEmpty()) photoJob = job
    }

    /** Run when the name field is left and when a photo is added. Only ever asks. */
    fun checkDuplicates() {
        val matches = namesakes()
        if (_uiState.value.duplicates != null || matches.all { it.id in prompted }) return
        show(matches, fromSave = false)
    }

    fun saveDesign() {
        if (nameField.text.isBlank() || saveWaiting) return
        if (photoJob?.isActive != true) return askOrCreate()
        saveWaiting = true
        viewModelScope.launch {
            var compared = withTimeoutOrNull(SPINNER_AFTER_MS) { awaitPhotos() } != null
            if (!compared) {
                _uiState.update { it.copy(saving = true) }
                compared = withTimeoutOrNull(SAVE_WAIT_MS - SPINNER_AFTER_MS) { awaitPhotos() } != null
            }
            saveWaiting = false
            _uiState.update { it.copy(saving = false) }
            // A slow check never holds the save up for long, but is not skipped without saying.
            if (compared || namesakes().isNotEmpty()) askOrCreate() else _uiState.update { it.copy(uncompared = true) }
        }
    }

    /** Until no photo check is running; a newer one replaces the one being waited for. */
    private suspend fun awaitPhotos() {
        while (true) (photoJob?.takeIf { it.isActive } ?: return).join()
    }

    fun saveUncompared() {
        if (!_uiState.value.uncompared) return
        dismissUncompared()
        askOrCreate()
    }

    fun dismissUncompared() {
        _uiState.update { it.copy(uncompared = false) }
    }

    private fun askOrCreate() {
        val matches = namesakes()
        if (matches.isEmpty()) create() else show(matches, fromSave = true)
    }

    /** A design tapped in the similar list: offer the same choices for it. */
    fun lookAt(design: Design) {
        prompted += design.id
        _uiState.update { it.copy(duplicates = DuplicatePrompt(listOf(design), fromSave = false, picked = true)) }
    }

    /** The sheet was closed without choosing: everything typed stays, and Save asks again. */
    fun dismissDuplicates() {
        _uiState.update { it.copy(duplicates = null) }
    }

    fun createAnyway() {
        val prompt = _uiState.value.duplicates ?: return
        dismissDuplicates()
        // Before Save this only closes the sheet: little may be typed yet, so Save must ask
        // again, when there is something to add to the saved design.
        if (!prompt.fromSave) return
        keptApart += prompt.matches.map { it.id }
        namesakes()
        create()
    }

    fun reuse(designId: String, mode: ReuseMode) {
        if (_uiState.value.reusing) return
        _uiState.update { it.copy(reusing = true) }
        viewModelScope.launch {
            val result = repository.reuseDesign(designId, draft(), mode)
            _uiState.update {
                when (result) {
                    is ReuseResult.Done -> it.copy(reusing = false, duplicates = null, reused = Reused(designId, result.notice))
                    is ReuseResult.Failed -> it.copy(reusing = false, reuseError = result.message)
                }
            }
        }
    }

    /** Brings a binned match back; the sheet stays, now offering what a live design does. */
    fun restoreMatch(designId: String) {
        if (_uiState.value.reusing) return
        _uiState.update { it.copy(reusing = true) }
        viewModelScope.launch {
            val failed = repository.restoreDesign(designId)
            _uiState.update { it.copy(reusing = false, reuseError = failed) }
        }
    }

    fun undoRestoreMatch(designId: String) = repository.deleteDesign(designId)

    fun clearReuseError() {
        _uiState.update { it.copy(reuseError = null) }
    }

    fun onReuseNavigationHandled() {
        _uiState.update { it.copy(reused = null) }
    }

    /** What the form holds, as the design Save would make. */
    fun draft(): Design {
        val state = _uiState.value
        // The name and category from the fields themselves, which are a frame ahead of the state.
        return Design(
            id = UUID.randomUUID().toString(),
            name = nameField.text.toString().trim(),
            category = categoryField.text.toString().trim(),
            sizeInventories = state.sizes,
            customFields = state.customFields.filterKeys { it.isNotBlank() },
            karigars = state.karigars
        ).withPhotos(state.photoPaths.map { DesignPhoto(localPath = it) })
    }

    /** The designs to ask about; also brings the similar list up to date. */
    private fun namesakes(): List<Design> {
        val found = DuplicateCheck.lookalikes(nameField.text.toString(), repository.biData.value.withBinned, photoScores, thresholds(), keptApart)
        _uiState.update { it.copy(similar = found.similar) }
        return found.prompt
    }

    private fun show(matches: List<Design>, fromSave: Boolean) {
        prompted += matches.map { it.id }
        _uiState.update { it.copy(duplicates = DuplicatePrompt(matches, fromSave), uncompared = false) }
    }

    private fun create() {
        photoJob?.cancel()
        repository.addOrUpdateDesign(draft())
        _uiState.update { it.copy(isSaved = true) }
    }

    /**
     * Consume the one-shot "saved" signal once the screen has acted on it.
     *
     * `isSaved` drives a navigation side effect, so it must not survive the navigation that
     * it triggered. Leaving it latched meant that any reuse of this ViewModel instance
     * re-fired the effect on first composition and popped the screen before it could render
     * - which is exactly what happened while ViewModels were Activity-scoped rather than
     * scoped to the nav entry.
     *
     * Scoping is fixed at the source in Navigation.kt; this is the second line of defence,
     * so a future change to ViewModel scoping cannot resurrect the bug.
     */
    fun onSaveNavigationHandled() {
        _uiState.update { it.copy(isSaved = false) }
    }

    /** The Workshop list the picker offers. */
    val hubKarigars: StateFlow<List<Karigar>> = repository.biData
        .map { data -> data.karigars.sortedBy { it.name.lowercase() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun hubKarigarsNow() = repository.biData.value.karigars.sortedBy { it.name.lowercase() }

    /** A name typed on a design joins the Workshop list, so that list stays the master. */
    fun addKarigarToHub(name: String) {
        viewModelScope.launch { repository.addKarigar(name) }
    }

    fun setKarigars(names: List<String>) {
        _uiState.update { it.copy(karigars = names) }
    }
}
