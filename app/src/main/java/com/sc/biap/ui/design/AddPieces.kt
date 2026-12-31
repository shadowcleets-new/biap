/**
 * @file AddPieces.kt
 * @description The capture form's furniture: numbered sections, tonal pills, the empty photo slot.
 *
 * [TABLE OF CONTENTS]
 * 1. LOCAL CONSTANTS & CONFIG
 * 2. THE PROGRESS RAIL
 * 3. A FORM SECTION
 * 4. PILLS AND THE EMPTY PHOTO SLOT
 *
 * RHYTHM, NOT A WIZARD:
 *   A wizard would be wrong here. Staff add designs out of order - often photographing
 *   first and pricing days later - so forcing a sequence would fight how the work actually
 *   happens. The form stays one scroll and stops being flat in three ways instead: every
 *   section is numbered and carries its own status, the one being worked on steps up a
 *   surface level, and a rail in the top bar counts what is filled.
 */
package com.sc.biap.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sc.biap.data.GarmentPiece
import com.sc.biap.data.GarmentPieces
import com.sc.biap.theme.AtelierCorners
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.components.isShortWindow

// #region 1. Local constants & config

private val BadgeSize = 28.dp
private val BadgeIconSize = 16.dp
private val RailBar = 6.dp
private val RailStep = 10.dp
private val RailCurrentStep = 22.dp
private val SlotHeight = 132.dp
private val ShortSlotHeight = 64.dp
private val SlotBadgeSize = 64.dp
private val SlotIconSize = 26.dp
private val DashWidth = 1.5.dp
private val DashOn = 6.dp
private val DashOff = 4.dp

// #endregion

// #region 2. The progress rail

/**
 * Five bars for five sections, the current one stretched.
 *
 * Sits beside the only hard requirement (a name), so the rail and the Save button say the
 * same thing in two ways: how much is done, and whether it can be kept.
 */
@Composable
fun StepRail(filled: Int, total: Int = 5, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(filled.toFloat(), 0f..total.toFloat(), (total - 1).coerceAtLeast(0))
        },
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(total) { index ->
            val done = index < filled
            Box(
                modifier = Modifier
                    .width(if (index == filled - 1) RailCurrentStep else RailStep)
                    .height(RailBar)
                    .clip(CircleShape)
                    .background(if (done) scheme.primary else scheme.outline)
            )
        }
    }
}

// #endregion

// #region 3. A form section

/**
 * One numbered section of the form.
 *
 * The badge carries three states at once: a number while untouched, tertiaryContainer while
 * required and unmet, and a filled primary check once satisfied. [status] on the right says
 * the same thing in words - "0 of 5", "Required", "3 on" - so the section can be read
 * without opening it.
 */
@Composable
fun FormSection(
    number: Int,
    title: String,
    status: String,
    modifier: Modifier = Modifier,
    required: Boolean = false,
    done: Boolean = false,
    active: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val badgeContainer = when {
        done -> scheme.primary
        required -> scheme.tertiaryContainer
        else -> scheme.surfaceContainerHighest
    }
    val badgeContent = when {
        done -> scheme.onPrimary
        required -> scheme.onTertiaryContainer
        else -> scheme.onSurfaceVariant
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(AtelierShapes.CornerLarge)
            // Elevation encodes attention: the section being worked on steps up one level.
            // An outline would have said the same thing in the one vocabulary this app
            // reserves for empty and out-of-stock.
            .background(if (active) scheme.surfaceContainerHigh else scheme.surfaceContainer)
            .padding(AtelierSpacing.Base),
        verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(BadgeSize)
                    .clip(CircleShape)
                    .background(badgeContainer),
                contentAlignment = Alignment.Center
            ) {
                if (done) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        tint = badgeContent,
                        modifier = Modifier.size(BadgeIconSize)
                    )
                } else {
                    Text(
                        number.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = badgeContent
                    )
                }
            }
            Spacer(Modifier.width(AtelierSpacing.Cozy))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = scheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() }
            )
            Text(
                text = status,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant
            )
        }
        content()
    }
}

// #endregion

// #region 4. The empty photo slot

/**
 * The empty photo slot, and the one place a dashed edge is correct.
 *
 * Dashed 1.5dp outline means "nothing here yet" throughout this app - it is the same
 * mark an out-of-stock size cell wears. Saying it here and nowhere else in the form is what
 * keeps it meaning something.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EmptyPhotoSlot(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val outline = scheme.outline
    val short = isShortWindow()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (short) ShortSlotHeight else SlotHeight)
            .clip(AtelierShapes.CornerLarge)
            .drawBehind {
                drawRoundRect(
                    color = outline,
                    cornerRadius = CornerRadius(AtelierCorners.Large.toPx()),
                    style = Stroke(
                        width = DashWidth.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(DashOn.toPx(), DashOff.toPx()))
                    )
                )
            }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(AtelierSpacing.Base),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Only the words on a phone on its side, so the name field is in sight too.
        if (!short) {
            Box(
                modifier = Modifier
                    .size(SlotBadgeSize)
                    .clip(MaterialShapes.Flower.toShape())
                    .background(scheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(SlotIconSize)
                )
            }
            Spacer(Modifier.height(AtelierSpacing.Compact))
        }
        Text(
            "Add photos",
            style = MaterialTheme.typography.bodyMediumEmphasized,
            color = scheme.onSurface
        )
        Text(
            "First photo becomes the cover",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
    }
}

// #endregion

/**
 * Which garments the design has. Switching one off hides its tab and drops its fields on
 * save; the last piece stays on, since a design is at least one garment.
 */
@Composable
internal fun GarmentPiecesRow(
    fields: Map<String, String>,
    onToggle: (GarmentPiece, Boolean) -> Unit
) {
    val present = GarmentPieces.present(fields)
    FlowRow(
        itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
    ) {
        Text(
            "This design has",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        GarmentPiece.entries.forEach { piece ->
            val on = piece in present
            FilterChip(
                selected = on,
                onClick = { onToggle(piece, !on) },
                enabled = !on || present.size > 1,
                label = { Text(piece.label) },
                leadingIcon = if (on) {
                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                } else {
                    null
                },
                border = FilterChipDefaults.filterChipBorder(
                    enabled = !on || present.size > 1,
                    selected = on,
                    borderColor = MaterialTheme.colorScheme.outline
                ),
                modifier = Modifier.minimumInteractiveComponentSize()
            )
        }
    }
}
