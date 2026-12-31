/**
 * @file BusinessHubScreen.kt
 * @description Who works here, and what each of them does - assigned by dragging a name.
 *
 * [TABLE OF CONTENTS]
 * 1. SCREEN
 * 2. THE BOARD
 * 3. CHIPS AND DRAGGING
 * 4. DIALOGS
 *
 * WHY DRAGGING RATHER THAN A DROPDOWN PER ACTIVITY:
 *   The owner asked for it, and the reason holds up: assigning eleven people across five
 *   activities through dropdowns is fifty-five decisions read one at a time, where the board
 *   shows the whole allocation at once and changing it is one gesture. The dropdown is still
 *   there in effect - tapping a name in the pool offers the same assignment - because a drag
 *   is the fast path, not the only path.
 *
 * WHY LONG-PRESS TO START A DRAG:
 *   The board scrolls. A drag that began on touch-down would fight the scroll on every
 *   flick. Long-press is the gesture Android already uses to mean "pick this up".
 */
package com.sc.biap.ui.hub

// #region Imports
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sc.biap.data.Bin
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Karigar
import com.sc.biap.data.LIKELY_MERGE_SCORE
import com.sc.biap.data.mergeCandidateScore
import com.sc.biap.data.rankMergeTargets
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthField
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.EmptyState
import com.sc.biap.ui.components.LoadingState
import com.sc.biap.ui.components.ScreenScaffold
import com.sc.biap.ui.components.SectionHeader
import com.sc.biap.ui.components.itemMotion
import com.sc.biap.ui.components.showUndo
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
// #endregion

/** How deep the scroll-on-drag zone reaches in from the top and bottom of the board. */
private val EdgeScrollZone = 96.dp

/** The most the board moves in one frame at the very edge - about 540dp a second at 60Hz. */
private val EdgeScrollMaxStep = 9.dp
private val DropZoneMinHeight = 72.dp
private val DropZoneBorder = 2.dp
private val DragShadow = 8.dp

// #region 1. Screen

