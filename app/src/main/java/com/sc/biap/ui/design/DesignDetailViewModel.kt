/**
 * @file DesignDetailViewModel.kt
 * @description State and actions behind the design page: edits, batches, work sent out, insights.
 *
 * [TABLE OF CONTENTS]
 * Imports
 * Batches
 * The Hub's karigars
 */
package com.sc.biap.ui.design

// #region Imports
import android.content.Context
import android.util.Log
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sc.biap.data.AttributeValue
import com.sc.biap.data.Batch
import com.sc.biap.data.CutSuggestion
import com.sc.biap.data.DataRepository
import com.sc.biap.data.Design
import com.sc.biap.data.DesignPace
import com.sc.biap.data.DesignPhoto
import com.sc.biap.data.DuplicateCheck
import com.sc.biap.data.JobWork
import com.sc.biap.data.Karigar
import com.sc.biap.data.Lookalikes
import com.sc.biap.data.PhotoThresholds
import com.sc.biap.data.ProductionHistory
import com.sc.biap.data.SizeDemand
import com.sc.biap.data.SizeInventory
import com.sc.biap.data.attributeVocabulary
import com.sc.biap.data.company.ShopCatalogue
import com.sc.biap.data.company.Visibility
import com.sc.biap.data.designPace
import com.sc.biap.data.karigarsForWork
import com.sc.biap.data.openJobs
import com.sc.biap.data.productionHistory
import com.sc.biap.data.sizeDemand
import com.sc.biap.data.stockOutsideBatches
import com.sc.biap.data.suggestCut
import com.sc.biap.scan.PhotoSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
// #endregion

sealed interface DesignDetailUiState {
    object Loading : DesignDetailUiState
    data class Success(val design: Design) : DesignDetailUiState
    object NotFound : DesignDetailUiState
}

/**
 * What is being typed on the design. Held by the view model, so turning the phone, switching
 * dark mode or opening another design from the duplicate sheet loses nothing.
 */
class DesignEdit {
    var isEditing by mutableStateOf(false)

    /** The fields below hold this edit, not an earlier one or nothing yet. */
    var loaded by mutableStateOf(false)
        private set
    val name = TextFieldState()
    val category = TextFieldState()

    /** The whole set of photographs, cover first. */
    var photos by mutableStateOf<List<DesignPhoto>>(emptyList())
    var sizes by mutableStateOf<List<SizeInventory>>(emptyList())
    var customFields by mutableStateOf<Map<String, String>>(emptyMap())
    var karigars by mutableStateOf<List<String>>(emptyList())

    /** The design's updatedAt when the edit began, to notice a sync changing it meanwhile. */
    var baseUpdatedAt = 0L
        private set

    /** The work and names last matched, so a rotation does not put back a karigar taken off. */
    var impliedFrom: Pair<Map<String, String>, List<Karigar>>? = null

    /** Designs the sheet is asking about; [picked] when tapped in the similar list. */
    var duplicates by mutableStateOf<List<Design>>(emptyList())
    var picked by mutableStateOf(false)

    fun load(design: Design) {
        name.setTextAndPlaceCursorAtEnd(design.name)
        category.setTextAndPlaceCursorAtEnd(design.category)
        photos = design.photos
        sizes = design.sizeInventories
        customFields = design.customFields
        karigars = design.karigars
        baseUpdatedAt = design.updatedAt
        impliedFrom = null
        loaded = true
    }

    fun end() {
        isEditing = false
        loaded = false
        duplicates = emptyList()
    }

    /** [design] as this edit leaves it. Each photo carries its own ref, so a new one is uploaded and the rest stay. */
    fun applyTo(design: Design): Design = design.copy(
        name = name.text.toString().trim(),
        category = category.text.toString().trim(),
        sizeInventories = sizes,
        customFields = customFields.filterKeys { it.isNotBlank() },
        karigars = karigars
    ).withPhotos(photos)
}

