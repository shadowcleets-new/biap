/**
 * @file AtelierSheet.kt
 * @description The one bottom sheet wrapper and the one section header.
 */
package com.sc.biap.ui.components

// #region Imports
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.sc.biap.theme.AtelierSpacing
import kotlinx.coroutines.launch
// #endregion

// #region Sheet and header
/** Opens fully, scrolls (unless [scrollable] is off, for content with its own long list), and leaves the navigation bar and keyboard insets to [ModalBottomSheet]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AtelierSheet(
    onDismiss: () -> Unit,
    scrollable: Boolean = true,
    /** While a save is running the sheet comes back up, so its result is not lost. */
    busy: Boolean = false,
    /** Something typed or ticked would be lost, so closing by swipe, scrim or Back asks first. */
    dirty: Boolean = false,
    /** For pinned buttons: at half height the bottom of a full-height layout is off screen. */
    openFully: Boolean = false,
    /** What closing a [dirty] sheet loses, in words. */
    discardText: String = "What you have typed and changed here is lost",
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        // Half height first, then pulled up: the Material modal sheet.
        enabledValues = setOfNotNull(SheetValue.Hidden, SheetValue.PartiallyExpanded.takeUnless { openFully }, SheetValue.Expanded)
    )
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = {
            if (busy || dirty) {
                scope.launch { sheetState.show() }
                asking = !busy
            } else {
                onDismiss()
            }
        },
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = AtelierSpacing.Large)
                .padding(bottom = AtelierSpacing.Base),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
            content = content
        )
    }
    if (asking) {
        DangerDialog(
            title = "Discard changes?",
            body = discardText,
            verb = "Discard",
            dismissLabel = "Keep editing",
            onDismiss = { asking = false },
            onConfirm = {
                asking = false
                onDismiss()
            }
        )
    }
}

/** A sentence-case section title, announced as a heading. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        style = MaterialTheme.typography.labelLargeEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .padding(start = AtelierSpacing.Base, top = AtelierSpacing.Large, bottom = AtelierSpacing.Compact)
            .semantics { heading() }
    )
}
// #endregion
