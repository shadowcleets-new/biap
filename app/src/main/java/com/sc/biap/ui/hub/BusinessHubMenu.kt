package com.sc.biap.ui.hub

// #region Imports
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sc.biap.data.AttributeDrift
// #endregion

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
 * its own does not distinguish itself from "Karigar and activities management" to anyone who
 * has not already used both.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BusinessHubScreen(
    /** Null when shown as the Workshop tab, which has the app's own header instead. */
    onBack: (() -> Unit)?,
    onKarigarsAndActivities: () -> Unit,
    onWorkManagement: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BusinessHubViewModel = defaultBusinessHubViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val outWithKarigars by viewModel.outWithKarigars.collectAsStateWithLifecycle()
    val attributeDrifts by viewModel.attributeDrifts.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }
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

    Scaffold(
        modifier = modifier,
        // As a tab, the app's own header and bottom bar already account for the system bars.
        contentWindowInsets = if (onBack == null) WindowInsets(0) else ScaffoldDefaults.contentWindowInsets,
        snackbarHost = { SnackbarHost(snackbars) },
        topBar = {
            if (onBack != null) {
                TopAppBar(
                    title = { Text("Business Hub") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HubMenuRow(
                icon = Icons.Default.Groups,
                title = "Karigar and activities management",
                body = "Who works here and what each of them does.",
                // The standing arrangement, stated as counts so the row says whether it has
                // been set up without the owner having to open it to find out.
                status = when {
                    people == 0 -> "No karigars yet"
                    else -> "$people ${if (people == 1) "karigar" else "karigars"} · " +
                        "$activities ${if (activities == 1) "activity" else "activities"}"
                },
                onClick = onKarigarsAndActivities,
            )
            HubMenuRow(
                icon = Icons.Default.LocalShipping,
                title = "Work management",
                body = "Pieces out with karigars, and how long they have been gone.",
                status = when {
                    piecesOut == 0 -> "Nothing out"
                    else -> "$piecesOut ${if (piecesOut == 1) "piece" else "pieces"} out " +
                        "with ${outWithKarigars.size} ${if (outWithKarigars.size == 1) "karigar" else "karigars"}"
                },
                // Something overdue is the one fact worth carrying to the front door, since
                // the whole point of the screen behind it is noticing before being told.
                alert = outWithKarigars.any { it.oldestDaysOut >= com.sc.biap.data.JOB_OVERDUE_DAYS },
                onClick = onWorkManagement,
            )
            HubMenuRow(
                icon = Icons.Default.Tune,
                title = "Settings",
                body = "Choices made once for the whole business.",
                status = "Sizes: " + com.sc.biap.data.HouseSizes.sizes.joinToString(", ") { com.sc.biap.util.SizeUtils.label(it) },
                onClick = onSettings,
            )
            if (attributeDrifts.isNotEmpty()) {
                HubMenuRow(
                    icon = Icons.Default.AutoFixHigh,
                    title = "Attribute spellings",
                    body = "Same fabric, work or colour written more than one way.",
                    status = "${attributeDrifts.size} ${if (attributeDrifts.size == 1) "group needs" else "groups need"} tidying",
                    onClick = { tidyingAttributes = true },
                )
            }
        }
    }

    if (tidyingAttributes && attributeDrifts.isNotEmpty()) {
        AttributeTidyDialog(
            drifts = attributeDrifts,
            onUnify = viewModel::unifyAttribute,
            onDismiss = { tidyingAttributes = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttributeTidyDialog(
    drifts: List<AttributeDrift>,
    onUnify: (field: String, fromValues: Set<String>, toValue: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tidy attribute spellings") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    "Pick the spelling to keep for each field. Every active design with one of " +
                        "the other spellings will update to match.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
                drifts.forEach { drift ->
                    var selected by remember(drift.field, drift.value.spellings) {
                        mutableStateOf(drift.value.canonical)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(scheme.surfaceContainerHigh)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = drift.field,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${drift.value.uses} uses",
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            drift.orderedSpellings.forEach { spelling ->
                                FilterChip(
                                    selected = spelling == selected,
                                    onClick = { selected = spelling },
                                    label = { Text(spelling) },
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(
                                onClick = {
                                    onUnify(drift.field, drift.value.spellings, selected)
                                }
                            ) {
                                Text("Use \"$selected\"")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

// #region Pieces

@Composable
private fun HubMenuRow(
    icon: ImageVector,
    title: String,
    body: String,
    status: String,
    onClick: () -> Unit,
    alert: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (alert) scheme.errorContainer else scheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (alert) scheme.onErrorContainer else scheme.onSurface
        val quietInk = if (alert) scheme.onErrorContainer else scheme.onSurfaceVariant
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = ink)
            Spacer(Modifier.size(2.dp))
            Text(body, style = MaterialTheme.typography.bodySmall, color = quietInk)
            Spacer(Modifier.size(6.dp))
            Text(status, style = MaterialTheme.typography.labelLarge, color = ink)
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = quietInk,
        )
    }
}
// #endregion
