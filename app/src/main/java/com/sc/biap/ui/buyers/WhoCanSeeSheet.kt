/**
 * @file WhoCanSeeSheet.kt
 * @description "Who can see this" for one design: Nobody, All my buyers, or chosen buyers.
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
import com.sc.biap.ui.components.SectionHeader
import kotlinx.coroutines.launch
// #endregion

private enum class Choice(val label: String) { NOBODY("Nobody"), ALL("All my buyers"), CHOSEN("Chosen buyers") }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WhoCanSeeSheet(design: Design, current: Visibility, buyers: List<ShopCatalogue.Buyer>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var choice by remember {
        mutableStateOf(
            if (current.allBuyers) {
                Choice.ALL
            } else if (current.chosen.isEmpty()) {
                Choice.NOBODY
            } else {
                Choice.CHOSEN
            }
        )
    }
    var chosen by remember { mutableStateOf(current.chosen) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val active = buyers.filter { it.active }

    AtelierSheet(onDismiss, scrollable = false, busy = busy) {
        Text("Who can see this", style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.semantics { heading() })
        Text(
            "Buyers see the name, category, sizes and photos. Never prices, stock or karigars",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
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
            onClick = {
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
        )
    }
}
