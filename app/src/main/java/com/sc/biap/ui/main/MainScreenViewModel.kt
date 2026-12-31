/**
 * @file MainScreenViewModel.kt
 * @description Catalogue search, filters and summary behind the main screen.
 */
package com.sc.biap.ui.main

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sc.biap.data.BusinessIntelligenceData
import com.sc.biap.data.CatalogueSummary
import com.sc.biap.data.DataRepository
import com.sc.biap.data.openJobs
import com.sc.biap.data.stats
import com.sc.biap.data.summarise
import com.sc.biap.ui.main.MainScreenUiState.Success
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MainScreenViewModel(
    private val dataRepository: DataRepository,
    /** The stock the company sync last wrote on this phone. */
    private val arrivedStock: () -> Map<String, Map<String, Int>> = { emptyMap() }
) : ViewModel() {
    /** The search field's own text. The field edits it; [searchQuery] follows it. */
    val searchField = TextFieldState()
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    init {
        viewModelScope.launch {
            snapshotFlow { searchField.text.toString() }.collect { _searchQuery.value = it }
        }
    }

    private val _filters = MutableStateFlow(CatalogueFilters())
    val filters: StateFlow<CatalogueFilters> = _filters.asStateFlow()

    private val reload = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Try again after a failed load. */
    fun retryLoad() {
        reload.tryEmit(Unit)
    }

    val uiState: StateFlow<MainScreenUiState> = combine(
        dataRepository.biData,
        dataRepository.isDatabaseReady,
        _searchQuery,
        _filters,
        // Re-run when the owner changes what "running low" means.
        com.sc.biap.data.StockLevel.flow
    ) { data, ready, query, filters, _ ->
        if (!ready) return@combine MainScreenUiState.Loading
        val searched: MainScreenUiState = if (query.isBlank()) {
            Success(data)
        } else {
            val filteredDesigns = data.designs.filter { design ->
                // 1. Search by design name or category (case-insensitive)
                val matchesBasic = design.name.contains(query, ignoreCase = true) ||
                    design.category.contains(query, ignoreCase = true)

                // 2. Search by custom attributes key/value (case-insensitive)
                val matchesAttributes = design.customFields.any { (key, value) ->
                    key.contains(query, ignoreCase = true) || value.contains(query, ignoreCase = true)
                }

                // 3. Search by size inventory (e.g. searching "L" or "XL" matches designs that have stock > 0 in size L or XL)
                val matchesSize = design.sizeInventories.any { sizeInv ->
                    sizeInv.stock > 0 && sizeInv.size.equals(com.sc.biap.util.SizeUtils.stored(query), ignoreCase = true)
                }

                // 4. Search by assigned karigar names (case-insensitive)
                val matchesKarigars = design.karigars.any { karigar ->
                    karigar.contains(query, ignoreCase = true)
                }

                matchesBasic || matchesAttributes || matchesSize || matchesKarigars
            }
            Success(data.copy(designs = filteredDesigns))
        }

        // The summary counts the WHOLE active catalogue, never the filtered view - otherwise
        // filtering to "needs attention" would proudly report that nothing needs attention.
        val active = data.designs.filterNot { it.isArchived }
        val summary = active.summarise()

        // Stats computed ONCE per design, then looked up.
        //
        // These were called from inside the comparator, which meant stats() ran on both sides of
        // every comparison - roughly 220 calls to sort 24 designs, each one walking the size list
        // six times and allocating a DesignStats. Sorting is O(n log n) comparisons; computing a
        // value inside the comparator makes the work O(n log n) too, for something that only
        // varies per design.
        val statsById = data.designs.associate { it.id to it.stats() }
        // Same reasoning for the alphabetical tiebreak: lowercase() allocated a fresh string on
        // every comparison it was consulted for.
        val sortKeyById = data.designs.associate { it.id to it.name.lowercase() }

        val found = (searched as? Success)?.data?.designs.orEmpty()
        val visible = found
            .filter { design ->
                val viewOk = design.stockView() == filters.view
                val attentionOk = !filters.attentionOnly ||
                    statsById[design.id]?.needsAttention == true
                val categoryOk = filters.category == null || design.category == filters.category
                viewOk && attentionOk && categoryOk
            }
            // Attention first: sizes fully out outrank sizes merely low. WITHIN a group the most
            // recently touched design comes first, so something just added or edited appears at
            // the top of where you are looking rather than alphabetically buried halfway down.
            // Alphabetical was the original tiebreak and it made new designs effectively invisible.
            .sortedWith(
                compareByDescending<com.sc.biap.data.Design> { statsById[it.id]?.outSizes ?: 0 }
                    .thenByDescending { statsById[it.id]?.lowSizes ?: 0 }
                    .thenByDescending { it.updatedAt }
                    .thenBy { sortKeyById[it.id].orEmpty() }
            )

        val out: MainScreenUiState = Success(
            data = data.copy(designs = visible),
            summary = summary,
            // Only the categories the open view actually holds.
            categories = data.designs
                .filter { it.stockView() == filters.view }
                .map { it.category }.filter { it.isNotBlank() }.distinct().sorted(),
            // Whatever view is open: the quick stock change, the widget's links and the
            // catalogue PDF must still find a design that sits in another one.
            all = data.designs,
            matching = found.filter { filters.category == null || it.category == filters.category },
            filters = filters,
            archivedCount = data.designs.count { it.isArchived },
            // Counted after the search, so a match sitting in another view is never invisible.
            // With "Needs attention" on, In stock and Out of stock count only those, so the ones in
            // the other view are seen too. Archived is never part of it.
            viewCounts = found
                .filter { !filters.attentionOnly || it.isArchived || statsById[it.id]?.needsAttention == true }
                .groupingBy { it.stockView() }.eachCount(),
            viewTotal = found.count { it.stockView() == filters.view },
            // The size of the whole active catalogue, NOT of the filtered view. The header reads
            // this, and a count that shrinks when you tap a filter looks exactly like designs
            // going missing.
            totalCount = active.size
        )
        out
    }
        // Shows the failure, then waits for "Try again" and runs the pipeline afresh.
        .retryWhen { cause, _ ->
            emit(MainScreenUiState.Error(cause))
            reload.first()
            emit(MainScreenUiState.Loading)
            true
        }
        // OFF THE UI THREAD.
        //
        // viewModelScope runs on Dispatchers.Main.immediate, so all of the above - searching,
        // filtering, computing stats for every design and sorting them - was happening on the
        // very thread that draws frames. Measured on device it was the dominant cause of jank
        // while scrolling: 35 of 36 dropped frames were "slow UI thread".
        //
        // flowOn affects everything UPSTREAM of it, which is exactly this pipeline; stateIn
        // still publishes on the main thread, so collectors are unaffected. The cost is that a
        // change now lands a frame later than it used to, which is the correct trade: a frame of
        // latency on a data update against a dropped frame in the middle of a scroll.
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MainScreenUiState.Loading)

    private val _moved = Channel<String>(Channel.CONFLATED)

    /** Says where a design went when this person's change took it between In stock and Out of stock. */
    val moved = _moved.receiveAsFlow()

    init {
        viewModelScope.launch {
            val watch = MoveWatch()
            combine(dataRepository.biData, dataRepository.isDatabaseReady) { data, ready -> data.designs.takeIf { ready } }
                .collect { designs -> watch.next(designs, arrivedStock())?.let { _moved.trySend(it) } }
        }
    }

    fun updateSearchQuery(query: String) {
        searchField.setTextAndPlaceCursorAtEnd(query)
    }

    /** From a widget: the catalogue narrowed to what needs attention, search cleared. */
    fun showAttention() {
        searchField.clearText()
        _filters.value = CatalogueFilters(attentionOnly = true, view = attentionView())
    }

    fun toggleAttentionFilter() {
        _filters.update {
            when {
                it.attentionOnly -> it.copy(attentionOnly = false)
                it.view == StockView.OUT_OF_STOCK -> it.copy(attentionOnly = true)
                else -> it.copy(attentionOnly = true, view = attentionView())
            }
        }
    }

    /** Where "Needs attention" opens: In stock, unless everything that needs it is sold out. */
    private fun attentionView(): StockView {
        val views = dataRepository.biData.value.designs.filter { !it.isArchived && it.stats().needsAttention }.map { it.stockView() }
        return if (views.isNotEmpty() && StockView.IN_STOCK !in views) StockView.OUT_OF_STOCK else StockView.IN_STOCK
    }

    /** "Needs attention" stays on between In stock and Out of stock; an archived design never needs it. */
    fun showView(view: StockView) {
        _filters.update { CatalogueFilters(view = view, attentionOnly = it.attentionOnly && view != StockView.ARCHIVED) }
    }

    fun selectCategory(category: String?) {
        _filters.update { it.copy(category = if (it.category == category) null else category) }
    }

    fun clearFilters() {
        _filters.update { CatalogueFilters(view = it.view) }
    }

    /**
     * The Orders tab's list: newest first.
     *
     * Read off the same [DataRepository.biData] the catalogue uses rather than a second query,
     * so an order placed on this device shows up the instant its transaction commits - the same
     * commit that took its pieces out of the stock shown one tab over.
     */

    /**
     * Pieces currently out with karigars.
     *
     * On the header because "where are my goods" is a question asked far more often than it
     * is worth opening a screen for, and because the tracking is otherwise invisible until
     * the day something is sent out - which is exactly when nobody thinks to look for it.
     */
    val piecesWithKarigars: StateFlow<Int> = dataRepository.biData
        .map { data -> openJobs(data.jobWork).sumOf { it.outstanding } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Quick -1 / +1 on one size. Null on success, otherwise a message to show. */
    suspend fun nudgeStock(designId: String, size: String, delta: Int): String? = dataRepository.nudgeStock(designId, size, delta)

    /**
     * Photos with no copy in Drive yet: either still uploading, or lost before they got there.
     * Both mean "not backed up", which is what the owner needs to know.
     */
    val photosNotBackedUp: StateFlow<Int> = dataRepository.biData
        .map { data ->
            data.designs.filterNot { it.isArchived }.sumOf { d ->
                d.photos.count { it.ref.isNullOrBlank() && !it.localPath.isNullOrBlank() }
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Null until the catalogue has opened, so "No orders yet" never flashes first. */
    val orders: StateFlow<List<com.sc.biap.data.Order>?> = combine(dataRepository.biData, dataRepository.isDatabaseReady) { data, ready ->
        if (ready) data.orders.sortedByDescending { it.createdAt } else null
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * Every design, by id, for the photos and sizes an order card shows.
     *
     * Built from the WHOLE catalogue rather than [uiState]'s visible list, which is searched,
     * filtered and sorted. An order has to render itself whatever the Inventory tab happens to
     * be filtered to, and an archived design's orders are still real history.
     *
     * The whole design rather than just its name: the carousel needs the photo, and the size
     * label needs the design's own size ladder to decide whether the sizes ordered were an
     * unbroken run of it.
     */
    val designsById: StateFlow<Map<String, com.sc.biap.data.Design>> = dataRepository.biData
        // For naming the lines of orders, so a binned design still has its name there.
        .map { data -> (data.designs + data.binned.map { it.copy(name = "${it.name} · In bin") }).associateBy { it.id } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    // Its own channel: the stock coming back sends a "moved to In stock" that would replace it.
    private val _cancelled = Channel<String>(Channel.CONFLATED)

    /** How cancelling an order went. */
    val cancelled = _cancelled.receiveAsFlow()

    /** Cancel an order, returning its pieces to stock. [done] is said once it has worked. */
    fun cancelOrder(orderId: String, done: String) {
        viewModelScope.launch { _cancelled.trySend(dataRepository.cancelOrder(orderId) ?: done) }
    }

    /** Retire a design, or bring it back. Replaces deletion as the ordinary action. */
    fun setArchived(id: String, archived: Boolean) {
        dataRepository.setDesignArchived(id, archived)
    }

    fun deleteDesign(id: String) {
        dataRepository.deleteDesign(id)
    }

    val authManager get() = dataRepository.authManager
    val isSyncing: StateFlow<Boolean> = dataRepository.isSyncing
    val lastSyncAt: StateFlow<Long> = dataRepository.lastSyncAt
    val syncStatus: StateFlow<com.sc.biap.data.SyncStatus> = dataRepository.syncStatus

    fun syncWithGoogleDrive() {
        dataRepository.syncWithGoogleDrive()
    }

    /** Stores the passphrase that unlocks the sync key, then retries the sync. */
    fun setSyncPassphrase(passphrase: CharArray) {
        dataRepository.setSyncPassphrase(passphrase)
    }

    fun resetSyncStatus() {
        dataRepository.resetSyncStatus()
    }

    fun signOut(onComplete: () -> Unit) {
        dataRepository.signOut(onComplete)
    }

    suspend fun hasGuestData(): Boolean = dataRepository.hasGuestData()

    suspend fun mergeGuestData(): Boolean = dataRepository.mergeGuestData()

    suspend fun discardGuestData(): String? = dataRepository.discardGuestData()

    suspend fun undoDiscard(file: String): Boolean = dataRepository.undoDiscard(file)
}

/**
 * Follows the designs and says where one went, but only for a change made on this phone. A first
 * sync, and other phones' sales, arrive through the company sync and stay silent.
 */
internal class MoveWatch {
    private var before: Map<String, StockView>? = null
    private var arrival: Map<String, Map<String, Int>> = emptyMap()

    // Designs of this arrival already seen: the same stock again later is this person's own doing.
    private val seen = mutableSetOf<String>()

    /** [designs] is null while the database is closed (another account or company): start again. */
    fun next(designs: List<com.sc.biap.data.Design>?, arrived: Map<String, Map<String, Int>>): String? {
        if (arrived !== arrival) {
            arrival = arrived
            seen.clear()
        }
        val was = before
        val now = designs?.associate { it.id to it.stockView() }
        before = now
        if (designs == null || now == null) return null
        val here = designs.filterNot { d ->
            d.id !in seen && arrived[d.id] == d.sizeInventories.associate { it.size to it.stock } && seen.add(d.id)
        }
        return was?.let { movedMessage(here, it, now) }
    }
}

/**
 * What to say when designs change between In stock and Out of stock, or a new one starts out
 * of stock (so it is not in the view the person returns to). Archiving says its own piece.
 */
fun movedMessage(designs: List<com.sc.biap.data.Design>, was: Map<String, StockView>, now: Map<String, StockView>): String? {
    val moved = designs.filter { d ->
        val old = was[d.id]
        val new = now[d.id]
        if (old == null) new == StockView.OUT_OF_STOCK else old != new && old != StockView.ARCHIVED && new != StockView.ARCHIVED
    }
    val to = moved.map { now.getValue(it.id) }.distinct().singleOrNull() ?: return null
    val who = moved.singleOrNull()?.name ?: "${moved.size} designs"
    val verb = if (was.containsKey(moved.first().id)) {
        "moved to"
    } else if (moved.size == 1) {
        "is under"
    } else {
        "are under"
    }
    return "$who $verb ${to.label}"
}

/** Where a design is listed. Every design that is not in the bin is in exactly one. */
enum class StockView(val label: String) {
    IN_STOCK("In stock"),
    OUT_OF_STOCK("Out of stock"),
    ARCHIVED("Archived")
}

fun com.sc.biap.data.Design.stockView(): StockView = when {
    isArchived -> StockView.ARCHIVED
    sizeInventories.none { it.stock > 0 } -> StockView.OUT_OF_STOCK
    else -> StockView.IN_STOCK
}

/** What the chip row is currently narrowing the catalogue to. */
data class CatalogueFilters(
    val attentionOnly: Boolean = false,
    val category: String? = null,
    /** Archived designs are hidden from the working catalogue until asked for by name. */
    val view: StockView = StockView.IN_STOCK
) {
    /** Narrowing within a view; which view is chosen is not a filter. */
    val isAny: Boolean get() = attentionOnly || category != null
}

sealed interface MainScreenUiState {
    object Loading : MainScreenUiState

    data class Error(val throwable: Throwable) : MainScreenUiState

    data class Success(
        val data: BusinessIntelligenceData,
        val summary: CatalogueSummary = CatalogueSummary(0, 0, 0),
        val categories: List<String> = emptyList(),
        val filters: CatalogueFilters = CatalogueFilters(),
        val archivedCount: Int = 0,
        val viewCounts: Map<StockView, Int> = emptyMap(),
        /** Designs in the open view before "Needs attention" or a category narrows it. */
        val viewTotal: Int = 0,
        val all: List<com.sc.biap.data.Design> = emptyList(),
        val matching: List<com.sc.biap.data.Design> = emptyList(),
        /** Every active design, regardless of the filters currently applied. */
        val totalCount: Int = 0
    ) : MainScreenUiState
}
