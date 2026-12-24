/**
 * @file BinScreen.kt
 * @description Settings › Bin: what was removed, how long each has left, and the way back.
 * Whoever may change a thing can restore it; only an Owner or Admin can delete forever,
 * one item or all of them.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. MAIN EXPORT
 * 3. PIECES
 */
package com.sc.biap.ui.settings

// #region 1. Imports
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sc.biap.data.Bin
import com.sc.biap.data.BinType
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.data.company.BinPurge
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.DesignRow
import com.sc.biap.ui.components.EmptyState
import com.sc.biap.ui.components.LoadingState
import com.sc.biap.ui.components.SaveFailedDialog
import com.sc.biap.ui.components.ScreenScaffold
import com.sc.biap.ui.components.itemMotion
import com.sc.biap.ui.components.showUndo
import kotlinx.coroutines.launch
// #endregion

// #region 2. Main export
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BinScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repository = remember { DefaultDataRepository.getInstance(context) }
    val data by repository.biData.collectAsStateWithLifecycle()
    val ready by repository.isDatabaseReady.collectAsStateWithLifecycle()
    val busy by BinPurge.busy.collectAsStateWithLifecycle()
    val failure by BinPurge.failure.collectAsStateWithLifecycle()
    val shop = com.sc.biap.ui.isShop()
    // Files on this phone, not part of [data]: read again after each change to one.
    var offlineVersion by remember { mutableIntStateOf(0) }
    val items = remember(data, busy, offlineVersion, ready, shop) {
        // Offline data is never offered to a shop.
        val offline = if (shop) emptyList() else repository.discardedData()
        (binItems(data) + offline.map(::offlineItem)).sortedByDescending { it.entry.binnedAt }
    }
    val editsCatalogue = com.sc.biap.ui.editsCatalogue()
    val seesWorkshop = com.sc.biap.ui.seesWorkshop()
    val canDelete = com.sc.biap.ui.managesBusiness()
    val snackbars = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var restoreFailure by rememberSaveable { mutableStateOf<String?>(null) }
    // Entry ids waiting on a confirm: Delete forever, or replacing a value typed since.
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var replacing by rememberSaveable { mutableStateOf<String?>(null) }
    var emptying by rememberSaveable { mutableStateOf(false) }
    var restoring by remember { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf<BinKind?>(null) }

    val kinds = BinKind.entries.filter { kind -> items.any { it.kind == kind } }
    val shown = items.filter { filter !in kinds || it.kind == filter }

    fun canRestore(item: BinItem) = when {
        item.entry.type == BinType.HOUSE_SIZE -> canDelete
        item.kind == BinKind.WORKSHOP -> seesWorkshop
        else -> editsCatalogue
    }

    // Undo only where this phone can take it straight back: an order or size moved stock on
    // the server, and merged offline data cannot be taken apart again.
    fun undoOf(item: BinItem, typed: String?): (suspend () -> Unit)? = when (item.entry.type) {
        BinType.DESIGN -> ({ repository.deleteDesign(item.entry.itemId) })
        BinType.KARIGAR -> ({ repository.deleteKarigar(item.entry.itemId) })
        BinType.ACTIVITY -> ({ repository.deleteActivity(item.entry.itemId) })
        BinType.PHOTO, BinType.ATTRIBUTE, BinType.HOUSE_SIZE -> ({ repository.removeRestoredPart(item.entry, typed) })
        else -> null
    }

    // An attribute typed again since asks before it is replaced.
    fun typedSince(item: BinItem): String? {
        if (item.entry.type != BinType.ATTRIBUTE) return null
        val design = data.designs.firstOrNull { it.id == item.entry.parentId } ?: return null
        val saved = Bin.text(Bin.payloadOf(item.entry), "value")
        return design.customFields[item.entry.itemId]?.takeIf { it.isNotBlank() && it != saved }
    }

    fun restore(item: BinItem, overwrite: Boolean = false) {
        scope.launch {
            restoring = item.entry.id
            val design = item.design
            val typed = if (overwrite) typedSince(item) else null
            val failed = when {
                design != null -> repository.restoreDesign(design.id)

                item.entry.type == OFFLINE_TYPE ->
                    if (repository.restoreDiscardedData(item.entry.id)) null else "The offline data could not be imported"

                else -> repository.restoreBinEntry(item.entry.id, overwrite)
            }
            restoring = null
            offlineVersion++
            if (failed != null) {
                restoreFailure = failed
                return@launch
            }
            val message = when {
                design == null -> "${item.title} restored"
                design.isArchived -> "${item.title} is back in Archived designs"
                else -> "${item.title} is back in Inventory"
            }
            val undo = undoOf(item, typed)
            if (undo == null) {
                snackbars.showSnackbar(message)
            } else {
                snackbars.showUndo(message) { scope.launch { undo() } }
            }
        }
    }

    ScreenScaffold(
        title = "Bin",
        onBack = onBack,
        modifier = modifier,
        subtitle = when {
            busy -> "Deleting…"
            items.isEmpty() -> null
            items.size == 1 -> "1 item"
            else -> "${items.size} items"
        },
        actions = {
            if (busy) {
                LoadingIndicator()
            } else if (canDelete && items.isNotEmpty()) {
                TextButton(onClick = { emptying = true }, shapes = ButtonDefaults.shapes()) { Text("Empty bin") }
            }
        },
        snackbarHost = { SnackbarHost(snackbars) }
    ) { padding ->
        if (!ready) {
            LoadingState(Modifier.fillMaxSize().padding(padding))
            return@ScreenScaffold
        }
        if (items.isEmpty()) {
            EmptyState(
                Icons.Default.Delete,
                "The bin is empty",
                "What you move to the bin stays here for ${Bin.KEEP_DAYS} days, ready to restore",
                modifier = Modifier.fillMaxSize().padding(padding)
            )
            return@ScreenScaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Compact),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            item {
                Text(
                    "Items here are deleted forever after ${Bin.KEEP_DAYS} days",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = AtelierSpacing.Compact)
                )
            }
            if (kinds.size > 1) {
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                        FilterChip(selected = filter !in kinds, onClick = { filter = null }, label = { Text("All") })
                        kinds.forEach { kind ->
                            FilterChip(selected = filter == kind, onClick = { filter = kind }, label = { Text(kind.label) })
                        }
                    }
                }
            }
            itemsIndexed(shown, key = { _, it -> it.entry.id }) { i, item ->
                val left = daysText(Bin.daysLeft(item.entry.serverAt, System.currentTimeMillis()))
                val supporting = listOf(left, item.detail).filter { it.isNotEmpty() }.joinToString(" · ")
                val actions: @Composable () -> Unit = {
                    Row {
                        if (restoring == item.entry.id) {
                            LoadingIndicator()
                        } else if (canRestore(item)) {
                            FilledTonalIconButton(
                                onClick = { if (typedSince(item) != null) replacing = item.entry.id else restore(item) },
                                enabled = !busy && restoring == null
                            ) {
                                Icon(Icons.Default.RestoreFromTrash, contentDescription = "Restore ${item.title}")
                            }
                        }
                        if (canDelete) {
                            IconButton(onClick = { deleting = item.entry.id }, enabled = !busy && restoring == null) {
                                Icon(
                                    Icons.Default.DeleteForever,
                                    contentDescription = "Delete ${item.title} forever",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
                if (item.design != null) {
                    DesignRow(item.design, i, shown.size, modifier = itemMotion(), supporting = supporting, trailing = actions)
                } else {
                    SegmentedListItem(
                        shapes = ListItemDefaults.segmentedShapes(i, shown.size),
                        modifier = itemMotion(),
                        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        supportingContent = { Text(supporting) },
                        trailingContent = actions
                    ) { Text(item.title, style = MaterialTheme.typography.titleMediumEmphasized) }
                }
            }
        }
    }

    // What is lost is counted from the catalogue as it is now.
    fun losses(designs: List<Design>): String {
        val ids = designs.map { it.id }.toSet()
        val photos = designs.sumOf { it.photos.size }
        val pieces = designs.sumOf { d -> d.sizeInventories.sumOf { it.stock } }
        val out = data.jobWork.filter { it.designId in ids && it.isOpen }.sumOf { it.outstanding }
        val lost = "${if (photos == 1) "1 photo" else "$photos photos"}, ${piecesText(pieces)} of stock"
        val karigars = if (out > 0) " ${piecesText(out)} still with karigars can no longer be received." else ""
        return "$lost and all history, on every phone.$karigars"
    }

    fun losses(item: BinItem): String = item.design?.let { "You lose ${losses(listOf(it))}" } ?: when (item.entry.type) {
        BinType.ORDER -> "The order's details are lost. Stock does not change."
        BinType.KARIGAR -> "Their details are lost. Designs already naming them keep the name."
        BinType.ACTIVITY -> "You lose the list of who did this work."
        BinType.PHOTO -> "The photo is deleted on every phone."
        OFFLINE_TYPE -> "You lose the offline designs and their records on this phone."
        BinType.SIZE -> "You lose this size, its price and its ${piecesText(Bin.number(Bin.payloadOf(item.entry), "stock").toInt())} of stock."
        else -> "It cannot be restored afterwards."
    }

    // On this phone only, so it needs no connection.
    fun deleteOffline(files: List<String>) {
        scope.launch {
            files.forEach { repository.deleteDiscardedData(it) }
            offlineVersion++
        }
    }

    deleting?.let { id ->
        val item = items.firstOrNull { it.entry.id == id } ?: return@let
        DangerDialog(
            title = "Delete ${item.title} forever?",
            body = "${losses(item)} This cannot be undone.",
            verb = "Delete forever",
            onDismiss = { deleting = null },
            onConfirm = {
                deleting = null
                if (item.entry.type == OFFLINE_TYPE) deleteOffline(listOf(id)) else BinPurge.deleteForever(context, listOf(id))
            }
        )
    }
    replacing?.let { id ->
        val item = items.firstOrNull { it.entry.id == id } ?: return@let
        DangerDialog(
            title = "Replace ${item.entry.itemId}?",
            body = "It now says ${typedSince(item).orEmpty()}. Restoring puts ${Bin.text(Bin.payloadOf(item.entry), "value").orEmpty()} back.",
            verb = "Replace",
            onDismiss = { replacing = null },
            onConfirm = {
                replacing = null
                restore(item, overwrite = true)
            }
        )
    }
    if (emptying && items.isNotEmpty()) {
        val designs = items.mapNotNull { it.design }
        val others = items.count { it.design == null && it.entry.type != BinType.SIZE && it.entry.type != BinType.PHOTO }
        DangerDialog(
            title = "Empty the bin?",
            body = buildString {
                append(if (items.size == 1) "1 item goes forever." else "${items.size} items go forever.")
                if (designs.isNotEmpty()) append(" You lose ${losses(designs)}")
                append(partLosses(items, data))
                if (others > 0) append(if (others == 1) " 1 other item is lost." else " $others other items are lost.")
                append(" This cannot be undone.")
            },
            verb = "Empty bin",
            onDismiss = { emptying = false },
            onConfirm = {
                emptying = false
                val (offline, synced) = items.partition { it.entry.type == OFFLINE_TYPE }
                if (offline.isNotEmpty()) deleteOffline(offline.map { it.entry.id })
                BinPurge.deleteForever(context, synced.map { it.entry.id })
            }
        )
    }
    failure?.let { SaveFailedDialog(it, BinPurge::clearFailure, title = "Not deleted") }
    restoreFailure?.let { SaveFailedDialog(it, { restoreFailure = null }, title = "Not restored") }
}
// #endregion

// #region 3. Pieces
private fun daysText(left: Int): String = when (left) {
    0 -> "Due to be deleted"
    1 -> "1 day left"
    else -> "$left days left"
}
// #endregion
