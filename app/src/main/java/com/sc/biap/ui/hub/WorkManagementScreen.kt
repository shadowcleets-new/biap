/**
 * @file WorkManagementScreen.kt
 * @description Where the goods are - samples, production and alterations in one list.
 *
 * WRITTEN FOR THE WHOLE WORKSHOP, NOT THE OWNER:
 *   Every card answers four things and nothing else - who has it, what, how long, and one
 *   button for what happens next. No card offers a second-best action; anything rarer lives
 *   behind opening the card. A person who has never used the app should be able to read a
 *   row and act on it without being taught.
 *
 *   Colour means one thing here: red is "chase this". Nothing else is coloured, so red never
 *   has to compete for attention with decoration.
 */
package com.sc.biap.ui.hub

// #region Imports
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumExtendedFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.JobWork
import com.sc.biap.data.WorkKind
import com.sc.biap.data.WorkLot
import com.sc.biap.data.label
import com.sc.biap.data.overdueDays
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.horizontalFadingEdges
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.EmptyState
import com.sc.biap.ui.components.FabClearance
import com.sc.biap.ui.components.LoadingState
import com.sc.biap.ui.components.ScreenScaffold
import com.sc.biap.ui.components.SmallAction
import com.sc.biap.ui.components.VoiceNotePlayer
import com.sc.biap.ui.components.WorkPhotoThumbnail
import com.sc.biap.ui.components.itemMotion
import com.sc.biap.ui.main.DesignThumbnail
// #endregion

private val LotThumbnailSize = 56.dp

@Composable
fun defaultWorkManagementViewModel(): WorkManagementViewModel {
    val context = LocalContext.current
    return viewModel { WorkManagementViewModel(DefaultDataRepository.getInstance(context)) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WorkManagementScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WorkManagementViewModel = defaultWorkManagementViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lots by viewModel.visibleLots.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }
    val now = remember { System.currentTimeMillis() }

    var adding by remember { mutableStateOf(false) }
    var receiving by remember { mutableStateOf<WorkLot?>(null) }
    var finishing by remember { mutableStateOf<WorkLot?>(null) }
    var rejecting by remember { mutableStateOf<JobWork?>(null) }
    val listState = rememberLazyListState()
    val atTop by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }

    LaunchedEffect(message) {
        message?.let {
            snackbars.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    ScreenScaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbars) },
        title = "Work management",
        onBack = onBack,
        floatingActionButton = {
            MediumExtendedFloatingActionButton(
                onClick = { adding = true },
                expanded = atTop,
                icon = { Icon(Icons.Default.Add, contentDescription = "Add work") },
                text = { Text("Add work") }
            )
        }
    ) { padding ->
        if (!state.loaded) {
            LoadingState(Modifier.fillMaxSize().padding(padding))
            return@ScreenScaffold
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(
                start = AtelierSpacing.Base,
                end = AtelierSpacing.Base,
                top = AtelierSpacing.Micro,
                bottom = FabClearance
            ),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
        ) {
            item(key = "summary") {
                WorkSummary(piecesOut = state.piecesOut, overdue = state.overdue)
            }

            item(key = "filters") {
                KindFilters(
                    selected = filter,
                    counts = state.countByKind,
                    onSelect = viewModel::setFilter
                )
            }

            // Samples that have arrived and are waiting on a yes or a no. Kept above the
            // outstanding work because it is the only thing here that is waiting on the
            // OWNER rather than on a karigar.
            if (state.awaitingDecision.isNotEmpty() && filter.let { it == null || it == WorkKind.SAMPLE }) {
                item(key = "decide-heading") {
                    HubSectionHeading("Waiting on you", "Samples that have arrived")
                }
                items(state.awaitingDecision.size, key = { "d-" + state.awaitingDecision[it].id }) { i ->
                    val sample = state.awaitingDecision[i]
                    Box(itemMotion()) {
                        SampleDecisionCard(
                            sample = sample,
                            onApprove = { viewModel.decideSample(sample.id, true) },
                            onReject = { rejecting = sample }
                        )
                    }
                }
            }

            if (lots.isEmpty()) {
                item(key = "empty") { NothingOutYet(filter) }
            } else {
                items(lots.size, key = { lots[it].lotId }) { i ->
                    val lot = lots[i]
                    Box(itemMotion()) {
                        WorkLotCard(
                            lot = lot,
                            design = state.designsById[lot.designId],
                            now = now,
                            onReceive = { receiving = lot },
                            onFinish = { finishing = lot }
                        )
                    }
                }
            }
        }
    }

    if (adding) {
        AddWorkScreen(
            state = state,
            onDismiss = { adding = false },
            onSample = viewModel::startSample,
            onProduction = viewModel::startProduction,
            onAlteration = viewModel::startAlteration
        )
    }

    receiving?.let { lot ->
        ReceiveLotSheet(
            lot = lot,
            onConfirmWhole = {
                viewModel.receiveWholeLot(lot)
                receiving = null
            },
            onConfirmRow = { rowId, qty ->
                viewModel.receive(rowId, qty)
                receiving = null
            },
            onDismiss = { receiving = null }
        )
    }

    rejecting?.let { sample ->
        DangerDialog(
            title = "Reject this sample?",
            body = "${sample.designName.ifBlank { "The sample" }} from ${sample.karigar} is not added to your catalogue, " +
                "and it leaves this list. This cannot be undone.",
            verb = "Reject",
            onDismiss = { rejecting = null },
            onConfirm = {
                viewModel.decideSample(sample.id, false)
                rejecting = null
            }
        )
    }

    finishing?.let { lot ->
        FinishLotDialog(
            lot = lot,
            onConfirm = {
                viewModel.close(lot)
                finishing = null
            },
            onDismiss = { finishing = null }
        )
    }
}

