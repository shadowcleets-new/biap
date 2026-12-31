/**
 * @file DuplicateSheet.kt
 * @description Asks, on New design and Edit design, whether a design that looks the same should be used instead,
 *   and lists the designs whose photos come closest.
 */
package com.sc.biap.ui.design

// #region Imports
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sc.biap.data.Design
import com.sc.biap.data.DesignPlace
import com.sc.biap.data.DesignReuse
import com.sc.biap.data.ReuseMode
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.DesignRow
import com.sc.biap.ui.main.DesignThumbnail
import com.sc.biap.ui.main.rupees
import com.sc.biap.util.SizeUtils
// #endregion

private val PhotoChoiceSize = 56.dp

// #region Sheet

/**
 * [draft] is what New design holds; null on Edit design, which only offers to open the other
 * design or carry on. Nothing changes without a button here.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DuplicateSheet(
    matches: List<Design>,
    draft: Design?,
    createLabel: String,
    onDismiss: () -> Unit,
    onCreate: () -> Unit,
    onOpen: (String) -> Unit,
    busy: Boolean = false,
    /** The person chose this design from the similar list, so it is not claimed to be a match. */
    picked: Boolean = false,
    /** Matches in the bin: they can be restored or opened, never written to. */
    binnedIds: Set<String> = emptySet(),
    onRestore: (String) -> Unit = {},
    onUndoRestore: (String) -> Unit = {},
    onReuse: (String, ReuseMode) -> Unit = { _, _ -> }
) {
    var chosenId by rememberSaveable { mutableStateOf(matches.first().id) }
    // Restored from this sheet: a snackbar would sit behind it, so Undo is in the sheet.
    var restored by rememberSaveable { mutableStateOf<String?>(null) }
    val chosen = matches.firstOrNull { it.id == chosenId } ?: matches.first()
    val inBin = chosen.id in binnedIds
    val reuse = draft?.takeIf { com.sc.biap.ui.editsCatalogue() && !inBin }
    val canRestore = inBin && com.sc.biap.ui.editsCatalogue()
    val canUpdate = reuse != null && DesignReuse.hasSomethingToAdd(chosen, reuse)
    val canUsePhoto = reuse != null && reuse.photos.isNotEmpty()
    // The ways of adding to the saved design wait behind one button, so the first question is
    // only "open it or make a new one".
    var adding by rememberSaveable(chosen.id) { mutableStateOf(false) }

    // Fully open: at half height some of the choices would be out of sight.
    AtelierSheet(onDismiss, busy = busy, openFully = true) {
        Text(
            when {
                adding && reuse != null -> "Add to this design"
                picked -> "Use this design?"
                matches.size == 1 -> "Looks like one you have"
                else -> "Looks like ones you have"
            },
            style = MaterialTheme.typography.headlineSmallEmphasized,
            modifier = Modifier.semantics { heading() }
        )
        Note("Nothing changes unless you choose")

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            matches.forEachIndexed { index, design ->
                DesignRow(
                    design,
                    index,
                    matches.size,
                    supporting = placeText(design, design.id in binnedIds),
                    selected = if (matches.size > 1) design.id == chosen.id else null,
                    onClick = if (matches.size > 1) ({ chosenId = design.id }) else null,
                    container = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            }
        }

        if (restored == chosen.id && !inBin) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Restored from the bin",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }
                )
                TextButton(
                    onClick = {
                        restored = null
                        onUndoRestore(chosen.id)
                    },
                    enabled = !busy,
                    shapes = ButtonDefaults.shapes()
                ) { Text("Undo") }
            }
        }

        if (adding && reuse != null) {
            if (canUpdate) UpdateChoice(chosen, reuse, busy) { onReuse(chosen.id, it) }
            if (canUsePhoto) PhotoChoice(chosen, reuse, busy, alone = !canUpdate) { onReuse(chosen.id, it) }
            TextButton(onClick = { adding = false }, enabled = !busy, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                Text("Back to choices")
            }
        } else if (canRestore) {
            AuthPrimaryAction(label = "Restore", loadingLabel = "Restoring", isLoading = busy, enabled = true, onClick = {
                restored = chosen.id
                onRestore(chosen.id)
            })
            FilledTonalButton(onClick = onCreate, enabled = !busy, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                Text(createLabel)
            }
            TextButton(onClick = { onOpen(chosen.id) }, enabled = !busy, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                Text("Open existing")
            }
        } else {
            AuthPrimaryAction(label = "Open existing", loadingLabel = "Open existing", isLoading = false, enabled = !busy, onClick = { onOpen(chosen.id) })
            FilledTonalButton(onClick = onCreate, enabled = !busy, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                Text(createLabel)
            }
            if (canUpdate || canUsePhoto) {
                TextButton(onClick = { adding = true }, enabled = !busy, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                    Text("Add to existing")
                }
            }
        }
    }
}

