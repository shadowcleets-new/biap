/**
 * @file CatalogueExportSheet.kt
 * @description The Catalogue PDF sheet: prices and stock counts on or off, and which designs go in.
 */
package com.sc.biap.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sc.biap.data.Design
import com.sc.biap.ui.components.ShareOptionSwitches
import com.sc.biap.ui.components.rememberShareOptionsState
import com.sc.biap.util.DesignShare
import com.sc.biap.util.ShareOptions

/**
 * Everything a catalogue export asks, in one place: prices, stock counts, and which designs
 * go in. Every design starts ticked, so the common case is still one tap on Share.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CatalogueExportSheet(
    designs: List<Design>,
    onShare: (ShareOptions, List<Design>) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    val options = rememberShareOptionsState()
    var picked by rememberSaveable { mutableStateOf(designs.map { it.id }.toSet()) }
    val count = designs.count { it.id in picked }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Catalogue PDF", style = MaterialTheme.typography.headlineSmall)
            ShareOptionSwitches(options)
            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Designs · $count of ${designs.size}",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { picked = designs.map { it.id }.toSet() }) { Text("All") }
                TextButton(onClick = { picked = emptySet() }) { Text("None") }
            }

            // Bounded, so the Share button below always stays on screen.
            LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                items(designs, key = { it.id }) { design ->
                    val on = design.id in picked
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(value = on, role = Role.Checkbox) {
                                picked = if (it) picked + design.id else picked - design.id
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // The thumbnail fills whatever it is given; the box gives it 48 x 60.
                        Box(
                            modifier = Modifier
                                .size(width = 48.dp, height = 60.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) { DesignThumbnail(design, 48.dp) }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                design.name,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                DesignShare.sizesInStock(design),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        // The row toggles; the box only shows the state.
                        Checkbox(checked = on, onCheckedChange = null)
                    }
                }
            }

            Button(
                onClick = { onShare(options.commit(), designs.filter { it.id in picked }) },
                enabled = count > 0,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            ) {
                Text(if (count == 0) "Pick at least one design" else "Share $count design${if (count == 1) "" else "s"}")
            }
        }
    }
}
