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
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.sc.biap.data.Bin
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.HouseSizes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthField
import com.sc.biap.ui.components.FormMaxWidth
import com.sc.biap.ui.components.ScreenScaffold
import com.sc.biap.ui.components.SectionHeader
import com.sc.biap.ui.components.SmallAction
import com.sc.biap.ui.components.showUndo
import kotlinx.coroutines.launch
// #endregion

// #region 2. Constants
/** Offered one tap away, so the usual ladder never has to be typed. */
private val COMMON = listOf("XS", "S", "M", "L", "XL", "XXL", "3XL", "4XL", "5XL", "6XL")
private const val MAX_LABEL = 8
// #endregion

// #region 3. Main export
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HubSettingsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val sizes = HouseSizes.sizes
    val field = rememberTextFieldState()
    val typed = HouseSizes.normalise(field.text.toString())
    val canAdd = typed.isNotEmpty() && typed !in sizes
    val snackbars = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val repository = remember { DefaultDataRepository.getInstance(context) }

    fun add(size: String) {
        HouseSizes.set(context, sizes + size)
        field.clearText()
    }

    fun remove(size: String) {
        val label = com.sc.biap.util.SizeUtils.label(size)
        snackbars.currentSnackbarData?.dismiss()
        // At least one size stays, or Add Design would have nothing to offer.
        if (sizes.size <= 1) {
            scope.launch { snackbars.showSnackbar("Keep at least one size") }
            return
        }
        HouseSizes.set(context, sizes - size)
        scope.launch {
            repository.binHouseSize(size)
            snackbars.showUndo("Size $label moved to bin") {
                scope.launch { repository.restoreBinEntry(Bin.houseSizeEntryId(size)) }
            }
        }
    }

    ScreenScaffold(
        maxContentWidth = FormMaxWidth,
        modifier = modifier,
        title = "Sizes",
        onBack = onBack,
        snackbarHost = { SnackbarHost(snackbars) }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Compact),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
        ) {
            HubSectionHeading(if (com.sc.biap.ui.isShop()) "Sizes you stock" else "Sizes you make", hint = "You pick from these when you add a design. Tap one to remove it.")

            FlowRow(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                sizes.forEach { size ->
                    val label = com.sc.biap.util.SizeUtils.label(size)
                    SmallAction(
                        label = label,
                        icon = Icons.Default.Close,
                        onClick = { remove(size) },
                        modifier = Modifier.semantics { contentDescription = "Remove size $label" }
                    )
                }
            }

            val missing = COMMON.filter { it !in sizes }
            if (missing.isNotEmpty()) {
                SectionHeader("Add a common size")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                    missing.forEach { size ->
                        val label = com.sc.biap.util.SizeUtils.label(size)
                        SmallAction(
                            label = label,
                            icon = Icons.Default.Add,
                            onClick = { add(size) },
                            modifier = Modifier.semantics { contentDescription = "Add size $label" }
                        )
                    }
                }
            }

            val duplicate = typed.isNotEmpty() && typed in sizes
            AuthField(
                state = field,
                label = "Other size",
                supportingText = "For example 42 or Free",
                isError = duplicate,
                errorText = "Already in your sizes",
                inputTransformation = InputTransformation.maxLength(MAX_LABEL),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                onKeyboardAction = { if (canAdd) add(typed) }
            )
            if (duplicate) AuthErrorLine("Already in your sizes. Type a different one.")
            Button(onClick = { add(typed) }, enabled = canAdd, shapes = ButtonDefaults.shapes()) { Text("Add size") }
        }
    }
}
// #endregion
