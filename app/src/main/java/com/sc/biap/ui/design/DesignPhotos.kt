/**
 * @file DesignPhotos.kt
 * @description Showing and choosing a design's photographs, up to [Design.MAX_PHOTOS] of them.
 *
 * [TABLE OF CONTENTS]
 * 1. LOCAL CONSTANTS & CONFIG
 * 2. ONE PHOTOGRAPH
 * 3. THE PAGER
 * 4. THE STRIP
 * 5. THE EMPTY PANEL
 *
 * NOTHING HERE CROPS.
 *   Every frame uses ContentScale.Fit. The detail screen used Crop against a fixed 280dp
 *   height, which on a full-length shot of a garment cut off the head and the hem - the two
 *   ends of the thing being looked at, and on this screen the whole point of looking. Fit
 *   letterboxes instead, onto the panel's own background, so a photo of any proportion
 *   arrives whole.
 *
 *   The small tiles in the strip are the deliberate exception in spirit only: they are 3:4,
 *   which is the proportion these photographs are actually taken in, so Fit fills them almost
 *   exactly anyway.
 */
package com.sc.biap.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.sc.biap.data.Design
import com.sc.biap.data.DesignPhoto
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.DesignImageState
import com.sc.biap.ui.components.SmallAction
import com.sc.biap.ui.components.isShortWindow
import com.sc.biap.ui.components.itemMotion
import com.sc.biap.ui.rememberDesignImage
import kotlinx.coroutines.launch

// #region 1. Local constants & config

/** Shows a full-length garment and still leaves the stock and price on the first screen. */
private val PagerHeight = 300.dp

/** For a phone on its side, where that would push everything else off the screen. */
private val ShortPagerHeight = 160.dp
private val ThumbWidth = 88.dp
private val ThumbAspect = 3f / 4f
private val ThumbIconSize = 24.dp
private val SelectedStroke = 2.dp
private val RemoveTarget = 48.dp
private val RemoveBadge = 24.dp
private val RemoveIcon = 16.dp
private val FrameIconSize = 32.dp
private val PagerIconSize = 40.dp
private val DotActive = 8.dp
private val DotIdle = 6.dp

// #endregion

// #region 2. One photograph

