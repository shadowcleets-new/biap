/**
 * @file HubSettingsScreen.kt
 * @description Business Hub › Settings: standing choices made once for the whole business.
 * Today that is the sizes the business makes, which Add Design then offers as its size chips.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS & DEPENDENCIES
 * 2. LOCAL CONSTANTS
 * 3. MAIN EXPORT
 */
package com.sc.biap.ui.hub

// #region 1. Imports
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.sc.biap.data.HouseSizes
import com.sc.biap.ui.design.TonalPill
// #endregion

// #region 2. Constants
/** Offered one tap away, so the usual ladder never has to be typed. */
private val COMMON = listOf("XS", "S", "M", "L", "XL", "XXL", "3XL", "4XL", "5XL", "6XL")
private const val MAX_LABEL = 8
// #endregion

// #region 3. Main export
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HubSettingsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val sizes = HouseSizes.sizes
    var input by remember { mutableStateOf("") }
    val typed = HouseSizes.normalise(input)
    val canAdd = typed.isNotEmpty() && typed !in sizes

    fun add(size: String) {
        HouseSizes.set(context, sizes + size)
        input = ""
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HubSectionHeading("Sizes you make", hint = "Add Design offers these, smallest first. Tap one to remove it.")

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                sizes.forEach { size ->
                    TonalPill(
                        text = size,
                        selected = true,
                        // At least one size stays, or Add Design would have nothing to offer.
                        onClick = { if (sizes.size > 1) HouseSizes.set(context, sizes - size) },
                        leading = { Icon(Icons.Default.Close, contentDescription = "Remove", modifier = Modifier.size(16.dp)) },
                    )
                }
            }

            val missing = COMMON.filter { it !in sizes }
            if (missing.isNotEmpty()) {
                Text("Add a common size", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    missing.forEach { size ->
                        TonalPill(
                            text = size,
                            selected = false,
                            onClick = { add(size) },
                            leading = { Icon(Icons.Default.Add, contentDescription = "Add", modifier = Modifier.size(16.dp)) },
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { if (it.length <= MAX_LABEL) input = it },
                    label = { Text("Other size (e.g. 42, Free)") },
                    singleLine = true,
                    isError = typed.isNotEmpty() && typed in sizes,
                    supportingText = if (typed.isNotEmpty() && typed in sizes) {
                        { Text("Already in your sizes") }
                    } else null,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (canAdd) add(typed) }),
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { add(typed) }, enabled = canAdd) { Text("Add") }
            }

            Text(
                "2XL is saved as XXL, the spelling your catalogue already uses, so both count as one size.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
// #endregion
