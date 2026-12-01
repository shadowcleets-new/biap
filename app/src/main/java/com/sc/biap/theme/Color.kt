package com.sc.biap.theme

import androidx.compose.ui.graphics.Color

/**
 * @file Color.kt
 * @description BIAP palette — instrumentation, not fashion.
 *
 * Values come from the BIAP identity spec designed in Lovable. The constant NAMES are
 * unchanged from the previous "Contemporary Heritage" palette on purpose: they are
 * referenced from a dozen files, and renaming them would be a large diff that changes
 * nothing a user can see. Only the values moved.
 *
 * THE IDEA:
 *   Deep blue-black ink rather than pure black, so surfaces stack in four legible layers
 *   under workshop lighting: background -> surface -> raised -> outline.
 *
 *   Brass (#E8B23A) is the single brand voice. It is deliberately reserved for identity,
 *   focus and primary action so it never competes with the data on screen. Cyan carries
 *   data emphasis instead. Status colours are tuned to similar perceptual weight so a
 *   stock table reads at a glance rather than one colour shouting over the others.
 *
 * CONTRAST:
 *   Text pairings hold WCAG AA. Brass and cyan both take INK as their "on" colour rather
 *   than white - white on brass fails, and that mistake is easy to make later.
 */

// --- Status -----------------------------------------------------------------
// Warning and danger sit close in hue on purpose; weight and context separate them.
val HeritageLightWarning = Color(0xFFB06A12) // darkened for AA on light
val HeritageDarkWarning = Color(0xFFE8963A)

val HeritageLightSuccess = Color(0xFF1F7A55) // darkened for AA on light
val HeritageDarkSuccess = Color(0xFF3FB27F)
