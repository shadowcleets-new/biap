/**
 * @file OrderRequests.kt
 * @description The supplier's side of ordering, at the top of the Orders tab: the requests
 *   waiting, and accept or decline. Also keeps a decided request in step with its order when
 *   the order is later cancelled, restored or edited on this or another phone.
 *
 * [TABLE OF CONTENTS]
 * 1. FOLLOWING
 * 2. THE CARD
 * 3. THE SHEET
 */
package com.sc.biap.ui.orders

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Badge
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sc.biap.data.BusinessIntelligenceData
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.data.company.CompanyRoot
import com.sc.biap.data.company.OrderRequest
import com.sc.biap.data.company.RequestLine
import com.sc.biap.data.company.Requests
import com.sc.biap.data.company.RequestsOnline
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthBackButton
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.canShare
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.NotificationAsk
import com.sc.biap.ui.components.Stepper
import com.sc.biap.ui.components.isTight
import com.sc.biap.ui.isShop
import com.sc.biap.ui.main.DesignThumbnail
import com.sc.biap.ui.main.rupees
import com.sc.biap.ui.seesPrices
import com.sc.biap.update.HoldUpdate
import com.sc.biap.util.SizeUtils
import com.sc.biap.util.dateTimeText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SETTLE_MS = 5_000L

/** How long a request named by a notification may take to arrive before it is called missing. */
private const val FIND_MS = 10_000L

private val PhotoSize = 56.dp

// #region 1. Following

/**
 * Every buyer's requests, followed once by the main screen: its tab badge, the order cards and
 * the request sheet share them. [result] is null while loading.
 */
internal class SupplierRequests(val result: Result<List<OrderRequest>>?, val retry: () -> Unit) {
    val all: List<OrderRequest> = result?.getOrNull().orEmpty()
    val waiting: List<OrderRequest> = all.filter { it.status == "SENT" }
}

/** Null for a shop, and for a role that does not decide requests. */
@Composable
internal fun rememberSupplierRequests(): SupplierRequests? {
    val prefix by CompanyRoot.prefix.collectAsStateWithLifecycle()
    if (isShop() || !canShare() || prefix != "${CompanyRoot.MOVED_TO}/") return null
    var attempt by remember { mutableIntStateOf(0) }
    val result by remember(attempt) { Requests.follow(CompanyRoot.CID) }.collectAsStateWithLifecycle(null)
    return remember(result) { SupplierRequests(result) { attempt++ } }
}

// #endregion

// #region 2. The card

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun OrderRequests(
    requests: SupplierRequests,
    /** The request a tapped notification is about, until [onOpened]. */
    openId: String?,
    onOpened: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val data by remember { DefaultDataRepository.getInstance(context).biData }.collectAsStateWithLifecycle()
    val all = requests.all
    val waiting = requests.waiting
    var open by rememberSaveable { mutableStateOf(false) }
    // Fixed once chosen: the request on screen must never turn into another under a finger.
    var chosenId by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { Requests.saveToken(CompanyRoot.CID) }
    // Asked once there is something to be told about.
    if (all.isNotEmpty()) NotificationAsk("Your phone tells you when a buyer sends an order request, even with the app closed")
    // A pause first: the orders and the requests arrive separately, and a half-arrived change
    // must not be written back.
    LaunchedEffect(all, data.orders, data.bin) {
        delay(SETTLE_MS)
        RequestsOnline.keepInStep(all, data)
    }
    LaunchedEffect(openId, requests.result) {
        if (openId == null || requests.result?.isSuccess != true) return@LaunchedEffect
        val request = all.firstOrNull { it.id == openId }
        when {
            request == null -> {
                // The phone's own copy answers first; the server's restarts this wait.
                delay(FIND_MS)
                onMessage("That request could not be found")
            }

            request.status == "SENT" -> {
                chosenId = openId
                open = true
            }

            else -> onMessage("${request.shopName}'s request is already ${request.status.lowercase()}")
        }
        onOpened()
    }

    // At once, while the phone's copy or the server is still answering.
    if (openId != null && requests.result?.isFailure != true && all.none { it.id == openId }) {
        Row(
            modifier = modifier
                .padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Compact)
                .semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LoadingIndicator()
            Text("Looking for that request…", style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (requests.result?.isFailure == true) {
        SegmentedListItem(
            onClick = requests.retry,
            modifier = modifier.padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Compact),
            shapes = ListItemDefaults.segmentedShapes(0, 1),
            colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            supportingContent = { Text("Check your connection, then tap to try again") }
        ) { Text("Order requests did not load", style = MaterialTheme.typography.titleMediumEmphasized) }
        return
    }
    if (waiting.isEmpty()) {
        // Or the next request to arrive would open the sheet by itself.
        if (requests.result != null) open = false
        return
    }
    SegmentedListItem(
        onClick = {
            chosenId = waiting.singleOrNull()?.id
            open = true
        },
        modifier = modifier.padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Compact),
        shapes = ListItemDefaults.segmentedShapes(0, 1),
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        supportingContent = { Text("From ${shortList(waiting.map { it.shopName })}") },
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact), verticalAlignment = Alignment.CenterVertically) {
                // The title says the number too, so it is not read twice.
                Badge(Modifier.clearAndSetSemantics { }) { Text(waiting.size.toString()) }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
        }
    ) {
        Text(
            if (waiting.size == 1) "1 order request waiting" else "${waiting.size} order requests waiting",
            style = MaterialTheme.typography.titleMediumEmphasized
        )
    }
    if (open) RequestsSheet(waiting, data, chosenId, { chosenId = it }, scope, onMessage) { open = false }
}

