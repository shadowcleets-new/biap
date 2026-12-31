package com.sc.biap.ui.components

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.util.ShareOptions

private val RowMinHeight = 48.dp

/**
 * Asked before anything leaves the app for a buyer: are prices and stock counts part of it?
 * Remembers the last answer (prefs `biap_share`), so a routine share is one tap.
 */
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
    fun fresh() = ShareOptionsState(context.getSharedPreferences("biap_share", Context.MODE_PRIVATE))
    // Kept when the phone is turned, though only a finished share is remembered for next time.
    val saver = listSaver<ShareOptionsState, Boolean>(
        save = { listOf(it.prices, it.stockCounts) },
        restore = { kept ->
            fresh().apply {
                prices = kept[0]
                stockCounts = kept[1]
            }
        }
    )
    return rememberSaveable(saver = saver) { fresh() }
}

@Composable
fun ShareOptionSwitches(state: ShareOptionsState) {
    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Base)) {
        OptionRow("Prices", "The price range for the sizes in stock", state.prices) { state.prices = it }
        OptionRow("Stock counts", "How many of each size. Off shows only which sizes are available.", state.stockCounts) { state.stockCounts = it }
    }
}

@Composable
private fun OptionRow(label: String, help: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = RowMinHeight)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // The whole row toggles; the switch only shows the state.
        Switch(checked = checked, onCheckedChange = null)
    }
}
