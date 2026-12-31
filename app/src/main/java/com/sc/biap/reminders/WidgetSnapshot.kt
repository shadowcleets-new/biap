/**
 * @file WidgetSnapshot.kt
 * @description What the home-screen widgets show, saved by the app so a widget never waits
 * on the database. Plus the links a widget, shortcut, quick action or order notification
 * opens the app with.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS & DEPENDENCIES
 * 2. TYPES
 * 3. MAIN EXPORT: WidgetSnapshots (build, save, load, refresh)
 * 4. LAUNCH LINKS
 */
package com.sc.biap.reminders

// #region 1. Imports
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.glance.appwidget.updateAll
import com.sc.biap.MainActivity
import com.sc.biap.data.BusinessIntelligenceData
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.data.DesignPace
import com.sc.biap.data.StockLevel
import com.sc.biap.data.StockState
import com.sc.biap.data.designPace
import com.sc.biap.data.state
import com.sc.biap.data.stats
import com.sc.biap.data.summarise
import com.sc.biap.util.SizeUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
// #endregion

// #region 2. Types
@Serializable
data class WidgetSnapshot(
    val savedAt: Long,
    /** Last Drive sync, 0 when this phone does not sync. */
    val syncedAt: Long,
    val designs: Int,
    val attention: Int,
    val low: Int,
    val out: Int,
    val sizes: List<SizeShort>,
    /** Empty unless "Show design names on widgets" is on: names are not even stored otherwise. */
    val top: List<TopDesign> = emptyList()
) {
    /** When the figures were last known to be current. */
    val asOf: Long get() = if (syncedAt > 0) syncedAt else savedAt
    fun isStale(now: Long) = now - asOf > STALE_MS
}

/** How many designs are short in one size. */
@Serializable
data class SizeShort(val size: String, val low: Int, val out: Int)

@Serializable
data class TopDesign(val id: String, val name: String, val label: String, val out: Boolean, val sold: Int)

private const val STALE_MS = 2L * 24 * 60 * 60 * 1000
// #endregion

// #region 3. Main export
object WidgetSnapshots {
    private const val PREFS = "biap_widgets"
    private const val KEY_SNAPSHOT = "snapshot"
    private const val KEY_NAMES = "show_names"
    private val json = Json { ignoreUnknownKeys = true }

    /** Bumped on every save, so a widget already on screen re-reads what was saved. */
    val saves = MutableStateFlow(0)

    fun showNames(context: Context) = prefs(context).getBoolean(KEY_NAMES, false)