/** "Green Anarkali, Rose Kurti and 2 more". */
internal fun shortList(names: List<String>): String {
    val distinct = names.distinct()
    val more = distinct.size - 2
    return distinct.take(2).joinToString(if (more > 0) ", " else " and ") + if (more > 0) " and $more more" else ""
}

// #endregion

// #region 3. The sheet

/** The waiting requests, or the one being decided. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RequestsSheet(
    waiting: List<OrderRequest>,
    data: BusinessIntelligenceData,
    chosenId: String?,
    onChoose: (String?) -> Unit,
    /** The tab's, which outlives this sheet. */
    scope: CoroutineScope,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val chosen = waiting.firstOrNull { it.id == chosenId }
    // Quantities changed from what was asked, by request and line number, so going back to the
    // list keeps them.
    var changed by rememberSaveable { mutableStateOf<Map<String, Int>>(HashMap()) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember(chosen?.id) { mutableStateOf("") }
    var declining by remember(chosenId) { mutableStateOf(false) }
    // How the last decision went, while others still wait: a snackbar would be behind this sheet.
    var decided by remember { mutableStateOf("") }
    HoldUpdate()

    fun decide(done: String, action: suspend () -> String?) {
        busy = true
        failure = ""
        val othersWait = waiting.any { it.id != chosenId }
        scope.launch {
            val refused = action()
            busy = false
            if (refused == null) {
                onChoose(null)
                if (othersWait) decided = done else onMessage(done)
            } else {
                failure = refused
            }
        }
    }

    // The lines scroll and the buttons stay put, however long the request. With no height to
    // spare the rest scrolls too, and the buttons share one row.
    val tight = isTight()
    val linesScroll = rememberScrollState()
    LaunchedEffect(failure) { if (tight && failure.isNotEmpty()) linesScroll.animateScrollTo(0) }
    val dirty = waiting.any { r -> r.lines.indices.any { "${r.id}/$it" in changed } }
    AtelierSheet(onDismiss, scrollable = false, openFully = true, busy = busy, dirty = dirty) {
        val canGoBack = chosen != null && waiting.size > 1 && !busy
        BackHandler(enabled = canGoBack) { onChoose(null) }
        val title = @Composable {
            Row(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy), verticalAlignment = Alignment.CenterVertically) {
                if (canGoBack) AuthBackButton { onChoose(null) }
                Text(
                    chosen?.shopName ?: "Order requests",
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                    modifier = Modifier.semantics { heading() }
                )
            }
        }
        if (!tight || chosen == null) title()
        if (chosen == null) {
            if (decided.isNotEmpty()) {
                Text(
                    decided,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.secondaryContainer, AtelierShapes.CornerMedium)
                        .padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Cozy)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            if (chosenId != null && !busy) Text("That request was withdrawn or already decided", style = MaterialTheme.typography.bodyMedium)
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
            ) {
                val names = remember(data) { (data.designs + data.binned).associate { it.id to it.name } }
                waiting.forEachIndexed { i, r ->
                    SegmentedListItem(
                        onClick = {
                            decided = ""
                            onChoose(r.id)
                        },
                        shapes = ListItemDefaults.segmentedShapes(i, waiting.size),
                        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                        supportingContent = {
                            Text("${pieceCount(r.pieces)} · ${shortList(r.lines.map { names[it.designId] ?: it.name })}\n${dateTimeText(context, r.createdAt)}")
                        },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) }
                    ) { Text(r.shopName, style = MaterialTheme.typography.titleMediumEmphasized) }
                }
            }
        } else {
            val live = remember(data.designs) { data.designs.associateBy { it.id } }
            val binned = remember(data.binned) { data.binned.associateBy { it.id } }
            // Our own name for the design, not whatever the request calls it.
            val lines = chosen.lines.mapIndexed { i, line ->
                line.copy(
                    quantity = changed["${chosen.id}/$i"] ?: line.quantity,
                    name = (live[line.designId] ?: binned[line.designId])?.name ?: line.name
                )
            }
            val pieces = lines.sumOf { it.quantity }
            val short = lines.count { it.quantity > stockOf(live, it) }
            val total = @Composable {
                if (seesPrices()) {
                    val unpriced = lines.any { it.quantity > 0 && priceOf(live, it) <= 0L }
                    Text(
                        "Total ${rupees(lines.sumOf { it.quantity * priceOf(live, it) })}" + if (unpriced) " · Some sizes have no price" else "",
                        style = MaterialTheme.typography.titleMediumEmphasized
                    )
                }
            }
            val problem = @Composable {
                AuthErrorLine(
                    failure.ifBlank {
                        when (short) {
                            0 -> ""
                            1 -> "1 size has less stock than you are accepting. Lower it first."
                            else -> "$short sizes have less stock than you are accepting. Lower them first."
                        }
                    }
                )
            }
            val accept = @Composable { modifier: Modifier ->
                AuthPrimaryAction(
                    label = "Accept · ${pieceCount(pieces)}",
                    loadingLabel = "Working",
                    isLoading = busy,
                    enabled = pieces > 0,
                    onClick = { decide("Request accepted · ${pieceCount(pieces)}") { RequestsOnline.accept(context, chosen.id, lines) } },
                    modifier = modifier
                )
            }
            val decline = @Composable { modifier: Modifier ->
                FilledTonalButton(shapes = ButtonDefaults.shapes(), enabled = !busy, onClick = { declining = true }, modifier = modifier) { Text("Decline") }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(linesScroll),
                verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
            ) {
                if (tight) {
                    title()
                    problem()
                }
                Text(dateTimeText(context, chosen.createdAt), style = MaterialTheme.typography.bodyMedium)
                if (chosen.note.isNotBlank()) Text("Note: ${chosen.note}", style = MaterialTheme.typography.bodyMedium)
                // One heading per design, so a long name is not repeated for every size.
                lines.withIndex().groupBy { it.value.designId }.forEach { (designId, sizes) ->
                    DesignHeading(
                        name = sizes.first().value.name,
                        design = live[designId] ?: binned[designId],
                        problem = when (designId) {
                            in live -> null
                            in binned -> "In the bin"
                            else -> "No longer in Inventory"
                        }
                    )
                    SizeUtils.bySize(sizes) { it.value.size }.forEach { (i, line) ->
                        val asked = chosen.lines[i].quantity
                        AskedSize(
                            line = line,
                            asked = asked,
                            stock = stockOf(live, line),
                            price = priceOf(live, line),
                            onQuantity = {
                                val key = "${chosen.id}/$i"
                                changed = if (it == asked) changed - key else changed + (key to it)
                                // It was about the old quantities.
                                failure = ""
                            }
                        )
                    }
                }
                if (tight) total()
            }
            if (tight) {
                Row(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact), verticalAlignment = Alignment.CenterVertically) {
                    decline(Modifier)
                    accept(Modifier.weight(1f))
                }
            } else {
                total()
                problem()
                accept(Modifier)
                decline(Modifier.fillMaxWidth())
            }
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

