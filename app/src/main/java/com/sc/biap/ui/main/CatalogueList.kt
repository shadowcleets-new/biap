/**
 * @file CatalogueList.kt
 * @description Everything around a catalogue row: the chrome, the list, and the empty states.
 *
 * [CatalogueRow] is the row itself and lives next door; this file is the frame it sits in -
 * the title and its status line, the search field, the attention band, the filter chips, the
 * scrolling list, and the three different kinds of nothing the screen can show.
 *
 * THE ONE WARNING:
 *   Only the attention band uses an error role, and only when something is actually wrong. When
 *   every size is stocked it drops to a quiet container and says so. It is the error container,
 *   not the full error colour, which in dark is a pale pink that glares over the designs.
 *
 * FILLED, NEVER OUTLINED:
 *   The chips drop their border and the search field is built by hand, because the stock
 *   FilterChip and OutlinedTextField both draw borders. On a screen made entirely of
 *   tonal containers a border reads as a different design language, and that single detail is
 *   what made the first build of this screen look unlike the design it came from.
 */
package com.sc.biap.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.sc.biap.data.CatalogueSummary
import com.sc.biap.data.Design
import com.sc.biap.data.SizeInventory
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.horizontalFadingEdges
import com.sc.biap.ui.DesignImageState
import com.sc.biap.ui.PerformanceProfile
import com.sc.biap.ui.components.EmptyState
import com.sc.biap.ui.components.FabClearance
import com.sc.biap.ui.rememberDesignImage
import com.sc.biap.ui.rememberPerformanceProfile
import com.sc.biap.util.SizeUtils

private val BadgeSize = 36.dp

/**
 * Every control in the header row is this size.
 *
 * Shared rather than written twice, because it already drifted once: the sync button was
 * 48dp and the avatar 32dp, which read as a misalignment rather than a hierarchy. A single
 * token is the only thing that stops that happening again.
 */
val HeaderActionSize = 48.dp
private val SearchMinHeight = 56.dp

/**
 * The screen title: a large name with a status line under it, not a Material app-bar title.
 *
 * The design puts the catalogue's own state - how many designs, when it last synced - directly
 * under the name, because that is the first question somebody opening a stock list has. A
 * centred app-bar title has nowhere to put it.
 */
@Composable
fun CatalogueHeader(
    title: String,
    statusLine: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Compact),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = statusLine,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // Read out as sync starts and finishes.
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
            content = actions
        )
    }
}

/** A 48dp circular action, filled rather than a bare icon button. */
@Composable
fun CircleAction(
    onClick: () -> Unit,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: @Composable () -> Unit
) {
    FilledIconButton(
        onClick = onClick,
        modifier = Modifier.size(HeaderActionSize),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = container,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) { content() }
}

/**
 * The search field, filled and pill-shaped.
 *
 * Was an OutlinedTextField, whose border is the same thing that made the chips look wrong:
 * an outline in a screen built from tonal fills reads as a different design language.
 */
