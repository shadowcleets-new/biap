/**
 * @file DetailPieces.kt
 * @description The parts of the design record: the size matrix, the karigars, the attributes.
 *
 * [TABLE OF CONTENTS]
 * 1. LOCAL CONSTANTS & CONFIG
 * 2. THE SIZE CELL
 * 3. THE MATRIX
 * 4. PILLS, BANNERS & THE NO-PHOTO BLOCK
 * 5. KARIGARS
 * 6. ATTRIBUTES
 *
 * THE MATRIX IS ALWAYS WHOLE, AND THAT IS THE POINT:
 *   This screen used to show one size at a time behind a row of chips, which made it thinner
 *   than the list it was opened from - the catalogue row already showed every size at once.
 *   The row shows the matrix as a compact horizontal band because a row has no more space;
 *   here there is a whole page, so the same matrix runs vertically with everything the band
 *   had to leave out.
 *
 * EVERY ROW IS THE SAME HEIGHT AND THE RUPEES SHARE ONE RIGHT EDGE:
 *   That is what lets the price column be read straight down, which is what makes per-size
 *   pricing legible as a ledger rather than five isolated facts.
 */
package com.sc.biap.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sc.biap.data.Design
import com.sc.biap.data.SizeInventory
import com.sc.biap.data.StockState
import com.sc.biap.data.state
import com.sc.biap.data.stats
import com.sc.biap.theme.AtelierCorners
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.BiapMark
import com.sc.biap.ui.auth.AuthBackButton
import com.sc.biap.ui.components.MenuPopup
import com.sc.biap.ui.components.SectionHeader
import com.sc.biap.ui.components.SmallAction
import com.sc.biap.ui.components.isShortWindow
import com.sc.biap.ui.main.rupees
import com.sc.biap.ui.main.sizesLow
import com.sc.biap.ui.main.sizesOut
import com.sc.biap.util.SizeUtils

// #region 1. Local constants & config

private val CellSize = 46.dp
private val AttributeLabelWidth = 80.dp
private val KarigarAvatar = 32.dp
private val KarigarMarkSize = 16.dp
private val PillMinHeight = 32.dp
private val PillStroke = 1.5.dp
private val DashOn = 4.dp
private val DashOff = 3.dp
private val SelectedStroke = 2.dp
private val BannerBadge = 44.dp
private val NoPhotoMinHeight = 200.dp
private val NoPhotoBadge = 96.dp
private val NoPhotoMark = 40.dp
private val BannerIcon = 20.dp

// #endregion

// #region 2. The size cell

/**
 * The catalogue's own cell, at the catalogue's own encoding.
 *
 * Deliberately identical to the one in a catalogue row: fill for healthy against low, a
 * radius that tightens as stock falls, and a dashed edge when there is none. A manager learns
 * that shape in the list, and it has to mean the same thing here or it teaches them twice.
 */
@Composable
fun DetailSizeCell(inventory: SizeInventory, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val state = inventory.state()
    val outline = scheme.outline

    val container = when (state) {
        StockState.HEALTHY -> scheme.secondaryContainer
        StockState.LOW -> scheme.tertiaryContainer
        StockState.OUT -> Color.Transparent
    }
    val content = when (state) {
        StockState.HEALTHY -> scheme.onSecondaryContainer
        StockState.LOW -> scheme.onTertiaryContainer
        StockState.OUT -> scheme.onSurfaceVariant
    }
    val low = state == StockState.LOW
    val shape = if (low) AtelierShapes.CornerSmall else AtelierShapes.CornerMedium

    Column(
        modifier = modifier
            .widthIn(min = CellSize)
            .heightIn(min = CellSize)
            .clip(shape)
            .background(container)
            .then(
                if (state == StockState.OUT) {
                    Modifier.drawBehind {
                        drawRoundRect(
                            color = outline,
                            cornerRadius = CornerRadius(AtelierCorners.Medium.toPx()),
                            style = Stroke(
                                width = PillStroke.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(DashOn.toPx(), DashOff.toPx()))
                            )
                        )
                    }
                } else {
                    Modifier
                }
            )
            .padding(AtelierSpacing.Micro),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = SizeUtils.label(inventory.size.uppercase()),
            style = MaterialTheme.typography.labelSmall,
            color = content,
            maxLines = 1
        )
        Text(
            text = inventory.stock.toString(),
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = content,
            maxLines = 1
        )
    }
}

