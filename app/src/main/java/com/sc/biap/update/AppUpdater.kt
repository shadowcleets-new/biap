/**
 * @file AppUpdater.kt
 * @description Self-update for copies installed from the download link: find the published
 *   release, download and check it, and install it. Android decides how quietly: on 12+,
 *   once "install unknown apps" is allowed for BIAP, updates normally install by
 *   themselves; older phones ask for a tap. Updates need the same signing key, so a test
 *   (debug) build cannot take one and is left alone.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. STATE AND CHECK
 * 3. DOWNLOAD
 * 4. INSTALL
 * 5. WORKER AND RECEIVER
 */
package com.sc.biap.update

// #region 1. Imports
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.sc.biap.MainActivity
import com.sc.biap.R
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
// #endregion

object AppUpdater {
    // #region 2. State and check
    private const val TAG = "AppUpdater"
    const val DOC = "releases/android"
    private const val CHANNEL = "app_updates"
    private const val NOTE_ID = 4001
    private const val WORK = "app-update"

    /** Set once the app's screen exists in this process; see [UpdateWorker]. */
    @Volatile var openedThisProcess = false

    private val downloading = Mutex()
    private val _ready = MutableStateFlow<Release?>(null)
    private val _problem = MutableStateFlow<String?>(null)

    /** The release that is downloaded, checked and waiting to be installed. */
    val ready = _ready.asStateFlow()

    /** Why the last install attempt did not finish, in words to show. */
    val problem = _problem.asStateFlow()

    private fun emulators(context: Context) = File(context.filesDir, "use_emulators").exists()

    private fun debuggable(context: Context) = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** Release builds, and debug builds pointed at the local emulators for walk-throughs. */
    fun enabled(context: Context) = !debuggable(context) || emulators(context)

    fun installedVersion(context: Context): Long = PackageInfoCompat.getLongVersionCode(packageInfo(context))

    private fun packageInfo(context: Context) = if (Build.VERSION.SDK_INT >= 33) {
        context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0)
    }

    fun parse(context: Context, data: Map<String, Any?>?): Release? = Release.from(data, allowHttp = debuggable(context) && emulators(context))

    private suspend fun fetch(context: Context): Release? = runCatching {
        parse(context, FirebaseFirestore.getInstance().document(DOC).get().await().data)
    }.onFailure { Log.w(TAG, "release record unreadable: ${it.message}") }.getOrNull()

    fun canInstall(context: Context) = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()
    // #endregion

    // #region 3. Download
    private fun dir(context: Context) = File(context.noBackupFilesDir, "updates").apply { mkdirs() }

    private fun apk(context: Context, r: Release) = File(dir(context), "BIAP-${r.versionCode}.apk")

    /** Downloads [r] unless already here, and keeps it only if it is exactly the published file. */
    suspend fun download(context: Context, r: Release): Boolean = withContext(Dispatchers.IO) {
        downloading.withLock {
            val target = apk(context, r)
            if (!target.exists() || !matches(context, target, r)) {
                val part = File(target.path + ".part")
                runCatching {
                    val client = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()
                    client.newCall(Request.Builder().url(r.url).build()).execute().use { response ->
                        check(response.isSuccessful) { "HTTP ${response.code}" }
                        part.outputStream().use { out -> response.body.byteStream().copyTo(out) }
                    }
                }.onFailure { Log.w(TAG, "download failed: ${it.message}") }
                if (!part.exists() || !matches(context, part, r) || !part.renameTo(target)) {
                    part.delete()
                    return@withLock false
                }
            }
            dir(context).listFiles()?.filter { it != target }?.forEach { it.delete() }
            _ready.value = r
            true
        }
    }

    private fun matches(context: Context, file: File, r: Release): Boolean {
        if (file.length() != r.sizeBytes) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } != r.sha256) return false
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageArchiveInfo(file.path, 0) ?: return false
        return info.packageName == context.packageName && PackageInfoCompat.getLongVersionCode(info) == r.versionCode
    }
    // #endregion

    // #region 4. Install

    /** Hands the downloaded file to Android. Android refuses anything signed with another key. */
    suspend fun install(context: Context, r: Release) = withContext(Dispatchers.IO) {
        _problem.value = null
        runCatching {
            val file = apk(context, r)
            val installer = context.packageManager.packageInstaller
            installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(file.length())
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val status = PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(context, UpdateReceiver::class.java).setAction(UpdateReceiver.STATUS),
                    PendingIntent.FLAG_UPDATE_CURRENT or mutable
                )
                session.commit(status.intentSender)
            }
        }.onFailure {
            Log.w(TAG, "install could not start: ${it.message}")
            _problem.value = "The update could not be installed. Try again, or download it in the browser"
        }
    }

    internal fun failed(message: String) {
        _problem.value = message
    }

    fun foreground() = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    internal fun notify(context: Context, title: String, text: String) {
        val asked = Build.VERSION.SDK_INT >= 33
        if (asked && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 26) {
            context.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_HIGH))
        }
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val note = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(NOTE_ID, note) }
    }
    // #endregion

    // #region 5. Worker and receiver
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** A check every six hours, so an update arrives even if the app is not opened. */
    fun schedule(context: Context) {
        if (!enabled(context)) return
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UpdateWorker>(6, TimeUnit.HOURS).setConstraints(online).build()
        )
    }

    /** A check now: called when the app opens and when a new release is published. */
    fun checkNow(context: Context) {
        if (!enabled(context)) return
        WorkManager.getInstance(context).enqueueUniqueWork(
            "$WORK-now",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<UpdateWorker>().setConstraints(online).build()
        )
    }

    class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val context = applicationContext
            if (!enabled(context) || FirebaseAuth.getInstance().currentUser == null) return Result.success()
            val release = fetch(context) ?: return Result.success()
            if (!release.isNewerThan(installedVersion(context))) {
                dir(context).listFiles()?.forEach { it.delete() }
                _ready.value = null
                return Result.success()
            }
            // No retry/backoff: it would swallow later checks. The next open or 6-hour run tries again.
            if (!download(context, release)) return Result.success()
            // Installing closes the app. Do it unasked only when nobody has opened it since this
            // process started, so no half-filled form, camera or picker can be lost. Otherwise
            // the screen asks (UpdateGate).
            // ponytail: a process started by WorkManager has no App Check provider; if App Check
            // is ever enforced on Firestore, install it in an Application class.
            if (!openedThisProcess && canInstall(context)) {
                install(context, release)
            } else if (!withContext(Dispatchers.Main) { foreground() }) {
                notify(context, "Update BIAP", "A new version is ready. Tap to install it.")
            }
            return Result.success()
        }
    }
    // #endregion
}

/** Android's answers about an install, and the note after the app has been replaced. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            if (AppUpdater.enabled(context)) AppUpdater.notify(context, "BIAP has been updated", "Tap to open it")
            return
        }
        if (intent.action != STATUS) return
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                if (AppUpdater.foreground()) {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } else {
                    AppUpdater.notify(context, "Update BIAP", "A new version is ready. Tap to install it.")
                }
            }

            PackageInstaller.STATUS_SUCCESS -> Unit

            else -> {
                val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                Log.w("AppUpdater", "install failed ($status): $why")
                AppUpdater.failed("Android did not install the update. ${why.take(200)}".trim())
            }
        }
    }

    companion object {
        const val STATUS = "com.sc.biap.update.STATUS"
    }
}
