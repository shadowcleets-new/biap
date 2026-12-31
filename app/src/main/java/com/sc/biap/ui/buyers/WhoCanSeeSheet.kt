/**
 * @file WhoCanSeeSheet.kt
 * @description "Who can see this" for one design: Nobody, All your buyers, or chosen buyers.
 *   Only Owner, Admin and Manager reach it. Buyers only ever get the name, category, sizes
 *   and photos.
 */
package com.sc.biap.ui.buyers

// #region Imports
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.sc.biap.data.Design
import com.sc.biap.data.company.ShopCatalogue
import com.sc.biap.data.company.Visibility
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.SectionHeader
import com.sc.biap.ui.settings.namesText
import kotlinx.coroutines.launch
// #endregion

private enum class Choice(val label: String) { NOBODY("Nobody"), ALL("All your buyers"), CHOSEN("Chosen buyers") }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WhoCanSeeSheet(design: Design, current: Visibility, buyers: List<ShopCatalogue.Buyer>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = if (current.allBuyers) {
        Choice.ALL
    } else if (current.chosen.isEmpty()) {
        Choice.NOBODY
    } else {
        Choice.CHOSEN
    }
    var choice by rememberSaveable { mutableStateOf(saved) }
    var chosen by rememberSaveable { mutableStateOf(current.chosen.toSet()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var hiding by rememberSaveable { mutableStateOf(false) }
    val active = buyers.filter { it.active }
    val seenBy = active.filter { it.cid in current.chosen }.map { it.name }

    fun save() {
        busy = true
        val v = when (choice) {
            Choice.NOBODY -> Visibility.NOBODY
            Choice.ALL -> Visibility(true, emptySet())
            Choice.CHOSEN -> Visibility(false, chosen)
        }
        scope.launch {
            error = ShopCatalogue.setVisibility(context, design, v).orEmpty()
            busy = false
            if (error.isEmpty()) onDismiss()
        }
    }

    val changed = choice != saved || (choice == Choice.CHOSEN && chosen != current.chosen)
    AtelierSheet(onDismiss, scrollable = false, openFully = true, busy = busy, dirty = changed) {
        Text("Who can see this", style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.semantics { heading() })
        Text(
            "Buyers see the name, category, sizes and photos. Never prices, stock or karigars",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            when {
                current.allBuyers -> "All your buyers see it now"
                seenBy.isEmpty() -> "No buyer sees it now"
                else -> "Seen now by ${namesText(seenBy)}"
            },
            style = MaterialTheme.typography.bodyMedium
        )
        val rowColors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest)
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            itemsIndexed(Choice.entries) { i, c ->
                SegmentedListItem(
                    selected = choice == c,
                    onClick = { choice = c },
                    shapes = ListItemDefaults.segmentedShapes(i, Choice.entries.size),
                    colors = rowColors,
                    leadingContent = { RadioButton(selected = choice == c, onClick = null) }
                ) { Text(c.label, style = MaterialTheme.typography.titleMediumEmphasized) }
            }
            if (choice == Choice.CHOSEN) {
                if (active.isEmpty()) {
                    item {
                        Text(
                            "You have no buyers yet. Invite a shop from Team access, then Buyers.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(AtelierSpacing.Base)
                        )
                    }
                } else {
                    item { SectionHeader("Buyers") }
                }
                itemsIndexed(active, key = { _, it -> it.cid }) { i, b ->
                    SegmentedListItem(
                        checked = b.cid in chosen,
                        onCheckedChange = { on -> chosen = if (on) chosen + b.cid else chosen - b.cid },
                        shapes = ListItemDefaults.segmentedShapes(i, active.size),
                        colors = rowColors,
                        trailingContent = { Checkbox(checked = b.cid in chosen, onCheckedChange = null) }
                    ) { Text(b.name, style = MaterialTheme.typography.titleMediumEmphasized) }
                }
            }
        }
        AuthErrorLine(error)
        AuthPrimaryAction(
            label = "Save",
            loadingLabel = "Saving…",
            isLoading = busy,
            enabled = true,
            onClick = { if (choice == Choice.CHOSEN && active.none { it.cid in chosen }) hiding = true else save() }
        )
    }
    if (hiding) {
        DangerDialog(
            title = "Hide this from every buyer?",
            body = "You have not ticked any buyer, so no buyer will see ${design.name}. You can choose buyers again later.",
            verb = "Hide",
            onDismiss = { hiding = false },
            onConfirm = {
                hiding = false
                save()
            }
        )
    }
}
