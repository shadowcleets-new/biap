/**
 * @file BuyerRequests.kt
 * @description A buyer shop's side of ordering: the row that sets how many of a size, the sheet
 *   that reviews and sends a request, and "My requests". The basket itself is held by SupplierTab.
 */
package com.sc.biap.ui.buyer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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
import com.sc.biap.ui.components.InputFilters
import com.sc.biap.ui.components.LoadingState
import com.sc.biap.ui.components.NotificationAsk
import com.sc.biap.ui.components.Stepper
import com.sc.biap.ui.components.filterInput
import com.sc.biap.ui.components.isTight
import com.sc.biap.util.SizeUtils
import com.sc.biap.util.dateTimeText
import kotlinx.coroutines.launch

private const val NOTE_LIMIT = 500

private fun pieces(n: Int) = "$n ${if (n == 1) "piece" else "pieces"}"

/** "6 of 10 accepted" when the supplier changed what was asked for, else "10 pieces · Accepted". */
internal fun requestTitle(r: OrderRequest): String {
    val asked = r.asked.sumOf { it.quantity }
    return when {
        r.status != "ACCEPTED" || r.compared().none { it.asked != it.agreed } ->
            "${pieces(r.pieces)} · ${r.status.lowercase().replaceFirstChar { it.uppercase() }}"

        r.pieces > asked -> "${pieces(r.pieces)} accepted, you asked for $asked"

        else -> "${r.pieces} of $asked accepted"
    }
}

/** One size and how many: a step at a time, or typed for a big number. */
@Composable
internal fun QuantityRow(size: String, design: String, quantity: Int, onQuantity: (Int) -> Unit, title: String = SizeUtils.label(size)) {
    var typing by rememberSaveable(design, size) { mutableStateOf(false) }
    val what = "${SizeUtils.label(size)}, $design"
    // Wraps, so large text never squeezes the name to nothing.
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                shapes = ButtonDefaults.shapes(),
                onClick = { typing = true },
                modifier = Modifier.semantics { contentDescription = "Type how many, $what" }
            ) { Text("Type number") }
            Stepper(
                quantity = quantity,
                max = Requests.MOST_PER_SIZE,
                what = what,
                onQuantity = onQuantity,
                numberColor = MaterialTheme.colorScheme.onSurface
            )
        }
    }
    if (typing) {
        val typed = rememberTextFieldState(if (quantity > 0) quantity.toString() else "")
        val set = {
            typing = false
            onQuantity((typed.text.toString().toIntOrNull() ?: 0).coerceAtMost(Requests.MOST_PER_SIZE))
        }
        AlertDialog(
            onDismissRequest = { typing = false },
            title = { Text("How many pieces?") },
            text = {
                AuthField(
                    state = typed,
                    label = "Size ${SizeUtils.label(size)}",
                    suffix = "pieces",
                    inputTransformation = filterInput { InputFilters.digitsUpTo(it, Requests.MOST_PER_SIZE.toString().length) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    onKeyboardAction = { set() },
                    container = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            },
            confirmButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = set) { Text("Set") } },
            dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = { typing = false }) { Text("Cancel") } }
        )
    }
}