/** On the shelf now. None once the design is in the bin or the size is gone: accept refuses those. */
internal fun stockOf(live: Map<String, Design>, line: RequestLine): Int = live[line.designId]?.sizeInventories?.firstOrNull { it.size == line.size }?.stock ?: 0

private fun priceOf(live: Map<String, Design>, line: RequestLine): Long = live[line.designId]?.sizeInventories?.firstOrNull { it.size == line.size }?.price ?: 0L

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DesignHeading(name: String, design: Design?, problem: String?) {
    Row(
        modifier = Modifier.padding(top = AtelierSpacing.Compact),
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (design != null) {
            Box(
                Modifier
                    .size(PhotoSize)
                    .clip(AtelierShapes.CornerSmall)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    // The name beside it says the same.
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center
            ) { DesignThumbnail(design, PhotoSize) }
        }
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMediumEmphasized)
            if (problem != null) Text(problem, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
    }
}

/** One size: what was asked for against what is on the shelf, and how many to accept. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AskedSize(line: RequestLine, asked: Int, stock: Int, price: Long, onQuantity: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(SizeUtils.label(line.size), style = MaterialTheme.typography.titleMediumEmphasized)
            Text(
                "Asked for $asked" + if (seesPrices()) " · ${if (price > 0L) rupees(price) else "No price"}" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )
            Text(
                when {
                    stock <= 0 -> "None in stock"
                    line.quantity > stock -> "Only $stock in stock"
                    else -> "$stock in stock"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (line.quantity > stock) scheme.error else scheme.onSurfaceVariant
            )
        }
        Stepper(
            quantity = line.quantity,
            max = asked,
            what = "${line.name}, ${SizeUtils.label(line.size)}",
            onQuantity = onQuantity,
            numberColor = scheme.onSurface
        )
    }
}

// #endregion
