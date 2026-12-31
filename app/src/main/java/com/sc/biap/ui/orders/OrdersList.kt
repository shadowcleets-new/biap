/**
 * @file OrdersList.kt
 * @description The Orders tab: what has gone out, newest first.
 *
 * [TABLE OF CONTENTS]
 * 1. LOCAL CONSTANTS & CONFIG
 * 2. THE LIST
 * 3. AN ORDER CARD
 * 4. CANCELLING
 * 5. THE EMPTY STATE
 *
 * DELIBERATELY NOT AN ORDER BOOK:
 *   No statuses, no invoices, and a shop's name only when the order came from its request
 *   (the order then has the request's id). An order here is a timestamped list of pieces
 *   that left, and the only thing that can happen to it afterwards is being cancelled -
 *   which puts the pieces back. Everything past that is a decision still to be made.
 *
 * WHY CANCELLING ASKS FIRST:
 *   It moves stock. Every other list in this app is safe to tap around in; this one has an
 *   action that changes the catalogue, so it stops and says what it is about to put back.
 */
package com.sc.biap.ui.orders

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sc.biap.data.Bin
import com.sc.biap.data.Design
import com.sc.biap.data.Order
import com.sc.biap.data.company.OrderRequest
import com.sc.biap.data.orderedSizeLabel
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.EmptyState
import com.sc.biap.ui.components.FabClearance
import com.sc.biap.ui.components.isShortWindow
import com.sc.biap.ui.components.itemMotion
import com.sc.biap.ui.main.DesignThumbnail
import com.sc.biap.ui.main.rupees
import com.sc.biap.util.SizeUtils
import com.sc.biap.util.dateTimeText
import kotlin.math.roundToInt

// #region 1. Local constants & config

private val BadgeSize = 52.dp

/**
 * The carousel across the top of an order.
 *
 * [CarouselHeight] and [CarouselItemWidth] are close to a 3:4 frame, matching how these
 * garments are photographed, so the multi-browse carousel's large items show a whole outfit
 * rather than a crop of one. Anything squarer takes the head and the hem.
 */
private val CarouselHeight = 150.dp
private val CarouselItemWidth = 112.dp
private val LineCountWidth = 36.dp

/** Room for the navigation bar the list scrolls underneath. */
private val TabBarClearance = 96.dp

// #endregion

// #region 2. The list

/** "1 piece", "12 pieces". */
internal fun pieceCount(n: Int) = "$n ${if (n == 1) "piece" else "pieces"}"

@Composable
fun OrdersList(
    orders: List<Order>,
    designs: Map<String, Design>,
    /** The buyers' requests by id. An accepted one has the id of its order. */
    requests: Map<String, OrderRequest>,
    /** The ids of the cards showing their pieces. */
    opened: List<String>,
    onOpened: (List<String>) -> Unit,
    onEdit: (Order) -> Unit,
    onRepeat: (Order) -> Unit = {},
    onCancel: (Order) -> Unit,
    modifier: Modifier = Modifier,
    /** Room at the end for the navigation bar the list now scrolls underneath. */
    bottomClearance: Dp = TabBarClearance,
    listState: LazyListState = rememberLazyListState()
) {
    // On a phone on its side the first card already reaches the New order button, which covered
    // the total: the cards end before it.
    val besideButton = isShortWindow() && com.sc.biap.ui.editsCatalogue()
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = AtelierSpacing.Base,
            end = if (besideButton) FabClearance else AtelierSpacing.Base,
            top = AtelierSpacing.Micro,
            bottom = bottomClearance
        ),
        verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
    ) {
        items(orders, key = { it.id }) { order ->
            Box(itemMotion()) {
                OrderCard(
                    order = order,
                    designs = designs,
                    request = requests[order.id],
                    expanded = order.id in opened,
                    onExpanded = { onOpened(if (it) opened + order.id else opened - order.id) },
                    onEdit = { onEdit(order) },
                    onRepeat = { onRepeat(order) },
                    onCancel = { onCancel(order) }
                )
            }
        }
    }
}

// #endregion

// #region 3. An order card

