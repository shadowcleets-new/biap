package com.sc.biap.ui.components

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.sc.biap.util.ShareOptions

/**
 * Asked before anything leaves the app for a buyer: are prices and stock counts part of it?
 * Remembers the last answer, so a routine share is one tap.
 */
/** The two choices, remembered between shares (prefs `biap_share`). */
class ShareOptionsState internal constructor(private val prefs: SharedPreferences) {
    var prices by mutableStateOf(prefs.getBoolean("prices", true))
    var stockCounts by mutableStateOf(prefs.getBoolean("stock", false))

    /** Saves the choice for next time and returns it. */
    fun commit(): ShareOptions {
        prefs.edit {
            putBoolean("prices", prices)
            putBoolean("stock", stockCounts)
        }
        return ShareOptions(prices = prices, stockCounts = stockCounts)
    }
}

@Composable
fun rememberShareOptionsState(): ShareOptionsState {
    val context = LocalContext.current
    return remember { ShareOptionsState(context.getSharedPreferences("biap_share", Context.MODE_PRIVATE)) }
}

@Composable
fun ShareOptionSwitches(state: ShareOptionsState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OptionRow("Prices", "The price range for the sizes in stock.", state.prices) { state.prices = it }
        OptionRow("Stock counts", "How many of each size. Off shows only which sizes are available.", state.stockCounts) { state.stockCounts = it }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ShareOptionsDialog(
    title: String,
    onShare: (ShareOptions) -> Unit,
    onDismiss: () -> Unit
) {
    val options = rememberShareOptionsState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { ShareOptionSwitches(options) },
        confirmButton = {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = { onShare(options.commit()) }) { Text("Share") }
        },
        dismissButton = {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun OptionRow(label: String, help: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // The whole row toggles; the switch only shows the state.
        Switch(checked = checked, onCheckedChange = null)
    }
}
