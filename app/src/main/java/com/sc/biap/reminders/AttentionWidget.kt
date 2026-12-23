/**
 * @file AttentionWidget.kt
 * @description "Stock check" home-screen widget: how many designs need attention, at three
 * sizes. Draws only the summary the app saved ([WidgetSnapshots]) so it never waits on the
 * database. Counts only unless the owner turns design names on in Settings.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS & DEPENDENCIES
 * 2. LOCAL CONSTANTS
 * 3. MAIN EXPORT: widget + receiver
 * 4. LAYOUTS (small, medium, large, states)
 * 5. HELPERS
 */
package com.sc.biap.reminders

// #region 1. Imports
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.google.firebase.auth.FirebaseAuth
import com.sc.biap.R
import java.text.DateFormat
import java.util.Date
// #endregion

// #region 2. Constants
private val SMALL = DpSize(110.dp, 110.dp)
private val MEDIUM = DpSize(250.dp, 110.dp)
private val LARGE = DpSize(250.dp, 250.dp)
// #endregion

// #region 3. Main export
class AttentionWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, MEDIUM, LARGE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            // Read inside the content, keyed on each save: Glance keeps a widget's session
            // alive between updates and only recomposes it, so data read before
            // provideContent would stay as it was when the session opened.
            val saved by WidgetSnapshots.saves.collectAsState()
            val signedIn = remember(saved) { FirebaseAuth.getInstance().currentUser != null }
            val snap = remember(saved) { if (signedIn) WidgetSnapshots.load(context) else null }
            val names = remember(saved) { WidgetSnapshots.showNames(context) }
            GlanceTheme { Content(snap, signedIn, names) }
        }
    }

    // The widget picker's picture: sample counts, never the catalogue's real names.
    override val previewSizeMode = SizeMode.Responsive(setOf(MEDIUM))

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val sample = WidgetSnapshot(
            savedAt = System.currentTimeMillis(),
            syncedAt = 0,
            designs = 25,
            attention = 20,
            low = 17,
            out = 3,
            sizes = listOf(SizeShort("L", 9, 0), SizeShort("XL", 5, 0), SizeShort("XXL", 8, 1))
        )
        provideContent { GlanceTheme { Content(sample, signedIn = true, names = false) } }
    }
}

class AttentionWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AttentionWidget()
}
// #endregion

// #region 4. Layouts
@Composable
private fun Content(snap: WidgetSnapshot?, signedIn: Boolean, names: Boolean) {
    val size = LocalSize.current
    val now = System.currentTimeMillis()
    Box(
        modifier = GlanceModifier.fillMaxSize().cornerRadius(28.dp)
            .background(GlanceTheme.colors.widgetBackground).padding(16.dp)
    ) {
        when {
            !signedIn || snap == null -> SignedOut(signedIn)

            snap.attention == 0 -> AllStocked(snap)

            size.width >= LARGE.width && size.height >= LARGE.height ->
                if (names && snap.top.isNotEmpty()) LargeNames(snap, now) else LargeCounts(snap, now)

            size.width >= MEDIUM.width ->
                if (names && snap.top.isNotEmpty()) MediumNames(snap) else Medium(snap, now)

            else -> Small(snap)
        }
    }
}

@Composable
private fun Small(snap: WidgetSnapshot) {
    val c = GlanceTheme.colors
    Column(GlanceModifier.fillMaxSize().clickable(open(LaunchLink.ATTENTION))) {
        Caption("BIAP stock")
        Spacer(GlanceModifier.defaultWeight())
        Text(snap.attention.toString(), style = TextStyle(color = c.error, fontSize = 48.sp, fontWeight = FontWeight.Bold))
        Text("need attention", style = TextStyle(color = c.onSurface, fontSize = 14.sp))
        Spacer(GlanceModifier.height(6.dp))
        Row {
            Pill("${snap.low} low", c.tertiaryContainer, c.onTertiaryContainer)
            Spacer(GlanceModifier.width(6.dp))
            Pill("${snap.out} out", c.errorContainer, c.onErrorContainer)
        }
    }
}

@Composable
private fun Medium(snap: WidgetSnapshot, now: Long) {
    val c = GlanceTheme.colors
    Row(GlanceModifier.fillMaxSize().clickable(open(LaunchLink.ATTENTION)), verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.fillMaxSize().defaultWeight()) {
            Caption("BIAP stock")
            Spacer(GlanceModifier.defaultWeight())
            Text(snap.attention.toString(), style = TextStyle(color = c.error, fontSize = 64.sp, fontWeight = FontWeight.Bold))
            Text("need attention", style = TextStyle(color = c.onSurface, fontSize = 14.sp))
        }
        Spacer(GlanceModifier.width(16.dp))
        Column(GlanceModifier.defaultWeight()) {
            CountRow("Running low", snap.low, c.tertiaryContainer, c.onTertiaryContainer)
            Spacer(GlanceModifier.height(8.dp))
            CountRow("Out of stock", snap.out, c.errorContainer, c.onErrorContainer)
            Spacer(GlanceModifier.height(6.dp))
            Freshness(snap, now)
        }
    }
}

