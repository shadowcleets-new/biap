/**
 * @file BusinessHubMenu.kt
 * @description The Business Hub's front door: two doors rather than one long screen.
 *
 * WHY THIS EXISTS:
 *   Everything the Hub holds had been stacked onto one scrolling screen - the karigar pool,
 *   what is out with them, and the activity board - and the owner had to get past all of it
 *   to reach any of it. The two halves are also read at completely different rhythms: who
 *   does what is a standing arrangement set up once, while what is out today changes daily.
 *   Putting them behind one tap each costs a tap and saves a scroll past something that was
 *   never the thing being looked for.
 *
 * Each row says what is behind it rather than only naming it, because "Work management" on
 * its own does not distinguish itself from "Karigars & activities" to anyone who
 * has not already used both.
 */
package com.sc.biap.ui.hub

// #region Imports
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sc.biap.data.AttributeDrift
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.FormMaxWidth
import com.sc.biap.ui.components.ScreenScaffold
import com.sc.biap.ui.components.SmallAction
// #endregion

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BusinessHubScreen(
    /** Null when shown as the Workshop tab, which has the app's own header instead. */
    onBack: (() -> Unit)?,
    onKarigarsAndActivities: () -> Unit,
    onWorkManagement: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BusinessHubViewModel = defaultBusinessHubViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val outWithKarigars by viewModel.outWithKarigars.collectAsStateWithLifecycle()
    val attributeDrifts by viewModel.attributeDrifts.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }
    val anyLate by viewModel.anyLate.collectAsStateWithLifecycle()
    var tidyingAttributes by remember { mutableStateOf(false) }

    LaunchedEffect(message) {
        message?.let {
            snackbars.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    LaunchedEffect(attributeDrifts.isEmpty()) {
        if (attributeDrifts.isEmpty()) tidyingAttributes = false
    }

    val people = state.karigars.size
    val activities = state.activities.size
    val piecesOut = outWithKarigars.sumOf { it.pieces }

    ScreenScaffold(
        maxContentWidth = FormMaxWidth,
        modifier = modifier,
        // As a tab, the app's own header and bottom bar already account for the system bars.
        contentWindowInsets = if (onBack == null) WindowInsets(0) else ScaffoldDefaults.contentWindowInsets,
        snackbarHost = { SnackbarHost(snackbars) },
        title = "Workshop",
        onBack = onBack
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Compact),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            val rows = if (attributeDrifts.isEmpty()) 3 else 4
            HubMenuRow(
                index = 0,
                count = rows,
                icon = Icons.Default.Groups,
                title = "Karigars & activities",
                body = "Who works here and what each of them does",
                // The standing arrangement, stated as counts so the row says whether it has
                // been set up without the owner having to open it to find out.
                status = when {
                    !state.loaded -> "Loading…"

                    people == 0 -> "No karigars yet"

                    else -> "$people ${if (people == 1) "karigar" else "karigars"} · " +
                        "$activities ${if (activities == 1) "activity" else "activities"}"
                },
                onClick = onKarigarsAndActivities
            )
            HubMenuRow(
                index = 1,
                count = rows,
                icon = Icons.Default.LocalShipping,
                title = "Work management",
                body = "Pieces out with karigars, and how long they have been gone",
                status = when {
                    piecesOut == 0 -> "Nothing out"

                    else -> "$piecesOut ${if (piecesOut == 1) "piece" else "pieces"} out " +
                        "with ${outWithKarigars.size} ${if (outWithKarigars.size == 1) "karigar" else "karigars"}" +
                        // Said in words too, not by the colour alone.
                        if (anyLate) " · Some need chasing" else ""
                },
                // Something overdue is the one fact worth carrying to the front door, since
                // the whole point of the screen behind it is noticing before being told.
                alert = anyLate,
                onClick = onWorkManagement
            )
            HubMenuRow(
                index = 2,
                count = rows,
                icon = Icons.Default.Tune,
                title = "Sizes",
                body = "The sizes you pick from when you add a design",
                status = com.sc.biap.data.HouseSizes.sizes.joinToString(", ") { com.sc.biap.util.SizeUtils.label(it) },
                onClick = onSettings
            )
            if (attributeDrifts.isNotEmpty()) {
                HubMenuRow(
                    index = 3,
                    count = rows,
                    icon = Icons.Default.AutoFixHigh,
                    title = "Attribute spellings",
                    body = "Same fabric, work or colour written more than one way",
                    status = "${attributeDrifts.size} ${if (attributeDrifts.size == 1) "group needs" else "groups need"} tidying",
                    onClick = { tidyingAttributes = true }
                )
            }
        }
    }

    if (tidyingAttributes && attributeDrifts.isNotEmpty()) {
        var asking by remember { mutableStateOf<Respelling?>(null) }
        AttributeTidySheet(
            drifts = attributeDrifts,
            onUnify = { field, from, to -> asking = Respelling(field, from, to, viewModel.designsToRespell(field, from, to)) },
            onDismiss = { tidyingAttributes = false }
        )
        asking?.let { change ->
            DangerDialog(
                title = "Change spelling on ${change.count} ${if (change.count == 1) "design" else "designs"}?",
                body = "Their ${change.field} will read \"${change.to}\". The other spellings are replaced",
                verb = "Change spelling",
                onDismiss = { asking = null },
                onConfirm = {
                    asking = null
                    viewModel.unifyAttribute(change.field, change.from, change.to)
                }
            )
        }
    }
}

private class Respelling(val field: String, val from: Set<String>, val to: String, val count: Int)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AttributeTidySheet(
    drifts: List<AttributeDrift>,
    onUnify: (field: String, fromValues: Set<String>, toValue: String) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    AtelierSheet(onDismiss) {
        Text(
            "Tidy attribute spellings",
            style = MaterialTheme.typography.headlineSmallEmphasized,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            "Pick the spelling to keep for each field. Every active design with one of " +
                "the other spellings will update to match.",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
        drifts.forEach { drift ->
            var selected by remember(drift.field, drift.value.spellings) {
                mutableStateOf(drift.value.canonical)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AtelierShapes.CornerMedium)
                    .background(scheme.surfaceContainerHighest)
                    .padding(AtelierSpacing.Cozy),
                verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = drift.field,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${drift.value.uses} uses",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                    drift.orderedSpellings.forEach { spelling ->
                        FilterChip(
                            selected = spelling == selected,
                            onClick = { selected = spelling },
                            label = { Text(spelling) }
                        )
                    }
                }
                SmallAction(
                    label = "Use \"$selected\"",
                    onClick = { onUnify(drift.field, drift.value.spellings, selected) },
                    modifier = Modifier.align(Alignment.End)
                )
            }
        }
        TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes(), modifier = Modifier.align(Alignment.End)) {
            Text("Done")
        }
    }
}

// #region Pieces

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HubMenuRow(
    index: Int,
    count: Int,
    icon: ImageVector,
    title: String,
    body: String,
    status: String,
    onClick: () -> Unit,
    alert: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    val ink = if (alert) scheme.onErrorContainer else scheme.onSurface
    val quietInk = if (alert) scheme.onErrorContainer else scheme.onSurfaceVariant
    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = if (alert) scheme.errorContainer else scheme.surfaceContainerHigh
        ),
        leadingContent = { Icon(icon, contentDescription = null, tint = ink) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = quietInk) },
        supportingContent = {
            Column {
                Text(body, color = quietInk)
                Text(status, style = MaterialTheme.typography.labelLarge, color = ink)
            }
        }
    ) { Text(title, style = MaterialTheme.typography.titleMediumEmphasized, color = ink) }
}
// #endregion