/**
 * One order, collapsed to its shape and expandable to its contents.
 *
 * Collapsed says how much and how much it was worth, because that is what a glance down the
 * list is for. The lines are one tap away rather than always on: an order of eight pieces
 * across four designs would otherwise be taller than the screen.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OrderCard(
    order: Order,
    designs: Map<String, Design>,
    /** The buyer's request this order came from, if it did. */
    request: OrderRequest?,
    expanded: Boolean,
    onExpanded: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onRepeat: () -> Unit = {},
    onCancel: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var confirming by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val stamp = remember(order.createdAt) {
        // Breaks only between the date and the time, never inside either.
        dateTimeText(context, order.createdAt).split(" · ").joinToString(" · ") { it.replace(' ', '\u00A0') }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AtelierShapes.CornerLarge)
            .background(scheme.surfaceContainerHigh)
            .clickable(onClickLabel = if (expanded) "Hide pieces" else "Show pieces", role = Role.Button) { onExpanded(!expanded) }
            .padding(vertical = AtelierSpacing.Base)
    ) {
        OrderCarousel(order = order, designs = designs)
        Spacer(Modifier.height(AtelierSpacing.Base))

        Row(
            modifier = Modifier.padding(horizontal = AtelierSpacing.Base),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(BadgeSize)
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(scheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = order.pieces.toString(),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = scheme.onSecondaryContainer
                )
            }

            Spacer(Modifier.width(AtelierSpacing.Base))

            Column(modifier = Modifier.weight(1f)) {
                val shop = request?.shopName.orEmpty()
                Text(
                    text = shop.ifBlank { pieceCount(order.pieces) },
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildList {
                        if (shop.isNotBlank()) add(pieceCount(order.pieces))
                        add(
                            if (order.designCount == 1) {
                                "1 design"
                            } else {
                                "${order.designCount} designs"
                            }
                        )
                        // Says so rather than hiding it. An order whose contents changed after
                        // the fact is still a record, but not the one originally written, and
                        // the date beside it is the date it was placed rather than touched.
                        if (order.updatedAt > order.createdAt) add("edited")
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                Text(stamp, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }

            if (com.sc.biap.ui.seesPrices()) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = rupees(order.total),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = scheme.onSurface
                    )
                    if (order.hasUnpricedLines) {
                        // Said rather than hidden. A total that quietly omits unpriced pieces
                        // reads as the real figure, and it is not.
                        Text(
                            "Some unpriced",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
            }

            Icon(
                if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.padding(start = AtelierSpacing.Compact)
            )
        }

        val note = request?.note.orEmpty()
        if (note.isNotBlank()) {
            Text(
                text = "Note: $note",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = AtelierSpacing.Base, end = AtelierSpacing.Base, top = AtelierSpacing.Compact)
            )
        }

        if (expanded) {
            Spacer(Modifier.height(AtelierSpacing.Base))
            order.linesByDesign().values.flatMap { sizes -> SizeUtils.bySize(sizes) { it.size } }.forEach { line ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Micro),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${line.quantity}×",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.primary,
                        modifier = Modifier.widthIn(min = LineCountWidth)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            // A design deleted after the order was placed still has to name
                            // itself somehow, hence the fallback rather than a blank row.
                            text = designs[line.designId]?.name ?: "Design no longer in Inventory",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Size ${SizeUtils.label(line.size)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                    if (com.sc.biap.ui.seesPrices()) {
                        Text(
                            text = if (line.unitPrice > 0L) rupees(line.quantity * line.unitPrice) else "No price",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (line.unitPrice > 0L) scheme.onSurface else scheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(AtelierSpacing.Compact))

            // Edit and Cancel together: they are the two things that can happen to an order,
            // and both move stock. Edit leads, in the ordinary content colour, because it is
            // the recoverable one - Cancel keeps the error colour it has always had.
            // Orders move stock, so only those who change the catalogue act on them.
            if (com.sc.biap.ui.editsCatalogue()) {
                FlowRow(modifier = Modifier.padding(horizontal = AtelierSpacing.Cozy)) {
                    TextButton(onClick = onEdit, shapes = ButtonDefaults.shapes()) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize)
                        )
                        Spacer(Modifier.width(AtelierSpacing.Compact))
                        Text("Edit order")
                    }
                    TextButton(onClick = onRepeat, shapes = ButtonDefaults.shapes()) {
                        Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(AtelierSpacing.Compact))
                        Text("Order again")
                    }
                    TextButton(
                        onClick = { confirming = true },
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.textButtonColors(contentColor = scheme.error)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Undo,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize)
                        )
                        Spacer(Modifier.width(AtelierSpacing.Compact))
                        Text("Cancel order")
                    }
                }
            }
        }
    }

    if (confirming) {
        CancelOrderDialog(
            pieces = order.pieces,
            onDismiss = { confirming = false },
            onConfirm = {
                confirming = false
                onCancel()
            }
        )
    }
}

