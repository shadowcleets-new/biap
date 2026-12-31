/**
 * @file WorkManagementViewModel.kt
 * @description Everything that is with a karigar, as one list the whole workshop can read.
 *
 * ONE LIST, NOT THREE TABS:
 *   The question this screen is opened to answer is "what is out and what is late". Split
 *   across tabs, that question needs three visits and an overdue alteration can sit unseen
 *   behind a tab nobody opened. The filter is there to narrow when wanted; the default shows
 *   everything, worst first.
 */
package com.sc.biap.ui.hub

// #region Imports
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sc.biap.data.BusinessIntelligenceData
import com.sc.biap.data.DataRepository
import com.sc.biap.data.Design
import com.sc.biap.data.JobWork
import com.sc.biap.data.Karigar
import com.sc.biap.data.SampleOutcome
import com.sc.biap.data.WorkKind
import com.sc.biap.data.WorkLot
import com.sc.biap.data.addsToStockOnReceive
import com.sc.biap.data.openLots
import com.sc.biap.data.sizeDemand
import com.sc.biap.data.suggestCut
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
// #endregion

/** Work already out keeps its design's name and photo while that design is in the bin. */
internal fun workDesigns(data: BusinessIntelligenceData): Map<String, Design> = (data.designs + data.binned.map { it.copy(name = "${it.name} · In bin") }).associateBy { it.id }

/** Stops at the first size that fails, and says how much had already arrived. */
internal suspend fun receiveEach(pieces: Map<String, Int>, receive: suspend (String, Int) -> String?): String? {
    var arrived = 0
    for ((row, quantity) in pieces) {
        val problem = receive(row, quantity)
        if (problem != null) {
            return if (arrived == 0) problem else "Only $arrived of ${pieces.values.sum()} pieces were received. Try again for the rest."
        }
        arrived += quantity
    }
    return null
}

internal fun receivedText(kind: WorkKind, pieces: Int): String = when {
    !kind.addsToStockOnReceive -> "Sample received. Approve or reject it at the top of the list."
    pieces == 1 -> "1 piece is now in stock"
    else -> "$pieces pieces are now in stock"
}

/** Work that is over, newest first: nothing left out, or finished with pieces missing. A sample still to be judged is not. */
internal fun finishedLots(jobs: List<JobWork>): List<WorkLot> = jobs.groupBy { it.lotId }
    .filterValues { rows ->
        rows.none { it.isOpen && it.outstanding > 0 } && rows.none { it.kind == WorkKind.SAMPLE && it.isOpen }
    }
    .map { (lotId, rows) ->
        val first = rows.first()
        WorkLot(lotId, first.kind, first.karigar, first.designId, first.designName, first.activity, first.batchNumber, rows)
    }
    .sortedByDescending { it.finishedAt }

internal val WorkLot.finishedAt: Long get() = rows.maxOf { maxOf(it.closedAt, it.lastReceivedAt) }

/** How a finished lot ended, e.g. "38 of 40 came back, 2 missing". */
internal fun finishedText(lot: WorkLot): String = when {
    lot.kind == WorkKind.SAMPLE && lot.outcome == SampleOutcome.APPROVED -> "Approved, and added to your catalogue"
    lot.kind == WorkKind.SAMPLE && lot.outcome == SampleOutcome.REJECTED -> "Rejected"
    lot.outstanding > 0 -> "${lot.received} of ${lot.sent} came back, ${lot.outstanding} missing"
    lot.sent == 1 -> "It came back"
    else -> "All ${lot.sent} came back"
}

class WorkManagementViewModel(private val repository: DataRepository) : ViewModel() {

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** Null means everything, which is the default and the common case. */
    private val _filter = MutableStateFlow<WorkKind?>(null)
    val filter: StateFlow<WorkKind?> = _filter.asStateFlow()

