/**
 * @file ShareSheets.kt
 * @description What leaves the app from a design's page: a picture for a buyer, and QR labels to
 *   print. Each sheet stays up, busy, until the phone's share screen opens, and says so when the
 *   file could not be made.
 */
package com.sc.biap.ui.design

// #region Imports
import android.content.Context
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sc.biap.data.Design
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.ShareOptionSwitches
import com.sc.biap.ui.components.Stepper
import com.sc.biap.ui.components.rememberShareOptionsState
import com.sc.biap.util.DesignShare
import com.sc.biap.util.QrLabels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
// #endregion

private val LabelPreviewWidth = 280.dp
private const val MAX_LABELS_PER_SIZE = 50

// #region Sheets

/** The picture card: with or without prices and stock counts. */
@Composable
internal fun ShareDesignSheet(design: Design, onDismiss: () -> Unit) {
    val options = rememberShareOptionsState()
    ShareSheet(
        title = "Share design",
        action = "Share",
        failure = "The picture could not be made. Try again",
        onDismiss = onDismiss,
        share = { context ->
            val chosen = options.commit()
            val card = DesignShare.cardFile(context, design, chosen)
            DesignShare.share(context, card, "image/png", text = DesignShare.caption(design, chosen), title = "Share design")
        }
    ) {
        Quiet(design.name)
        ShareOptionSwitches(options)
    }
}

/** One label for the design and as many as chosen for each size, shown before it is shared. */
@Composable
internal fun QrLabelsSheet(design: Design, onDismiss: () -> Unit) {
    var perSize by rememberSaveable { mutableIntStateOf(1) }
    val labels = QrLabels.labelsFor(design, perSize)
    val pages = QrLabels.pagesFor(labels.size)
    ShareSheet(
        title = "QR labels",
        action = "Print or share",
        failure = "The labels could not be made. Try again",
        onDismiss = onDismiss,
        share = { context ->
            val sheet = QrLabels.sheetPdf(context, design, perSize)
            DesignShare.share(context, sheet, "application/pdf", title = "Print or share labels")
        }
    ) {
        Quiet("Scan a label to open this design, or one of its sizes")
        val preview = remember(design, labels.last()) { QrLabels.preview(design, labels.last()).asImageBitmap() }
        Image(
            preview,
            contentDescription = "How one label looks",
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = LabelPreviewWidth)
                .fillMaxWidth()
                .aspectRatio(preview.width / preview.height.toFloat())
                .clip(AtelierShapes.CornerSmall)
        )
        if (design.sizeInventories.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Labels for each size", style = MaterialTheme.typography.bodyLarge)
                    Quiet("And 1 for the whole design")
                }
                Stepper(
                    quantity = perSize,
                    max = MAX_LABELS_PER_SIZE,
                    what = "label for each size",
                    onQuantity = { perSize = it },
                    numberColor = MaterialTheme.colorScheme.onSurface
                )
            }
        }
        Quiet(
            "${labels.size} ${if (labels.size == 1) "label" else "labels"} on $pages A4 ${if (pages == 1) "sheet" else "sheets"} " +
                "of 21 stickers"
        )
    }
}
// #endregion

// #region Pieces
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ShareSheet(
    title: String,
    action: String,
    failure: String,
    onDismiss: () -> Unit,
    share: suspend (Context) -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    AtelierSheet(onDismiss, busy = busy) {
        Text(title, style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.semantics { heading() })
        content()
        AuthErrorLine(error)
        AuthPrimaryAction(
            label = action,
            loadingLabel = "Preparing…",
            isLoading = busy,
            enabled = true,
            onClick = {
                busy = true
                error = ""
                scope.launch {
                    try {
                        share(context)
                        busy = false
                        onDismiss()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("ShareSheet", "share failed", e)
                        busy = false
                        error = failure
                    }
                }
            },
            modifier = Modifier.padding(top = AtelierSpacing.Base)
        )
    }
}

@Composable
private fun Quiet(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
// #endregion
