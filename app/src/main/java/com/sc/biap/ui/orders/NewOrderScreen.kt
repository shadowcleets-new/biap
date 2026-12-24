/**
 * @file NewOrderScreen.kt
 * @description Picking pieces off the catalogue to make an order.
 *
 * [TABLE OF CONTENTS]
 * 1. LOCAL CONSTANTS & CONFIG
 * 2. THE SCREEN
 * 3. A DESIGN AND ITS SIZES
 * 4. THE STEPPER
 * 5. THE RUNNING TOTAL
 *
 * ONE SCREEN, NOT A WIZARD:
 *   An order can be one size of one design or a dozen sizes across several, and both are
 *   ordinary. A stepped flow would make the small case tedious to serve the large one; a
 *   single searchable list with a stepper per size serves both at the same cost.
 *
 * THE STEPPER STOPS AT THE STOCK:
 *   You cannot pick more of a size than exists. The cap is enforced again in the repository,
 *   inside the transaction, because the stock can move between this screen opening and the
 *   order being placed - but stopping the finger here is what keeps that from ever being a
 *   surprise.
 */
package com.sc.biap.ui.orders

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.data.SizeInventory
import com.sc.biap.data.stats
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthBackButton
import com.sc.biap.ui.components.EmptyState
import com.sc.biap.ui.components.FormMaxWidth
import com.sc.biap.ui.components.LoadingState
import com.sc.biap.ui.components.contentWidth
import com.sc.biap.ui.components.itemMotion
import com.sc.biap.ui.design.DiscardChangesDialog
import com.sc.biap.ui.main.CatalogueSearchField
import com.sc.biap.ui.main.DesignThumbnail
import com.sc.biap.ui.main.rupees
import com.sc.biap.util.SizeUtils

// #region 1. Local constants & config

private val CountWidth = 32.dp
private val SizeLabelWidth = 44.dp

/**
 * The preview, portrait like the one in the catalogue and for the same reason: these are
 * full-length shots, and a square crop takes the head and the hem.
 *
 * Smaller than the catalogue's 104x138. This list is a picking list - you scroll it looking
 * for a garment you already have in mind - so it has to stay dense enough to scan. At this
 * size roughly five designs fit a screen instead of seven, which is the cost of the photo and
 * worth paying; at the catalogue's size it would have been three.
 */
private val ThumbWidth = 84.dp
private val ThumbHeight = 112.dp

// #endregion

// #region 2. The screen