@Composable
fun CatalogueSearchField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    /** When set, an empty field offers a QR scan in place of the clear button. */
    onScan: (() -> Unit)? = null,
    /** On the text field itself, e.g. to focus it from a Search shortcut. */
    fieldModifier: Modifier = Modifier,
    /** Says what is searched, where that is not the catalogue. */
    placeholder: String? = null
) {
    val scheme = MaterialTheme.colorScheme
    val hasText = state.text.isNotEmpty()
    val hasTrailing = hasText || onScan != null
    // Back clears a search before it leaves the screen.
    BackHandler(enabled = hasText) { state.clearText() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = SearchMinHeight)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHigh)
            .padding(start = AtelierSpacing.Base, end = if (hasTrailing) AtelierSpacing.Micro else AtelierSpacing.Base),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
    ) {
        Icon(
            Icons.Default.Search,
            contentDescription = null,
            tint = scheme.onSurfaceVariant
        )
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (!hasText) {
                Text(
                    placeholder ?: "Name, fabric, colour, size",
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                cursorBrush = SolidColor(scheme.primary),
                modifier = fieldModifier.fillMaxWidth()
            )
        }
        if (hasText) {
            IconButton(onClick = { state.clearText() }) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Clear search",
                    tint = scheme.onSurfaceVariant
                )
            }
        }
        if (!hasText && onScan != null) {
            IconButton(onClick = onScan) {
                Icon(
                    Icons.Default.QrCodeScanner,
                    contentDescription = "Scan a label",
                    tint = scheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Quiet match count shown underneath the search field while searching or filtering. */
@Composable
fun CatalogueMatchCount(
    count: Int,
    totalCount: Int,
    query: String,
    filters: CatalogueFilters,
    modifier: Modifier = Modifier
) {
    if (count <= 0) return
    val searching = query.isNotBlank()
    if (!searching && !filters.isAny) return

    val matches = "$count ${if (count == 1) "match" else "matches"}"
    val where = " in ${filters.view.label}"
    val label = when {
        searching && filters.isAny -> "$matches$where · filtered"
        searching -> "$matches$where"
        else -> "Showing $count of $totalCount"
    }

    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Compact)
    )
}

/**
 * How many designs want looking at; a tap lists them. Gone once that list is showing: the ticked
 * "Needs attention" filter says the same, and unticking it brings everything back.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AttentionBand(
    summary: CatalogueSummary,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (isActive) return
    val scheme = MaterialTheme.colorScheme
    val clear = summary.isClear

    val container = if (clear) scheme.secondaryContainer else scheme.errorContainer
    val content = if (clear) scheme.onSecondaryContainer else scheme.onErrorContainer

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(AtelierShapes.CornerMedium)
            .background(container)
            .then(
                if (clear) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Show only these", onClick = onClick)
            )
            .padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Compact),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
    ) {
        Box(
            modifier = Modifier
                .size(BadgeSize)
                .clip(MaterialShapes.Sunny.toShape())
                .background(content.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center
        ) {
            if (clear) {
                Icon(Icons.Default.Check, contentDescription = null, tint = content)
            } else {
                Text(
                    text = summary.designsNeedingAttention.toString(),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = content
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (clear) {
                    "All sizes stocked"
                } else {
                    "${summary.designsNeedingAttention} " +
                        (if (summary.designsNeedingAttention == 1) "design needs" else "designs need") +
                        " attention"
                },
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = content
            )
            Text(
                // Reads in designs throughout, because the line above it counts designs.
                text = if (clear) {
                    "Nothing is out of stock or running low"
                } else {
                    buildList {
                        if (summary.designsOut > 0) add("${summary.designsOut} out of stock")
                        if (summary.designsLow > 0) add("${summary.designsLow} running low")
                    }.joinToString(" · ")
                },
                style = MaterialTheme.typography.bodySmall,
                color = content
            )
        }
    }
}

/**
 * In stock, Out of stock or Archived: one connected button group, each with its count.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StockViewSwitcher(
    selected: StockView,
    counts: Map<StockView, Int>,
    onSelect: (StockView) -> Unit,
    modifier: Modifier = Modifier
) {
    // As tall as the tallest, so a label that wraps at large text does not leave them uneven.
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        StockView.entries.forEachIndexed { index, view ->
            ToggleButton(
                checked = view == selected,
                onCheckedChange = { onSelect(view) },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    StockView.entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = AtelierSpacing.Micro, vertical = AtelierSpacing.Micro),
                modifier = Modifier.weight(1f).fillMaxHeight().semantics { role = Role.RadioButton }
            ) {
                Text("${view.label}\n${counts[view] ?: 0}", textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * Filter chips: stock state and category on one scrolling row.
 *
 * Deliberately one row rather than two. They are alternative ways of narrowing the same list,
 * and splitting them into "state filters" and "category filters" would imply they combine in
 * some more complicated way than they do.
 */
@Composable
fun CatalogueFilterRow(
    filters: CatalogueFilters,
    categories: List<String>,
    onToggleAttention: () -> Unit,
    onSelectCategory: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalFadingEdges(scrollState)
            .horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
    ) {
        CatalogueChip(
            label = "Needs attention",
            selected = filters.attentionOnly,
            onClick = onToggleAttention,
            // State filters select in error; category filters in secondaryContainer. The
            // two kinds share a row, so the colour is what says which kind you just tapped.
            selectedContainer = MaterialTheme.colorScheme.error,
            selectedContent = MaterialTheme.colorScheme.onError
        )
        categories.forEach { category ->
            CatalogueChip(
                label = category,
                selected = filters.category == category,
                onClick = { onSelectCategory(category) }
            )
        }
    }
}