@Composable
private fun LargeCounts(snap: WidgetSnapshot, now: Long) {
    val c = GlanceTheme.colors
    val barMax = (LocalSize.current.width - 32.dp - 44.dp - 96.dp).coerceAtLeast(40.dp)
    val most = snap.sizes.maxOfOrNull { it.low + it.out }?.coerceAtLeast(1) ?: 1
    Column(GlanceModifier.fillMaxSize()) {
        Headline(snap, "${snap.low} running low · ${snap.out} out of stock")
        Spacer(GlanceModifier.height(10.dp))
        Caption("Designs short in each size")
        Spacer(GlanceModifier.height(6.dp))
        // Glance draws at most 10 children per column: the rows get a column of their own.
        Column(GlanceModifier.fillMaxWidth()) {
            snap.sizes.take(7).forEach { s ->
                Row(GlanceModifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(s.size, style = TextStyle(color = c.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium), modifier = GlanceModifier.width(44.dp))
                    Row(GlanceModifier.width(barMax).height(10.dp).cornerRadius(5.dp).background(c.surfaceVariant)) {
                        if (s.out > 0) Box(GlanceModifier.width(barMax * s.out / most).height(10.dp).background(c.error)) {}
                        if (s.low > 0) Box(GlanceModifier.width(barMax * s.low / most).height(10.dp).background(c.tertiary)) {}
                    }
                    Text(
                        listOfNotNull(s.low.takeIf { it > 0 }?.let { "$it low" }, s.out.takeIf { it > 0 }?.let { "$it out" }).joinToString(" · "),
                        style = TextStyle(color = c.onSurfaceVariant, fontSize = 12.sp),
                        modifier = GlanceModifier.padding(start = 10.dp),
                        maxLines = 1
                    )
                }
            }
        }
        Spacer(GlanceModifier.defaultWeight())
        Footer(snap, now, "See which designs")
    }
}

@Composable
private fun MediumNames(snap: WidgetSnapshot) {
    val c = GlanceTheme.colors
    Column(GlanceModifier.fillMaxSize()) {
        Row(GlanceModifier.fillMaxWidth().clickable(open(LaunchLink.ATTENTION))) {
            Caption("Selling fast, running low")
            Spacer(GlanceModifier.defaultWeight())
            Text("${snap.attention} need attention", style = TextStyle(color = c.error, fontSize = 12.sp, fontWeight = FontWeight.Medium))
        }
        snap.top.take(3).forEach { DesignRow(it, sold = false) }
    }
}

@Composable
private fun LargeNames(snap: WidgetSnapshot, now: Long) {
    Column(GlanceModifier.fillMaxSize()) {
        Headline(snap, "Selling fastest first")
        Spacer(GlanceModifier.height(4.dp))
        Column(GlanceModifier.fillMaxWidth()) { snap.top.take(5).forEach { DesignRow(it, sold = true) } }
        Spacer(GlanceModifier.defaultWeight())
        Footer(snap, now, "See all", more = snap.attention - snap.top.size)
    }
}

@Composable
private fun AllStocked(snap: WidgetSnapshot) {
    Column(GlanceModifier.fillMaxSize().clickable(open(LaunchLink.SEARCH))) {
        Caption("BIAP stock")
        Spacer(GlanceModifier.defaultWeight())
        Image(ImageProvider(R.drawable.ic_widget_check), contentDescription = null, colorFilter = ColorFilter.tint(GlanceTheme.colors.primary), modifier = GlanceModifier.size(40.dp))
        Spacer(GlanceModifier.height(8.dp))
        Text("All stocked", style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium))
        Caption("${snap.designs} designs, none low")
    }
}

@Composable
private fun SignedOut(signedIn: Boolean) {
    val c = GlanceTheme.colors
    Column(GlanceModifier.fillMaxSize().clickable(actionStartActivity(LaunchLink.intent(LocalContext.current, LaunchLink.ATTENTION)))) {
        Caption("BIAP stock")
        Spacer(GlanceModifier.defaultWeight())
        // Signed in but nothing saved yet: the app has not been opened since this update.
        Text(
            if (signedIn) "Open BIAP once to fill this in" else "Sign in to BIAP to see your stock here",
            style = TextStyle(color = c.onSurface, fontSize = 14.sp),
            maxLines = 3
        )
        Spacer(GlanceModifier.height(8.dp))
        Pill("Open BIAP", c.primaryContainer, c.onPrimaryContainer)
    }
}
// #endregion

