/**
 * @file AccessDialogs.kt
 * @description The confirm asked before something that removes access and cannot be undone here.
 */
package com.sc.biap.ui.components

// #region Imports
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.sc.biap.data.company.Membership
import kotlinx.coroutines.launch
// #endregion

// #region Dialogs
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DangerDialog(
    title: String,
    body: String,
    verb: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    dismissLabel: String = "Cancel",
    /** Only where the second button does more than closing the dialog. */
    onDismissButton: () -> Unit = onDismiss,
    /** Set while the action runs, e.g. "Leaving…": both buttons lock and the dialog stays. */
    busyVerb: String? = null
) {
    AlertDialog(
        onDismissRequest = { if (busyVerb == null) onDismiss() },
        icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            Button(
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                ),
                enabled = busyVerb == null,
                onClick = onConfirm
            ) {
                if (busyVerb != null) {
                    LoadingIndicator(Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                }
                Text(busyVerb ?: verb)
            }
        },
        dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), enabled = busyVerb == null, onClick = onDismissButton) { Text(dismissLabel) } }
    )
}

@Composable
internal fun LeaveShopDialog(onDismiss: () -> Unit, onFailed: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var leaving by remember { mutableStateOf(false) }
    DangerDialog(
        title = "Leave this shop?",
        body = "You lose access at once, and anything on this phone not yet synced is lost. Only the shop can let you back in.",
        verb = "Leave",
        onDismiss = onDismiss,
        busyVerb = if (leaving) "Leaving…" else null,
        onConfirm = {
            leaving = true
            // The dialog stays composed until the server answers, so its scope lives that long.
            scope.launch {
                val failure = Membership.leaveShop()
                if (failure != null) onFailed(failure)
                onDismiss()
            }
        }
    )
}
// #endregion
