/**
 * @file ArchivedDesignsScreen.kt
 * @description Settings › Archived designs: every design taken out of the catalogue, with a
 * one-tap way back. Tapping a row opens the design itself, where it can also be restored or
 * deleted for good.
 *
 * Restoring is a catalogue change, so the Restore button is only for those who change the
 * catalogue (Owner, Admin, Manager, Staff); Accountant and Viewer can look.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. MAIN EXPORT
 * 3. PIECES
 */
package com.sc.biap.ui.settings

// #region 1. Imports
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.components.DesignRow
import com.sc.biap.ui.components.EmptyState
import com.sc.biap.ui.components.LoadingState
import com.sc.biap.ui.components.ScreenScaffold
import com.sc.biap.ui.components.itemMotion
import com.sc.biap.util.dateText
import kotlinx.coroutines.launch
// #endregion

// #region 2. Main export
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ArchivedDesignsScreen(
    onBack: () -> Unit,
    onOpenDesign: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val repository = remember { DefaultDataRepository.getInstance(context) }
    val data by repository.biData.collectAsStateWithLifecycle()
    val ready by repository.isDatabaseReady.collectAsStateWithLifecycle()
    val archived = remember(data.designs) {
        data.designs.filter { it.isArchived }.sortedByDescending { it.archivedAt }
    }
    val canRestore = com.sc.biap.ui.editsCatalogue()
    val snackbars = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    ScreenScaffold(
        title = "Archived designs",
        onBack = onBack,
        modifier = modifier,
        subtitle = archived.size.takeIf { it > 0 }?.let { "$it archived" },
        snackbarHost = { SnackbarHost(snackbars) }
    ) { padding ->
        if (!ready) {
            LoadingState(Modifier.fillMaxSize().padding(padding))
            return@ScreenScaffold
        }
        if (archived.isEmpty()) {
            EmptyState(
                Icons.Default.Archive,
                "Nothing archived",
                "Designs you archive from a design's menu appear here, ready to restore",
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
                    "Archived designs are out of Inventory, widgets and orders until restored",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = AtelierSpacing.Compact)
                )
            }
            itemsIndexed(archived, key = { _, it -> it.id }) { i, design ->
                ArchivedRow(
                    modifier = itemMotion(),
                    design = design,
                    index = i,
                    count = archived.size,
                    canRestore = canRestore,
                    onOpen = { onOpenDesign(design.id) },
                    onRestore = {
                        repository.setDesignArchived(design.id, false)
                        scope.launch {
                            val result = snackbars.showSnackbar(
                                "${design.name} is back in Inventory",
                                actionLabel = "Undo",
                                withDismissAction = true,
                                duration = SnackbarDuration.Indefinite
                            )
                            if (result == SnackbarResult.ActionPerformed) repository.setDesignArchived(design.id, true)
                        }
                    }
                )
            }
        }
    }
}
// #endregion

// #region 3. Pieces
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ArchivedRow(
    design: Design,
    index: Int,
    count: Int,
    canRestore: Boolean,
    onOpen: () -> Unit,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val restore: (@Composable () -> Unit)? = if (canRestore) {
        { FilledTonalButton(onClick = onRestore, shapes = ButtonDefaults.shapes()) { Text("Restore") } }
    } else {
        null
    }
    DesignRow(
        design,
        index,
        count,
        modifier = modifier,
        supporting = listOfNotNull(
            design.category.takeIf { it.isNotBlank() },
            if (design.archivedAt > 0) "Archived " + dateText(design.archivedAt) else null
        ).joinToString(" · "),
        onClick = onOpen,
        trailing = restore
    )
}
// #endregion
