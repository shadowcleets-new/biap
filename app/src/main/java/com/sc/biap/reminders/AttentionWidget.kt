package com.sc.biap.reminders

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.sc.biap.MainActivity
import com.sc.biap.data.CatalogueSummary

/**
 * Home-screen widget: the catalogue's "needs attention" count. Shows numbers only - no
 * design names or stock - because it sits outside the app lock. Tapping opens BIAP.
 *
 * Refreshed when the app goes to the background, after a Drive sync, by the weekly reminder,
 * and by the system every few hours.
 */
class AttentionWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val summary = Attention.summary(context)
        provideContent { GlanceTheme { Content(summary) } }
    }
}

class AttentionWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AttentionWidget()
}

@Composable
private fun Content(summary: CatalogueSummary?) {
    val colors = GlanceTheme.colors
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(24.dp)
            .background(colors.widgetBackground)
            .padding(16.dp)
            .clickable(actionStartActivity<MainActivity>()),
    ) {
        Text("BIAP", style = TextStyle(color = colors.onSurfaceVariant, fontSize = 12.sp))
        if (summary == null) {
            Text("Open BIAP to load", style = TextStyle(color = colors.onSurface, fontSize = 14.sp))
        } else {
            Text(
                if (summary.isClear) "All set" else summary.designsNeedingAttention.toString(),
                style = TextStyle(color = colors.primary, fontSize = 34.sp, fontWeight = FontWeight.Bold),
            )
            Text(
                if (summary.isClear) "All designs stocked"
                else "need attention\n" + Attention.detail(summary),
                style = TextStyle(color = colors.onSurface, fontSize = 13.sp),
                maxLines = 2,
            )
        }
    }
}