// #region 5. Helpers
@Composable
private fun open(link: String): Action = actionStartActivity(LaunchLink.intent(LocalContext.current, link))

@Composable
private fun Caption(text: String) = Text(text, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp), maxLines = 1)

@Composable
private fun Pill(text: String, bg: ColorProvider, fg: ColorProvider) = Text(
    text,
    style = TextStyle(color = fg, fontSize = 12.sp),
    modifier = GlanceModifier.cornerRadius(10.dp).background(bg).padding(horizontal = 8.dp, vertical = 2.dp),
    maxLines = 1
)

@Composable
private fun CountRow(label: String, count: Int, bg: ColorProvider, fg: ColorProvider) = Row(
    GlanceModifier.fillMaxWidth().cornerRadius(16.dp).background(bg).padding(horizontal = 14.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically
) {
    Text(label, style = TextStyle(color = fg, fontSize = 14.sp), modifier = GlanceModifier.defaultWeight(), maxLines = 1)
    Text(count.toString(), style = TextStyle(color = fg, fontSize = 22.sp, fontWeight = FontWeight.Bold))
}

@Composable
private fun Headline(snap: WidgetSnapshot, sub: String) {
    val c = GlanceTheme.colors
    Row(GlanceModifier.fillMaxWidth().clickable(open(LaunchLink.ATTENTION)), verticalAlignment = Alignment.CenterVertically) {
        Text(snap.attention.toString(), style = TextStyle(color = c.error, fontSize = 40.sp, fontWeight = FontWeight.Bold))
        Column(GlanceModifier.padding(start = 12.dp)) {
            Text(if (snap.attention == 1) "design needs attention" else "designs need attention", style = TextStyle(color = c.onSurface, fontSize = 14.sp))
            Caption(sub)
        }
    }
}

@Composable
private fun DesignRow(d: TopDesign, sold: Boolean) {
    val c = GlanceTheme.colors
    Row(
        GlanceModifier.fillMaxWidth().padding(top = 6.dp).clickable(open(LaunchLink.design(d.id))),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            GlanceModifier.fillMaxWidth().cornerRadius(14.dp).background(c.surfaceVariant).padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(GlanceModifier.defaultWeight()) {
                Text(d.name, style = TextStyle(color = c.onSurface, fontSize = 14.sp), maxLines = 1)
                if (sold) Text("${d.sold} sold", style = TextStyle(color = c.onSurfaceVariant, fontSize = 11.sp))
            }
            Spacer(GlanceModifier.width(8.dp))
            if (d.out) {
                Pill(d.label, c.errorContainer, c.onErrorContainer)
            } else {
                Pill(d.label, c.tertiaryContainer, c.onTertiaryContainer)
            }
        }
    }
}

@Composable
private fun Freshness(snap: WidgetSnapshot, now: Long) {
    val c = GlanceTheme.colors
    val stale = snap.isStale(now)
    Row(GlanceModifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalAlignment = Alignment.CenterVertically) {
        if (stale) {
            Image(ImageProvider(R.drawable.ic_widget_clock), contentDescription = null, colorFilter = ColorFilter.tint(c.error), modifier = GlanceModifier.size(12.dp))
            Spacer(GlanceModifier.width(4.dp))
        }
        Text(
            freshnessText(LocalContext.current, snap, now),
            style = TextStyle(color = if (stale) c.error else c.onSurfaceVariant, fontSize = 11.sp),
            maxLines = 1
        )
    }
}

@Composable
private fun Footer(snap: WidgetSnapshot, now: Long, button: String, more: Int = 0) {
    val c = GlanceTheme.colors
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.defaultWeight()) {
            if (more > 0) Caption("+$more more")
            Freshness(snap, now)
        }
        Spacer(GlanceModifier.width(8.dp))
        Text(
            button,
            style = TextStyle(color = c.onPrimaryContainer, fontSize = 13.sp, fontWeight = FontWeight.Medium),
            modifier = GlanceModifier.cornerRadius(18.dp).background(c.primaryContainer)
                .padding(horizontal = 14.dp, vertical = 8.dp).clickable(open(LaunchLink.ATTENTION))
        )
    }
}

/** "Synced 9:11 am", "Synced yesterday", "Last synced 3 days ago". */
private fun freshnessText(context: Context, snap: WidgetSnapshot, now: Long): String {
    val verb = if (snap.syncedAt > 0) "synced" else "updated"
    val days = ((now - snap.asOf) / (24L * 60 * 60 * 1000)).toInt()
    return when {
        snap.isStale(now) -> "Last $verb $days days ago"

        days == 0 -> "${verb.replaceFirstChar { it.uppercase() }} " +
            android.text.format.DateFormat.getTimeFormat(context).format(Date(snap.asOf))

        else -> "${verb.replaceFirstChar { it.uppercase() }} yesterday"
    }
}
// #endregion
