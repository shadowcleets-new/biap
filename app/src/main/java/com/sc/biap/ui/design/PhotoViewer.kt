/**
 * @file PhotoViewer.kt
 * @description A design's photos full screen: pinch, double tap or a button to zoom, swipe or
 *   buttons for the previous and next one.
 */
package com.sc.biap.ui.design

// #region Imports
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sc.biap.data.DesignPhoto
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.components.DialogSystemBars
// #endregion

private const val MAX_ZOOM = 5f
private const val TAP_ZOOM = 2.5f

/** Longest side to decode at: enough to read the stitching at full zoom without a 48 MB bitmap. */
private const val DECODE_PX = 2800

// #region Viewer
@Composable
fun PhotoViewer(photos: List<DesignPhoto>, startAt: Int, name: String, onClose: (page: Int) -> Unit) {
    if (photos.isEmpty()) return
    val pager = rememberPagerState(initialPage = startAt.coerceIn(photos.indices)) { photos.size }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    fun zoomTo(value: Float, move: Offset, size: IntSize) {
        scale = value.coerceIn(1f, MAX_ZOOM)
        // Never dragged so far that the photo leaves the screen.
        val x = size.width * (scale - 1f) / 2f
        val y = size.height * (scale - 1f) / 2f
        offset = Offset(move.x.coerceIn(-x, x), move.y.coerceIn(-y, y))
    }

    // The next photo starts whole.
    LaunchedEffect(pager.settledPage) { zoomTo(1f, Offset.Zero, IntSize.Zero) }

    Dialog(
        onDismissRequest = { onClose(pager.currentPage) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        DialogSystemBars()
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            HorizontalPager(state = pager, userScrollEnabled = scale == 1f, modifier = Modifier.fillMaxSize()) { index ->
                val shown = index == pager.currentPage
                val zoomable by rememberUpdatedState(shown)
                DesignPhotoFrame(
                    photo = photos[index],
                    contentDescription = if (photos.size == 1) name else "$name, photo ${index + 1} of ${photos.size}",
                    decodePx = DECODE_PX,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(onDoubleTap = { zoomTo(if (scale > 1f) 1f else TAP_ZOOM, Offset.Zero, size) })
                        }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    // One finger on a whole photo is left to the pager.
                                    if (zoomable && (scale > 1f || event.changes.count { it.pressed } > 1)) {
                                        zoomTo(scale * event.calculateZoom(), offset + event.calculatePan(), size)
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                        .graphicsLayer {
                            if (shown) {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            }
                        }
                )
            }

            Row(
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().safeDrawingPadding().padding(AtelierSpacing.Compact),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalIconButton(onClick = { onClose(pager.currentPage) }) {
                    Icon(Icons.Default.Close, contentDescription = "Close photo")
                }
                if (photos.size > 1) OverlayPill("${pager.currentPage + 1} / ${photos.size}")
                FilledTonalIconButton(onClick = { zoomTo(if (scale > 1f) 1f else TAP_ZOOM, Offset.Zero, IntSize.Zero) }) {
                    if (scale > 1f) {
                        Icon(Icons.Default.ZoomOut, contentDescription = "Zoom out of the photo")
                    } else {
                        Icon(Icons.Default.ZoomIn, contentDescription = "Zoom in on the photo")
                    }
                }
            }
            if (photos.size > 1) {
                PhotoSteps(pager, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(AtelierSpacing.Base))
            }
        }
    }
}
// #endregion
