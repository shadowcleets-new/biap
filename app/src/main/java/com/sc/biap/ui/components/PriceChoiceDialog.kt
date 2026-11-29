package com.sc.biap.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/** Asked before anything leaves the app for a buyer: are prices part of it? */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PriceChoiceDialog(
    title: String,
    onChoose: (withPrices: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text("Include prices for the buyer?") },
        confirmButton = {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = { onChoose(true) }) { Text("With prices") }
        },
        dismissButton = {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = { onChoose(false) }) { Text("Without prices") }
        },
    )
}
