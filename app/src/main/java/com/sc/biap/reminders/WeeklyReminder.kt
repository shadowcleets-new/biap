/**
 * @file WeeklyReminder.kt
 * @description The Monday 10 am stock-check notification and its schedule.
 */
package com.sc.biap.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sc.biap.MainActivity
import com.sc.biap.R
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Monday 10 am: "N designs need attention". Silent when everything is stocked, and never
 * names a design - a notification can be read on the lock screen.
 */
object WeeklyReminder {
    private const val PREFS = "biap_reminders"
    private const val KEY_ON = "weekly_stock"
    private const val WORK = "WeeklyStockReminder"
    private const val CHANNEL = "weekly_stock"

    fun isOn(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, true)

    fun setOn(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY_ON, on) }
        sync(context)
    }

    /** Schedules or cancels to match the setting. Safe to call on every launch (KEEP). */
    fun sync(context: Context) {
        val wm = WorkManager.getInstance(context)
        if (!isOn(context)) {
            wm.cancelUniqueWork(WORK)
            return
        }
        val delay = millisUntilNext(System.currentTimeMillis(), TimeZone.getDefault())
        val request = PeriodicWorkRequestBuilder<WeeklyStockWorker>(7, TimeUnit.DAYS)
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Milliseconds from [now] to the next Monday 10:00 in [zone]. */
    fun millisUntilNext(now: Long, zone: TimeZone): Long {
        val next = Calendar.getInstance(zone).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 10)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            while (get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY || timeInMillis <= now) {
                add(Calendar.DAY_OF_MONTH, 1)
            }
        }
        return next.timeInMillis - now
    }

    internal fun notify(context: Context, headline: String, detail: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        // Also off when the person blocked the app's notifications in Settings.
        if (!androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 26) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Weekly stock check", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(headline)
            .setContentText(detail.ifBlank { "Open BIAP to see which" })
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(1001, notification)
    }
}

class WeeklyStockWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val s = Attention.summary(applicationContext) ?: return Result.success()
        AttentionWidget().updateAll(applicationContext)
        if (!s.isClear) WeeklyReminder.notify(applicationContext, Attention.headline(s), Attention.detail(s))
        return Result.success()
    }
}