// #endregion

/**
 * The record's own bar: back, and the two things you can do to a design.
 *
 * Circular tonal buttons rather than bare icons, matching the catalogue header - the sync
 * and avatar controls there are the same 44dp circles, and this screen is one tap away.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReadingTopBar(
    archived: Boolean,
    /** Owner, Admin, Manager, Staff: everything below. */
    canEditDetails: Boolean = true,
    /** The Accountant: Edit opens prices only. */
    canEditPrices: Boolean = true,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
    onResetStock: () -> Unit = {},
    onDuplicate: () -> Unit = {},
    scrollBehavior: TopAppBarScrollBehavior? = null
) {
    val scheme = MaterialTheme.colorScheme
    val title: @Composable () -> Unit = { Text(if (archived) "Archived design" else "Design") }
    val back: @Composable () -> Unit = { AuthBackButton(onBack) }
    val actions: @Composable RowScope.() -> Unit = {
        if (!canEditDetails) {
            // Accountant: prices only. Viewer: nothing to change.
            if (canEditPrices && !archived) BarAction(Icons.Default.Edit, "Edit prices", onEdit)
        } else if (archived) {
            // Restore reads as a label rather than an icon: it is the way back out of a state
            // somebody may not have meant to enter, and an unlabelled glyph would not say so.
            FilledTonalButton(onClick = onRestore, shapes = ButtonDefaults.shapes()) { Text("Restore") }
            MoreMenu { close ->
                DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, 1)) {
                    MoveToBinItem(0, 1) {
                        close()
                        onDelete()
                    }
                }
            }
        } else {
            // Edit is the everyday action, so it stays one tap away. The rest live in a menu
            // with words: as bare icons, reset-all-stock (a circular arrow) read as "refresh".
            BarAction(Icons.Default.Edit, "Edit design", onEdit)
            MoreMenu { close ->
                DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, 2)) {
                    DropdownMenuItem(
                        text = { Text("Duplicate as a new colour") },
                        shape = MenuDefaults.itemShape(0, 3).shape,
                        leadingIcon = { MenuIcon(Icons.Default.ContentCopy) },
                        onClick = {
                            close()
                            onDuplicate()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Archive") },
                        shape = MenuDefaults.itemShape(1, 3).shape,
                        leadingIcon = { MenuIcon(Icons.Default.Archive) },
                        onClick = {
                            close()
                            onArchive()
                        }
                    )
                    MoveToBinItem(2, 3) {
                        close()
                        onDelete()
                    }
                }
                Spacer(Modifier.height(MenuDefaults.GroupSpacing))
                DropdownMenuGroup(shapes = MenuDefaults.groupShape(1, 2)) {
                    DropdownMenuItem(
                        text = { Text("Reset all stock to 0") },
                        shape = MenuDefaults.itemShape(0, 1).shape,
                        leadingIcon = { MenuIcon(Icons.Default.RestartAlt) },
                        colors = MenuDefaults.itemColors(textColor = scheme.error, leadingIconColor = scheme.error),
                        onClick = {
                            close()
                            onResetStock()
                        }
                    )
                }
            }
        }
    }
    if (isShortWindow()) {
        // A phone on its side: the large title would leave no room for the design under it.
        TopAppBar(title = title, navigationIcon = back, actions = actions, scrollBehavior = scrollBehavior)
    } else {
        LargeFlexibleTopAppBar(title = title, navigationIcon = back, actions = actions, scrollBehavior = scrollBehavior)
    }
}

/** The three-dot button and its menu; [content] gets what closes it. */
@Composable
private fun MoreMenu(content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    Box {
        var open by remember { mutableStateOf(false) }
        BarAction(Icons.Default.MoreVert, "More actions", { open = true })
        MenuPopup(expanded = open, onDismiss = { open = false }) { content { open = false } }
    }
}

