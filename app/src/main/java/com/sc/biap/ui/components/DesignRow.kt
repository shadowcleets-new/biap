/**
 * @file DesignRow.kt
 * @description The one photo-led design row for lists and pickers: archived, pickers, export
 *   and find by photo.
 */
package com.sc.biap.ui.components

// #region Imports
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sc.biap.data.Design
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.ui.main.DesignThumbnail
// #endregion

private val RowThumbSize = 56.dp

// #region Row

/**
 * [checked] makes it a multi-choice row and [selected] one of a single choice (with [onClick]);
 * otherwise [onClick] makes it a button, or it just shows.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DesignRow(
    design: Design,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    onClick: (() -> Unit)? = null,
    checked: Boolean? = null,
    selected: Boolean? = null,
    onCheckedChange: (Boolean) -> Unit = {},
    trailing: (@Composable () -> Unit)? = null,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh
) {
    val shapes = ListItemDefaults.segmentedShapes(index, count)
    val colors = ListItemDefaults.segmentedColors(
        containerColor = container,
        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer
    )
    val thumbnail: @Composable () -> Unit = {
        Box(
            Modifier.size(RowThumbSize).clip(AtelierShapes.CornerSmall).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) { DesignThumbnail(design, RowThumbSize) }
    }
    val sub: (@Composable () -> Unit)? = if (supporting.isNullOrBlank()) null else ({ Text(supporting, maxLines = 2, overflow = TextOverflow.Ellipsis) })
    val name: @Composable () -> Unit = {
        Text(design.name, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    when {
        checked != null -> SegmentedListItem(
            checked = checked,
            onCheckedChange = onCheckedChange,
            shapes = shapes,
            modifier = modifier,
            colors = colors,
            leadingContent = thumbnail,
            supportingContent = sub,
            // The row toggles; the box only shows the state.
            trailingContent = { Checkbox(checked = checked, onCheckedChange = null) },
            content = name
        )

        selected != null -> SegmentedListItem(
            selected = selected,
            onClick = { onClick?.invoke() },
            shapes = shapes,
            modifier = modifier,
            colors = colors,
            leadingContent = thumbnail,
            supportingContent = sub,
            // Told by more than the row's colour.
            trailingContent = { RadioButton(selected = selected, onClick = null) },
            content = name
        )

        onClick != null -> SegmentedListItem(
            onClick = onClick,
            shapes = shapes,
            modifier = modifier,
            colors = colors,
            leadingContent = thumbnail,
            supportingContent = sub,
            trailingContent = trailing,
            content = name
        )

        else -> SegmentedListItem(
            shapes = shapes,
            modifier = modifier,
            colors = colors,
            leadingContent = thumbnail,
            supportingContent = sub,
            trailingContent = trailing,
            content = name
        )
    }
}
// #endregion
