package com.sc.biap.util

/**
 * @file AuthManager.kt
 * @description Which Google account backs up to Drive, and the Drive appdata token for it.
 *
 *   Two separate Google APIs, because Google split them:
 *   - Credential Manager answers "which Google account?" ([signInWithGoogle]).
 *   - AuthorizationClient answers "may BIAP use that account's Drive appdata folder?"
 *     ([authorize] / [getAccessToken]).
 *   The chosen account is remembered here, because Credential Manager keeps no
 *   "last signed-in account" the way the removed GoogleSignIn API did, and background
 *   sync must ask for the token of the same account every time.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS & DEPENDENCIES
 * 2. TYPES
 * 3. MAIN EXPORT
 * 4. HELPER UTILITIES
 */

// #region Imports
import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.edit
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialManagerCallback
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.sc.biap.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
// #endregion

// #region Types
/** The Google account Drive sync runs as. [email] is the stable key. */
data class DriveAccount(
    val email: String,
    val displayName: String?,
    val photoUrl: String?,
)

/** The phone has no Google account to pick. Its message is fit to show the person. */
class NoGoogleAccountException(cause: Throwable) :
    Exception("No Google account on this phone. Add one in Settings, then try again.", cause)

/** A Google sign-in: the account, plus the ID token Firebase exchanges for a session. */
data class GoogleSignInResult(val account: DriveAccount, val idToken: String)
// #endregion

// #region Main export
class AuthManager(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val credentialManager = CredentialManager.create(context)
    private val authorizationClient = Identity.getAuthorizationClient(context)

    private val _currentUser = MutableStateFlow(readAccount())
    val currentUser: StateFlow<DriveAccount?> = _currentUser.asStateFlow()

    /**
     * Set when Google requires interactive approval of Drive access (BUG-14).
     * MainScreen observes this and offers an "Approve" action that launches it.
     */
    private val _pendingAuthIntent = MutableStateFlow<PendingIntent?>(null)
    val pendingAuthIntent: StateFlow<PendingIntent?> = _pendingAuthIntent.asStateFlow()

    fun clearPendingAuthIntent() {
        _pendingAuthIntent.value = null
    }

    /**
     * Shows Google's account picker. [activityContext] must be an Activity: Credential
     * Manager draws its sheet over it. Throws [NoGoogleAccountException] when there is no
     * account, GetCredentialException on cancel or failure.
     */
    suspend fun signInWithGoogle(activityContext: Context): GoogleSignInResult {
        val option = GetSignInWithGoogleOption.Builder(
            context.getString(R.string.default_web_client_id)
        ).build()
        val response = try {
            credentialManager.getCredential(
                activityContext,
                GetCredentialRequest.Builder().addCredentialOption(option).build()
            )
        } catch (e: NoCredentialException) {
            throw NoGoogleAccountException(e)
        }
        val credential = response.credential
        require(
            credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) { "Unexpected credential type" }
        val google = GoogleIdTokenCredential.createFrom(credential.data)
        val account = DriveAccount(
            email = checkNotNull(google.email) { "Google did not share the account email" },
            displayName = google.displayName,
            photoUrl = google.profilePictureUri?.toString(),
        )
        remember(account)
        return GoogleSignInResult(account, google.idToken)
    }

    /**
     * Asks for Drive appdata access for the remembered account. Returns the result as is:
     * the caller launches [AuthorizationResult.getPendingIntent] when it has a resolution.
     */
    suspend fun authorize(): AuthorizationResult? {
        val email = _currentUser.value?.email ?: return null
        val request = AuthorizationRequest.Builder()
            .setRequestedScopes(listOf(Scope(DRIVE_APPDATA)))
            .setAccount(Account(email, GOOGLE_ACCOUNT_TYPE))
            .build()
        return authorizationClient.authorize(request).await()
    }

    /** Reads the outcome of the consent screen launched from [authorize]. */
    fun resultFromIntent(data: Intent?): AuthorizationResult? =
        runCatching { authorizationClient.getAuthorizationResultFromIntent(data) }.getOrNull()

    /** Silent token for background sync. Null if consent is needed (then [pendingAuthIntent] is set). */
    suspend fun getAccessToken(): String? = try {
        val result = authorize()
        when {
            result == null -> null
            result.hasResolution() -> {
                _pendingAuthIntent.value = result.pendingIntent
                null
            }
            else -> result.accessToken
        }
    } catch (e: Exception) {
        Log.w(TAG, "Drive authorization failed", e)
        null
    }

    fun signOut(onComplete: () -> Unit) {
        remember(null)
        _pendingAuthIntent.value = null
        // Clears Credential Manager's auto-select, so the next sign-in shows the picker.
        credentialManager.clearCredentialStateAsync(
            ClearCredentialStateRequest(),
            null,
            Runnable::run,
            object : CredentialManagerCallback<Void?, ClearCredentialException> {
                override fun onResult(result: Void?) = onComplete()
                override fun onError(e: ClearCredentialException) = onComplete()
            }
        )
    }

    // #region Helper utilities
    private fun remember(account: DriveAccount?) {
        prefs.edit {
            if (account == null) {
                clear()
            } else {
                putString(KEY_EMAIL, account.email)
                putString(KEY_NAME, account.displayName)
                putString(KEY_PHOTO, account.photoUrl)
            }
        }
        _currentUser.value = account
    }

    private fun readAccount(): DriveAccount? {
        val email = prefs.getString(KEY_EMAIL, null) ?: return null
        return DriveAccount(email, prefs.getString(KEY_NAME, null), prefs.getString(KEY_PHOTO, null))
    }

    private companion object {
        const val TAG = "AuthManager"
        const val PREFS = "drive_account"
        const val KEY_EMAIL = "email"
        const val KEY_NAME = "name"
        const val KEY_PHOTO = "photo"
        const val GOOGLE_ACCOUNT_TYPE = "com.google"
        const val DRIVE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"
    }
    // #endregion
}
// #endregion