/**
 * A Material filter chip with no border: a tonal fill, because an outline reads as a different
 * design language on a screen made of tonal containers. The tick says "on" without colour.
 */
@Composable
private fun CatalogueChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    selectedContainer: Color = MaterialTheme.colorScheme.secondaryContainer,
    selectedContent: Color = MaterialTheme.colorScheme.onSecondaryContainer
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        leadingIcon = if (selected) {
            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        } else {
            null
        },
        border = null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = selectedContainer,
            selectedLabelColor = selectedContent,
            selectedLeadingIconColor = selectedContent
        )
    )
}

@Composable
fun CatalogueList(
    designs: List<Design>,
    onOpenDesign: (Design) -> Unit,
    onOpenSize: (Design, SizeInventory) -> Unit,
    onNudgeSize: (Design, SizeInventory) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    /**
     * Room at the end of the list for whatever floats over it.
     *
     * The list now runs under the navigation bar, so the last design would otherwise come to
     * rest behind it - visible through the fade but not quite reachable.
     */
    bottomClearance: Dp = FabClearance,
    listState: LazyListState = rememberLazyListState(),
    header: @Composable () -> Unit = {}
) {
    val profile = rememberPerformanceProfile()
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val move = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    Box(modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = AtelierSpacing.Base,
                end = AtelierSpacing.Base,
                top = AtelierSpacing.Micro,
                bottom = bottomClearance
            ),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
        ) {
            item(key = "header") { header() }
            // contentType tells LazyColumn every row is the same shape, so a row scrolling in
            // reuses the slot of one scrolling out rather than being built from nothing.
            items(designs, key = { it.id }, contentType = { "design" }) { design ->
                CatalogueRow(
                    design = design,
                    onClick = { onOpenDesign(design) },
                    onSizeClick = { size -> onOpenSize(design, size) },
                    onSizeLongPress = { size -> onNudgeSize(design, size) },
                    modifier = if (profile == PerformanceProfile.HIGH_FIDELITY) {
                        Modifier.animateItem(fadeInSpec = fade, placementSpec = move, fadeOutSpec = fade)
                    } else {
                        Modifier
                    }
                ) { size -> DesignThumbnail(design, size) }
            }
        }
        // Something is scrolled away under the views above, so it does not look cut off.
        if (listState.canScrollBackward) HorizontalDivider()
    }
}

/**
 * The design's photo, or an honest reason there isn't one.
 *
 * Public because the new-order picker shows the same photo for the same purpose - recognising
 * a design at a glance. A second copy would be a second place for the "photo exists but this
 * device cannot fetch it" case to be got wrong, and that distinction is the whole point of it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DesignThumbnail(design: Design, size: Dp) {
    when (val imageState = rememberDesignImage(design.imagePath, design.imageRef).state) {
        // AsyncImage, NOT Image(rememberAsyncImagePainter(...)).
        //
        // The painter form never learns how large it will be drawn, so Coil decodes at the
        // file's own resolution: these photographs are 4080x3072, which is 48 MB of bitmap
        // for a 104x138dp thumbnail - about 170 times more pixels than are shown. That was
        // the dominant cost while scrolling the catalogue. AsyncImage measures its
        // constraints first and decodes to that size. Same modifier, same contentScale, so
        // what is drawn is unchanged.
        is DesignImageState.Ready -> AsyncImage(
            model = imageState.model,
            contentDescription = design.name,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )

        DesignImageState.Loading -> LoadingIndicator(modifier = Modifier.size(size / 3))

        // A photo exists but this device could not fetch it. Deliberately distinct from
        // "no photo": that difference decides whether a design needs re-shooting or just a
        // working connection.
        DesignImageState.Unavailable -> Icon(
            Icons.Default.CloudOff,
            contentDescription = "Photo unavailable. Open the design to retry.",
            modifier = Modifier.size(size / 3),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Attached once, now on neither this phone nor Drive: needs re-adding, so say so.
        DesignImageState.Lost -> Icon(
            Icons.Default.BrokenImage,
            contentDescription = "Photo missing. Add it again.",
            modifier = Modifier.size(size / 3),
            tint = MaterialTheme.colorScheme.error
        )

        DesignImageState.Absent -> Icon(
            Icons.Default.Inventory,
            contentDescription = "No photo",
            modifier = Modifier.size(size / 3),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Nothing to show. Three different nothings, which need three different answers.
 */