@Composable
fun defaultBusinessHubViewModel(): BusinessHubViewModel {
    val context = LocalContext.current
    return viewModel { BusinessHubViewModel(DefaultDataRepository.getInstance(context)) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KarigarActivitiesScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BusinessHubViewModel = defaultBusinessHubViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    val snackbars = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        message?.let {
            snackbars.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    // --- drag state, owned here because the pool and the zones both need it ---
    var dragging by remember { mutableStateOf<Karigar?>(null) }
    var dragPosition by remember { mutableStateOf(Offset.Zero) }
    // Activity name to where its card sits on screen. Recorded as the cards lay out, so the
    // drop test is a plain hit test rather than anything the zones have to coordinate.
    val dropZones = remember { mutableStateMapOf<String, Rect>() }
    var hovered by remember { mutableStateOf<String?>(null) }

    // Where the content Box sits in the window, and how big the floating chip turns out to
    // be. Both are needed to put the chip under the finger; see the offset below.
    var containerOrigin by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    val listState = rememberLazyListState()
    val density = LocalDensity.current

    // People are held by id, so what is open survives turning the phone.
    var addKarigarOpen by rememberSaveable { mutableStateOf(false) }
    var addActivityOpen by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var merging by rememberSaveable { mutableStateOf<String?>(null) }
    var mergingInto by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    fun person(id: String?) = state.karigars.firstOrNull { it.id == id }

    fun zoneAt(point: Offset): String? = dropZones.entries.firstOrNull { it.value.contains(point) }?.key

    // THE BOARD SCROLLS ITSELF WHILE YOU DRAG NEAR AN EDGE.
    //
    // Without this, an activity below the fold is simply unreachable: the finger is holding
    // the chip, so it cannot also flick the list, and letting go to scroll drops the chip
    // wherever it happens to be. Every drag-and-drop board has to solve this and the answer
    // is always the same - the edges of the viewport become scroll zones.
    //
    // Speed ramps with how far into the zone the finger is, so easing towards the edge
    // creeps and pushing right to it moves briskly. A fixed speed either crawls when you
    // want to cross the whole list or overshoots when you want the next card down.
    //
    // The drop zones need no special handling: they re-record their bounds through
    // onGloballyPositioned as the list moves, so the hit test stays correct mid-scroll.
    LaunchedEffect(dragging != null) {
        if (dragging == null) return@LaunchedEffect
        val edge = with(density) { EdgeScrollZone.toPx() }
        val maxStep = with(density) { EdgeScrollMaxStep.toPx() }
        while (true) {
            withFrameNanos { }
            val height = containerSize.height
            if (height <= 0) continue
            val y = dragPosition.y - containerOrigin.y
            val push = when {
                y < edge -> -(edge - y) / edge
                y > height - edge -> (y - (height - edge)) / edge
                else -> 0f
            }
            if (push != 0f) {
                listState.scrollBy(push.coerceIn(-1f, 1f) * maxStep)
                // The board moved under a finger that did not, so whatever is beneath it
                // has changed. Without this the highlight stays on the card the finger
                // left behind, and it points at the wrong drop right up until you let go.
                hovered = zoneAt(dragPosition)
            }
        }
    }

    val scope = rememberCoroutineScope()

    ScreenScaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbars) },
        title = "Karigars & activities",
        onBack = onBack
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .onGloballyPositioned {
                    containerOrigin = it.positionInRoot()
                    containerSize = it.size
                }
        ) {
            if (!state.loaded) {
                LoadingState()
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = AtelierSpacing.Base,
                        end = AtelierSpacing.Base,
                        top = AtelierSpacing.Compact,
                        bottom = AtelierSpacing.Double
                    ),
                    verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
                ) {
                    item(key = "pool") {
                        KarigarPool(
                            karigars = state.karigars,
                            dragging = dragging,
                            onDragStart = { karigar, origin ->
                                dragging = karigar
                                dragPosition = origin
                            },
                            onDrag = { delta ->
                                dragPosition += delta
                                hovered = zoneAt(dragPosition)
                            },
                            onDragEnd = {
                                val target = zoneAt(dragPosition)
                                val picked = dragging
                                if (target != null && picked != null) viewModel.assign(picked.id, target)
                                dragging = null
                                hovered = null
                            },
                            onDragCancel = {
                                dragging = null
                                hovered = null
                            },
                            onOpen = { opened = it.id },
                            onAdd = { addKarigarOpen = true }
                        )
                    }

                    item(key = "activities-heading") {
                        HubSectionHeading(
                            title = "Activities",
                            hint = when {
                                state.activities.isEmpty() -> null
                                state.karigars.isEmpty() -> "Add a karigar above, then say which of these they do"
                                else -> "Tap a name above to choose the work they do, or hold it and drag it here"
                            },
                            // With none yet, the message below has the button.
                            onAdd = { addActivityOpen = true }.takeIf { state.activities.isNotEmpty() },
                            addLabel = "Add activity"
                        )
                    }

                    items(state.activities.size, key = { state.activities[it] }) { index ->
                        val activity = state.activities[index]
                        Box(itemMotion()) {
                            ActivityDropZone(
                                activity = activity,
                                assigned = state.assignedBy[activity].orEmpty(),
                                isHovered = hovered == activity,
                                isDragging = dragging != null,
                                onBounds = { dropZones[activity] = it },
                                onUnassign = { karigar ->
                                    viewModel.unassign(karigar.id, activity)
                                    scope.launch {
                                        snackbars.showUndo("${karigar.name} unassigned from $activity") { viewModel.assign(karigar.id, activity) }
                                    }
                                },
                                // Reversible from the bin, so Undo rather than a question.
                                onRemoveActivity = {
                                    viewModel.removeActivity(activity)
                                    scope.launch {
                                        snackbars.showUndo("$activity moved to bin") { viewModel.restoreRemoved(Bin.activityEntryId(activity)) }
                                    }
                                }
                            )
                        }
                    }

                    if (state.activities.isEmpty()) {
                        item(key = "no-activities") {
                            EmptyState(
                                Icons.Default.Build,
                                "No activities yet",
                                "Add an activity to start assigning work",
                                modifier = Modifier.fillMaxWidth(),
                                actionLabel = "Add activity",
                                onAction = { addActivityOpen = true },
                                scrollable = false
                            )
                        }
                    }
                }
            }

            // The chip that follows the finger. Drawn last, so it floats over the board.
            //
            // TWO CORRECTIONS, both of which it got wrong first time and which together put
            // it hundreds of pixels away from the finger:
            //
            //  - dragPosition is in WINDOW coordinates, because that is the space the drop
            //    zones record their bounds in and the two have to be comparable. This Surface
            //    is positioned relative to the content Box, which starts below the status bar
            //    and the top app bar. Subtracting the Box's own origin converts one to the
            //    other; without it the chip trails the finger by the height of everything
            //    above it.
            //  - the chip is centred on its MEASURED size rather than a guessed half-width.
            //    The guess was right for one name length and wrong for every other, so the
            //    error changed depending on whose name you picked up.
            dragging?.let { karigar ->
                Surface(
                    shape = CircleShape,
                    color = scheme.primary,
                    contentColor = scheme.onPrimary,
                    shadowElevation = DragShadow,
                    modifier = Modifier
                        .onGloballyPositioned { previewSize = it.size }
                        .offset {
                            IntOffset(
                                (dragPosition.x - containerOrigin.x - previewSize.width / 2f).roundToInt(),
                                (dragPosition.y - containerOrigin.y - previewSize.height / 2f).roundToInt()
                            )
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = AtelierSpacing.Cozy, vertical = AtelierSpacing.Compact)
                    ) {
                        KarigarIcon(modifier = Modifier.size(AtelierSpacing.Base))
                        Spacer(Modifier.width(AtelierSpacing.Compact))
                        Text(karigar.name, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }

    // #region 4. Dialogs

    if (addKarigarOpen) {
        NameDialog(
            title = "Add karigar",
            label = "Name",
            confirmLabel = "Add",
            onConfirm = {
                viewModel.addKarigar(it)
                addKarigarOpen = false
            },
            onDismiss = { addKarigarOpen = false }
        )
    }

    if (addActivityOpen) {
        NameDialog(
            title = "Add activity",
            label = "Activity",
            confirmLabel = "Add",
            onConfirm = {
                viewModel.addActivity(it)
                addActivityOpen = false
            },
            onDismiss = { addActivityOpen = false }
        )
    }

    person(renaming)?.let { karigar ->
        NameDialog(
            title = "Rename karigar",
            label = "Name",
            confirmLabel = "Save",
            initial = karigar.name,
            onConfirm = {
                viewModel.renameKarigar(karigar.id, it)
                renaming = null
            },
            onDismiss = { renaming = null }
        )
    }

    person(opened)?.let { karigar ->
        KarigarSheet(
            karigar = karigar,
            activities = state.activities,
            canMerge = state.karigars.size > 1,
            onAssign = { activity, on -> if (on) viewModel.assign(karigar.id, activity) else viewModel.unassign(karigar.id, activity) },
            onRename = {
                opened = null
                renaming = karigar.id
            },
            onMerge = {
                opened = null
                merging = karigar.id
            },
            onRemove = {
                opened = null
                viewModel.removeKarigar(karigar.id)
                scope.launch {
                    snackbars.showUndo("${karigar.name} moved to bin") { viewModel.restoreRemoved(Bin.itemEntryId(karigar.id)) }
                }
            },
            onDismiss = { opened = null }
        )
    }

    person(merging)?.let { from ->
        // Ranked, not alphabetical. Merging is nearly always a short form onto a full one,
        // and the answer being eleven names down a long list is how it felt the
        // first time. The likely one sits at the top, called out.
        val others = remember(from.id, state.karigars) {
            rankMergeTargets(from.name, state.karigars.filter { it.id != from.id })
        }
        MergeSheet(
            from = from,
            others = others,
            onPick = { into ->
                merging = null
                mergingInto = from.id to into.id
            },
            onDismiss = { merging = null }
        )
    }

    mergingInto?.let { (fromId, intoId) ->
        val from = person(fromId) ?: return@let
        val into = person(intoId) ?: return@let
        DangerDialog(
            title = "Merge ${from.name} into ${into.name}?",
            body = "Every design saying ${from.name} will say ${into.name} instead, and ${from.name} " +
                "comes off the Workshop list. This cannot be undone.",
            verb = "Merge",
            onDismiss = { mergingInto = null },
            onConfirm = {
                viewModel.mergeKarigar(from.id, into.id)
                mergingInto = null
            }
        )
    }

    // #endregion
}

// #endregion

// #region 2. The board

@Composable
internal fun HubSectionHeading(title: String, hint: String? = null, onAdd: (() -> Unit)? = null, addLabel: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            SectionHeader(title)
            hint?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = AtelierSpacing.Base)
                )
            }
        }
        onAdd?.let {
            IconButton(onClick = it) { Icon(Icons.Default.Add, contentDescription = addLabel) }
        }
    }
}

