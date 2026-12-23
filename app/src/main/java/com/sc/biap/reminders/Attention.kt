package com.sc.biap.reminders

import android.content.Context
import com.sc.biap.data.CatalogueSummary
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.summarise
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The home screen banner's "N designs need attention", available outside the app (widget,
 * weekly reminder). Same rule as the banner: active designs with a size out or running low.
 *
 * Null when the catalogue cannot be opened in time (signed out, or the database still
 * opening) - callers show nothing rather than a wrong zero.
 */
object Attention {
    suspend fun summary(context: Context): CatalogueSummary? {
        com.sc.biap.data.StockLevel.load(context) // the widget and worker run without the app
        val repo = DefaultDataRepository.getInstance(context)
        withTimeoutOrNull(15_000) { repo.isDatabaseReady.first { it } } ?: return null
        return repo.biData.value.designs.filterNot { it.isArchived }.summarise()
    }

    /** "20 running low · 3 out of stock" - the banner's second line. */
    fun detail(s: CatalogueSummary): String = buildList {
        if (s.designsLow > 0) add("${s.designsLow} running low")
        if (s.designsOut > 0) add("${s.designsOut} out of stock")
    }.joinToString(" · ")

    fun headline(s: CatalogueSummary): String = if (s.isClear) {
        "All designs stocked"
    } else if (s.designsNeedingAttention == 1) {
        "1 design needs attention"
    } else {
        "${s.designsNeedingAttention} designs need attention"
    }
}
