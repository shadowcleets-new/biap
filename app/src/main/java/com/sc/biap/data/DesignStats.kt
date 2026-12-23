/**
 * @file DesignStats.kt
 * @description What a design's size matrix adds up to.
 *
 * Pure functions on data already in memory. The catalogue screen used to show "6 items" and a
 * price range, both derived from this same matrix and then thrown away - so nothing here needs
 * a new query, a schema change or a sync round trip. It only stops discarding what was already
 * loaded.
 */
package com.sc.biap.data

import androidx.compose.runtime.Immutable

/** How a single size is doing. The thresholds are the whole definition of "needs attention". */
enum class StockState { HEALTHY, LOW, OUT }

/** At or below this many units a size counts as running low. */

/**
 * "Running low" means this many pieces or fewer in a size. Set by the owner in Settings; one
 * value for every screen (the design page used to say 5 while the catalogue said 3).
 *
 * Compose snapshot state, so screens that read a size's state redraw when it changes, and
 * [flow] for the code that is not on screen.
 */
object StockLevel {
    const val DEFAULT = 3
    val RANGE = 1..20
    private const val PREFS = "biap_stock"
    private const val KEY = "low_at"

    private val _low = androidx.compose.runtime.mutableIntStateOf(DEFAULT)
    val low: Int get() = _low.intValue
    val flow get() = androidx.compose.runtime.snapshotFlow { _low.intValue }

    fun load(context: android.content.Context) {
        _low.intValue = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .getInt(CompanyPrefs.key(context, KEY), DEFAULT).coerceIn(RANGE)
    }

    fun set(context: android.content.Context, value: Int) {
        val v = value.coerceIn(RANGE)
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().putInt(CompanyPrefs.key(context, KEY), v).apply()
        _low.intValue = v
    }
}

fun SizeInventory.state(lowAt: Int = StockLevel.low): StockState = when {
    stock <= 0 -> StockState.OUT
    stock <= lowAt -> StockState.LOW
    else -> StockState.HEALTHY
}

@Immutable
data class DesignStats(
    val units: Int,
    /**
     * The cheapest and dearest sizes that actually carry a price.
     *
     * Null when NO size has been priced yet, so callers say "not priced" rather than "₹0".
     */
    val minPrice: Long?,
    val maxPrice: Long?,
    /**
     * Sizes added but never given a price.
     *
     * A size sitting at 0 is a gap in data entry, not a garment being given away, so it is
     * counted here and kept out of the range. Including it dragged the minimum to zero and
     * made a design read "₹0 – ₹1,225", which is a price nobody ever set.
     */
    val unpricedSizes: Int,
    val outSizes: Int,
    val lowSizes: Int
) {
    /** Out of stock is worse than low, and either one earns a place at the top of the list. */
    val needsAttention: Boolean get() = outSizes > 0 || lowSizes > 0

    val worstState: StockState
        get() = when {
            outSizes > 0 -> StockState.OUT
            lowSizes > 0 -> StockState.LOW
            else -> StockState.HEALTHY
        }
}

fun Design.stats(): DesignStats {
    // Only priced sizes shape the range. minOrNull() over everything let a single unpriced
    // size decide the floor.
    val prices = sizeInventories.map { it.price }.filter { it > 0L }
    return DesignStats(
        units = sizeInventories.sumOf { it.stock },
        minPrice = prices.minOrNull(),
        maxPrice = prices.maxOrNull(),
        unpricedSizes = sizeInventories.count { it.price <= 0L },
        outSizes = sizeInventories.count { it.state() == StockState.OUT },
        lowSizes = sizeInventories.count { it.state() == StockState.LOW }
    )
}

/**
 * The one-line summary above the list: how much of the catalogue wants looking at.
 *
 * EVERY FIGURE HERE COUNTS DESIGNS, NOT SIZES.
 *   The headline is about designs, so the numbers under it must be too. Counting sizes
 *   instead said "1 out of stock" about a design holding 42 units, purely because one of its
 *   five sizes had never been stocked. A design is out of stock when there is nothing left of
 *   it at all - not when one size is empty. Per-size gaps are the row's business, and the
 *   row already shows them.
 */
@Immutable
data class CatalogueSummary(
    val designsNeedingAttention: Int,
    /** Designs with no stock whatsoever. Genuinely sold out. */
    val designsOut: Int,
    /** Designs still sellable, but with a size empty or running down. */
    val designsLow: Int
) {
    val isClear: Boolean get() = designsNeedingAttention == 0
}

fun List<Design>.summarise(): CatalogueSummary {
    val stats = map { it.stats() }
    val soldOut = stats.count { it.units == 0 }
    return CatalogueSummary(
        designsNeedingAttention = stats.count { it.needsAttention },
        designsOut = soldOut,
        // Needs attention but is not sold out: still has stock, just thin somewhere.
        designsLow = stats.count { it.needsAttention && it.units > 0 }
    )
}
