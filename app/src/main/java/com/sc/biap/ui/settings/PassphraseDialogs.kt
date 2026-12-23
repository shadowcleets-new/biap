/**
 * @file PassphraseDialogs.kt
 * @description Changing the backup passphrase, and starting over when it is gone.
 *
 * THE TWO ARE DELIBERATELY NOT THE SAME SHEET:
 *   Change re-wraps the existing key, so the backup keeps working and every other device
 *   keeps working. Reset throws the old key away because nobody can open it any more, and
 *   replaces the backup with a fresh copy from this phone. One is routine; the other cannot
 *   be undone. Collapsing them into a single form with a checkbox would make the
 *   difference something you skim past.
 */
package com.sc.biap.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.sc.biap.ui.components.DangerDialog

private val TOO_SHORT = "Use at least ${SyncPassphrase.MIN_LENGTH} characters"

@Composable
fun ChangePassphraseDialog(
    onDismiss: () -> Unit,
    onConfirm: (current: CharArray, new: CharArray) -> Unit,
    error: String? = null,
    busy: Boolean = false
) {
    val currentField = rememberTextFieldState()
    val nextField = rememberTextFieldState()
    val confirmField = rememberTextFieldState()
    val current = currentField.text.toString()
    val next = nextField.text.toString()
    val confirm = confirmField.text.toString()

    val mismatch = confirm.isNotEmpty() && next != confirm
    val tooShort = next.isNotEmpty() && next.length < SyncPassphrase.MIN_LENGTH
    val valid = current.isNotEmpty() && next.length >= SyncPassphrase.MIN_LENGTH && next == confirm

    PassphraseSheet(
        title = "Change backup passphrase",
        body = "Your backup stays readable - only the passphrase protecting it changes",
        busy = busy,
        dirty = current.isNotEmpty() || next.isNotEmpty() || confirm.isNotEmpty(),
        onDismiss = onDismiss
    ) {
        Fields {
            PassphraseField(currentField, "Current passphrase")
            PassphraseField(nextField, "New passphrase", isError = tooShort)
            PassphraseField(confirmField, "Repeat new passphrase", isError = mismatch, last = true)
        }
        if (tooShort) AuthErrorLine(TOO_SHORT)
        if (mismatch) AuthErrorLine("The two new passphrases do not match")
        AuthErrorLine(error.orEmpty())
        AuthPrimaryAction(
            label = "Change passphrase",
            loadingLabel = "Saving…",
            isLoading = busy,
            enabled = valid,
            onClick = { onConfirm(current.toCharArray(), next.toCharArray()) }
        )
    }
}

/**
 * Starting over. The wording carries the whole weight here.
 *
 * It states what is actually lost (the old backup, which nobody could read anyway) and what
 * is not (the designs on this phone, which become the new backup). [designCount] is shown
 * because "12 designs will become your new backup" is concrete in a way that "your data is
 * safe" is not.
 */