/**
 * One photo, drawn whole, or an honest account of why it is not there.
 *
 * The four states are the ones [rememberDesignImage] distinguishes, and the distinction that
 * matters is Unavailable against Absent: a photo that could not be fetched is still safely in
 * Drive, and saying "no photo" would send somebody off to re-shoot a design that never needed
 * it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DesignPhotoFrame(
    photo: DesignPhoto,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    iconSize: Dp = FrameIconSize,
    /** Decode up to this many pixels a side instead of the frame's own size, for zooming in. */
    decodePx: Int? = null
) {
    val image = rememberDesignImage(photo.localPath, photo.ref)
    val context = LocalContext.current
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when (val state = image.state) {
            // AsyncImage so the decode is bounded by the frame it is drawn in; the
            // painter form decodes at full camera resolution. See CatalogueList for the
            // numbers. ContentScale.Fit is preserved, so the framing is unchanged.
            is DesignImageState.Ready -> AsyncImage(
                model = if (decodePx == null) {
                    state.model
                } else {
                    remember(state.model, decodePx) { ImageRequest.Builder(context).data(state.model).size(decodePx).build() }
                },
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                // The whole photograph, never a crop of it. See the file header.
                contentScale = ContentScale.Fit
            )

            DesignImageState.Loading -> LoadingIndicator(modifier = Modifier.size(iconSize))

            DesignImageState.Unavailable -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clickable(role = Role.Button) { image.retry() }
                    .minimumInteractiveComponentSize()
                    .padding(AtelierSpacing.Compact)
            ) {
                Icon(
                    Icons.Default.PhotoCamera,
                    contentDescription = "Photo unavailable",
                    modifier = Modifier.size(iconSize),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(AtelierSpacing.Micro))
                Text(
                    "Tap to retry",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            DesignImageState.Lost -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(AtelierSpacing.Base)
            ) {
                Icon(
                    Icons.Default.BrokenImage,
                    contentDescription = null,
                    modifier = Modifier.size(iconSize),
                    tint = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.height(AtelierSpacing.Micro))
                Text(
                    "This photo never reached your backup and is no longer on this phone. Please add it again.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            DesignImageState.Absent -> Icon(
                Icons.Default.PhotoCamera,
                contentDescription = "No photo",
                modifier = Modifier.size(iconSize),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// #endregion

// #region 3. The pager

/**
 * Swipe or step through a design's photographs, with dots when there is more than one. A tap
 * opens the photo full screen.
 *
 * No dots for a single photo: an indicator showing one position tells you nothing and only
 * suggests there is something to swipe to.
 */
@Composable
fun DesignPhotoPager(
    photos: List<DesignPhoto>,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    page: Int = 0,
    onPageChange: (Int) -> Unit = {},
    onOpen: (Int) -> Unit = {}
) {
    val scheme = MaterialTheme.colorScheme
    val state = rememberPagerState(initialPage = page.coerceIn(0, maxOf(0, photos.size - 1))) {
        photos.size
    }

    // Driven both ways: swiping tells the strip which tile to highlight, and tapping a tile
    // moves the pager. Without the second half the strip would be a read-out rather than a
    // control.
    LaunchedEffect(page) {
        if (page in photos.indices && page != state.currentPage) state.animateScrollToPage(page)
    }
    // The settled page, so passing over a photo on the way to another does not stop there.
    LaunchedEffect(state.settledPage) { onPageChange(state.settledPage) }

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isShortWindow()) ShortPagerHeight else PagerHeight)
                .clip(AtelierShapes.CornerLarge)
                .background(scheme.surfaceContainerHigh)
        ) {
            HorizontalPager(state = state, modifier = Modifier.fillMaxSize()) { index ->
                DesignPhotoFrame(
                    photo = photos[index],
                    contentDescription = contentDescription,
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(role = Role.Button, onClickLabel = "Open full screen") { onOpen(index) },
                    iconSize = PagerIconSize
                )
            }

            // Which photo the catalogue row and the order carousel are using is a fact worth
            // stating on the record, not something to infer from position.
            if (state.currentPage == 0 && photos.size > 1) {
                OverlayPill("Cover", Modifier.align(Alignment.TopStart).padding(AtelierSpacing.Base))
            }
            if (photos.size > 1) {
                OverlayPill(
                    "${state.currentPage + 1} / ${photos.size}",
                    Modifier.align(Alignment.TopEnd).padding(AtelierSpacing.Base)
                )
                PhotoSteps(state, Modifier.align(Alignment.BottomCenter).padding(AtelierSpacing.Compact))
            }
        }

        if (photos.size > 1) {
            Spacer(Modifier.height(AtelierSpacing.Compact))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                repeat(photos.size) { index ->
                    val active = index == state.currentPage
                    Box(
                        modifier = Modifier
                            .padding(horizontal = AtelierSpacing.Micro)
                            .size(if (active) DotActive else DotIdle)
                            .clip(CircleShape)
                            .background(if (active) scheme.primary else scheme.outlineVariant)
                    )
                }
            }
        }
    }
}

/** Previous and next, for anyone who does not think to swipe. */
@Composable
internal fun PhotoSteps(state: PagerState, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        FilledTonalIconButton(
            onClick = { scope.launch { state.animateScrollToPage(state.currentPage - 1) } },
            enabled = state.currentPage > 0
        ) { Icon(Icons.Default.ChevronLeft, contentDescription = "Previous photo") }
        FilledTonalIconButton(
            onClick = { scope.launch { state.animateScrollToPage(state.currentPage + 1) } },
            enabled = state.currentPage < state.pageCount - 1
        ) { Icon(Icons.Default.ChevronRight, contentDescription = "Next photo") }
    }
}

