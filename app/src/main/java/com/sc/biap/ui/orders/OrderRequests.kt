/**
 * @file OrderRequests.kt
 * @description The supplier's side of ordering, at the top of the Orders tab: the requests
 *   waiting, and accept or decline. Also keeps a decided request in step with its order when
 *   the order is later cancelled, restored or edited on this or another phone.
 */
package com.sc.biap.ui.orders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.company.OrderRequest
import com.sc.biap.data.company.Requests
import com.sc.biap.data.company.RequestsOnline
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.NotificationAsk
import com.sc.biap.ui.components.Stepper
import com.sc.biap.util.SizeUtils
import com.sc.biap.util.dateTimeText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SETTLE_MS = 5_000L

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun OrderRequests(supplierCid: String, onMessage: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var retry by remember { mutableIntStateOf(0) }
    val requests by remember(supplierCid, retry) { Requests.follow(supplierCid) }.collectAsStateWithLifecycle(null)
    val data by remember { DefaultDataRepository.getInstance(context).biData }.collectAsStateWithLifecycle()
    val all = requests?.getOrNull().orEmpty()
    val waiting = all.filter { it.status == "SENT" }
    var open by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(supplierCid) { Requests.saveToken(supplierCid) }
    // Asked once there is something to be told about.
    if (all.isNotEmpty()) NotificationAsk("Your phone tells you when a buyer sends an order request, even with the app closed")
    // A pause first: the orders and the requests arrive separately, and a half-arrived change
    // must not be written back.
    LaunchedEffect(all, data.orders, data.bin) {
        delay(SETTLE_MS)
        RequestsOnline.keepInStep(all, data)
    }

    if (requests?.isFailure == true) {
        SegmentedListItem(
            onClick = { retry++ },
            modifier = modifier.padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Compact),
            shapes = ListItemDefaults.segmentedShapes(0, 1),
            colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            supportingContent = { Text("Check your connection, then tap to try again") }
        ) { Text("Order requests did not load", style = MaterialTheme.typography.titleMediumEmphasized) }
        return
    }
    if (waiting.isEmpty()) {
        // Or the next request to arrive would open the sheet by itself.
        if (requests != null) open = false
        return
    }
    SegmentedListItem(
        onClick = { open = true },
        modifier = modifier.padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Compact),
        shapes = ListItemDefaults.segmentedShapes(0, 1),
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        supportingContent = { Text("${waiting.size} waiting for you") }
    ) { Text("Order requests", style = MaterialTheme.typography.titleMediumEmphasized) }
    if (open) {
        val names = (data.designs + data.binned).associate { it.id to it.name }
        RequestsSheet(waiting, names, scope, onMessage) { open = false }
    }
}

/** The waiting requests, or the one being decided. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RequestsSheet(
    waiting: List<OrderRequest>,
    names: Map<String, String>,
    /** The tab's, which outlives this sheet. */
    scope: CoroutineScope,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    // Fixed once chosen: the request on screen must never turn into another under a finger.
    var chosenId by rememberSaveable { mutableStateOf(waiting.singleOrNull()?.id) }
    val chosen = waiting.firstOrNull { it.id == chosenId }
    // Quantities changed from what was asked, by line number.
    var changed by rememberSaveable(chosen?.id) { mutableStateOf<Map<Int, Int>>(HashMap()) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember(chosen?.id) { mutableStateOf("") }
    var declining by remember(chosenId) { mutableStateOf(false) }

    fun decide(done: String, action: suspend () -> String?) {
        busy = true
        failure = ""
        scope.launch {
            val refused = action()
            busy = false
            if (refused == null) {
                chosenId = null
                onMessage(done)
            } else {
                failure = refused
            }
        }
    }

    // The lines scroll and the buttons stay put, however long the request.
    AtelierSheet(onDismiss, scrollable = false, openFully = true, busy = busy, dirty = changed.isNotEmpty()) {
        Text(
            chosen?.shopName ?: "Order requests",
            style = MaterialTheme.typography.headlineSmallEmphasized,
            modifier = Modifier.semantics { heading() }
        )
        if (chosen == null) {
            if (chosenId != null && !busy) Text("That request was withdrawn or already decided", style = MaterialTheme.typography.bodyMedium)
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
            ) {
                waiting.forEachIndexed { i, r ->
                    SegmentedListItem(
                        onClick = { chosenId = r.id },
                        shapes = ListItemDefaults.segmentedShapes(i, waiting.size),
                        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                        supportingContent = { Text("${r.pieces} ${if (r.pieces == 1) "piece" else "pieces"} · ${dateTimeText(context, r.createdAt)}") }
                    ) { Text(r.shopName, style = MaterialTheme.typography.titleMediumEmphasized) }
                }
            }
        } else {
            // Our own name for the design, not whatever the request calls it.
            val lines = chosen.lines.mapIndexed { i, line ->
                line.copy(quantity = changed[i] ?: line.quantity, name = names[line.designId] ?: line.name)
            }
            val pieces = lines.sumOf { it.quantity }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
            ) {
                Text(dateTimeText(context, chosen.createdAt), style = MaterialTheme.typography.bodyMedium)
                if (chosen.note.isNotBlank()) Text(chosen.note, style = MaterialTheme.typography.bodyMedium)
                lines.forEachIndexed { i, line ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${line.name} · ${SizeUtils.label(line.size)}", style = MaterialTheme.typography.titleMediumEmphasized)
                            Text("Asked for ${chosen.lines[i].quantity}", style = MaterialTheme.typography.bodyMedium)
                        }
                        Stepper(
                            quantity = line.quantity,
                            max = chosen.lines[i].quantity,
                            what = "${line.name}, ${SizeUtils.label(line.size)}",
                            onQuantity = { changed = changed + (i to it) },
                            numberColor = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            AuthErrorLine(failure)
            AuthPrimaryAction(
                label = "Accept · $pieces ${if (pieces == 1) "piece" else "pieces"}",
                loadingLabel = "Working",
                isLoading = busy,
                enabled = pieces > 0,
                onClick = { decide("Request accepted") { RequestsOnline.accept(context, chosen.id, lines) } }
            )
            TextButton(shapes = ButtonDefaults.shapes(), enabled = !busy, onClick = { declining = true }) { Text("Decline") }
            if (declining) {
                DangerDialog(
                    title = "Decline this request?",
                    body = "${chosen.shopName} is told you declined it. This cannot be undone.",
                    verb = "Decline",
                    onDismiss = { declining = false },
                    onConfirm = {
                        declining = false
                        decide("Request declined") { RequestsOnline.decline(context, chosen.id) }
                    }
                )
            }
        }
    }
}
