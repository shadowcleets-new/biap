/**
 * @file Adaptive.kt
 * @description Wide windows: when the navigation rail shows, and how wide content may grow.
 */
package com.sc.biap.ui.components

// #region Imports
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
// #endregion

// #region Widths
/** Lists stop stretching here, so a row's two ends stay close enough to read together. */
val ListMaxWidth = 840.dp

/** Forms, settings and reading pages. Sheets (640dp) and dialogs (560dp) are capped by Material itself. */
val FormMaxWidth = 640.dp

/**
 * Full width up to [max], then centred. Put it after `verticalScroll`, so the empty sides still
 * scroll.
 */
fun Modifier.contentWidth(max: Dp): Modifier = fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = max).fillMaxWidth()

/** A window 840dp or wider swaps the bottom navigation bar for a rail at the side. */
@Composable
fun showsNavigationRail(): Boolean = currentWindowAdaptiveInfoV2().windowSizeClass
    .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND)

/** A phone on its side, under 480dp tall: no room for a large title or a wide floating button. */
@Composable
fun isShortWindow(): Boolean = !currentWindowAdaptiveInfoV2().windowSizeClass
    .isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)
// #endregion
