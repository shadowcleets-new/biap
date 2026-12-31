/**
 * @file SyncPassphraseDialog.kt
 * @description Asks for the passphrase that unwraps the sync key.
 *
 * Two different questions behind one dialog, because they are genuinely different moments:
 * choosing a passphrase for the first time carries a warning that losing it is permanent,
 * while entering an existing one does not need to be lectured at.
 */
package com.sc.biap.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.sc.biap.security.SyncPassphrase
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthField
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.components.AtelierSheet

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SyncPassphraseDialog(
    isNewPassphrase: Boolean,
    onConfirm: (CharArray) -> Unit,
    onDismiss: () -> Unit
) {
    // Plain remember on purpose: rememberTextFieldState would write the passphrase to saved state.
    val passphraseField = remember { TextFieldState() }
    val confirmationField = remember { TextFieldState() }
    val passphrase = passphraseField.text.toString()
    val confirmation = confirmationField.text.toString()

    val tooShort = passphrase.length < SyncPassphrase.MIN_LENGTH
    val mismatch = isNewPassphrase && confirmation.isNotEmpty() && passphrase != confirmation
    val canConfirm = !tooShort && (!isNewPassphrase || passphrase == confirmation)
    val tooShortShown = passphrase.isNotEmpty() && tooShort

    val fields: @Composable () -> Unit = {
        AuthField(
            state = passphraseField,
            label = "Passphrase",
            secure = true,
            required = true,
            isError = tooShortShown,
            supportingText = "At least ${SyncPassphrase.MIN_LENGTH} characters",
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = if (isNewPassphrase) ImeAction.Next else ImeAction.Done
            ),
            onKeyboardAction = { performDefaultAction ->
                if (!isNewPassphrase && canConfirm) onConfirm(passphrase.toCharArray()) else performDefaultAction()
            },
            container = MaterialTheme.colorScheme.surfaceContainerHighest
        )

        if (isNewPassphrase) {
            AuthField(
                state = confirmationField,
                label = "Confirm passphrase",
                secure = true,
                required = true,
                isError = mismatch,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                onKeyboardAction = { performDefaultAction ->
                    if (canConfirm) onConfirm(passphrase.toCharArray()) else performDefaultAction()
                },
                container = MaterialTheme.colorScheme.surfaceContainerHighest
            )

            // Said plainly and once. There is deliberately no recovery path: any
            // way back in without the passphrase would be a second door, and would
            // undo the entire point of moving the key out of plain text.
            Text(
                "If you forget this passphrase, the designs in Drive cannot be " +
                    "recovered. There is no reset. Write it down somewhere safe.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
        }

        if (tooShortShown) AuthErrorLine("Use at least ${SyncPassphrase.MIN_LENGTH} characters")
        if (mismatch) AuthErrorLine("Type the same passphrase in both fields")
    }

    // Two typed fields are a sheet; the one-field unlock stays a dialog.
    if (isNewPassphrase) {
        AtelierSheet(onDismiss, dirty = passphrase.isNotEmpty() || confirmation.isNotEmpty(), openFully = true) {
            Text("Create a backup passphrase", style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.semantics { heading() })
            Text(
                "This encrypts the key that protects your designs in Google Drive. " +
                    "Without it, anyone who reaches that folder can read everything.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)) { fields() }
            AuthPrimaryAction(
                label = "Create and sync",
                loadingLabel = "Saving…",
                isLoading = false,
                enabled = canConfirm,
                onClick = { onConfirm(passphrase.toCharArray()) }
            )
            TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("Cancel")
            }
        }
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Enter your backup passphrase") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)
                ) {
                    Text(
                        "Needed to unlock the designs stored in Google Drive",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    fields()
                }
            },
            confirmButton = {
                TextButton(shapes = ButtonDefaults.shapes(), onClick = { onConfirm(passphrase.toCharArray()) }, enabled = canConfirm) {
                    Text("Unlock and sync")
                }
            },
            dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) { Text("Cancel") } }
        )
    }
}