/**
 * The photos across the top of an order, one card per design, name and sizes across the bottom.
 *
 * ONE CARD PER DESIGN, NOT PER LINE. Three sizes of one design is one garment that went out in
 * three sizes, not three separate things - so the sizes collapse onto a single card. That is
 * also what makes [orderedSizeLabel]'s range form worth having: "L – 5XL" only means anything
 * on a card that stands for the whole design.
 *
 * A multi-browse carousel rather than a plain row: the shrinking item at the trailing edge is
 * what says "there are more of these", without a scrollbar or a count. Its content padding
 * matches the rest of the card, so the first photo starts on the same line as the text below
 * it, and the strip runs out past the card edge as you scroll rather than stopping dead.
 *
 * The label sits on a scrim, not straight on the photograph. These are shot against every
 * background from white marble to dark studio, and white text alone survives about half of
 * them.
 */
@Composable
private fun OrderCarousel(order: Order, designs: Map<String, Design>) {
    val grouped = remember(order) { order.linesByDesign().entries.toList() }
    if (grouped.isEmpty()) return

    val state = rememberCarouselState { grouped.size }

    HorizontalMultiBrowseCarousel(
        state = state,
        preferredItemWidth = CarouselItemWidth,
        itemSpacing = AtelierSpacing.Compact,
        contentPadding = PaddingValues(horizontal = AtelierSpacing.Base),
        modifier = Modifier
            .fillMaxWidth()
            .height(CarouselHeight)
    ) { index ->
        val (designId, lines) = grouped[index]
        val design = designs[designId]
        val label = remember(lines, design) {
            SizeUtils.labels(
                orderedSizeLabel(
                    orderedSizes = lines.map { it.size },
                    designSizes = design?.sizeInventories?.map { it.size }.orEmpty()
                )
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .maskClip(AtelierShapes.CornerMedium)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            if (design != null) {
                DesignThumbnail(design, CarouselItemWidth)
            } else {
                Icon(
                    Icons.Default.Inventory,
                    contentDescription = "Design no longer in Inventory",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(CarouselItemWidth / 3)
                )
            }

            // Hoisted out of the modifier: the gradient is constant, so rebuilding it on
            // every composition of every carousel item was pure allocation.
            // Large text reaches further up the photo, so the shade does too.
            val shadeFrom = if (LocalDensity.current.fontScale >= 1.5f) 0.1f else 0.45f
            val scrim = remember(shadeFrom) {
                Brush.verticalGradient(
                    shadeFrom to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.65f)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrim)
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    // A narrow photo is a full-width one masked at both sides, which cut the start
                    // off its name: laid out inside the part that shows instead.
                    .layout { measurable, constraints ->
                        val shown = carouselItemDrawInfo.maskRect
                        val width = shown.width.roundToInt().takeIf { it > 0 } ?: constraints.maxWidth
                        val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = width.coerceAtMost(constraints.maxWidth)))
                        layout(constraints.maxWidth, placeable.height) { placeable.place(shown.left.roundToInt(), 0) }
                    }
                    .padding(horizontal = AtelierSpacing.Cozy, vertical = AtelierSpacing.Compact)
            ) {
                if (design != null) {
                    Text(
                        text = design.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        // The photo is already read out by this name.
                        modifier = Modifier.clearAndSetSemantics { }
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

// #endregion

// #region 4. Cancelling

@Composable
internal fun CancelOrderDialog(pieces: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    DangerDialog(
        title = "Cancel this order?",
        body = "The ${pieceCount(pieces)} on it ${if (pieces == 1) "goes" else "go"} back into stock. " +
            "You can bring the order back for ${Bin.KEEP_DAYS} days: open Settings, then Bin.",
        verb = "Cancel order",
        // "Cancel" would read as the action itself here.
        dismissLabel = "Keep order",
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}

internal fun cancelledMessage(pieces: Int) = "Order cancelled · ${pieceCount(pieces)} back in stock. To undo, open Settings, then Bin."

// #endregion

// #region 5. The empty state

@Composable
fun OrdersEmptyState(
    hasDesigns: Boolean,
    modifier: Modifier = Modifier
) {
    EmptyState(
        icon = Icons.Default.LocalShipping,
        title = "Nothing has gone out yet",
        body = when {
            // A role that only looks has no New order button.
            !com.sc.biap.ui.editsCatalogue() -> "Orders are listed here once someone places one"

            hasDesigns -> "Tap New order to pick pieces from Inventory. Whatever you pick comes straight out of stock."

            else -> "There is nothing to order yet. Add a design with its sizes and stock in the Inventory tab first."
        },
        modifier = modifier.fillMaxSize()
    )
}

// #endregion
