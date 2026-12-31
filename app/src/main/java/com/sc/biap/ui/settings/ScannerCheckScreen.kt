/**
 * @file ScannerCheckScreen.kt
 * @description Debug builds only. Measures on this phone how far apart different designs score,
 *   and how close the same design scores when photographed again, then sets when a photo counts
 *   as a likely match. It keeps numbers only; re-shot photos are deleted once scored.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. STATE
 * 3. MAIN EXPORT
 * 4. PIECES
 */
package com.sc.biap.ui.settings

// #region 1. Imports
import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.data.PhotoThresholds
import com.sc.biap.scan.Calibration
import com.sc.biap.scan.DuplicateMemory
import com.sc.biap.scan.DuplicateScores
import com.sc.biap.scan.Reshot
import com.sc.biap.scan.ScanEngine
import com.sc.biap.security.AppLock
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.DesignRow
import com.sc.biap.ui.components.FormMaxWidth
import com.sc.biap.ui.components.ScreenScaffold
import com.sc.biap.ui.components.rememberPhotoCropper
import com.sc.biap.util.FileUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
// #endregion

private const val NEEDED = DuplicateScores.MIN_SAMPLES

// #region 2. State
data class ScannerCheckState(
    val others: List<Float> = emptyList(),
    /** (done, total) while different designs are being compared. */
    val comparing: Pair<Int, Int>? = null,
    val reshots: List<Reshot> = emptyList(),
    val scoring: Boolean = false,
    val inUse: PhotoThresholds? = null,
    val error: String? = null
) {
    val calibration: Calibration? get() = DuplicateScores.calibrate(reshots.map { it.own }, others)
}

class ScannerCheckViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = DefaultDataRepository.getInstance(app)
    private val engine = ScanEngine.get(app)
    private val memory = DuplicateMemory(app)
    val state = MutableStateFlow(ScannerCheckState(reshots = memory.reshots, inUse = memory.thresholds))

    private suspend fun designs(): List<Design> {
        repository.isDatabaseReady.first { it }
        return repository.biData.value.designs
    }

    fun compare() {
        if (state.value.comparing != null) return
        state.update { it.copy(comparing = 0 to 0, error = null) }
        viewModelScope.launch {
            try {
                val others = engine.nearestOthers(designs()) { done, total -> state.update { it.copy(comparing = done to total) } }
                state.update { it.copy(others = others, comparing = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScannerCheck", "compare failed", e)
                state.update { it.copy(comparing = null, error = "The designs could not be compared") }
            }
        }
    }

    /** Scores one re-shot of [designId], then deletes the photo files in [files]. */
    fun score(photo: Uri, designId: String, files: List<Uri>) {
        state.update { it.copy(scoring = true, error = null) }
        viewModelScope.launch {
            val shot = try {
                engine.reshot(photo, designId, designs())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScannerCheck", "scoring failed", e)
                null
            } finally {
                files.forEach(::delete)
            }
            if (shot != null) memory.reshots = memory.reshots + shot
            state.update {
                it.copy(scoring = false, reshots = memory.reshots, error = if (shot == null) "That photo could not be used. Take it again" else null)
            }
        }
    }

    fun delete(file: Uri) {
        runCatching { getApplication<Application>().contentResolver.delete(file, null, null) }
            .onFailure { Log.w("ScannerCheck", "temporary photo not deleted", it) }
    }

    fun use(thresholds: PhotoThresholds?) {
        memory.thresholds = thresholds
        state.update { it.copy(inUse = thresholds) }
    }

    fun clearReshots() {
        memory.reshots = emptyList()
        state.update { it.copy(reshots = emptyList()) }
    }
}
// #endregion

// #region 3. Main export
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ScannerCheckScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ScannerCheckViewModel = viewModel()
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    var picking by rememberSaveable { mutableStateOf(false) }
    var startingOver by rememberSaveable { mutableStateOf(false) }
    var designId by rememberSaveable { mutableStateOf<String?>(null) }
    var captured by rememberSaveable { mutableStateOf<String?>(null) }

    val crop = rememberPhotoCropper { cropped ->
        val id = designId ?: return@rememberPhotoCropper
        viewModel.score(cropped, id, listOfNotNull(cropped, captured?.let(Uri::parse)))
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        AppLock.endTrustedFlow()
        val photo = captured?.let(Uri::parse) ?: return@rememberLauncherForActivityResult
        if (taken) crop(photo) else viewModel.delete(photo)
    }

    fun takePhoto(id: String) {
        designId = id
        // A shot that was never cropped is still in the cache.
        captured?.let { viewModel.delete(Uri.parse(it)) }
        try {
            val uri = FileUtils.createCameraTempUri(context)
            captured = uri.toString()
            AppLock.beginTrustedFlow()
            camera.launch(uri)
        } catch (e: Exception) {
            AppLock.endTrustedFlow()
            Log.w("ScannerCheck", "camera did not open", e)
        }
    }

    ScreenScaffold(maxContentWidth = FormMaxWidth, title = "Scanner check", onBack = onBack, modifier = modifier) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(AtelierSpacing.Base),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
        ) {
            Note(
                "This teaches BIAP to notice when a new photo shows a design you already have. You only do it once. " +
                    "The photos taken here are deleted straight away and never leave this phone."
            )
            state.error?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }

            Heading("Step 1: compare your designs")
            val comparing = state.comparing
            val compared = state.others.size
            if (comparing != null) {
                Note("Compared ${comparing.first} of ${comparing.second}")
                LinearWavyProgressIndicator(progress = { if (comparing.second == 0) 0f else comparing.first / comparing.second.toFloat() })
            } else {
                Note(
                    when {
                        compared == 0 -> "BIAP looks through the photos you have saved. You only need to wait."
                        compared < NEEDED -> "$compared of $NEEDED designs compared. Add photos to more designs, then compare again."
                        else -> "Done · $compared designs compared"
                    }
                )
                FilledTonalButton(onClick = viewModel::compare, shapes = ButtonDefaults.shapes()) {
                    Text(if (compared == 0) "Compare designs" else "Compare again")
                }
            }

            Heading("Step 2: photograph designs again")
            val taken = state.reshots.size
            Note("Pick a saved design and take a new photo of it. Do this for $NEEDED designs or more, about 20 is best.")
            Note(if (taken < NEEDED) "$taken of $NEEDED photos taken" else "Done · $taken photos taken")
            if (taken in 1 until NEEDED) LinearWavyProgressIndicator(progress = { taken / NEEDED.toFloat() })
            if (taken > 0) Note("BIAP found the right design for ${state.reshots.count { it.first }} of $taken")
            if (state.scoring) {
                LoadingIndicator()
            } else {
                FilledTonalButton(onClick = { picking = true }, shapes = ButtonDefaults.shapes()) { Text("Take photo") }
            }
            if (taken > 0) {
                TextButton(onClick = { startingOver = true }, shapes = ButtonDefaults.shapes()) { Text("Start over") }
            }

            Heading("Step 3: turn it on")
            val found = state.calibration
            val inUse = state.inUse
            Note(
                when {
                    inUse == null -> "Off now. A new photo only shows you a list of similar designs."
                    inUse.dup == null -> "On now. A new photo shows similar designs, and BIAP asks only when the name is close too."
                    else -> "On now. BIAP asks when a new photo looks like a design you already have."
                }
            )
            if (found == null) {
                if (inUse == null) Note("Finish steps 1 and 2 to turn it on")
            } else if (found.thresholds != inUse) {
                Note(
                    if (found.thresholds.dup == null) {
                        "Your designs look too alike to be told apart by photo alone, so BIAP would ask only when the name is close too"
                    } else {
                        "In your test, BIAP noticed ${found.caught} of ${found.reshots} photos, " +
                            "and would ask by mistake about ${found.wrong} of ${found.others} designs"
                    }
                )
                Button(onClick = { viewModel.use(found.thresholds) }, shapes = ButtonDefaults.shapes()) {
                    Text(if (inUse == null) "Turn on" else "Use the new test")
                }
            }
            if (inUse != null) {
                TextButton(onClick = { viewModel.use(null) }, shapes = ButtonDefaults.shapes()) { Text("Turn off") }
            }
        }
    }

    if (startingOver) {
        DangerDialog(
            title = "Start over?",
            body = "You will need to take the photos in step 2 again",
            verb = "Start over",
            onDismiss = { startingOver = false },
            onConfirm = {
                startingOver = false
                viewModel.clearReshots()
            }
        )
    }
    if (picking) {
        DesignPicker(onDismiss = { picking = false }) {
            picking = false
            takePhoto(it)
        }
    }
}
// #endregion

// #region 4. Pieces
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DesignPicker(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val data by remember { DefaultDataRepository.getInstance(context) }.biData.collectAsStateWithLifecycle()
    val designs = remember(data.designs) { data.designs.filter { it.photos.isNotEmpty() }.sortedBy { it.name.lowercase() } }
    AtelierSheet(onDismiss, scrollable = false) {
        Heading("Which design?")
        if (designs.isEmpty()) Note("No design has a photo yet")
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            itemsIndexed(designs, key = { _, it -> it.id }) { i, design ->
                DesignRow(design, i, designs.size, onClick = { onPick(design.id) }, container = MaterialTheme.colorScheme.surfaceContainerHighest)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLargeEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = AtelierSpacing.Large).semantics { heading() }
    )
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
// #endregion