/** Reversible for 30 days, so not in the error colour. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MoveToBinItem(index: Int, count: Int, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text("Move to bin") },
        shape = MenuDefaults.itemShape(index, count).shape,
        leadingIcon = { MenuIcon(Icons.Default.Delete) },
        onClick = onClick
    )
}

@Composable
private fun MenuIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(MenuDefaults.LeadingIconSize))
}

/**
 * The editing bar. Filled, loud, and carrying the only saturated element on the screen.
 *
 * Editing happens in place on the same screen, which risks ambiguity about which mode you
 * are in - so the signal is deliberately unmissable rather than tasteful. Back becomes
 * discard for the same reason: leaving is not saving.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EditingTopBar(name: String, dirty: Boolean, onDiscard: () -> Unit, onSave: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    TopAppBar(
        title = { Text("Editing") },
        subtitle = {
            Text(if (dirty) "Unsaved changes · $name" else name, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        navigationIcon = {
            IconButton(onClick = onDiscard) { Icon(Icons.Default.Close, contentDescription = "Discard changes") }
        },
        actions = {
            // Always on: with something missing it says what, instead of a grey button saying nothing.
            Button(onClick = onSave, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(end = AtelierSpacing.Compact)) {
                Text("Save")
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = scheme.primaryContainer,
            titleContentColor = scheme.onPrimaryContainer,
            subtitleContentColor = scheme.onPrimaryContainer,
            navigationIconContentColor = scheme.onPrimaryContainer
        )
    )
}

@Composable
private fun BarAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    IconButton(onClick = onClick) { Icon(icon, contentDescription = description, tint = tint) }
}

/** The shared section header, under the name the detail screen calls it by. */
@Composable
fun SectionHeading(text: String, modifier: Modifier = Modifier) {
    SectionHeader(text, modifier)
}

// #endregion

// #region 3. The matrix

/**
 * The totals above the matrix: units on the left, money on the right.
 *
 * Sizes with no price are said once, by [UnpricedBanner] and the row itself, not here as well.
 */
@Composable
fun MatrixHeader(design: Design, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val stats = design.stats()
    val sizes = design.sizeInventories.size

    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = AtelierSpacing.Micro),
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
        verticalAlignment = Alignment.Bottom
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stats.units.toString(),
                style = MaterialTheme.typography.displaySmallEmphasized,
                color = scheme.onSurface
            )
            Text(
                text = "${if (stats.units == 1) "piece" else "pieces"} across $sizes ${if (sizes == 1) "size" else "sizes"}",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            if (com.sc.biap.ui.seesPrices()) {
                Text(
                    text = when {
                        stats.minPrice == null -> "No price yet"
                        stats.minPrice == stats.maxPrice -> rupees(stats.minPrice)
                        else -> "${rupees(stats.minPrice)} – ${rupees(stats.maxPrice!!)}"
                    },
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = scheme.onSurface
                )
            }
            Text(
                text = when {
                    sizes == 0 -> "No sizes yet"
                    stats.outSizes > 0 && stats.lowSizes > 0 -> "${sizesOut(stats.outSizes)} · ${stats.lowSizes} low"
                    stats.outSizes > 0 -> sizesOut(stats.outSizes)
                    stats.lowSizes > 0 -> sizesLow(stats.lowSizes)
                    else -> "All well stocked"
                },
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

/**
 * One size: its cell, what it holds in words, and its price hard right.
 *
 * The price is the only thing on this row that has to align with its neighbours, so it is
 * the only thing given a fixed edge. "Price not set" replaces it entirely rather than
 * rendering a zero - a size added before its price was known is an ordinary state, and ₹0 is
 * a claim nobody made.
 */
@Composable
fun MatrixRow(
    inventory: SizeInventory,
    /** Null on an archived design, where a size opens nothing: the row is then plain. */
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** The size the catalogue was tapped on: outlined, and scrolled to once. */
    focused: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    val state = inventory.state()
    val intoView = remember { BringIntoViewRequester() }
    LaunchedEffect(focused) { if (focused) intoView.bringIntoView() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .bringIntoViewRequester(intoView)
            .clip(AtelierShapes.CornerMedium)
            // Low sits one surface step up rather than gaining a border: the cell beside it
            // is already carrying the state, and an outline would compete with it.
            .background(
                if (state == StockState.LOW) scheme.surfaceContainerHigh else scheme.surfaceContainer
            )
            .then(
                if (focused) Modifier.border(SelectedStroke, scheme.primary, AtelierShapes.CornerMedium) else Modifier
            )
            .then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
            .semantics(mergeDescendants = true) { selected = focused }
            .padding(horizontal = AtelierSpacing.Cozy, vertical = AtelierSpacing.Compact),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
    ) {
        DetailSizeCell(inventory)

        // The cell already says how many, so this says only how that is.
        Text(
            text = when (state) {
                StockState.OUT -> "Out of stock"
                StockState.LOW -> "Running low"
                StockState.HEALTHY -> "Well stocked"
            },
            style = MaterialTheme.typography.bodyMediumEmphasized,
            color = if (state == StockState.OUT) scheme.error else scheme.onSurface,
            modifier = Modifier.weight(1f)
        )

        if (!com.sc.biap.ui.seesPrices()) {
            // No price shown to a role that may not see it - not even "no price".
        } else if (inventory.price > 0L) {
            Text(
                text = rupees(inventory.price),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = scheme.onSurface
            )
        } else {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(scheme.errorContainer)
                    .padding(horizontal = AtelierSpacing.Cozy, vertical = AtelierSpacing.Compact)
            ) {
                Text(
                    text = "Price not set",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onErrorContainer
                )
            }
        }
    }
}

/** Every size, in ladder order, never a subset. */
@Composable
fun SizeMatrix(
    design: Design,
    onSizeClick: ((SizeInventory) -> Unit)?,
    modifier: Modifier = Modifier,
    focusSize: String? = null
) {
    val ordered = SizeUtils.bySize(design.sizeInventories) { it.size }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro)) {
        ordered.forEach { inventory ->
            MatrixRow(
                inventory = inventory,
                onClick = onSizeClick?.let { open -> { open(inventory) } },
                focused = inventory.size.equals(focusSize, ignoreCase = true)
            )
        }
    }
}

