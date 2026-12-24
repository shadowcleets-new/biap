/**
 * @file BusinessHubViewModel.kt
 * @description Who works here, and what each of them does.
 *
 * WHY THE BOARD IS DERIVED RATHER THAN STORED:
 *   The assignment lives on the karigar, as a list of activity names. The board below is
 *   built by inverting that - activity to the people doing it - rather than being a second
 *   copy that has to be kept in step. One direction is the truth; the other is a view of it.
 */
package com.sc.biap.ui.hub

// #region Imports
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sc.biap.data.AttributeDrift
import com.sc.biap.data.DataRepository
import com.sc.biap.data.Karigar
import com.sc.biap.data.KarigarLoad
import com.sc.biap.data.attributeDrifts
import com.sc.biap.data.loadByKarigar
import com.sc.biap.data.openLots
import kotlinx.coroutines.Dispatchers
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

class BusinessHubViewModel(private val repository: DataRepository) : ViewModel() {

    private val _message = MutableStateFlow<String?>(null)

    /** Something the owner needs told - a duplicate name, a failed write. Cleared once shown. */
    val message: StateFlow<String?> = _message.asStateFlow()

    val state: StateFlow<BusinessHubUiState> = combine(repository.biData, repository.isDatabaseReady) { data, ready ->
        val karigars = data.karigars.sortedBy { it.name.lowercase() }
        val activities = data.activities.keys.sortedBy { name ->
            // Keep the seeded order the owner gave rather than going alphabetical, so
            // the board reads the way the workshop was described.
            com.sc.biap.data.Activities.DEFAULTS.indexOf(name).takeIf { it >= 0 } ?: Int.MAX_VALUE
        }
        BusinessHubUiState(
            loaded = ready,
            karigars = karigars,
            activities = activities,
            assignedBy = activities.associateWith { activity ->
                karigars.filter { activity in it.activities }
            },
            unassigned = karigars.filter { it.activities.isEmpty() }
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BusinessHubUiState())

    /**
     * What is out of the building, worst-delayed first.
     *
     * Separate from [state] because it answers a different question: that one is who does
     * what, this one is where the goods are. Combining them would make the board redraw
     * every time a consignment moved.
     */
    val outWithKarigars: StateFlow<List<KarigarLoad>> = repository.biData
        .map { loadByKarigar(it.jobWork, System.currentTimeMillis()) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Whether any lot is past the limit for its own kind of work, as its card says. */
    val anyLate: StateFlow<Boolean> = repository.biData
        .map { data ->
            val now = System.currentTimeMillis()
            openLots(data.jobWork, now).any { it.isOverdue(now) }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Attribute values written more than one way across designs, ready to unify. */
    val attributeDrifts: StateFlow<List<AttributeDrift>> = repository.biData
        .map { attributeDrifts(it.designs) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** How many active designs [unifyAttribute] would rewrite, to ask with first. */
    fun designsToRespell(field: String, fromValues: Set<String>, toValue: String): Int {
        val from = fromValues.map { it.trim() }.toSet()
        return repository.biData.value.designs.count { design ->
            val raw = design.customFields[field] ?: return@count false
            design.archivedAt == 0L && raw.trim() in from && raw != toValue.trim()
        }
    }

    fun unifyAttribute(field: String, fromValues: Set<String>, toValue: String) {
        viewModelScope.launch {
            val updated = repository.unifyAttributeValue(field, fromValues, toValue)
            if (updated > 0) {
                _message.value = if (updated == 1) {
                    "Updated 1 design to \"$toValue\""
                } else {
                    "Updated $updated designs to \"$toValue\""
                }
            }
        }
    }

    /** Drop a karigar onto an activity. Idempotent, so a second drop is not an error. */
    fun assign(karigarId: String, activity: String) {
        val karigar = state.value.karigars.firstOrNull { it.id == karigarId } ?: return
        if (activity in karigar.activities) return
        viewModelScope.launch {
            repository.setKarigarActivities(karigarId, karigar.activities + activity)
        }
    }

    fun unassign(karigarId: String, activity: String) {
        val karigar = state.value.karigars.firstOrNull { it.id == karigarId } ?: return
        viewModelScope.launch {
            repository.setKarigarActivities(karigarId, karigar.activities - activity)
        }
    }

    fun addKarigar(name: String) {
        viewModelScope.launch { _message.value = repository.addKarigar(name) }
    }

    fun renameKarigar(id: String, name: String) {
        viewModelScope.launch { _message.value = repository.renameKarigar(id, name) }
    }

    /** The same person under two spellings: fold one into the other everywhere. */
    fun mergeKarigar(fromId: String, intoId: String) {
        viewModelScope.launch { _message.value = repository.mergeKarigar(fromId, intoId) }
    }

    fun removeKarigar(id: String) {
        viewModelScope.launch { repository.deleteKarigar(id) }
    }

    /** Undo for a removal: a failure is said, not swallowed. */
    fun restoreRemoved(entryId: String) {
        viewModelScope.launch { _message.value = repository.restoreBinEntry(entryId) }
    }

    fun addActivity(name: String) {
        viewModelScope.launch { _message.value = repository.addActivity(name) }
    }

    fun removeActivity(name: String) {
        viewModelScope.launch { repository.deleteActivity(name) }
    }

    fun clearMessage() {
        _message.value = null
    }
}

/**
 * [assignedBy] is activity to the people doing it; [unassigned] is everyone doing nothing
 * yet, which is what the pool at the top of the board holds.
 */
data class BusinessHubUiState(
    /** False until the catalogue has opened; empty lists mean nothing before that. */
    val loaded: Boolean = false,
    val karigars: List<Karigar> = emptyList(),
    val activities: List<String> = emptyList(),
    val assignedBy: Map<String, List<Karigar>> = emptyMap(),
    val unassigned: List<Karigar> = emptyList()
)
