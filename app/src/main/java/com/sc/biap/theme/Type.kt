/**
 * @file Type.kt
 * @description The type scale: baseline styles and their heavier emphasized twins.
 *
 * [TABLE OF CONTENTS]
 * 1. BASELINE
 * 2. EMPHASIZED
 */
package com.sc.biap.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// #region 1. Baseline
// The phone's own typeface throughout.
private val Baseline = Typography(
    displayLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = (-0.25).sp
    ),
    displayMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 45.sp,
        lineHeight = 52.sp,
        letterSpacing = 0.sp
    ),
    displaySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = 0.sp
    ),
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.sp
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = 0.sp
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.25.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    )
)

// #endregion

// #region 2. Emphasized
private fun TextStyle.weight(weight: FontWeight) = copy(fontWeight = weight)

/** Every emphasized style is stated: left to the defaults, several match their baseline weight. */
val Typography = Baseline.copy(
    displayLargeEmphasized = Baseline.displayLarge.weight(FontWeight.Medium),
    displayMediumEmphasized = Baseline.displayMedium.weight(FontWeight.Medium),
    displaySmallEmphasized = Baseline.displaySmall.weight(FontWeight.Medium),
    headlineLargeEmphasized = Baseline.headlineLarge.weight(FontWeight.SemiBold),
    headlineMediumEmphasized = Baseline.headlineMedium.weight(FontWeight.SemiBold),
    headlineSmallEmphasized = Baseline.headlineSmall.weight(FontWeight.SemiBold),
    titleLargeEmphasized = Baseline.titleLarge.weight(FontWeight.Bold),
    titleMediumEmphasized = Baseline.titleMedium.weight(FontWeight.Bold),
    titleSmallEmphasized = Baseline.titleSmall.weight(FontWeight.Bold),
    bodyLargeEmphasized = Baseline.bodyLarge.weight(FontWeight.SemiBold),
    bodyMediumEmphasized = Baseline.bodyMedium.weight(FontWeight.SemiBold),
    bodySmallEmphasized = Baseline.bodySmall.weight(FontWeight.SemiBold),
    labelLargeEmphasized = Baseline.labelLarge.weight(FontWeight.Bold),
    labelMediumEmphasized = Baseline.labelMedium.weight(FontWeight.Bold),
    labelSmallEmphasized = Baseline.labelSmall.weight(FontWeight.Bold)
)
// #endregion
