/**
 * @file FindByPhotoScreen.kt
 * @description Find designs by photo: pick one or more photos (a pack, a rack, a WhatsApp
 *   image with several packs side by side) and see every catalogue design found in each,
 *   archived designs included. A sure match says so; anything less is offered as a choice.
 *   Tapping a design opens it and teaches the scanner that this garment is that design.
 *   Printed QR labels still work from the top bar.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. STATE
 * 3. MAIN EXPORT
 * 4. PIECES
 */
package com.sc.biap.ui.scan

// #region 1. Imports
import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.scan.Found
import com.sc.biap.scan.ScanEngine
import com.sc.biap.security.AppLock
import com.sc.biap.ui.main.DesignThumbnail
import com.sc.biap.util.QrLabels
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
// #endregion

// #region 2. State
class PhotoResult(val id: Int, val photo: Bitmap?, val found: List<Found>)

data class FindState(
    val indexing: Pair<Int, Int>? = null,
    val unfindable: Int = 0,
    val reading: Int = 0,
    val results: List<PhotoResult> = emptyList()
)

class FindByPhotoViewModel(app: Application) : AndroidViewModel(app) {
    private val engine = ScanEngine.get(app)
    private val repository = DefaultDataRepository.getInstance(app)
    val state = MutableStateFlow(FindState())
    private var nextId = 0

    init {
        // Archived designs are included on purpose: a pack on the shelf may be an old style.
        viewModelScope.launch {
            repository.isDatabaseReady.first { it }
            val designs = repository.biData.value.designs
            val missing = engine.index(designs) { done, total -> state.update { it.copy(indexing = done to total) } }
            state.update { it.copy(indexing = null, unfindable = missing) }
        }
    }

    fun read(uris: List<Uri>) {
        state.update { it.copy(reading = it.reading + uris.size) }
        viewModelScope.launch {
            // Indexing holds the engine's lock, so a photo picked early simply waits for it.
            for (uri in uris) {
                val read = engine.read(uri)
                val result = PhotoResult(nextId++, read?.first, read?.second.orEmpty())
                state.update { it.copy(reading = it.reading - 1, results = listOf(result) + it.results) }
            }
        }
    }

    fun confirm(found: Found, designId: String) {
        viewModelScope.launch { engine.learn(designId, found.vector) }
    }

    fun clear() = state.update { it.copy(results = emptyList()) }
}
// #endregion

// #region 3. Main export
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FindByPhotoScreen(
    onBack: () -> Unit,
    onOpenDesign: (designId: String, size: String?) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FindByPhotoViewModel = viewModel()
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val data by remember { DefaultDataRepository.getInstance(context) }.biData.collectAsStateWithLifecycle()
    val designs = remember(data.designs) { data.designs.associateBy { it.id } }
    val snackbars = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS)) { uris ->
        AppLock.endTrustedFlow()
        if (uris.isNotEmpty()) viewModel.read(uris)
    }
    fun pickPhotos() {
        AppLock.beginTrustedFlow()
        pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    // Google's scanner draws its own camera screen, so BIAP needs no camera permission here.
    fun scanLabel() {
        val scanner = GmsBarcodeScanning.getClient(
            context,
            GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        )
        AppLock.beginTrustedFlow()
        scanner.startScan()
            .addOnCompleteListener { AppLock.endTrustedFlow() }
            .addOnSuccessListener { code ->
                val hit = QrLabels.parse(code.rawValue.orEmpty())
                if (hit == null) scope.launch { snackbars.showSnackbar("That is not a BIAP label") } else onOpenDesign(hit.first, hit.second)
            }
            .addOnFailureListener { scope.launch { snackbars.showSnackbar("Scanner is not ready yet. Try again in a minute.") } }
    }

    // Opened from "Scan": go straight to the photos, the common case.
    LaunchedEffect(Unit) { if (state.results.isEmpty() && state.reading == 0) pickPhotos() }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbars) },
        topBar = {
            TopAppBar(
                title = { Text("Find by photo") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = ::scanLabel) { Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan a QR label") }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Header(state, onPick = ::pickPhotos, onClear = viewModel::clear)
            }
            items(state.results, key = { it.id }) { result ->
                ResultCard(result, designs) { found, designId ->
                    viewModel.confirm(found, designId)
                    onOpenDesign(designId, null)
                }
            }
        }
    }
}
// #endregion

// #region 4. Pieces
@Composable
private fun Header(state: FindState, onPick: () -> Unit, onClear: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onPick) {
                Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                Text("Pick photos", Modifier.padding(start = 8.dp))
            }
            if (state.results.isNotEmpty()) TextButton(onClick = onClear) { Text("Clear") }
        }
        state.indexing?.let { (done, total) ->
            Text("Learning your catalogue: $done of $total photos", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            LinearProgressIndicator(progress = { if (total == 0) 1f else done / total.toFloat() }, modifier = Modifier.fillMaxWidth())
        }
        if (state.reading > 0) {
            Text("Looking at ${state.reading} photo${if (state.reading > 1) "s" else ""}...", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (state.unfindable > 0) {
            Text(
                "${state.unfindable} design${if (state.unfindable > 1) "s have" else " has"} no photo and can't be found yet.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ResultCard(result: PhotoResult, designs: Map<String, Design>, onChoose: (Found, String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(scheme.surfaceContainerHigh).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val photo = result.photo
        if (photo == null) {
            Text("That file could not be opened as a photo.", style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        Box(Modifier.fillMaxWidth().aspectRatio(photo.width / photo.height.toFloat()).clip(RoundedCornerShape(14.dp))) {
            Image(photo.asImageBitmap(), contentDescription = "Picked photo", modifier = Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize()) {
                val k = size.width / photo.width
                val label = android.graphics.Paint().apply {
                    color = android.graphics.Color.WHITE
                    textSize = 18.dp.toPx()
                    isFakeBoldText = true
                    setShadowLayer(6f, 0f, 0f, android.graphics.Color.BLACK)
                }
                result.found.forEachIndexed { i, f ->
                    val topLeft = Offset(f.box.left * k, f.box.top * k)
                    drawRect(
                        color = if (f.sure) Color(0xFF2E7D32) else Color(0xFFF9A825),
                        topLeft = topLeft,
                        size = Size(f.box.width * k, f.box.height * k),
                        style = Stroke(width = 3.dp.toPx())
                    )
                    drawContext.canvas.nativeCanvas.drawText("${i + 1}", topLeft.x + 8.dp.toPx(), topLeft.y + 24.dp.toPx(), label)
                }
            }
        }
        if (result.found.isEmpty()) {
            Text(
                "No catalogue design found in this photo. If it is a new design, add it from the catalogue.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        result.found.forEachIndexed { i, found ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Garment ${i + 1}: " + if (found.sure) "found" else "which one is it?",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (found.sure) scheme.primary else scheme.onSurface
                )
                val shown = if (found.sure) found.candidates.take(1) else found.candidates
                shown.forEach { c ->
                    designs[c.designId]?.let { d -> CandidateRow(d, c.score) { onChoose(found, d.id) } }
                }
            }
        }
    }
}

@Composable
private fun CandidateRow(design: Design, score: Float, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(scheme.surfaceContainerHighest)
            .clickable(onClickLabel = "Open ${design.name}", onClick = onClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(scheme.surfaceContainer)) { DesignThumbnail(design, 48.dp) }
        Column(Modifier.weight(1f)) {
            Text(design.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull("Similarity ${(score * 100).toInt()}%", if (design.isArchived) "Archived" else null).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

private const val MAX_PHOTOS = 10
// #endregion
