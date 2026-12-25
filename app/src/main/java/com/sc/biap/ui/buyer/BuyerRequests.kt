/**
 * @file BuyerRequests.kt
 * @description A buyer shop's side of ordering: the sheet that reviews and sends a request,
 *   and "My requests". The basket itself is held by SupplierTab.
 */
package com.sc.biap.ui.buyer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.sc.biap.data.company.OrderRequest
import com.sc.biap.data.company.RequestLine
import com.sc.biap.data.company.Requests
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthField
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.EmptyState
import com.sc.biap.ui.components.ErrorState
import com.sc.biap.ui.components.LoadingState
import com.sc.biap.ui.components.NotificationAsk
import com.sc.biap.util.SizeUtils
import com.sc.biap.util.dateTimeText
import kotlinx.coroutines.launch

private const val NOTE_LIMIT = 500

private fun pieces(n: Int) = "$n ${if (n == 1) "piece" else "pieces"}"

private fun statusWord(status: String) = status.lowercase().replaceFirstChar { it.uppercase() }

/** What is about to be sent, with a note. [onSent] runs only once the server has it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RequestSheet(supplierCid: String, shop: String, lines: List<RequestLine>, onDismiss: () -> Unit, onSent: () -> Unit) {
    val note = rememberTextFieldState()
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    AtelierSheet(onDismiss, scrollable = false, openFully = true, busy = sending, dirty = note.text.isNotBlank()) {
        Text("Your request", style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.semantics { heading() })
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
            lines.forEach { Text("${it.name} · ${SizeUtils.label(it.size)} × ${it.quantity}", style = MaterialTheme.typography.bodyMedium) }
            AuthField(
                state = note,
                label = "Note for your supplier",
                maxLines = 4,
                inputTransformation = InputTransformation.maxLength(NOTE_LIMIT),
                container = MaterialTheme.colorScheme.surfaceContainerHighest
            )
        }
        AuthErrorLine(failure)
        AuthPrimaryAction(
            label = "Send ${pieces(lines.sumOf { it.quantity })}",
            loadingLabel = "Sending",
            isLoading = sending,
            enabled = lines.isNotEmpty(),
            onClick = {
                sending = true
                failure = ""
                scope.launch {
                    val refused = Requests.send(supplierCid, shop, lines, note.text.toString())
                    sending = false
                    if (refused == null) onSent() else failure = refused
                }
            }
        )
    }
}

/** Every request this shop has sent, newest first. [requests] is null while loading. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MyRequests(supplierCid: String, requests: Result<List<OrderRequest>>?, onRetry: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var withdrawing by remember { mutableStateOf<OrderRequest?>(null) }
    var failure by remember { mutableStateOf("") }
    val list = requests?.getOrNull()
    when {
        requests == null -> LoadingState()

        list == null -> ErrorState("Your requests did not load. Check your connection.", onRetry)

        list.isEmpty() -> EmptyState(Icons.Default.Storefront, "No requests yet", "What you send your supplier is listed here.")

        else -> LazyColumn(
            contentPadding = PaddingValues(AtelierSpacing.Base),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            item { AuthErrorLine(failure) }
            itemsIndexed(list, key = { _, r -> r.id }) { i, r ->
                // Not clickable: the only action is its Withdraw button.
                ListItem(
                    modifier = Modifier.clip(ListItemDefaults.segmentedShapes(i, list.size).shape),
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    overlineContent = { Text(dateTimeText(context, r.createdAt)) },
                    supportingContent = {
                        val what = r.lines.joinToString(", ") { "${it.name} ${SizeUtils.label(it.size)} × ${it.quantity}" }
                        Text(if (r.note.isBlank()) what else "$what\n${r.note}")
                    },
                    trailingContent = if (r.status == "SENT") {
                        { TextButton(shapes = ButtonDefaults.shapes(), onClick = { withdrawing = r }) { Text("Withdraw") } }
                    } else {
                        null
                    },
                    headlineContent = { Text("${pieces(r.pieces)} · ${statusWord(r.status)}", style = MaterialTheme.typography.titleMediumEmphasized) }
                )
            }
        }
    }
    if (!list.isNullOrEmpty()) NotificationAsk("Your phone tells you when your supplier answers, even with the app closed")
    withdrawing?.let { r ->
        DangerDialog(
            title = "Withdraw this request?",
            body = "Your supplier will not act on it. You can send a new one.",
            verb = "Withdraw",
            onDismiss = { withdrawing = null },
            onConfirm = {
                withdrawing = null
                scope.launch { failure = Requests.withdraw(supplierCid, r.id).orEmpty() }
            }
        )
    }
}
