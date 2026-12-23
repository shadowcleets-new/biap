package com.sc.biap.theme

import androidx.compose.ui.graphics.Color

/**
 * @file Color.kt
 * @description The only fixed colours: warning and success. Every other colour is a Material
 *   role seeded from the wallpaper in Theme.kt.
 */

// --- Status -----------------------------------------------------------------
// Warning and danger sit close in hue on purpose; weight and context separate them.
val HeritageLightWarning = Color(0xFFB06A12) // darkened for AA on light
val HeritageDarkWarning = Color(0xFFE8963A)

val HeritageLightSuccess = Color(0xFF1F7A55) // darkened for AA on light
val HeritageDarkSuccess = Color(0xFF3FB27F)
