/**
 * @file UpdateGate.kt
 * @description Watches the published release while someone is signed in, and covers the app
 *   when a required update is downloaded and waiting. It waits while unfinished work is on
 *   screen (HoldUpdate), because installing closes the app.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. GATE
 * 3. SCREEN
 */
package com.sc.biap.update

// #region 1. Imports
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.firebase.firestore.FirebaseFirestore
import com.sc.biap.data.InviteStore
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.components.FormMaxWidth
import com.sc.biap.ui.components.contentWidth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
// #endregion

// #region 2. Gate
private val holds = MutableStateFlow(0)

/** Keeps the update screen away for as long as the caller is on screen. */
@Composable
fun HoldUpdate() {
    DisposableEffect(Unit) {
        holds.update { it + 1 }
        onDispose { holds.update { it - 1 } }
    }
}

@Composable
fun UpdateGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    var release by remember { mutableStateOf<Release?>(null) }
    var skipped by remember { mutableStateOf(false) }
    val ready by AppUpdater.ready.collectAsState()
    val held by holds.collectAsState()

    DisposableEffect(Unit) {
        val listener = if (!AppUpdater.enabled(context)) {
            null
        } else {
            // Refused for someone who is not an active member; then there is nothing to offer.
            FirebaseFirestore.getInstance().document(AppUpdater.DOC).addSnapshotListener { snapshot, _ ->
                val found = AppUpdater.parse(context, snapshot?.data)
                release = found
                if (found != null && found.isNewerThan(AppUpdater.installedVersion(context))) AppUpdater.checkNow(context)
            }
        }
        onDispose { listener?.remove() }
    }

    content()

    val waiting = ready ?: return
    val required = release?.isNewerThan(AppUpdater.installedVersion(context)) == true
    if (required && !skipped && held == 0 && release?.versionCode == waiting.versionCode) {
        UpdateScreen(waiting, onSkip = { skipped = true })
    }
}
// #endregion

// #region 3. Screen
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UpdateScreen(release: Release, onSkip: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val problem by AppUpdater.problem.collectAsState()
    var allowed by remember { mutableStateOf(AppUpdater.canInstall(context)) }
    var busy by remember { mutableStateOf(false) }

    // Back from the settings screen: look again.
    LifecycleResumeEffect(Unit) {
        allowed = AppUpdater.canInstall(context)
        onPauseOrDispose { }
    }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false)
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .safeDrawingPadding()
                    .verticalScroll(rememberScrollState())
                    .contentWidth(FormMaxWidth)
                    .padding(AtelierSpacing.Large),
                verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Base, Alignment.CenterVertically)
            ) {
                Text("Update BIAP", style = MaterialTheme.typography.headlineMediumEmphasized, modifier = Modifier.semantics { heading() })
                Text(
                    "Version ${release.versionName} is ready. " +
                        if (allowed) {
                            "The app will close while it installs."
                        } else {
                            "To install it, allow BIAP to install apps on the next screen, then come back."
                        },
                    style = MaterialTheme.typography.bodyLarge
                )
                AuthErrorLine(problem.orEmpty())
                AuthPrimaryAction(
                    label = if (allowed) "Update now" else "Allow installs",
                    loadingLabel = "Installing…",
                    isLoading = busy,
                    enabled = true,
                    onClick = {
                        if (!allowed) {
                            openInstallSettings(context)
                        } else {
                            busy = true
                            scope.launch {
                                AppUpdater.install(context, release)
                                busy = false
                            }
                        }
                    }
                )

                // Only once something has gone wrong: nobody is locked out of their work by a
                // phone that refuses the install.
                if (problem != null) {
                    TextButton(shapes = ButtonDefaults.shapes(), onClick = { open(context, Intent(Intent.ACTION_VIEW, InviteStore.DOWNLOAD_LINK.toUri())) }) {
                        Text("Download in the browser instead")
                    }
                    TextButton(shapes = ButtonDefaults.shapes(), onClick = onSkip) { Text("Continue for now") }
                }
            }
        }
    }
}

private fun openInstallSettings(context: Context) {
    val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
    open(context, intent)
}

private fun open(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent) }
        .onFailure { AppUpdater.failed("This phone could not open that screen") }
}
// #endregion
