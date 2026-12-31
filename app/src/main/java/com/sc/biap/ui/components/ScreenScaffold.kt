/**
 * @file ScreenScaffold.kt
 * @description The frame of every pushed screen: a large collapsing title bar with the shared Back,
 * or a small one on a phone held sideways.
 */
package com.sc.biap.ui.components

// #region Imports
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sc.biap.ui.auth.AuthBackButton
// #endregion

/** Bottom padding a list needs so its last row can scroll clear of the FAB. */
val FabClearance = 112.dp

// #region Scaffold

/** [onBack] is null when the screen is shown as a tab, which already has its own header. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ScreenScaffold(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** Only for live information, such as a count. */
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    /** Includes the keyboard and cutouts, so no screen needs its own padding around this. */
    contentWindowInsets: WindowInsets = WindowInsets.safeDrawing,
    /** [FormMaxWidth] for forms and settings. */
    maxContentWidth: Dp = ListMaxWidth,
    content: @Composable (PaddingValues) -> Unit
) {
    val short = isShortWindow()
    val scrollBehavior = if (short) TopAppBarDefaults.pinnedScrollBehavior() else TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = if (onBack == null) modifier else modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            if (onBack != null && short) {
                // The large title would leave no room for the content under it.
                TopAppBar(
                    title = { Text(listOfNotNull(title, subtitle).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { AuthBackButton(onBack) },
                    actions = actions,
                    scrollBehavior = scrollBehavior
                )
            } else if (onBack != null) {
                LargeFlexibleTopAppBar(
                    title = { Text(title) },
                    subtitle = subtitle?.let { { Text(it) } },
                    navigationIcon = { AuthBackButton(onBack) },
                    actions = actions,
                    scrollBehavior = scrollBehavior
                )
            }
        },
        floatingActionButton = floatingActionButton,
        snackbarHost = snackbarHost,
        contentWindowInsets = contentWindowInsets,
        content = { padding -> Box(Modifier.contentWidth(maxContentWidth)) { content(padding) } }
    )
}
// #endregion
