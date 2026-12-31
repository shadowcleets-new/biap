/**
 * @file CatalogueExportSheet.kt
 * @description The Catalogue PDF sheet: prices and stock counts on or off, and which designs go in.
 */
package com.sc.biap.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.sc.biap.data.Design
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.DesignRow
import com.sc.biap.ui.components.ShareOptionSwitches
import com.sc.biap.ui.components.isTight
import com.sc.biap.ui.components.itemMotion
import com.sc.biap.ui.components.rememberShareOptionsState
import com.sc.biap.util.DesignShare
import com.sc.biap.util.ShareOptions

/**
 * Everything a catalogue export asks, in one place: prices, stock counts, and which designs
 * go in. Every design starts ticked, so the common case is still one tap on Share.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CatalogueExportSheet(
    designs: List<Design>,
    onShare: (ShareOptions, List<Design>) -> Unit,
    onDismiss: () -> Unit
) {
    val options = rememberShareOptionsState()
    var picked by rememberSaveable { mutableStateOf(designs.map { it.id }.toSet()) }
    val count = designs.count { it.id in picked }

    val tight = isTight()
    val top = @Composable {
        Text("Catalogue PDF", style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.semantics { heading() })
        ShareOptionSwitches(options)
        HorizontalDivider()

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Designs · $count of ${designs.size}",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            TextButton(shapes = ButtonDefaults.shapes(), onClick = { picked = designs.map { it.id }.toSet() }) { Text("All") }
            TextButton(shapes = ButtonDefaults.shapes(), onClick = { picked = emptySet() }) { Text("None") }
        }
    }

    // Not scrollable as a whole: the design list scrolls and the Share button stays put. With no
    // height to spare the title and switches scroll with the designs, or no design would show.
    AtelierSheet(onDismiss = onDismiss, scrollable = false, openFully = true) {
        if (!tight) top()

        // Takes what is left, so the Share button below always stays on screen.
        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            if (tight) item(key = "top") { Column { top() } }
            itemsIndexed(designs, key = { _, it -> it.id }) { i, design ->
                DesignRow(
                    design,
                    i,
                    designs.size,
                    modifier = itemMotion(),
                    supporting = DesignShare.sizesInStock(design),
                    checked = design.id in picked,
                    onCheckedChange = { picked = if (it) picked + design.id else picked - design.id },
                    container = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            }
        }

        AuthPrimaryAction(
            label = if (count == 0) "Pick at least one design" else "Share $count design${if (count == 1) "" else "s"}",
            loadingLabel = "Sharing…",
            isLoading = false,
            enabled = count > 0,
            onClick = { onShare(options.commit(), designs.filter { it.id in picked }) }
        )
    }
}