/** What is about to be sent, with a note. [onSent] runs only once the server has it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RequestSheet(
    supplierCid: String,
    shop: String,
    lines: List<RequestLine>,
    onQuantity: (RequestLine, Int) -> Unit,
    onDismiss: () -> Unit,
    onSent: () -> Unit
) {
    val note = rememberTextFieldState()
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    // With no height to spare, everything but the button scrolls.
    val tight = isTight()
    val scroll = rememberScrollState()
    LaunchedEffect(failure) { if (tight && failure.isNotEmpty()) scroll.animateScrollTo(0) }
    AtelierSheet(
        onDismiss,
        scrollable = false,
        openFully = true,
        busy = sending,
        dirty = note.text.isNotBlank(),
        discardText = "Only your note is lost. The pieces you picked stay."
    ) {
        val title = @Composable {
            Text("Your request", style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.semantics { heading() })
        }
        if (!tight) title()
        Column(Modifier.weight(1f, fill = false).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
            if (tight) {
                title()
                AuthErrorLine(failure)
            }
            if (lines.isEmpty()) Text("Nothing left on this request. Close it and pick some pieces.", style = MaterialTheme.typography.bodyMedium)
            lines.groupBy { it.designId }.forEach { (designId, sizes) ->
                key(designId) {
                    Text(sizes.first().name, style = MaterialTheme.typography.titleMediumEmphasized)
                    sizes.forEach { line ->
                        key(line.size) {
                            QuantityRow(line.size, line.name, line.quantity, { if (!sending) onQuantity(line, it) }, title = "Size ${SizeUtils.label(line.size)}")
                        }
                    }
                }
            }
            AuthField(
                state = note,
                label = "Note for your supplier",
                maxLines = 4,
                inputTransformation = InputTransformation.maxLength(NOTE_LIMIT),
                container = MaterialTheme.colorScheme.surfaceContainerHighest
            )
        }
        if (!tight) AuthErrorLine(failure)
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

/**
 * Every request this shop has sent, newest first. [requests] is null while loading. [sharing] is
 * false once the supplier stopped: then it is the list this phone last saw, and nothing on it can
 * be changed. [focusId] is the one a tapped notification is about.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MyRequests(supplierCid: String, requests: Result<List<OrderRequest>>?, sharing: Boolean, focusId: String?, onRetry: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var withdrawing by remember { mutableStateOf<OrderRequest?>(null) }
    var failure by remember { mutableStateOf("") }
    val list = requests?.getOrNull()
    val listState = rememberLazyListState()
    val focusAt = list.orEmpty().indexOfFirst { it.id == focusId }
    LaunchedEffect(focusId, focusAt >= 0) {
        // The error line is the first item.
        if (focusAt >= 0) listState.scrollToItem(focusAt + 1)
    }
    when {
        requests == null -> LoadingState()

        list == null -> ErrorState("Your requests did not load. Check your connection.", onRetry)

        list.isEmpty() -> EmptyState(Icons.Default.Storefront, "No requests yet", "What you send your supplier is listed here.")

        else -> LazyColumn(
            state = listState,
            contentPadding = PaddingValues(AtelierSpacing.Base),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            item {
                if (sharing) {
                    AuthErrorLine(failure)
                } else {
                    Text(
                        "Your supplier has stopped sharing with you, so this is the list as this phone last saw it. " +
                            "Ask your supplier about anything still waiting.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = AtelierSpacing.Compact)
                    )
                }
            }
            itemsIndexed(list, key = { _, r -> r.id }) { i, r ->
                // Not clickable: the only action is its Withdraw button.
                ListItem(
                    modifier = Modifier.clip(ListItemDefaults.segmentedShapes(i, list.size).shape),
                    colors = ListItemDefaults.colors(
                        containerColor = if (r.id == focusId) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    overlineContent = { Text(dateTimeText(context, r.createdAt)) },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro)) {
                            r.compared().groupBy { it.line.designId }.values.flatMap { sizes -> SizeUtils.bySize(sizes) { it.line.size } }.forEach { (line, asked, agreed) ->
                                val what = "${line.name} · ${SizeUtils.label(line.size)}"
                                if (asked == agreed) {
                                    Text("$what × $agreed")
                                } else {
                                    Text(
                                        "$what: " + when {
                                            asked == 0 -> "$agreed added by your supplier"
                                            agreed == 0 -> "not accepted, you asked for $asked"
                                            else -> "changed to $agreed, you asked for $asked"
                                        },
                                        style = MaterialTheme.typography.bodyMediumEmphasized,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            if (r.note.isNotBlank()) Text("Note: ${r.note}")
                        }
                    },
                    trailingContent = if (sharing && r.status == "SENT") {
                        { TextButton(shapes = ButtonDefaults.shapes(), onClick = { withdrawing = r }) { Text("Withdraw") } }
                    } else {
                        null
                    },
                    headlineContent = { Text(requestTitle(r), style = MaterialTheme.typography.titleMediumEmphasized) }
                )
            }
        }
    }
    if (sharing && !list.isNullOrEmpty()) NotificationAsk("Your phone tells you when your supplier answers, even with the app closed")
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