class DesignDetailViewModel(
    private val designId: String,
    private val repository: DataRepository,
    private val photos: PhotoSearch? = null,
    private val thresholds: () -> PhotoThresholds? = { null }
) : ViewModel() {
    private val _uiState = MutableStateFlow<DesignDetailUiState>(DesignDetailUiState.Loading)
    val uiState: StateFlow<DesignDetailUiState> = _uiState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)

    val edit = DesignEdit()

    /** Other designs listed as similar to the photo last added, and how many could not be compared. */
    val similar = MutableStateFlow(Lookalikes())

    /** Every design as it is now, to refresh what a check found earlier. */
    val catalogue = repository.biData

    /**
     * Other designs that may be this one, for a photo just added. [photoPaths] empty compares by
     * name only. A failed photo check leaves the name matches.
     */
    suspend fun lookAlikes(name: String, photoPaths: List<String>, keptApart: List<String>): Lookalikes {
        val designs = repository.biData.value.withBinned
        val result = try {
            photoPaths.takeIf { it.isNotEmpty() }?.let { photos?.similar(it, designs) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("DesignDetail", "photo check failed", e)
            null
        }
        return DuplicateCheck.lookalikes(name, designs, result?.byDesign.orEmpty(), thresholds(), keptApart.toSet() + designId)
            .copy(notCompared = result?.notCompared ?: 0)
    }

    /** Something that needs saying - a rejected batch number, a failed write. */
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        viewModelScope.launch {
            combine(repository.biData, repository.isDatabaseReady) { biData, ready ->
                if (!ready) {
                    DesignDetailUiState.Loading
                } else {
                    val design = biData.designs.find { it.id == designId }
                    if (design != null) {
                        DesignDetailUiState.Success(design)
                    } else {
                        DesignDetailUiState.NotFound
                    }
                }
            }.collect { _uiState.value = it }
        }
        // An Undo that could not reach the buyers, now or before the app was last closed.
        viewModelScope.launch {
            combine(_uiState, ShopCatalogue.notSharedAgain) { state, ids ->
                designId in ids && (state as? DesignDetailUiState.Success)?.design?.isArchived == false
            }.collect { untold ->
                if (untold) {
                    _message.value = ShopCatalogue.NOT_SHARED_AGAIN
                    ShopCatalogue.saidNotShared(designId)
                }
            }
        }
    }

    // #region Batches

    /** This design's batches, grouped by size and in number order. */
    val batchesBySize: StateFlow<Map<String, List<Batch>>> = repository.biData
        .map { data ->
            data.batches
                .filter { it.designId == designId }
                .sortedBy { it.number }
                .groupBy { it.size }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /**
     * What the records already kept say about this design.
     *
     * Derived, never stored. Every number here comes out of batches and orders the owner
     * entered for other reasons, so nothing on this card costs them a keystroke.
     */
    val insights: StateFlow<DesignInsights> = repository.biData
        .map { data ->
            val design = data.designs.firstOrNull { it.id == designId }
                ?: return@map DesignInsights()
            val mine = data.batches.filter { it.designId == designId }
            val demand = sizeDemand(design, data.batches, data.orders)
            val history = productionHistory(mine)
            // Suggest a run the size of the last one, because that is the decision actually
            // being made: the same cut again, split better. Falling back to what is on the
            // shelf keeps it sensible for a design whose batches predate the ledger.
            val lastRunSize = mine
                .filter { history.lastMadeAt != null && it.createdAt >= history.lastMadeAt - 86_400_000L }
                .sumOf { it.quantity }
                .takeIf { it > 0 }
                ?: design.sizeInventories.sumOf { it.stock }
            val pace = designPace(design, data.batches, data.orders, System.currentTimeMillis())
            DesignInsights(
                history = history,
                demand = demand,
                pace = pace,
                // With nothing sold there is nothing to learn a split from, so none is suggested.
                suggestedCut = if (pace.sold == 0) emptyList() else suggestCut(demand, lastRunSize),
                suggestedTotal = lastRunSize,
                outsideBatches = stockOutsideBatches(design, mine)
            )
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DesignInsights())

    /** Open consignments of this design, newest first, grouped by the size they went as. */
    val jobsBySize: StateFlow<Map<String, List<JobWork>>> = repository.biData
        .map { data ->
            openJobs(data.jobWork)
                .filter { it.designId == designId }
                .sortedBy { it.sentAt }
                .groupBy { it.size }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** This design's saved changes, newest first. */
    val history: StateFlow<List<com.sc.biap.data.DesignChange>> = repository.biData
        .map { data -> data.designHistory.filter { it.designId == designId }.sortedByDescending { it.at } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The Hub's names and activities, to send out by picking rather than typing. */
    val hubActivities: StateFlow<List<String>> = repository.biData
        .map { data -> data.activities.keys.sorted() }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // These three return why they failed, or null, so the form stays open until the save is in.
    suspend fun sendOut(size: String, karigar: String, activity: String, quantity: Int, note: String): String? = viewModelScope.async {
        repository.sendOutForJobWork(designId, size, karigar, activity, quantity, note)
    }.await()

    /** Order more of a size. Nothing leaves the shelf, so it works at zero stock. */
    suspend fun makeMore(size: String, karigar: String, activity: String, quantity: Int, note: String): String? = viewModelScope.async {
        repository.startProduction(designId, karigar, activity, mapOf(size to quantity), 0, note)
    }.await()

    fun receiveJob(jobId: String, quantity: Int) {
        viewModelScope.launch { _message.value = repository.receiveJobWork(jobId, quantity) }
    }

    fun closeJob(jobId: String) {
        viewModelScope.launch { _message.value = repository.closeJobWork(jobId) }
    }

    /** What each attribute already holds across the catalogue, to pick instead of retype. */
    val vocabulary: StateFlow<Map<String, List<AttributeValue>>> = repository.biData
        .map { attributeVocabulary(it.designs) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Categories already used, most used first, to pick instead of retype. */
    val categories: StateFlow<List<String>> = repository.biData
        .map { usedCategories(it.designs) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun suggestBatchNumber(size: String): Int = repository.suggestBatchNumber(designId, size)

    suspend fun addBatch(size: String, number: Int, quantity: Int, price: Long, note: String): String? = viewModelScope.async {
        repository.addBatch(designId, size, number, quantity, price, note)
    }.await()

    fun resetSize(size: String) {
        viewModelScope.launch { _message.value = repository.resetSizeStock(designId, size) }
    }

    fun resetWholeDesign() {
        viewModelScope.launch { _message.value = repository.resetDesignStock(designId) }
    }

    fun clearMessage() {
        _message.value = null
    }

    /** A name typed on a design joins the Hub, so the master list stays master. */
    fun addKarigarToHub(name: String) {
        viewModelScope.launch { repository.addKarigar(name) }
    }

    // #endregion

    // #region The Hub's karigars

    /** The master list, so the picker offers names rather than asking for spelling. */
    val hubKarigars: StateFlow<List<Karigar>> = repository.biData
        .map { data -> data.karigars.sortedBy { it.name.lowercase() } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * The karigars the Hub implies for a set of work fields, minus those already on.
     *
     * ADDITIVE ONLY. Changing a work value never removes anybody: somebody assigned by hand
     * is a deliberate act, and editing what the work says is not a statement that the person
     * who was doing it has stopped.
     */
    fun impliedKarigars(customFields: Map<String, String>, already: List<String>): List<String> {
        val implied = karigarsForWork(customFields, hubKarigars.value)
        return implied.filterNot { name -> already.any { it.equals(name, ignoreCase = true) } }
    }

    // #endregion

    /** Retire the design, or bring it back. The ordinary alternative to deleting it. */

    /** Saves a stock-less copy of this design for a new colour and returns its id. */
    fun duplicate(): String? {
        val design = (uiState.value as? DesignDetailUiState.Success)?.design ?: return null
        val copy = design.asVariant(java.util.UUID.randomUUID().toString())
        repository.addOrUpdateDesign(copy)
        return copy.id
    }

    fun setArchived(archived: Boolean) {
        repository.setDesignArchived(designId, archived)
    }

    /** Kept for 30 days, with its stock and history. */
    fun moveToBin() {
        repository.deleteDesign(designId)
    }

    fun restoreFromBin(id: String = designId, onRestored: () -> Unit = {}) {
        viewModelScope.launch {
            val failed = repository.restoreDesign(id)
            if (failed == null) onRestored() else _message.value = failed
        }
    }

    /** After Undo: the buyers who saw this design see it again. A failure is said, never silent. */
    fun shareAgain(context: Context, before: Visibility) {
        ShopCatalogue.shareAgain(context, designId, before)
    }

    fun undoRestoreMatch(id: String) = repository.deleteDesign(id)

    fun updateKarigars(karigars: List<String>) {
        val current = _uiState.value
        if (current is DesignDetailUiState.Success) {
            val updatedDesign = current.design.copy(karigars = karigars)
            repository.addOrUpdateDesign(updatedDesign)
        }
    }

    fun updateDesign(design: Design) {
        repository.addOrUpdateDesign(design)
    }
}

/**
 * Read-only advice drawn from the ledger. Empty is a valid and common state - a design made
 * once last week has nothing to say yet, and saying nothing is better than saying zero.
 */
data class DesignInsights(
    val history: ProductionHistory = ProductionHistory(),
    val demand: List<SizeDemand> = emptyList(),
    val pace: DesignPace = DesignPace(),
    val suggestedCut: List<CutSuggestion> = emptyList(),
    val suggestedTotal: Int = 0,
    val outsideBatches: Int = 0
) {
    /** Nothing was ever cut and nothing ever sold: there is no history to read. */
    val isEmpty: Boolean get() = history.runs == 0 && pace.sold == 0
}