@Composable
fun CatalogueEmptyState(
    query: String,
    filters: CatalogueFilters,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier,
    onClearSearch: () -> Unit = {},
    /** False only when there is not one design anywhere. */
    hasDesigns: Boolean = false
) {
    val searching = query.isNotBlank()
    val filtered = filters.isAny
    val edits = com.sc.biap.ui.editsCatalogue()
    // Only the words for what this role can see (no price words without prices).
    val what = listOfNotNull(
        "sizes",
        "prices".takeIf { com.sc.biap.ui.seesPrices() },
        "karigars".takeIf { com.sc.biap.ui.seesWorkshop() }
    )
    val withWhat = if (what.size == 1) what[0] else what.dropLast(1).joinToString(", ") + " and " + what.last()
    val searchBy = "name, category, " + if (com.sc.biap.ui.isShop()) "or size" else "size or karigar"

    EmptyState(
        icon = if (searching) Icons.Default.SearchOff else Icons.Default.Checkroom,
        title = when {
            searching -> "No matches in ${filters.view.label}"
            filtered -> "Nothing to show"
            !hasDesigns -> "No designs yet"
            filters.view == StockView.ARCHIVED -> "Nothing archived"
            filters.view == StockView.OUT_OF_STOCK -> "Nothing is out of stock"
            else -> "Nothing in stock"
        },
        body = when {
            searching && filtered -> "Nothing matches \"$query\" with these filters. Try a $searchBy."
            searching -> "Nothing here matches \"$query\". Check the other views above, or try a $searchBy."
            filtered -> "No design in ${filters.view.label} fits the filters you have on"
            hasDesigns && filters.view == StockView.ARCHIVED -> "Designs you archive are kept here"
            hasDesigns && filters.view == StockView.OUT_OF_STOCK -> "A design with no pieces left in any size is listed here"
            hasDesigns -> "Designs with no pieces left are under Out of stock"
            edits -> "Tap Add design to enter one with its $withWhat and start tracking stock."
            else -> "Designs appear here once someone adds them"
        },
        modifier = modifier.fillMaxSize(),
        actionLabel = when {
            searching -> "Clear search"
            filtered -> "Clear filters"
            else -> null
        },
        onAction = if (searching) onClearSearch else onClearFilters
    )
}

/**
 * The catalogue's quick stock change: long-press a size, then -1 for a piece sold or taken,
 * +1 for one found or returned. Each tap is saved at once (and kept in step with the batch
 * records), so there is nothing to confirm - Done just closes it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StockNudgeDialog(
    designName: String,
    size: String,
    stock: Int,
    onNudge: (delta: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sizeName = SizeUtils.label(size)
    val stepper = IconButtonDefaults.mediumContainerSize()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$designName · $sizeName", maxLines = 2) },
        text = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                FilledTonalIconButton(
                    onClick = { onNudge(-1) },
                    enabled = stock > 0,
                    modifier = Modifier.size(stepper)
                ) { Icon(Icons.Default.Remove, contentDescription = "Take one piece from size $sizeName") }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stock.toString(), style = MaterialTheme.typography.displaySmall)
                    Text("in stock", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalIconButton(
                    onClick = { onNudge(+1) },
                    modifier = Modifier.size(stepper)
                ) { Icon(Icons.Default.Add, contentDescription = "Add one piece to size $sizeName") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Done") } }
    )
}