@Composable
fun defaultNewOrderViewModel(orderId: String?, repeatOf: String? = null): NewOrderViewModel {
    val context = LocalContext.current.applicationContext
    return viewModel { NewOrderViewModel(DefaultDataRepository.getInstance(context), orderId, repeatOf) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NewOrderScreen(
    orderId: String? = null,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    repeatOf: String? = null,
    viewModel: NewOrderViewModel = defaultNewOrderViewModel(orderId, repeatOf)
) {
    val designs by viewModel.designs.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val picks by viewModel.picks.collectAsStateWithLifecycle()
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val saving by viewModel.saving.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val held by viewModel.held.collectAsStateWithLifecycle()
    val editing = viewModel.isEditing
    val ready by viewModel.ready.collectAsStateWithLifecycle()

    // What would be lost by leaving: anything that differs from what the order already held.
    val dirty = picks.filterValues { it > 0 } != held.filterValues { it > 0 }
    var confirmingDiscard by remember { mutableStateOf(false) }
    val leave = { if (dirty) confirmingDiscard = true else onBack() }
    BackHandler(enabled = dirty) { confirmingDiscard = true }

    val snackbarHostState = remember { SnackbarHostState() }
    var confirmingCancel by remember { mutableStateOf(false) }

    LaunchedEffect(error) {
        val message = error ?: return@LaunchedEffect
        // Long: these say something went wrong or was changed for you, and need reading.
        snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Long)
        viewModel.dismissError()
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(if (editing) "Edit order" else "New order") },
                subtitle = {
                    if (!draft.isEmpty) Text(if (draft.pieces == 1) "1 piece picked" else "${draft.pieces} pieces picked")
                },
                navigationIcon = { AuthBackButton(leave) }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            OrderTotalBar(
                draft = draft,
                saving = saving,
                editing = editing,
                // Emptying an order and saving cancels it - but never straight off the tap.
                // It is the same irreversible action the order card's Cancel performs, and
                // arriving at it by removing the last piece must not be quieter than
                // reaching it deliberately.
                onPlace = {
                    if (editing && draft.isEmpty) {
                        confirmingCancel = true
                    } else {
                        viewModel.place(onPlaced = onBack)
                    }
                }
            )
        }
    ) { padding ->
        if (confirmingCancel) {
            CancelOrderDialog(
                pieces = viewModel.heldPieces,
                onDismiss = { confirmingCancel = false },
                onConfirm = {
                    confirmingCancel = false
                    viewModel.cancelEditedOrder(onCancelled = onBack)
                }
            )
        }

        if (confirmingDiscard) {
            DiscardChangesDialog(
                title = "Discard this order?",
                onDiscard = {
                    confirmingDiscard = false
                    onBack()
                },
                onKeepEditing = { confirmingDiscard = false }
            )
        }

        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .contentWidth(FormMaxWidth)
        ) {
            CatalogueSearchField(
                state = viewModel.queryField,
                modifier = Modifier.padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Micro)
            )

            if (!ready) {
                LoadingState(Modifier.weight(1f).fillMaxWidth())
            } else if (designs.isEmpty()) {
                NothingToOrder(query = query, modifier = Modifier.weight(1f))
            } else {
                // A new search starts at the top. Keyed items otherwise keep the old position,
                // so clearing a search left the full list scrolled to wherever "Liril" was.
                val listState = rememberLazyListState()
                LaunchedEffect(query) { listState.scrollToItem(0) }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(
                        start = AtelierSpacing.Base,
                        end = AtelierSpacing.Base,
                        top = AtelierSpacing.Compact,
                        bottom = AtelierSpacing.Large
                    ),
                    verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
                ) {
                    items(designs, key = { it.id }) { design ->
                        Box(itemMotion()) {
                            DesignPicker(
                                design = design,
                                picks = picks,
                                held = held,
                                onSetQuantity = { size, qty ->
                                    viewModel.setQuantity(
                                        design.id,
                                        size.size,
                                        qty,
                                        viewModel.ceilingFor(design.id, size.size, size.stock)
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

// #endregion

// #region 3. A design and its sizes

/**
 * A design, collapsed by default, expanding to a stepper per size.
 *
 * Opens itself once something has been picked from it, and stays open, so a design you are
 * part-way through never collapses out from under you as the list recomposes.
 *
 * THE PHOTO SITS IN THE HEADER, NOT BESIDE THE SIZES:
 *   Beside the sizes it would leave a growing column of dead space under itself - a design
 *   with five sizes is three times taller than the picture. In the header it is read once,
 *   for recognition, and the steppers keep the full width they need. Same arrangement as a
 *   catalogue row, which is the point: the two lists show the same designs and should not
 *   look like two different apps.
 */
@Composable
private fun DesignPicker(
    design: Design,
    picks: Map<PieceKey, Int>,
    held: Map<PieceKey, Int>,
    onSetQuantity: (SizeInventory, Int) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val picked = picks.entries.filter { it.key.designId == design.id }.sumOf { it.value }
    var expanded by rememberSaveable(design.id) { mutableStateOf(false) }
    val open = expanded || picked > 0
    val stats = remember(design, com.sc.biap.data.StockLevel.low) { design.stats() }

    // Sold-out sizes are dropped rather than shown disabled: a row you can never use is
    // noise in a list you are scanning for the ones you can.
    //
    // A size THIS ORDER already holds stays, however empty the catalogue reads - its pieces
    // are not gone, only spoken for by this order, and dropping the row would make its own
    // quantity impossible to change or even to leave alone.
    // A size picked but since gone to 0 on the shelf stays too, so it can be taken off.
    val orderable = remember(design.sizeInventories, held, picks) {
        design.sizeInventories
            .filter { it.stock > 0 || (held[PieceKey(design.id, it.size)] ?: 0) > 0 || (picks[PieceKey(design.id, it.size)] ?: 0) > 0 }
            .sortedBy { SizeUtils.getSizeSortWeight(it.size) }
    }

    val onCard = if (picked > 0) scheme.onSecondaryContainer else scheme.onSurface
    val onCardMuted = if (picked > 0) {
        scheme.onSecondaryContainer
    } else {
        scheme.onSurfaceVariant
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AtelierShapes.CornerLarge)
            .background(if (picked > 0) scheme.secondaryContainer else scheme.surfaceContainerHigh)
            .clickable(onClickLabel = if (open) "Hide sizes" else "Show sizes", role = Role.Button) { expanded = !open }
            .padding(AtelierSpacing.Base)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Base)) {
            Box(
                modifier = Modifier
                    .size(width = ThumbWidth, height = ThumbHeight)
                    .clip(AtelierShapes.CornerSmall)
                    .background(scheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) { DesignThumbnail(design, ThumbWidth) }

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = design.name,
                            style = MaterialTheme.typography.titleMediumEmphasized,
                            color = onCard,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = design.category,
                            style = MaterialTheme.typography.labelSmall,
                            color = onCardMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = onCardMuted
                    )
                }

                Spacer(Modifier.height(AtelierSpacing.Compact))

                if (com.sc.biap.ui.seesPrices()) {
                    Text(
                        // Same rule as everywhere else: an unpriced size never sets the floor,
                        // and a design with no priced size at all says so rather than reading ₹0.
                        text = when {
                            stats.minPrice == null -> "Not priced yet"
                            stats.minPrice == stats.maxPrice -> rupees(stats.minPrice)
                            else -> "${rupees(stats.minPrice)} – ${rupees(stats.maxPrice!!)}"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = onCard
                    )
                }
                Text(
                    text = if (picked > 0) {
                        "$picked picked · ${orderable.size} in stock"
                    } else {
                        "${orderable.size} ${if (orderable.size == 1) "size" else "sizes"} in stock"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = onCardMuted
                )
            }
        }

        // The whole lot going to one customer: every size, every piece, in one tap rather than
        // a stepper per size. Tapped again once everything is taken, it puts them all back.
        val ceilings = orderable.associateWith { it.stock + (held[PieceKey(design.id, it.size)] ?: 0) }
        val everything = ceilings.values.sum()
        val allTaken = everything > 0 && ceilings.all { (s, max) -> (picks[PieceKey(design.id, s.size)] ?: 0) == max }
        if (everything > 0) {
            Spacer(Modifier.height(AtelierSpacing.Cozy))
            FilledTonalButton(
                onClick = { ceilings.forEach { (s, max) -> onSetQuantity(s, if (allTaken) 0 else max) } },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (allTaken) "Put all $everything back" else "Take all $everything pieces")
            }
        }

        if (open) {
            Spacer(Modifier.height(AtelierSpacing.Cozy))
            orderable.forEach { size ->
                SizePickerRow(
                    size = size,
                    quantity = picks[PieceKey(design.id, size.size)] ?: 0,
                    ceiling = size.stock + (held[PieceKey(design.id, size.size)] ?: 0),
                    designName = design.name,
                    onQuantity = { onSetQuantity(size, it) },
                    onContainer = picked > 0
                )
            }
        }
    }
}

@Composable
private fun SizePickerRow(
    size: SizeInventory,
    designName: String,
    quantity: Int,
    /** Shelf stock plus whatever this order already holds of this size. */
    ceiling: Int,
    onQuantity: (Int) -> Unit,
    onContainer: Boolean
) {
    val scheme = MaterialTheme.colorScheme
    val primaryText = if (onContainer) scheme.onSecondaryContainer else scheme.onSurface
    val secondaryText = if (onContainer) {
        scheme.onSecondaryContainer
    } else {
        scheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = AtelierSpacing.Micro),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Size, stock and price on ONE line, sitting together on the left.
        //
        // These were two stacked lines with the label in its own fixed column, which left a
        // wide empty channel between the price and the stepper and made every row 64dp tall.
        // Read together they are one fact - "L, three left, ₹995" - and one line of it fits
        // four sizes in the space three used to take.
        Text(
            text = SizeUtils.label(size.size),
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = primaryText,
            modifier = Modifier.widthIn(min = SizeLabelWidth)
        )
        Spacer(Modifier.width(AtelierSpacing.Compact))
        Text(
            // "No price" rather than a confident ₹0. A size added before its price was
            // known is a real and ordinary state, and rendering it as free is a lie.
            text = "${size.stock} left" + when {
                !com.sc.biap.ui.seesPrices() -> ""
                size.price > 0L -> " · " + rupees(size.price)
                else -> " · No price"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Stepper(
            quantity = quantity,
            max = ceiling,
            what = "${SizeUtils.label(size.size)}, $designName",
            onQuantity = onQuantity,
            numberColor = primaryText
        )
    }
}

// #endregion

// #region 4. The stepper

/**
 * Minus, a count, plus. Both ends disable at their limit rather than silently doing nothing.
 *
 * Only the numeral takes a colour from the caller. The buttons keep their own fixed pair, so they
 * stay legible whatever the card underneath them is doing.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Stepper(
    quantity: Int,
    max: Int,
    /** The size and design, so each button says what it changes. */
    what: String,
    onQuantity: (Int) -> Unit,
    numberColor: Color
) {
    val colors = IconButtonDefaults.filledIconButtonColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro)
    ) {
        FilledIconButton(
            onClick = { onQuantity(quantity - 1) },
            enabled = quantity > 0,
            shapes = IconButtonDefaults.shapes(),
            colors = colors
        ) { Icon(Icons.Default.Remove, contentDescription = "One fewer $what") }
        Text(
            text = quantity.toString(),
            style = MaterialTheme.typography.titleMedium,
            color = numberColor,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = CountWidth)
        )
        FilledIconButton(
            onClick = { onQuantity(quantity + 1) },
            enabled = quantity < max,
            shapes = IconButtonDefaults.shapes(),
            colors = colors
        ) { Icon(Icons.Default.Add, contentDescription = "One more $what") }
    }
}