/** A label that has to stay readable on top of a photograph of anything. */
@Composable
internal fun OverlayPill(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
            .padding(horizontal = AtelierSpacing.Cozy, vertical = AtelierSpacing.Micro)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

// #endregion

// #region 4. The strip

/**
 * The row of thumbnails, and the tile that adds another.
 *
 * The add tile disappears at [Design.MAX_PHOTOS] rather than staying and refusing - a control
 * that is present but rejects every tap is worse than one that is not there. The count beside
 * it says how much room is left, so the disappearance is never a surprise.
 */
@Composable
fun DesignPhotoStrip(
    photos: List<DesignPhoto>,
    editable: Boolean,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
    modifier: Modifier = Modifier,
    selected: Int = -1,
    onSelect: (Int) -> Unit = {},
    onMakeCover: (Int) -> Unit = {}
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        PhotoTiles(photos, editable, onAdd, onRemove, selected, onSelect)
        if (editable && selected > 0 && selected < photos.size) {
            SmallAction("Make cover", icon = Icons.Default.Star, onClick = { onMakeCover(selected) })
        } else if (editable && photos.size > 1) {
            Text(
                "Tap another photo to make it the cover",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PhotoTiles(
    photos: List<DesignPhoto>,
    editable: Boolean,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val canAdd = editable && photos.size < Design.MAX_PHOTOS

    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
        contentPadding = PaddingValues(vertical = AtelierSpacing.Micro)
    ) {
        itemsIndexed(photos, key = { index, photo -> "${index}_${photo.localPath}_${photo.ref}" }) { index, photo ->
            Box(itemMotion()) {
                Box(
                    modifier = Modifier
                        .width(ThumbWidth)
                        .aspectRatio(ThumbAspect)
                        .clip(AtelierShapes.CornerSmall)
                        .background(scheme.surfaceContainerHighest)
                        .then(
                            if (index == selected) {
                                Modifier.border(SelectedStroke, scheme.primary, AtelierShapes.CornerSmall)
                            } else {
                                Modifier
                            }
                        )
                        .clickable(role = Role.Button) { onSelect(index) }
                        .semantics {
                            contentDescription = "Photo ${index + 1} of ${photos.size}"
                            this.selected = index == selected
                        }
                ) {
                    DesignPhotoFrame(
                        photo = photo,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        iconSize = ThumbIconSize
                    )
                    if (index == 0 && photos.size > 1) {
                        // Which photo is the cover is not cosmetic - it is the one the
                        // catalogue, the order carousel and every thumbnail will use.
                        OverlayPill("Cover", Modifier.align(Alignment.BottomCenter).padding(AtelierSpacing.Micro))
                    }
                }

                if (editable) {
                    // A 48dp target around a smaller badge.
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(RemoveTarget)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { onRemove(index) },
                        contentAlignment = Alignment.TopEnd
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(AtelierSpacing.Micro)
                                .size(RemoveBadge)
                                .clip(CircleShape)
                                .background(scheme.errorContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Remove photo ${index + 1}",
                                tint = scheme.onErrorContainer,
                                modifier = Modifier.size(RemoveIcon)
                            )
                        }
                    }
                }
            }
        }

        if (canAdd) {
            item(key = "add") {
                Column(
                    modifier = Modifier
                        .width(ThumbWidth)
                        .aspectRatio(ThumbAspect)
                        .clip(AtelierShapes.CornerSmall)
                        .background(scheme.surfaceContainerHigh)
                        .clickable(role = Role.Button, onClick = onAdd),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = "Add photo",
                        tint = scheme.onSurfaceVariant
                    )
                    Text(
                        "${photos.size}/${Design.MAX_PHOTOS}",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** The photo at [index] moved to the front, which is what makes it the cover. */
internal fun <T> List<T>.withCover(index: Int): List<T> = if (index in indices) listOf(this[index]) + filterIndexed { i, _ -> i != index } else this

// #endregion
