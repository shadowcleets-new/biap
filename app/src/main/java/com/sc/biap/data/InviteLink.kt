package com.sc.biap.data

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The link in an invite message. It names nobody: who is invited is decided by the phone number
 * or Google account they sign in with, so a forwarded link gives nothing away.
 *
 * Remembering that someone came through it lets the sign-in screens speak about their invite,
 * through the SMS code, the Google sheet and the app being closed in between.
 */
object InviteLink {
    const val URL = "https://biap-67a71.web.app/invite"
    private const val PREFS = "invite_link"
    private const val AT = "opened_at"
    private const val LASTS = InviteStore.DAYS_VALID * 24 * 60 * 60 * 1000L

    private val _opened = MutableStateFlow(0L)

    /**
     * When the link was last opened, or 0. Held until the person is in, or an invite would have
     * expired. A time rather than yes/no, so that tapping the link again is noticed.
     */
    val opened = _opened.asStateFlow()

    /** The web link, or the landing page's biap://invite button. */
    fun matches(scheme: String?, host: String?, path: String?): Boolean = when (scheme) {
        "https" -> host == "biap-67a71.web.app" && (path == "/invite" || path?.startsWith("/invite/") == true)
        "biap" -> host == "invite"
        else -> false
    }

    fun take(context: Context, intent: Intent?) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Reopening from Recents redelivers the old link; that is not a new tap.
        val replay = intent != null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        val data = intent?.data?.takeUnless { replay }
        if (data != null && matches(data.scheme, data.host, data.path)) {
            prefs.edit().putLong(AT, System.currentTimeMillis()).apply()
        }
        _opened.value = prefs.getLong(AT, 0L).takeIf { System.currentTimeMillis() - it < LASTS } ?: 0L
    }

    fun done(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(AT).apply()
        _opened.value = 0L
    }
}
