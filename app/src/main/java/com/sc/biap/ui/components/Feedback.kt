/**
 * @file Feedback.kt
 * @description Shared pieces for what follows an action: the Undo snackbar, the failed-save
 *   dialog, the single-choice rows and list item motion.
 */
package com.sc.biap.ui.components

// #region Imports
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import com.sc.biap.ui.PerformanceProfile
import com.sc.biap.ui.rememberPerformanceProfile
// #endregion

// #region Feedback
/** Stays until answered. A newer one replaces it. */
suspend fun SnackbarHostState.showUndo(message: String, onUndo: () -> Unit) {
    currentSnackbarData?.dismiss()
    val result = showSnackbar(message, actionLabel = "Undo", withDismissAction = true, duration = SnackbarDuration.Indefinite)
    if (result == SnackbarResult.ActionPerformed) onUndo()
}

/** A save that failed. The form behind it stays open with what was typed. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SaveFailedDialog(message: String, onDismiss: () -> Unit, title: String = "Not saved") {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) { Text("OK") } }
    )
}
// #endregion

// #region Choices and motion

/** One choice out of a few, as selectable rows. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChoiceList(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    display: (String) -> String = { it },
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh
) {
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        options.forEachIndexed { i, option ->
            SegmentedListItem(
                selected = option == selected,
                onClick = { onSelect(option) },
                shapes = ListItemDefaults.segmentedShapes(i, options.size),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = container,
                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer
                ),
                // Told by more than the row's colour.
                trailingContent = { RadioButton(selected = option == selected, onClick = null) }
            ) { Text(display(option), style = MaterialTheme.typography.titleMediumEmphasized) }
        }
    }
}

/** How a keyed row moves when the list changes; still on a low-power phone. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LazyItemScope.itemMotion(): Modifier {
    if (rememberPerformanceProfile() != PerformanceProfile.HIGH_FIDELITY) return Modifier
    val motion = MaterialTheme.motionScheme
    return Modifier.animateItem(
        fadeInSpec = motion.defaultEffectsSpec(),
        placementSpec = motion.defaultSpatialSpec<IntOffset>(),
        fadeOutSpec = motion.fastEffectsSpec()
    )
}
// #endregion