// #region Summary and filters

/** The two numbers the screen exists to show, said in words rather than as a chart. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WorkSummary(piecesOut: Int, overdue: Int) {
    val scheme = MaterialTheme.colorScheme
    Column {
        Text(
            when (piecesOut) {
                0 -> "Nothing out"
                1 -> "1 piece out"
                else -> "$piecesOut pieces out"
            },
            style = MaterialTheme.typography.headlineSmallEmphasized,
            color = scheme.onSurface
        )
        if (overdue > 0) {
            Text(
                if (overdue == 1) "1 needs chasing" else "$overdue need chasing",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.error
            )
        }
    }
}

/**
 * Narrowing, not navigating.
 *
 * Chips rather than tabs so that the default view is EVERYTHING. The screen's whole job is
 * answering "what is out"; a tabbed version answers a third of it three times.
 */
@Composable
private fun KindFilters(
    selected: WorkKind?,
    counts: Map<WorkKind, Int>,
    onSelect: (WorkKind?) -> Unit
) {
    val scrollState = rememberScrollState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalFadingEdges(scrollState)
            .horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text("All") }
        )
        WorkKind.entries.forEach { kind ->
            val n = counts[kind] ?: 0
            FilterChip(
                selected = selected == kind,
                onClick = { onSelect(if (selected == kind) null else kind) },
                label = { Text(if (n > 0) "${kind.label} $n" else kind.label) }
            )
        }
    }
}
// #endregion

// #region The card