    fun setShowNames(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAMES, on).apply()
    }

    fun load(context: Context): WidgetSnapshot? = prefs(context).getString(KEY_SNAPSHOT, null)?.let {
        runCatching { json.decodeFromString<WidgetSnapshot>(it) }.getOrNull()
    }

    /**
     * Rebuilds the saved summary from the catalogue and redraws both widgets. Waits for the
     * database only when it is still opening (a worker), and keeps the old summary rather
     * than writing a wrong zero if it never opens.
     */
    suspend fun refresh(context: Context) {
        StockLevel.load(context)
        val repo = DefaultDataRepository.getInstance(context)
        if (withTimeoutOrNull(15_000) { repo.isDatabaseReady.first { it } } != null) {
            val snap = build(repo.biData.value, repo.lastSyncAt.value, showNames(context), System.currentTimeMillis())
            prefs(context).edit().putString(KEY_SNAPSHOT, json.encodeToString(WidgetSnapshot.serializer(), snap)).apply()
        }
        saves.value++
        AttentionWidget().updateAll(context)
    }

    fun build(data: BusinessIntelligenceData, syncedAt: Long, names: Boolean, now: Long): WidgetSnapshot {
        val active = data.designs.filterNot { it.isArchived }
        val summary = active.summarise()
        val lowAt = StockLevel.low

        val bySize = linkedMapOf<String, IntArray>()
        active.forEach { d ->
            d.sizeInventories.forEach { s ->
                val counts = bySize.getOrPut(s.size) { IntArray(2) }
                when (s.state(lowAt)) {
                    StockState.LOW -> counts[0]++
                    StockState.OUT -> counts[1]++
                    StockState.HEALTHY -> {}
                }
            }
        }

        val top = if (!names) {
            emptyList()
        } else {
            active
                .filter { it.stats().needsAttention }
                .map { it to designPace(it, data.batches, data.orders, now) }
                .sortedWith(compareByDescending<Pair<Design, DesignPace>> { it.second.soldPerMonth }.thenByDescending { it.second.sold })
                .take(5)
                .map { (d, pace) ->
                    val out = d.sizeInventories.filter { it.state(lowAt) == StockState.OUT }.map { it.size }
                    val low = d.sizeInventories.filter { it.state(lowAt) == StockState.LOW }.map { it.size }
                    val shown = out.ifEmpty { low }
                    val word = if (out.isNotEmpty()) "out" else "low"
                    TopDesign(
                        id = d.id,
                        name = d.name,
                        label = if (shown.size > 3) "${shown.size} sizes $word" else "${shown.joinToString(" ") { SizeUtils.label(it) }} $word",
                        out = out.isNotEmpty(),
                        sold = pace.sold
                    )
                }
        }

        return WidgetSnapshot(
            savedAt = now,
            syncedAt = syncedAt,
            designs = active.size,
            attention = summary.designsNeedingAttention,
            low = summary.designsLow,
            out = summary.designsOut,
            sizes = bySize.filter { it.value[0] + it.value[1] > 0 }.map { SizeShort(SizeUtils.label(it.key), it.value[0], it.value[1]) }
                .sortedBy { sizeRank(it.size) },
            top = top
        )
    }

    /** Widget-picker pictures (Android 15+). Rate-limited by the system, so once per app version. */
    suspend fun publishPreviews(context: Context) {
        if (android.os.Build.VERSION.SDK_INT < 35) return
        val version = context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0)).longVersionCode
        if (prefs(context).getLong("previews_for", -1) == version) return
        val manager = androidx.glance.appwidget.GlanceAppWidgetManager(context)
        val ok = listOf(AttentionWidgetReceiver::class, QuickActionsWidgetReceiver::class).all {
            manager.setWidgetPreviews(it) == androidx.glance.appwidget.GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
        }
        if (ok) prefs(context).edit().putLong("previews_for", version).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Garment order: XS S M L XL XXL 3XL 4XL..., anything else (free size, 38) after. */
    internal fun sizeRank(size: String): Int {
        val s = size.trim().uppercase()
        val fixed = listOf("XS", "S", "M", "L", "XL", "XXL").indexOf(SizeUtils.stored(s))
        if (fixed >= 0) return fixed
        Regex("""^(\d)XL$""").find(s)?.let { return 6 + it.groupValues[1].toInt() } // 3XL -> 9
        return 100
    }
}
// #endregion

// #region 4. Launch links

/**
 * biap:// links that open the app at a task: from a widget, an app-icon shortcut, a quick
 * action or a tapped order notification. Held here until the catalogue is on screen AND unlocked, then taken once.
 */
object LaunchLink {
    const val ATTENTION = "biap://open/attention"
    const val SCAN = "biap://open/scan"
    const val ADD = "biap://open/add"
    const val SEARCH = "biap://open/search"
    const val ORDER = "biap://open/order"
    fun design(id: String) = "biap://design/${Uri.encode(id)}"

    /** biap://request/<id>, made here from an order notification's extras. */
    const val REQUEST_HOST = "request"
    private val requestIds = Regex("[A-Za-z0-9_-]{1,64}")

    /** Any app can start this one with extras of its own, so only a plain document id passes. */
    internal fun requestId(extra: String?): String? = extra?.takeIf(requestIds::matches)

    val pending = MutableStateFlow<Uri?>(null)

    fun take(intent: Intent?) {
        // Reopening from Recents hands over the old notification again: already dealt with.
        val fromRecents = intent != null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        val request = if (fromRecents) null else requestId(runCatching { intent?.getStringExtra("requestId") }.getOrNull())
        if (request != null) {
            pending.value = Uri.parse("biap://$REQUEST_HOST/$request")
            return
        }
        // An invite link is InviteLink's, not a task inside the catalogue.
        intent?.data?.takeIf { it.scheme == "biap" && it.host != "invite" }?.let { pending.value = it }
    }

    fun intent(context: Context, link: String): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(link), context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
}
// #endregion