// #endregion

// #region 4. Pills, banners and the no-photo block

/** The category pill: the one outlined thing on the screen, because it is a label not a control. */
@Composable
fun OutlinePill(text: String) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .heightIn(min = PillMinHeight)
            .clip(CircleShape)
            .drawBehind {
                drawRoundRect(
                    color = scheme.outlineVariant,
                    cornerRadius = CornerRadius(size.height / 2f),
                    style = Stroke(width = PillStroke.toPx())
                )
            }
            .padding(horizontal = AtelierSpacing.Cozy, vertical = AtelierSpacing.Micro),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
    }
}

/** States that need saying next to the name: sizes out, sizes unpriced. */
@Composable
fun StatePill(text: String) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .heightIn(min = PillMinHeight)
            .clip(CircleShape)
            .background(scheme.errorContainer)
            .padding(horizontal = AtelierSpacing.Cozy, vertical = AtelierSpacing.Micro),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = scheme.onErrorContainer)
    }
}

/**
 * The one saturated moment on the record, and only when a size cannot be quoted.
 *
 * States what it costs rather than scolding: a size with no price cannot be sold or quoted.
 * It never blocks saving - refusing would only push somebody to invent a number.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UnpricedBanner(
    sizes: List<String>,
    modifier: Modifier = Modifier,
    /** Opens the prices to type them; null where they cannot be changed. */
    onSetPrices: (() -> Unit)? = null
) {
    if (sizes.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(AtelierShapes.CornerLarge)
            .background(scheme.error)
            .padding(AtelierSpacing.Base),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
    ) {
        Box(
            modifier = Modifier
                .size(BannerBadge)
                .clip(MaterialShapes.Sunny.toShape())
                .background(scheme.onError.copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                sizes.size.toString(),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = scheme.onError
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (sizes.size == 1) {
                    "Size ${SizeUtils.label(sizes.single())} has no price"
                } else {
                    "${sizes.size} sizes have no price"
                },
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = scheme.onError
            )
            Text(
                text = if (sizes.size == 1) {
                    "It cannot be sold or quoted until a price is set"
                } else {
                    "${sizes.joinToString(", ") { SizeUtils.label(it) }} cannot be sold or quoted until priced"
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onError
            )
            if (onSetPrices != null) {
                Spacer(Modifier.height(AtelierSpacing.Compact))
                FilledTonalButton(onClick = onSetPrices, shapes = ButtonDefaults.shapes()) {
                    Text(if (sizes.size == 1) "Set price" else "Set prices")
                }
            }
        }
    }
}

/** A design nobody has photographed is still a record, so it says so rather than showing a gap. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NoPhotoBlock(canAdd: Boolean, onAdd: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = NoPhotoMinHeight)
            .clip(AtelierShapes.CornerLarge)
            .background(scheme.surfaceContainer)
            .padding(AtelierSpacing.Base),
        verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(NoPhotoBadge)
                .clip(MaterialShapes.Cookie12Sided.toShape())
                .background(scheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            BiapMark(size = NoPhotoMark, color = scheme.onSurfaceVariant, showNodes = false, description = null)
        }
        Text(
            "No photo on this design",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
        if (canAdd) {
            SmallAction("Add photo", onClick = onAdd, icon = Icons.Default.Add)
        }
    }
}

/** Archiving is reversible and the record is intact, so the notice says both. */
@Composable
fun ArchivedBanner(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(AtelierShapes.CornerMedium)
            .background(scheme.surfaceContainerHighest)
            .padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Cozy),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
    ) {
        Icon(
            Icons.Default.Archive,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(BannerIcon)
        )
        Text(
            "Hidden from Inventory and orders. Its stock is kept",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
    }
}

