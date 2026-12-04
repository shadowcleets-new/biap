/**
 * @file WhoCanSeeSheet.kt
 * @description "Who can see this" for one design: Nobody, All my buyers, or chosen buyers.
 *   Only Owner, Admin and Manager reach it. Buyers only ever get the name, category, sizes
 *   and photos.
 */
package com.sc.biap.ui.buyers

// #region Imports
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.sc.biap.data.Design
import com.sc.biap.data.company.ShopCatalogue
import com.sc.biap.data.company.Visibility
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.bodyMediumStrong
import kotlinx.coroutines.launch
// #endregion

private enum class Choice(val label: String) { NOBODY("Nobody"), ALL("All my buyers"), CHOSEN("Chosen buyers") }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
    // Expanded only, as the Catalogue PDF sheet: Save must never sit below the fold.
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Who can see this", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Buyers see the name, category, sizes and photos. Never prices, stock or karigars.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Choice.entries.forEach { c ->
                Row(
                    Modifier.fillMaxWidth().selectable(selected = choice == c, role = Role.RadioButton, onClick = { choice = c }),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = choice == c, onClick = null)
                    Text(c.label, style = MaterialTheme.typography.bodyMediumStrong)
                }
            }
            if (choice == Choice.CHOSEN) {
                if (active.isEmpty()) {
                    Text("You have no buyers yet. Invite a shop from Team Access, then Buyers.", style = MaterialTheme.typography.bodySmall)
                }
                // Bounded, so Save stays on screen with many buyers.
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(active, key = { it.cid }) { b ->
                        Row(
                            Modifier.fillMaxWidth().padding(start = AtelierSpacing.Base)
                                .toggleable(value = b.cid in chosen, role = Role.Checkbox, onValueChange = { on -> chosen = if (on) chosen + b.cid else chosen - b.cid }),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = b.cid in chosen, onCheckedChange = null)
                            Text(b.name, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            Button(
                shapes = ButtonDefaults.shapes(),
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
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
            ) { Text(if (busy) "Saving..." else "Save") }
        }
    }
}