    val state: StateFlow<WorkUiState> = combine(repository.biData, repository.isDatabaseReady) { data, ready ->
        val now = System.currentTimeMillis()
        val lots = openLots(data.jobWork, now)
        WorkUiState(
            loaded = ready,
            lots = lots,
            finished = finishedLots(data.jobWork),
            overdue = lots.count { it.isOverdue(now) },
            countByKind = WorkKind.entries.associateWith { kind ->
                lots.count { it.kind == kind }
            },
            designs = data.designs,
            designsById = workDesigns(data),
            karigars = data.karigars,
            activities = data.activities.keys.sorted(),
            // Judged separately from the open list: an approved sample is closed, so it
            // would vanish from a screen built only out of what is still outstanding.
            awaitingDecision = data.jobWork.filter {
                it.kind == WorkKind.SAMPLE &&
                    it.outcome == SampleOutcome.PENDING &&
                    it.receivedQuantity > 0
            }
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkUiState())

    /** The list as the screen shows it, after whatever the owner has narrowed it to. */
    val visibleLots: StateFlow<List<WorkLot>> = combine(state, _filter) { s, kind ->
        if (kind == null) s.lots else s.lots.filter { it.kind == kind }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setFilter(kind: WorkKind?) {
        _filter.value = kind
    }

    // #region Doing things

    // Each add returns why it failed, or null, so its form stays open until the save is in.
    suspend fun startSample(
        name: String,
        karigar: String,
        activity: String,
        note: String,
        photo: String?,
        voice: String?
    ): String? = viewModelScope.async {
        repository.startSample(name, karigar, activity, note, photo, voice)
    }.await()

    suspend fun startProduction(
        designId: String,
        karigar: String,
        activity: String,
        quantities: Map<String, Int>,
        batchNumber: Int,
        note: String
    ): String? = viewModelScope.async {
        repository.startProduction(designId, karigar, activity, quantities, batchNumber, note)
    }.await()

    suspend fun startAlteration(
        designId: String,
        size: String,
        karigar: String,
        quantity: Int,
        note: String,
        photo: String?,
        voice: String?
    ): String? = viewModelScope.async {
        repository.startAlteration(designId, size, karigar, quantity, note, photo, voice)
    }.await()

    /** Finished pieces going out for printing, dyeing or other work. */
    suspend fun sendOut(designId: String, size: String, karigar: String, activity: String, quantity: Int, note: String): String? = viewModelScope.async {
        repository.sendOutForJobWork(designId, size, karigar, activity, quantity, note)
    }.await()

    suspend fun addKarigar(name: String): String? = viewModelScope.async { repository.addKarigar(name) }.await()

    /**
     * What to make, per size, for a design about to be ordered.
     *
     * The size-curve advice stops being something to read and becomes the number already in
     * the box. The owner changes it or accepts it; either way they are not starting from
     * five of everything, which is the habit it exists to replace.
     */
    fun suggestedQuantities(designId: String, total: Int): Map<String, Int> {
        val data = repository.biData.value
        val design = data.designs.firstOrNull { it.id == designId } ?: return emptyMap()
        val demand = sizeDemand(design, data.batches, data.orders)
        val want = total.takeIf { it > 0 }
            ?: design.sizeInventories.size.times(5).coerceAtLeast(5)
        return suggestCut(demand, want).associate { it.size to it.pieces }
    }

    /** The next batch number for a design, so a production order carries one from the start. */
    suspend fun suggestBatchNumber(designId: String, size: String): Int = repository.suggestBatchNumber(designId, size)

    /** Takes back some or all of [lot]: row id to how many. Null once all of it is in stock. */
    suspend fun receive(lot: WorkLot, pieces: Map<String, Int>): String? = viewModelScope.async {
        val problem = receiveEach(pieces, repository::receiveJobWork)
        if (problem == null) _message.value = receivedText(lot.kind, pieces.values.sum())
        problem
    }.await()

    /** Null once every size of [lot] is finished, else why not. */
    suspend fun close(lot: WorkLot): String? = viewModelScope.async {
        val problem = lot.rows.firstNotNullOfOrNull { repository.closeJobWork(it.id) }
        if (problem == null) _message.value = "Work finished"
        problem
    }.await()

    fun decideSample(jobId: String, approved: Boolean) {
        viewModelScope.launch { _message.value = repository.decideSample(jobId, approved) }
    }

    fun clearMessage() {
        _message.value = null
    }
    // #endregion
}

/**
 * [awaitingDecision] is separate from [lots] because a sample that has arrived is no longer
 * outstanding - it is sitting on the table waiting to be judged, which is a different kind of
 * "needs you" and would otherwise disappear from the screen entirely.
 */
data class WorkUiState(
    /** False until the catalogue has opened, so "Nothing is out" never flashes first. */
    val loaded: Boolean = false,
    val lots: List<WorkLot> = emptyList(),
    val finished: List<WorkLot> = emptyList(),
    val overdue: Int = 0,
    val countByKind: Map<WorkKind, Int> = emptyMap(),
    /** Live designs, for the pickers. */
    val designs: List<Design> = emptyList(),
    /** For naming work already out, binned designs included. */
    val designsById: Map<String, Design> = emptyMap(),
    val karigars: List<Karigar> = emptyList(),
    val activities: List<String> = emptyList(),
    val awaitingDecision: List<JobWork> = emptyList()
) {
    val piecesOut: Int get() = lots.sumOf { it.outstanding }
}