// #endregion

// #region 5. The running total

/**
 * The bottom bar: what is on the draft, and the one button that commits it.
 *
 * Always present rather than appearing once something is picked, so the button never arrives
 * under a finger that was reaching for a stepper.
 */
@Composable
private fun OrderTotalBar(
    draft: OrderDraft,
    saving: Boolean,
    editing: Boolean,
    onPlace: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(scheme.surfaceContainer)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .contentWidth(FormMaxWidth)
            .padding(AtelierSpacing.Base),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (draft.isEmpty) {
                    if (editing) "Nothing left on this order" else "Nothing picked"
                } else {
                    "${draft.pieces} ${if (draft.pieces == 1) "piece" else "pieces"} · " +
                        "${draft.designCount} ${if (draft.designCount == 1) "design" else "designs"}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            // Staff place orders without seeing amounts; the Owner's side prices them.
            if (com.sc.biap.ui.seesPrices()) {
                Text(
                    text = rupees(draft.total),
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                    color = scheme.onSurface
                )
            }
            if (com.sc.biap.ui.seesPrices() && draft.hasUnpriced) {
                Text(
                    "Some picked sizes have no price set",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }
        // Emptying an order being edited turns Save into Cancel, in the error colour, so the
        // button says what it is about to do rather than looking like an ordinary save.
        val cancelling = editing && draft.isEmpty
        Button(
            onClick = onPlace,
            enabled = (cancelling || !draft.isEmpty) && !saving,
            shapes = ButtonDefaults.shapes(),
            colors = if (cancelling) {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                )
            } else {
                ButtonDefaults.buttonColors()
            }
        ) {
            Text(
                when {
                    saving && cancelling -> "Cancelling…"
                    saving && editing -> "Saving…"
                    saving -> "Placing…"
                    cancelling -> "Cancel order"
                    editing -> "Save changes"
                    else -> "Place order"
                }
            )
        }
    }
}

@Composable
private fun NothingToOrder(query: String, modifier: Modifier = Modifier) {
    EmptyState(
        icon = Icons.Default.Inventory,
        title = if (query.isBlank()) "Nothing in stock" else "No matches",
        body = if (query.isBlank()) {
            "Every design is either out of stock or archived, so there is nothing to send out"
        } else {
            "Nothing in stock matches \"$query\""
        },
        modifier = modifier.fillMaxWidth()
    )
}

// #endregion
