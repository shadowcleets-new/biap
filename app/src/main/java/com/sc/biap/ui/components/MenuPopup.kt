package com.sc.biap.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.sc.biap.theme.AtelierSpacing

/**
 * The expressive menu popup, which holds `DropdownMenuGroup`s. Unlike `DropdownMenu` it does not
 * scroll by itself, so a tall menu (large text, a phone on its side) would lose its last rows.
 * The vertical padding keeps the groups' shadows from being clipped by the scroll.
 */
@Composable
fun MenuPopup(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = AtelierSpacing.Compact),
        content = content
    )
}