// #endregion

// #region 5. Karigars

/** A karigar chip: their initial, then their name. */
@Composable
fun KarigarChip(name: String, notInWorkshop: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(scheme.surfaceContainerHigh)
            .semantics(mergeDescendants = true) {}
            .padding(start = AtelierSpacing.Compact, end = AtelierSpacing.Base, top = AtelierSpacing.Compact, bottom = AtelierSpacing.Compact),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
    ) {
        Box(
            modifier = Modifier
                .widthIn(min = KarigarAvatar)
                .heightIn(min = KarigarAvatar)
                .clip(CircleShape)
                .background(scheme.tertiaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                // The initial rather than a photograph: the app has never held one, and a
                // generic silhouette would say less than a letter does.
                text = name.trim().firstOrNull()?.uppercase() ?: "?",
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onTertiaryContainer
            )
        }
        Text(
            text = name,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (notInWorkshop) {
            Icon(
                Icons.AutoMirrored.Filled.HelpOutline,
                contentDescription = "Not in Workshop",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(KarigarMarkSize)
            )
        }
    }
}

// #endregion

// #region 6. Attributes

/**
 * Split the custom fields back into the garments they were entered under.
 *
 * The keys carry their garment as a prefix - "Top - Fabric" - which is what lets Fabric
 * exist independently on the top, the bottom and the dupatta. Anything without a known
 * prefix is General, including fields added before the prefixes existed.
 *
 * Blank values are dropped: an empty Fabric row is a field somebody skipped, and printing
 * a dash for every one of them buries the ones that were filled in.
 */
fun groupAttributes(fields: Map<String, String>): List<Pair<String, List<Pair<String, String>>>> {
    val garments = listOf(
        "Top - " to "Top (Kameez)",
        "Bottom - " to "Bottom (Salwar)",
        "Dupatta - " to "Dupatta"
    )
    val filled = fields.filterValues { it.isNotBlank() }
    val grouped = garments.map { (prefix, title) ->
        title to filled
            .filterKeys { it.startsWith(prefix) }
            .map { (key, value) -> key.removePrefix(prefix) to value }
            .sortedBy { it.first }
    }
    val general = filled
        .filterKeys { key -> garments.none { key.startsWith(it.first) } }
        .map { it.key to it.value }
        .sortedBy { it.first }

    return (grouped + ("General" to general)).filter { it.second.isNotEmpty() }
}

/**
 * One garment's attributes, in a tonal group with a fixed label column.
 *
 * The 78dp column is what makes Fabric, Work and Colour read as a set rather than three
 * unrelated lines - the values start on one edge, so the eye runs down them.
 */
@Composable
fun AttributeGroup(
    title: String,
    rows: List<Pair<String, String>>,
    editing: Boolean,
    modifier: Modifier = Modifier
) {
    if (rows.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(AtelierShapes.CornerMedium)
            .background(if (editing) scheme.surfaceContainerHigh else scheme.surfaceContainer)
            .padding(AtelierSpacing.Base),
        verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() }
        )
        rows.forEach { (label, value) ->
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.width(AttributeLabelWidth)
                )
                Spacer(Modifier.width(AtelierSpacing.Compact))
                Text(
                    text = value.ifBlank { "—" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (value.isBlank()) scheme.onSurfaceVariant else scheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

// #endregion
