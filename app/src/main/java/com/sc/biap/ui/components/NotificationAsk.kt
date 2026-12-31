package com.sc.biap.ui.components

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.edit

private const val PREFS = "asked"
private const val ORDER_ALERTS = "order_alerts"

/** The channel order notifications arrive on, made in MainActivity. */
private const val ORDERS_CHANNEL = "orders"

/** The channel [com.sc.biap.reminders.WeeklyReminder] sends on. */
private const val WEEKLY_CHANNEL = "weekly_stock"

fun orderAlertsAllowed(context: Context): Boolean = channelAllowed(context, ORDERS_CHANNEL)

fun weeklyReminderAllowed(context: Context): Boolean = channelAllowed(context, WEEKLY_CHANNEL)

/** Whether Android lets [channel] through: BIAP's notifications as a whole, and that channel itself. */
private fun channelAllowed(context: Context, channel: String): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java)
    return manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(channel)?.importance != NotificationManager.IMPORTANCE_NONE
}

/** Explains order alerts once, then lets Android ask. Nothing if already allowed or answered. */
@Composable
fun NotificationAsk(reason: String) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var asking by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                !prefs.getBoolean(ORDER_ALERTS, false)
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    if (!asking) return
    fun answered() {
        prefs.edit { putBoolean(ORDER_ALERTS, true) }
        asking = false
    }
    AlertDialog(
        onDismissRequest = ::answered,
        title = { Text("Turn on order alerts?") },
        text = { Text(reason) },
        confirmButton = {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = {
                answered()
                if (Build.VERSION.SDK_INT >= 33) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }) { Text("Turn on") }
        },
        dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = ::answered) { Text("Not now") } }
    )
}
