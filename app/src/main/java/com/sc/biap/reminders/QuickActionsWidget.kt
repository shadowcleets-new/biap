/**
 * @file QuickActionsWidget.kt
 * @description The Quick actions home-screen widget: Scan label, Add design, Search, New order.
 */
package com.sc.biap.reminders

import android.content.Context
import androidx.compose.runtime.Composable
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
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.sc.biap.R

/**
 * "Quick actions" widget: Scan label, Add design, Search, New order. Holds no data, so it is
 * safe on any home screen. A 4×1 bar, or a 2×2 square when sized that way.
 */
class QuickActionsWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(250.dp, 56.dp), DpSize(110.dp, 110.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { GlanceTheme { Content() } }
    }

    override val previewSizeMode = SizeMode.Responsive(setOf(DpSize(250.dp, 56.dp)))

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent { GlanceTheme { Content() } }
    }
}

class QuickActionsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickActionsWidget()
}

private data class QuickAction(val long: String, val short: String, val icon: Int, val link: String)

private val ACTIONS = listOf(
    QuickAction("Scan label", "Scan", R.drawable.ic_widget_scan, LaunchLink.SCAN),
    QuickAction("Add design", "Add", R.drawable.ic_widget_add, LaunchLink.ADD),
    QuickAction("Search", "Search", R.drawable.ic_widget_search, LaunchLink.SEARCH),
    QuickAction("New order", "Order", R.drawable.ic_widget_order, LaunchLink.ORDER)
)

@Composable
private fun Content() {
    val bar = LocalSize.current.width >= 250.dp
    Column(
        GlanceModifier.fillMaxSize().cornerRadius(28.dp).background(GlanceTheme.colors.widgetBackground).padding(8.dp)
    ) {
        if (bar) {
            Row(GlanceModifier.fillMaxSize()) {
                ACTIONS.forEachIndexed { i, a ->
                    if (i > 0) Spacer(GlanceModifier.width(6.dp))
                    Button(a, a.long, first = i == 0, GlanceModifier.defaultWeight().fillMaxHeight())
                }
            }
        } else {
            ACTIONS.chunked(2).forEachIndexed { row, pair ->
                if (row > 0) Spacer(GlanceModifier.height(6.dp))
                Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    pair.forEachIndexed { i, a ->
                        if (i > 0) Spacer(GlanceModifier.width(6.dp))
                        Button(a, a.short, first = row == 0 && i == 0, GlanceModifier.defaultWeight().fillMaxHeight())
                    }
                }
            }
        }
    }
}

/** Scan label leads, filled, because it is the job done standing at the rack. */
@Composable
private fun Button(a: QuickAction, label: String, first: Boolean, modifier: GlanceModifier) {
    val c = GlanceTheme.colors
    val bg: ColorProvider = if (first) c.primaryContainer else c.secondaryContainer
    val fg: ColorProvider = if (first) c.onPrimaryContainer else c.onSecondaryContainer
    Column(
        modifier.cornerRadius(20.dp).background(bg)
            .clickable(actionStartActivity(LaunchLink.intent(LocalContext.current, a.link)))
            .semantics { contentDescription = a.long },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(ImageProvider(a.icon), contentDescription = null, colorFilter = ColorFilter.tint(fg), modifier = GlanceModifier.size(22.dp))
        Text(label, style = TextStyle(color = fg, fontSize = 11.sp, fontWeight = FontWeight.Medium), maxLines = 1)
    }
}
