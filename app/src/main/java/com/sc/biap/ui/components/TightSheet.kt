package com.sc.biap.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity

private const val LARGE_FONT_SCALE = 1.5f

/**
 * No height to spare: a phone on its side, or large text. A sheet then lets everything but its
 * one row of buttons scroll. Ask before opening the sheet, whose own window measures differently.
 */
@Composable
fun isTight(): Boolean = isShortWindow() || LocalDensity.current.fontScale >= LARGE_FONT_SCALE