/** What "update" will add, shown before it is pressed: the stock sums and any price to pick. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UpdateChoice(chosen: Design, draft: Design, busy: Boolean, onReuse: (ReuseMode) -> Unit) {
    var newPrices by rememberSaveable(chosen.id) { mutableStateOf(emptyList<String>()) }
    val clashes = if (com.sc.biap.ui.seesPrices()) SizeUtils.bySize(DesignReuse.priceClashes(chosen, draft)) { it.size } else emptyList()

    Note("Update adds what you typed. Saved stock and details are kept.")
    SizeUtils.bySize(DesignReuse.stockSums(chosen, draft)) { it.size }.forEach {
        Text("${SizeUtils.label(it.size)}: ${it.have} + ${it.typed} = ${it.have + it.typed}", style = MaterialTheme.typography.titleMediumEmphasized)
    }
    if (clashes.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            clashes.forEachIndexed { index, clash ->
                val on = clash.size in newPrices
                SegmentedListItem(
                    checked = on,
                    onCheckedChange = { newPrices = if (it) newPrices + clash.size else newPrices - clash.size },
                    shapes = ListItemDefaults.segmentedShapes(index, clashes.size),
                    colors = choiceColors(),
                    supportingContent = { Text("Now ${rupees(clash.old)}") },
                    trailingContent = { Checkbox(checked = on, onCheckedChange = null) }
                ) { Text("Use ${rupees(clash.typed)} for ${SizeUtils.label(clash.size)}", style = MaterialTheme.typography.titleMediumEmphasized) }
            }
        }
    }
    val left = draft.photos.size - DesignReuse.photoRoom(chosen)
    if (left > 0) Note(if (left == 1) "1 photo does not fit and is left out" else "$left photos do not fit and are left out")

    AuthPrimaryAction(
        label = if (chosen.isArchived) "Restore and update" else "Update this design",
        loadingLabel = "Saving",
        isLoading = busy,
        enabled = true,
        onClick = { onReuse(ReuseMode.Update(newPrices.toSet())) }
    )
}

/** Photos only. A full design asks which photo makes way, and confirms before it goes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PhotoChoice(chosen: Design, draft: Design, busy: Boolean, alone: Boolean, onReuse: (ReuseMode) -> Unit) {
    var makeMain by rememberSaveable { mutableStateOf(true) }
    var replaceAt by rememberSaveable(chosen.id) { mutableIntStateOf(-1) }
    var confirming by rememberSaveable(chosen.id) { mutableStateOf(false) }
    val room = DesignReuse.photoRoom(chosen)
    val replace = if (room == 0) chosen.photos.getOrNull(replaceAt) else null

    Note(if (alone) "Only the photo is added. What you typed is not saved." else "Or change only the photos. What you typed is then not saved.")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = makeMain, role = Role.Switch, onValueChange = { makeMain = it }),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Base)
    ) {
        Text("Make it the main photo", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = makeMain, onCheckedChange = null)
    }
    if (room == 0) {
        Note("It already has ${Design.MAX_PHOTOS} photos. Choose one to replace.")
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            chosen.photos.forEachIndexed { index, photo ->
                SegmentedListItem(
                    selected = index == replaceAt,
                    onClick = { replaceAt = index },
                    shapes = ListItemDefaults.segmentedShapes(index, chosen.photos.size),
                    colors = choiceColors(),
                    trailingContent = { RadioButton(selected = index == replaceAt, onClick = null) },
                    leadingContent = {
                        DesignThumbnail(chosen.copy(imagePath = photo.localPath, imageRef = photo.ref, extraImages = emptyList()), PhotoChoiceSize)
                    }
                ) { Text(if (index == 0) "Main photo" else "Photo ${index + 1}", style = MaterialTheme.typography.titleMediumEmphasized) }
            }
        }
    }
    val left = DesignReuse.photosLeftOut(chosen, draft)
    if (left > 0) {
        val fit = draft.photos.size - left
        Note("Only $fit of your ${draft.photos.size} photos ${if (fit == 1) "fits" else "fit"}, the rest are left out")
    }
    val use = { onReuse(ReuseMode.Photo(makeMain, replace)) }
    FilledTonalButton(
        onClick = { if (room == 0) confirming = true else use() },
        enabled = !busy && (room > 0 || replace != null),
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(if (chosen.isArchived) "Restore and add photo" else "Use new photo")
    }
    if (confirming) {
        DangerDialog(
            title = "Replace photo?",
            body = "The chosen photo leaves ${chosen.name} and the new one takes its place",
            verb = "Replace",
            onDismiss = { confirming = false },
            onConfirm = {
                confirming = false
                use()
            }
        )
    }
}
// #endregion

// #region Similar list

/** The closest photos, to open or ignore. It interrupts nothing and claims nothing. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SimilarList(designs: List<Design>, notCompared: Int, onPick: (Design) -> Unit, binnedIds: Set<String> = emptySet()) {
    // With nothing to list, what was not compared still has to be said.
    if (designs.isEmpty() && notCompared == 0) return
    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        if (designs.isNotEmpty()) {
            Text(
                "Similar designs",
                style = MaterialTheme.typography.labelLargeEmphasized,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { heading() }
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            designs.forEachIndexed { index, design ->
                DesignRow(
                    design,
                    index,
                    designs.size,
                    supporting = placeText(design, design.id in binnedIds),
                    onClick = { onPick(design) },
                    container = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            }
        }
        if (notCompared > 0) Note(if (notCompared == 1) "1 design has no photo on this phone to compare" else "$notCompared designs have no photo on this phone to compare")
    }
}
// #endregion

// #region Helpers
@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun choiceColors() = ListItemDefaults.segmentedColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer
)

internal fun placeText(design: Design, inBin: Boolean = false): String = when (DesignReuse.place(design, inBin)) {
    DesignPlace.BIN -> "In the bin"
    DesignPlace.IN_STOCK -> "In stock"
    DesignPlace.OUT_OF_STOCK -> "Out of stock"
    DesignPlace.ARCHIVED -> "Archived"
}
// #endregion
