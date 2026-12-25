package com.sc.biap.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sc.biap.theme.AtelierSpacing

private val CountWidth = 32.dp

/**
 * Minus, a count, plus. Both ends disable at their limit rather than silently doing nothing.
 *
 * Only the numeral takes a colour from the caller. The buttons keep their own fixed pair, so they
 * stay legible whatever the card underneath them is doing.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun Stepper(
    quantity: Int,
    max: Int,
    /** The size and design, so each button says what it changes. */
    what: String,
    onQuantity: (Int) -> Unit,
    numberColor: Color
) {
    val colors = IconButtonDefaults.filledIconButtonColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro)
    ) {
        FilledIconButton(
            onClick = { onQuantity(quantity - 1) },
            enabled = quantity > 0,
            shapes = IconButtonDefaults.shapes(),
            colors = colors
        ) { Icon(Icons.Default.Remove, contentDescription = "One fewer $what") }
        Text(
            text = quantity.toString(),
            style = MaterialTheme.typography.titleMedium,
            color = numberColor,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = CountWidth)
        )
        FilledIconButton(
            onClick = { onQuantity(quantity + 1) },
            enabled = quantity < max,
            shapes = IconButtonDefaults.shapes(),
            colors = colors
        ) { Icon(Icons.Default.Add, contentDescription = "One more $what") }
    }
}
