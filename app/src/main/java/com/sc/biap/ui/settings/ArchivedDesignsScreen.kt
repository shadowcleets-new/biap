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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.ui.main.DesignThumbnail
import java.text.SimpleDateFormat
import java.util.Date
import kotlinx.coroutines.launch
// #endregion

// #region 2. Main export
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchivedDesignsScreen(
    onBack: () -> Unit,
    onOpenDesign: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val repository = remember { DefaultDataRepository.getInstance(context) }
    val data by repository.biData.collectAsStateWithLifecycle()
    val archived = remember(data.designs) {
        data.designs.filter { it.isArchived }.sortedByDescending { it.archivedAt }
    }
    val canRestore = com.sc.biap.ui.editsCatalogue()
    val snackbars = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbars) },
        topBar = {
            TopAppBar(
                title = { Text("Archived designs") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        if (archived.isEmpty()) {
            Empty(Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    "${archived.size} archived. They are out of the catalogue, widgets and orders until restored.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }
            items(archived, key = { it.id }) { design ->
                ArchivedRow(
                    design = design,
                    canRestore = canRestore,
                    onOpen = { onOpenDesign(design.id) },
                    onRestore = {
                        repository.setDesignArchived(design.id, false)
                        scope.launch { snackbars.showSnackbar("${design.name} is back in the catalogue.") }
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
private fun ArchivedRow(design: Design, canRestore: Boolean, onOpen: () -> Unit, onRestore: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainerHigh)
            .clickable(onClickLabel = "Open ${design.name}", onClick = onOpen)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(scheme.surfaceContainerHighest)) {
            DesignThumbnail(design, 56.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(
                design.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                listOfNotNull(
                    design.category.takeIf { it.isNotBlank() },
                    if (design.archivedAt > 0) "Archived " + SimpleDateFormat("d MMM yyyy", androidx.compose.ui.platform.LocalConfiguration.current.locales[0]).format(Date(design.archivedAt)) else null
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
        if (canRestore) {
            FilledTonalButton(onClick = onRestore, shapes = ButtonDefaults.shapes()) { Text("Restore") }
        }
    }
}

@Composable
private fun Empty(modifier: Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Archive, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp))
        Text(
            "Nothing archived",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 12.dp)
        )
        Text(
            "Designs you archive from a design's menu appear here, ready to restore.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
// #endregion
