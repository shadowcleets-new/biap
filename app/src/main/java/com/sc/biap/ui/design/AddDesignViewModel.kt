/**
 * @file AddDesignViewModel.kt
 * @description State and actions behind the New design screen.
 */
package com.sc.biap.ui.design

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sc.biap.data.AttributeValue
import com.sc.biap.data.DataRepository
import com.sc.biap.data.Design
import com.sc.biap.data.DesignPhoto
import com.sc.biap.data.SizeInventory
import com.sc.biap.data.attributeVocabulary
import com.sc.biap.util.SizeUtils
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AddDesignUiState(
    val name: String = "",
    val category: String = AddDesignViewModel.DEFAULT_CATEGORY,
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
    val isSaved: Boolean = false
)

class AddDesignViewModel(private val repository: DataRepository) : ViewModel() {
    companion object {
        const val DEFAULT_CATEGORY = "Salwar Kameez"
    }

    private val _uiState = MutableStateFlow(AddDesignUiState())
    val uiState: StateFlow<AddDesignUiState> = _uiState.asStateFlow()

    /** The name and category fields' own text; [uiState] mirrors them. */
    val nameField = TextFieldState()
    val categoryField = TextFieldState(DEFAULT_CATEGORY)
    private val sizeCache = mutableMapOf<String, SizeInventory>()

    init {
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
                    current.copy(
                        globalCustomFields = biData.globalCustomFields,
                        customFields = updatedFields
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

    fun updateCustomFieldValue(key: String, value: String) {
        _uiState.update { current ->
            val updated = current.customFields.toMutableMap()
            updated[key] = value
            current.copy(customFields = updated)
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

    fun saveDesign() {
        val state = _uiState.value
        if (state.name.isBlank()) return

        val newDesign = Design(
            id = UUID.randomUUID().toString(),
            name = state.name.trim(),
            category = state.category.trim(),
            sizeInventories = state.sizes,
            customFields = state.customFields.filterKeys { it.isNotBlank() },
            karigars = state.karigars
        ).withPhotos(state.photoPaths.map { DesignPhoto(localPath = it) })

        repository.addOrUpdateDesign(newDesign)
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

    fun addKarigar(name: String) {
        if (name.isBlank()) return
        val trimmed = name.trim()
        _uiState.update { current ->
            if (current.karigars.contains(trimmed)) {
                current
            } else {
                current.copy(karigars = current.karigars + trimmed)
            }
        }
    }

    fun removeKarigar(name: String) {
        _uiState.update { current ->
            current.copy(karigars = current.karigars - name)
        }
    }
}
