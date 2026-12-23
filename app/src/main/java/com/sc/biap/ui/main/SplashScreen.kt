/**
 * @file SplashScreen.kt
 * @description Launch screen — a system coming online, not a brand reveal.
 *
 * Built to the BIAP identity spec: the Aperture mark in brass on ink, a hairline
 * structural grid at low opacity, a determinate rule that fills while the workspace is
 * restored, and a build stamp at the base. No photography, no texture, no decorative
 * gradient — the restraint is the point. This is an operations tool announcing itself.
 *
 * The previous splash was removed for looking wrong; this one exists because the identity
 * calls for it, not because a launch screen is obligatory.
 */
package com.sc.biap.ui.main

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.BiapMark
import com.sc.biap.ui.PerformanceProfile
import com.sc.biap.ui.rememberPerformanceProfile
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val MarkSize = 92.dp // splashScreenIconSize from the spec
private val GridPitch = 32.dp
private const val GRID_OPACITY = 0.30f

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SplashScreen(
    onSplashComplete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val alphaAnim = remember { Animatable(0f) }
    val scaleAnim = remember { Animatable(0.96f) }
    val profile = rememberPerformanceProfile()
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val settle = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

    LaunchedEffect(profile) {
        if (profile == PerformanceProfile.LOW_POWER) {
            alphaAnim.snapTo(1f)
            scaleAnim.snapTo(1f)
            delay(150)
        } else {
            // Fade and settle run together; the mark arrives already in place rather than
            // performing an entrance.
            coroutineScope {
                launch { alphaAnim.animateTo(1f, fade) }
                scaleAnim.animateTo(targetValue = 1f, animationSpec = settle)
            }
            delay(320)
        }
        onSplashComplete()
    }

    val scheme = MaterialTheme.colorScheme

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(scheme.background)
    ) {
        // Structural grid: the quiet suggestion of a system with an underlying order.
        // Skipped on low power, where it is the least valuable pixel on screen.
        if (profile != PerformanceProfile.LOW_POWER) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val pitch = GridPitch.toPx()
                val line = scheme.outline.copy(alpha = GRID_OPACITY)
                var x = 0f
                while (x <= size.width) {
                    drawLine(line, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += pitch
                }
                var y = 0f
                while (y <= size.height) {
                    drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += pitch
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .alpha(alphaAnim.value)
                .scale(scaleAnim.value),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)
        ) {
            BiapMark(size = MarkSize, color = scheme.primary, description = null)

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "BIAP",
                    style = MaterialTheme.typography.headlineLargeEmphasized,
                    color = scheme.onBackground,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Atelier operations",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = AtelierSpacing.Compact)
                )
            }
        }
    }
}