@Composable
fun ResetPassphraseDialog(
    designCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (new: CharArray) -> Unit,
    error: String? = null,
    busy: Boolean = false
) {
    if (designCount == 0) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Nothing to back up") },
            text = {
                Text(
                    "There are no designs on this phone, so there is nothing to make a " +
                        "new backup from. If another device still has your designs, " +
                        "start there instead - resetting from here would leave you with " +
                        "an empty backup and no way back."
                )
            },
            confirmButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) { Text("Close") } }
        )
        return
    }

    val nextField = rememberTextFieldState()
    val confirmField = rememberTextFieldState()
    val next = nextField.text.toString()
    val confirm = confirmField.text.toString()
    var asking by remember { mutableStateOf(false) }

    val mismatch = confirm.isNotEmpty() && next != confirm
    val tooShort = next.isNotEmpty() && next.length < SyncPassphrase.MIN_LENGTH
    val valid = next.length >= SyncPassphrase.MIN_LENGTH && next == confirm
    val designs = "$designCount ${if (designCount == 1) "design" else "designs"}"

    PassphraseSheet(
        title = "Start the backup over",
        body = "A forgotten passphrase cannot be recovered - the backup in Drive is " +
            "encrypted with it and cannot be opened without it, by anyone.\n\n" +
            "This replaces that unreadable backup with a fresh one made from the " +
            "$designs on this phone. Your designs are not affected. Other devices will " +
            "need the new passphrase, and will merge their designs back in " +
            "when they next sync.",
        busy = busy,
        dirty = next.isNotEmpty() || confirm.isNotEmpty(),
        onDismiss = onDismiss
    ) {
        Fields {
            PassphraseField(nextField, "New passphrase", isError = tooShort)
            PassphraseField(confirmField, "Repeat new passphrase", isError = mismatch, last = true)
        }
        if (tooShort) AuthErrorLine(TOO_SHORT)
        if (mismatch) AuthErrorLine("The two passphrases do not match")
        AuthErrorLine(error.orEmpty())
        AuthPrimaryAction(
            label = "Replace backup",
            loadingLabel = "Replacing…",
            isLoading = busy,
            enabled = valid,
            onClick = { asking = true }
        )
    }
    if (asking) {
        DangerDialog(
            title = "Replace backup?",
            body = "The old backup in Drive is replaced by one made from the $designs on this phone. You cannot get the old one back.",
            verb = "Replace backup",
            onDismiss = { asking = false },
            onConfirm = {
                asking = false
                onConfirm(next.toCharArray())
            }
        )
    }
}

/**
 * Passphrase for a backup FILE. Saving asks twice (a typo would lock the file forever);
 * restoring asks once. May differ from the Drive passphrase - the file stands on its own.
 */
@Composable
fun BackupFilePassphraseDialog(
    saving: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit,
    error: String? = null,
    busy: Boolean = false
) {
    val first = rememberTextFieldState()
    val second = rememberTextFieldState()
    val a = first.text.toString()
    val b = second.text.toString()
    val tooShort = a.isNotEmpty() && a.length < SyncPassphrase.MIN_LENGTH
    val mismatch = saving && b.isNotEmpty() && a != b
    val valid = a.length >= SyncPassphrase.MIN_LENGTH && (!saving || a == b)

    PassphraseSheet(
        title = if (saving) "Save backup file" else "Restore from file",
        body = if (saving) {
            "Choose a passphrase for this file. Without it the file cannot be " +
                "opened by anyone, including you - write it down somewhere safe."
        } else {
            "Enter the passphrase the file was saved with. Its designs are merged " +
                "into this phone; nothing here is deleted."
        },
        busy = busy,
        dirty = a.isNotEmpty() || b.isNotEmpty(),
        onDismiss = onDismiss
    ) {
        Fields {
            PassphraseField(first, "Passphrase", isError = tooShort, last = !saving)
            if (saving) PassphraseField(second, "Repeat passphrase", isError = mismatch, last = true)
        }
        if (tooShort) AuthErrorLine(TOO_SHORT)
        if (mismatch) AuthErrorLine("The two passphrases do not match")
        AuthErrorLine(error.orEmpty())
        AuthPrimaryAction(
            label = if (saving) "Choose where to save" else "Restore",
            loadingLabel = "Working…",
            isLoading = busy,
            enabled = valid,
            onClick = { onConfirm(a.toCharArray()) }
        )
    }
}

/** Title, what will happen, the fields and the action, with Cancel under them. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PassphraseSheet(
    title: String,
    body: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    dirty: Boolean,
    content: @Composable ColumnScope.() -> Unit
) {
    AtelierSheet(onDismiss, busy = busy, dirty = dirty) {
        Text(title, style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.semantics { heading() })
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
        TextButton(shapes = ButtonDefaults.shapes(), enabled = !busy, onClick = onDismiss, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Cancel")
        }
    }
}

@Composable
private fun Fields(content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large), content = content)
}

@Composable
private fun PassphraseField(state: TextFieldState, label: String, isError: Boolean = false, last: Boolean = false) {
    AuthField(
        state = state,
        label = label,
        required = true,
        modifier = Modifier.fillMaxWidth(),
        isError = isError,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = if (last) ImeAction.Done else ImeAction.Next),
        secure = true,
        container = MaterialTheme.colorScheme.surfaceContainerHighest
    )
}
