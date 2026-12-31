/**
 * @file KarigarPicker.kt
 * @description A design's karigars, shown and picked the same way on New design and Edit.
 */
package com.sc.biap.ui.design

// #region Imports
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import com.sc.biap.data.Karigar
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthField
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.components.AtelierSheet
// #endregion

private const val MAX_KARIGAR_NAME_LENGTH = 50

// #region Picker sheet

/**
 * Pick this design's karigars from the Workshop list.
 *
 * WHY THIS IS A PICKER AND NOT A TEXT FIELD:
 *   Typed names cannot be matched across designs. "Ravi K." on one and "Ravi K" on
 *   another are two people to the app and one to the workshop, which is exactly what breaks
 *   assigning work by activity. Workshop holds the master list, so the ordinary path is tapping
 *   a name that already exists. A name added here joins it, so the two lists never diverge.
 *
 * The design keeps NAMES rather than ids, deliberately: a design is a historical record and
 * should still read correctly if somebody is later removed from Workshop.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun KarigarPickerSheet(
    assigned: List<String>,
    hubKarigars: List<Karigar>,
    onAddToHub: (String) -> Unit,
    onDone: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var tempKarigars by rememberSaveable(assigned) { mutableStateOf(assigned) }
    val newName = rememberTextFieldState()
    val scheme = MaterialTheme.colorScheme

    fun isOn(name: String) = tempKarigars.any { it.equals(name, ignoreCase = true) }

    val addNew = {
        val trimmed = newName.text.toString().trim()
        if (trimmed.isNotBlank() && !isOn(trimmed)) {
            tempKarigars = tempKarigars + trimmed
            // Joins the Workshop list too, so the master list stays master.
            onAddToHub(trimmed)
            newName.clearText()
        }
    }
    // Anyone on this design who is no longer in Workshop - removed since, or typed in before
    // that list existed - stays in the rows so they can still be taken off.
    val offList = tempKarigars.filterNot { name -> hubKarigars.any { it.name.equals(name, ignoreCase = true) } }
    val rows = hubKarigars.map { it.name to false } + offList.map { it to true }

    val changed = tempKarigars != assigned || newName.text.isNotBlank()
    AtelierSheet(onDismiss, scrollable = false, dirty = changed, openFully = true) {
        Text(
            "Assign karigars",
            style = MaterialTheme.typography.headlineSmallEmphasized,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            if (hubKarigars.isEmpty()) "No karigars in Workshop yet. Add someone below" else "Tap a name to put them on this design",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            itemsIndexed(rows) { index, (name, notListed) ->
                SegmentedListItem(
                    checked = isOn(name),
                    onCheckedChange = { on ->
                        tempKarigars = if (on) {
                            tempKarigars + name
                        } else {
                            tempKarigars.filterNot { it.equals(name, ignoreCase = true) }
                        }
                    },
                    shapes = ListItemDefaults.segmentedShapes(index, rows.size),
                    colors = ListItemDefaults.segmentedColors(
                        containerColor = scheme.surfaceContainerHighest,
                        selectedContainerColor = scheme.secondaryContainer
                    ),
                    trailingContent = { Checkbox(checked = isOn(name), onCheckedChange = null) },
                    supportingContent = if (notListed) {
                        { Text("Not in Workshop") }
                    } else {
                        null
                    }
                ) { Text(name, style = MaterialTheme.typography.titleMediumEmphasized) }
            }
        }
        AuthField(
            state = newName,
            label = "Add someone new",
            modifier = Modifier.fillMaxWidth().padding(top = AtelierSpacing.Base),
            inputTransformation = InputTransformation.maxLengthReject(MAX_KARIGAR_NAME_LENGTH),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            onKeyboardAction = { addNew() },
            container = scheme.surfaceContainerHighest,
            trailingIcon = {
                IconButton(onClick = addNew) {
                    Icon(Icons.Default.Add, contentDescription = "Add karigar")
                }
            }
        )
        AuthPrimaryAction(
            label = "Done",
            loadingLabel = "Done",
            isLoading = false,
            enabled = true,
            onClick = {
                addNew() // a name still in the field counts
                onDone(tempKarigars)
                onDismiss()
            }
        )
    }
}

/**
 * Shows the karigars assigned to this design while editing, with the way to change them.
 */
@Composable
internal fun AssignedKarigarsCard(
    editKarigars: List<String>,
    hubKarigars: List<Karigar>,
    onManageKarigars: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionHeading("Karigars", modifier = Modifier.weight(1f))
            IconButton(onClick = onManageKarigars) {
                Icon(
                    Icons.Default.Edit,
                    contentDescription = "Edit karigars",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        KarigarNames(editKarigars, hubKarigars)
    }
}

/** The assigned names as chips, or a line saying there are none. */
@Composable
internal fun KarigarNames(karigars: List<String>, hubKarigars: List<Karigar>) {
    if (karigars.isEmpty()) {
        Text(
            "No karigars assigned to this design",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
        ) {
            // Somebody removed from Workshop later still shows on the designs they worked
            // on - and that wants saying rather than hiding.
            karigars.forEach { karigar ->
                KarigarChip(karigar, notInWorkshop = hubKarigars.none { it.name.equals(karigar, ignoreCase = true) })
            }
        }
    }
}
// #endregion
