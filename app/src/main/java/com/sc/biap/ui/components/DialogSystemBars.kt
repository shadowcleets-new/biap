/**
 * @file DialogSystemBars.kt
 * @description Status and navigation bar icons that can be read over a full-screen dialog.
 */
package com.sc.biap.ui.components

// #region Imports
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
// #endregion

/** A full-screen dialog is its own window, so its bars are told to contrast with the page as well. Call it inside the dialog. */
@Composable
fun DialogSystemBars() {
    val view = LocalView.current
    val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}