@Composable
private fun KarigarPool(
    karigars: List<Karigar>,
    dragging: Karigar?,
    onDragStart: (Karigar, Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onOpen: (Karigar) -> Unit,
    onAdd: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column {
        HubSectionHeading(
            "Karigars",
            "Tap a name to assign, rename or remove".takeIf { karigars.isNotEmpty() },
            onAdd.takeIf { karigars.isNotEmpty() },
            "Add karigar"
        )
        Spacer(Modifier.height(AtelierSpacing.Compact))
        if (karigars.isEmpty()) {
            EmptyState(
                Icons.Default.Groups,
                "No karigars yet",
                "Add the people who work for you",
                modifier = Modifier.fillMaxWidth(),
                actionLabel = "Add karigar",
                onAction = onAdd,
                scrollable = false
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
                verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
                modifier = Modifier.fillMaxWidth()
            ) {
                karigars.forEach { karigar ->
                    DraggableKarigarChip(
                        karigar = karigar,
                        isBeingDragged = dragging?.id == karigar.id,
                        isAssigned = karigar.activities.isNotEmpty(),
                        onDragStart = onDragStart,
                        onDrag = onDrag,
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragCancel,
                        onOpen = onOpen
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActivityDropZone(
    activity: String,
    assigned: List<Karigar>,
    isHovered: Boolean,
    isDragging: Boolean,
    onBounds: (Rect) -> Unit,
    onUnassign: (Karigar) -> Unit,
    onRemoveActivity: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    // Only outlined while a drag is in progress: a dashed edge on a resting card reads as an
    // empty slot rather than as a target, and five of them would make the board look broken.
    val border = when {
        isHovered -> scheme.primary
        isDragging -> scheme.outlineVariant
        else -> Color.Transparent
    }

    Surface(
        shape = AtelierShapes.CornerMedium,
        color = if (isHovered) scheme.primaryContainer else scheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = DropZoneMinHeight)
            .onGloballyPositioned { onBounds(Rect(it.positionInRoot(), it.size.toSize())) }
            .border(DropZoneBorder, border, AtelierShapes.CornerMedium)
    ) {
        Column(modifier = Modifier.padding(AtelierSpacing.Cozy)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ActivityIcon(
                    activity = activity,
                    modifier = Modifier.size(AtelierSpacing.Large),
                    tint = if (isHovered) scheme.onPrimaryContainer else scheme.onSurfaceVariant
                )
                Spacer(Modifier.width(AtelierSpacing.Compact))
                Text(
                    activity,
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = if (isHovered) scheme.onPrimaryContainer else scheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onRemoveActivity) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Move $activity to bin",
                        tint = scheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(AtelierSpacing.Compact))
            if (assigned.isEmpty()) {
                Text(
                    if (isDragging) "Drop here" else "Nobody assigned",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
                    verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
                ) {
                    assigned.forEach { karigar ->
                        AssignedChip(karigar.name) { onUnassign(karigar) }
                    }
                }
            }
        }
    }
}

// #endregion

// #region 3. Chips and dragging

@Composable
private fun DraggableKarigarChip(
    karigar: Karigar,
    isBeingDragged: Boolean,
    isAssigned: Boolean,
    onDragStart: (Karigar, Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onOpen: (Karigar) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var origin by remember { mutableStateOf(Offset.Zero) }

    Surface(
        shape = CircleShape,
        // The chip stays in place and dims while its copy is dragged, so the pool does not
        // reflow mid-gesture and move every other name out from under the finger.
        color = if (isBeingDragged) scheme.surfaceContainerHighest else scheme.secondaryContainer,
        contentColor = if (isBeingDragged) scheme.onSurfaceVariant else scheme.onSecondaryContainer,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
            .pointerInput(karigar.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { offset -> onDragStart(karigar, origin + offset) },
                    onDrag = { change, delta ->
                        change.consume()
                        onDrag(delta)
                    },
                    onDragEnd = { onDragEnd() },
                    onDragCancel = { onDragCancel() }
                )
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClickLabel = "Assign or edit", role = Role.Button) { onOpen(karigar) }
                .padding(horizontal = AtelierSpacing.Cozy, vertical = AtelierSpacing.Compact)
        ) {
            // A person, where the drag handle used to be. The hint above the activities
            // already says these can be dragged, and a name reads better with a face on it
            // than with a grab dot.
            KarigarIcon(modifier = Modifier.size(AtelierSpacing.Base))
            Spacer(Modifier.width(AtelierSpacing.Compact))
            Text(karigar.name, style = MaterialTheme.typography.labelLarge)
            // A tick once this person has work, so the pool answers "who have I not placed
            // yet" without reading every activity card below. Deliberately an addition
            // rather than a dimming: they are still draggable onto a second activity, and
            // greying them out would say the opposite.
            if (isAssigned && !isBeingDragged) {
                Spacer(Modifier.width(AtelierSpacing.Compact))
                Icon(
                    Icons.Default.Check,
                    contentDescription = "Assigned",
                    modifier = Modifier.size(AtelierSpacing.Base)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AssignedChip(name: String, onRemove: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = scheme.tertiaryContainer,
        contentColor = scheme.onTertiaryContainer
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = AtelierSpacing.Cozy)
        ) {
            KarigarIcon(modifier = Modifier.size(AtelierSpacing.Base))
            Spacer(Modifier.width(AtelierSpacing.Compact))
            Text(name, style = MaterialTheme.typography.labelLarge)
            IconButton(onClick = onRemove) {
                Icon(Icons.Default.Close, contentDescription = "Unassign $name")
            }
        }
    }
}

// #endregion

// #region 4. Sheets and dialogs

/** Everything that can be done with one person, including what a drag does. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun KarigarSheet(
    karigar: Karigar,
    activities: List<String>,
    canMerge: Boolean,
    onAssign: (activity: String, on: Boolean) -> Unit,
    onRename: () -> Unit,
    onMerge: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    AtelierSheet(onDismiss) {
        Text(
            karigar.name,
            style = MaterialTheme.typography.headlineSmallEmphasized,
            modifier = Modifier.semantics { heading() }
        )
        if (activities.isNotEmpty()) {
            SectionHeader("Work they do")
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                activities.forEachIndexed { i, activity ->
                    val on = activity in karigar.activities
                    SegmentedListItem(
                        checked = on,
                        onCheckedChange = { onAssign(activity, it) },
                        shapes = ListItemDefaults.segmentedShapes(i, activities.size),
                        colors = ListItemDefaults.segmentedColors(
                            containerColor = scheme.surfaceContainerHighest,
                            selectedContainerColor = scheme.secondaryContainer
                        ),
                        trailingContent = { Checkbox(checked = on, onCheckedChange = null) }
                    ) { Text(activity, style = MaterialTheme.typography.titleMediumEmphasized) }
                }
            }
        }
        val actions = listOfNotNull(
            "Rename" to onRename,
            ("Merge with another name" to onMerge).takeIf { canMerge },
            "Move to bin" to onRemove
        )
        Column(
            modifier = Modifier.padding(top = AtelierSpacing.Cozy),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            actions.forEachIndexed { i, (label, action) ->
                val destructive = i == actions.lastIndex
                SegmentedListItem(
                    onClick = action,
                    shapes = ListItemDefaults.segmentedShapes(i, actions.size),
                    colors = ListItemDefaults.segmentedColors(
                        containerColor = if (destructive) scheme.errorContainer else scheme.surfaceContainerHighest
                    )
                ) {
                    Text(label, style = MaterialTheme.typography.titleMediumEmphasized, color = if (destructive) scheme.onErrorContainer else scheme.onSurface)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MergeSheet(from: Karigar, others: List<Karigar>, onPick: (Karigar) -> Unit, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val (likely, rest) = others.partition { mergeCandidateScore(from.name, it.name) >= LIKELY_MERGE_SCORE }
    AtelierSheet(onDismiss) {
        Text(
            "Merge ${from.name} into",
            style = MaterialTheme.typography.headlineSmallEmphasized,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            "Pick the name to keep",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
        // One heading above the likely ones and one above the rest, so the top of the list
        // is obviously a suggestion and not just an order.
        listOf("Likely the same person" to likely, "Everyone else" to rest)
            .filter { it.second.isNotEmpty() }
            .forEach { (title, names) ->
                if (likely.isNotEmpty()) SectionHeader(title)
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    names.forEachIndexed { i, into ->
                        SegmentedListItem(
                            onClick = { onPick(into) },
                            shapes = ListItemDefaults.segmentedShapes(i, names.size),
                            colors = ListItemDefaults.segmentedColors(containerColor = scheme.surfaceContainerHighest),
                            leadingContent = { KarigarIcon(modifier = Modifier.size(AtelierSpacing.Large)) }
                        ) { Text(into.name, style = MaterialTheme.typography.titleMediumEmphasized) }
                    }
                }
            }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NameDialog(
    title: String,
    label: String,
    confirmLabel: String,
    initial: String = "",
    /** Why the name was refused; the dialog stays open to show it. */
    error: String? = null,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val field = rememberTextFieldState(initial)
    val text = field.text.toString()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                AuthField(
                    state = field,
                    label = label,
                    required = true,
                    isError = error != null,
                    errorText = error,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    onKeyboardAction = { if (text.isNotBlank()) onConfirm(text) },
                    container = MaterialTheme.colorScheme.surfaceContainerHighest
                )
                AuthErrorLine(error.orEmpty())
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text) },
                enabled = text.isNotBlank(),
                shapes = ButtonDefaults.shapes()
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
    )
}

// #endregion