/**
 * One lot, as a row anybody can act on.
 *
 * Days out is shown on every card, not only the late ones, because the question is not "is
 * this late" but "how long has he had them" - and because a number that only appears when
 * something is wrong teaches nobody what normal looks like.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WorkLotCard(
    lot: WorkLot,
    design: com.sc.biap.data.Design?,
    now: Long,
    onReceive: () -> Unit,
    onFinish: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val late = lot.isOverdue(now)
    val days = lot.daysOut(now)
    val ink = if (late) scheme.onErrorContainer else scheme.onSurface
    val quiet = if (late) scheme.onErrorContainer else scheme.onSurfaceVariant

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AtelierShapes.CornerLarge)
            .background(if (late) scheme.errorContainer else scheme.surfaceContainerHigh)
            .padding(AtelierSpacing.Base),
        verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                lot.kind.label,
                style = MaterialTheme.typography.labelSmall,
                color = quiet,
                modifier = Modifier.weight(1f)
            )
            Text(
                buildString {
                    append(lot.karigar)
                    append(" · ")
                    append(
                        when (days) {
                            0 -> "today"
                            1 -> "1 day"
                            else -> "$days days"
                        }
                    )
                },
                style = MaterialTheme.typography.labelLarge,
                color = ink
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            // The lot's OWN photo wins over the design's. On an alteration it shows the
            // fault, which is the thing being decided about; the catalogue photo shows the
            // garment as it is supposed to look, which is not the question.
            val ownPhotoPath = lot.photoPath
            val ownPhotoRef = lot.rows.firstNotNullOfOrNull { it.photoRef }
            when {
                !ownPhotoPath.isNullOrBlank() || !ownPhotoRef.isNullOrBlank() -> {
                    WorkPhotoThumbnail(
                        photoPath = ownPhotoPath,
                        photoRef = ownPhotoRef,
                        contentDescription = "Photo of the work"
                    )
                    Spacer(Modifier.width(AtelierSpacing.Cozy))
                }

                design != null -> {
                    Box(
                        modifier = Modifier
                            .size(LotThumbnailSize)
                            .clip(AtelierShapes.CornerSmall)
                            .background(scheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center
                    ) { DesignThumbnail(design, LotThumbnailSize) }
                    Spacer(Modifier.width(AtelierSpacing.Cozy))
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    lot.rows.first().titleOr(design?.name),
                    style = MaterialTheme.typography.titleMedium,
                    color = ink
                )
                val detail = buildString {
                    if (lot.batchNumber > 0) append("Batch ${lot.batchNumber} · ")
                    append("${lot.outstanding} of ${lot.sent}")
                    if (lot.received > 0) append(" still out")
                }
                Text(detail, style = MaterialTheme.typography.bodySmall, color = quiet)
                if (lot.sizeBreakdown.isNotBlank()) {
                    Text(
                        lot.sizeBreakdown,
                        style = MaterialTheme.typography.bodySmall,
                        color = quiet
                    )
                }
            }
        }

        if (lot.note.isNotBlank()) {
            Text(lot.note, style = MaterialTheme.typography.bodySmall, color = quiet)
        }

        val ownVoicePath = lot.voicePath
        val ownVoiceRef = lot.rows.firstNotNullOfOrNull { it.voiceRef }
        if (!ownVoicePath.isNullOrBlank() || !ownVoiceRef.isNullOrBlank()) {
            VoiceNotePlayer(voicePath = ownVoicePath, voiceRef = ownVoiceRef)
        }

        if (late) {
            Text(
                "With ${lot.karigar} for $days days - more than ${lot.kind.overdueDays}. Worth a call.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onErrorContainer
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            // One primary action. Anything rarer is behind Finish, which is deliberately
            // the quieter of the two.
            SmallAction(if (lot.kind == WorkKind.SAMPLE) "Sample arrived" else "Received", onReceive)
            TextButton(onClick = onFinish, shapes = ButtonDefaults.shapes()) {
                Text("Finish", color = quiet)
            }
        }
    }
}

/** A sample that has come back and is waiting on a yes or a no. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SampleDecisionCard(
    sample: JobWork,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AtelierShapes.CornerLarge)
            .background(scheme.secondaryContainer)
            .padding(AtelierSpacing.Base),
        verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!sample.photoPath.isNullOrBlank() || !sample.photoRef.isNullOrBlank()) {
                WorkPhotoThumbnail(
                    photoPath = sample.photoPath,
                    photoRef = sample.photoRef,
                    contentDescription = "Photo of the sample"
                )
                Spacer(Modifier.width(AtelierSpacing.Cozy))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    sample.designName.ifBlank { "Untitled sample" },
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSecondaryContainer
                )
                Text(
                    "From ${sample.karigar}",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSecondaryContainer
                )
            }
        }
        if (!sample.voicePath.isNullOrBlank() || !sample.voiceRef.isNullOrBlank()) {
            VoiceNotePlayer(voicePath = sample.voicePath, voiceRef = sample.voiceRef)
        }
        Text(
            "Approving adds it to your catalogue so you can show it and order a run",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSecondaryContainer
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            SmallAction("Approve", onApprove)
            TextButton(onClick = onReject, shapes = ButtonDefaults.shapes()) {
                Text("Not this one", color = scheme.onSecondaryContainer)
            }
        }
    }
}
// #endregion

// #region Empty

/**
 * The empty state, which exists to teach rather than to apologise: it names the path to the
 * thing, because a reader cannot find that out by exploring an empty screen.
 */
@Composable
internal fun NothingOutYet(filter: WorkKind? = null) {
    EmptyState(
        Icons.Default.LocalShipping,
        if (filter == null) "Nothing is out at the moment" else "No ${filter.label.lowercase()} work out at the moment",
        "Work with a karigar shows here. Tap Add work, or open a design and tap a size to make more or send pieces out",
        modifier = Modifier.fillMaxWidth(),
        scrollable = false
    )
}
// #endregion
