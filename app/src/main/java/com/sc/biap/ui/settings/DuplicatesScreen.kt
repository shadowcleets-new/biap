/**
 * @file DuplicatesScreen.kt
 * @description Settings › Possible duplicates: saved designs with the same or a close name, or
 *   close photos, compared on this phone. It only lists them; a person opens one and decides.
 */
package com.sc.biap.ui.settings

// #region Imports
import android.app.Application
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.DuplicateCheck
import com.sc.biap.data.DuplicatePair
import com.sc.biap.data.NameMatch
import com.sc.biap.scan.DuplicateMemory
import com.sc.biap.scan.PhotoScores
import com.sc.biap.scan.ScanEngine
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.components.DesignRow
import com.sc.biap.ui.components.EmptyState
import com.sc.biap.ui.components.LoadingState
import com.sc.biap.ui.components.ScreenScaffold
import com.sc.biap.ui.components.itemMotion
import com.sc.biap.ui.components.showUndo
import com.sc.biap.ui.design.placeText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
// #endregion

// #region State
/** [pairs] is null while comparing. [photosFailed]: only names were compared. */
data class DuplicatesState(
    val pairs: List<DuplicatePair>? = null,
    val notCompared: Int = 0,
    val photosFailed: Boolean = false,
    /** Scanner check has set thresholds; without them photo pairs are only the closest ones. */
    val calibrated: Boolean = false
)

class DuplicatesViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = DefaultDataRepository.getInstance(app)
    private val engine = ScanEngine.get(app)
    private val memory = DuplicateMemory(app)
    private val apart = MutableStateFlow(memory.apart)
    private val attempt = MutableStateFlow(0)
    val state = MutableStateFlow(DuplicatesState())

    init {
        viewModelScope.launch {
            repository.isDatabaseReady.first { it }
            combine(repository.biData, apart, attempt) { data, keptApart, _ -> data.designs to keptApart }.collectLatest { (designs, keptApart) ->
                var failed = false
                val photos = try {
                    engine.pairScores(designs)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("Duplicates", "photo check failed", e)
                    failed = true
                    PhotoScores(emptyMap())
                }
                val thresholds = memory.thresholds
                val pairs = withContext(Dispatchers.Default) { DuplicateCheck.pairs(designs, photos.byDesign, thresholds, keptApart) }
                state.value = DuplicatesState(pairs, photos.notCompared, failed, thresholds != null)
            }
        }
    }

    fun retry() {
        state.value = DuplicatesState()
        attempt.value++
    }

    fun setApart(key: String, on: Boolean) {
        memory.apart = if (on) memory.apart + key else memory.apart - key
        apart.value = memory.apart
    }
}
// #endregion

// #region Screen
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DuplicatesScreen(
    onBack: () -> Unit,
    onOpenDesign: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DuplicatesViewModel = viewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val pairs = state.pairs

    ScreenScaffold(
        title = "Possible duplicates",
        onBack = onBack,
        modifier = modifier,
        subtitle = pairs?.size?.takeIf { it > 0 }?.let { if (it == 1) "1 pair" else "$it pairs" },
        snackbarHost = { SnackbarHost(snackbars) }
    ) { padding ->
        if (pairs == null) {
            LoadingState(Modifier.fillMaxSize().padding(padding))
            return@ScreenScaffold
        }
        val note = listOfNotNull(
            if (state.photosFailed) "Photos could not be compared, so this compares names only" else null,
            state.notCompared.takeIf { it > 0 && !state.photosFailed }?.let {
                if (it == 1) "1 design has no photo on this phone and is compared by name only" else "$it designs have no photo on this phone and are compared by name only"
            }
        ).joinToString(" · ")
        if (pairs.isEmpty()) {
            EmptyState(
                if (state.photosFailed) Icons.Default.ErrorOutline else Icons.Default.ContentCopy,
                "No likely duplicates",
                note.ifEmpty { "No two designs have a matching name or photo" },
                modifier = Modifier.fillMaxSize().padding(padding),
                actionLabel = if (state.photosFailed) "Try again" else null,
                onAction = viewModel::retry
            )
            return@ScreenScaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Compact),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)
        ) {
            if (note.isNotEmpty()) {
                item {
                    Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (state.photosFailed) TextButton(onClick = viewModel::retry, shapes = ButtonDefaults.shapes()) { Text("Try again") }
                }
            }
            items(pairs, key = { DuplicateCheck.pairKey(it.first.id, it.second.id) }) { pair ->
                val key = DuplicateCheck.pairKey(pair.first.id, pair.second.id)
                val why = when (pair.name) {
                    NameMatch.STRONG -> "Same name"
                    NameMatch.WEAK -> "Close name"
                    null -> if (state.calibrated) "Close photo" else "Closest photo"
                }
                Column(itemMotion(), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    listOf(pair.first, pair.second).forEachIndexed { index, design ->
                        DesignRow(design, index, 2, supporting = "${placeText(design)} · $why", onClick = { onOpenDesign(design.id) })
                    }
                    TextButton(
                        onClick = {
                            viewModel.setApart(key, true)
                            scope.launch { snackbars.showUndo("Kept as two designs") { viewModel.setApart(key, false) } }
                        },
                        shapes = ButtonDefaults.shapes()
                    ) { Text("Not a duplicate") }
                }
            }
        }
    }
}
// #endregion
