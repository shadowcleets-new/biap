/**
 * @file WorkDialogs.kt
 * @description Putting work in, and taking it back out.
 *
 * THE ADDING FLOW IS A QUESTION, NOT A FORM:
 *   It opens by asking which of three things is happening, in the workshop's own words -
 *   a new design, making more, or pieces to be fixed - and only then shows the fields that
 *   question needs. A single form carrying every field for all three would make everybody
 *   read past two thirds of it every time, and it is the people who do not use the app all
 *   day who would pay for that.
 */
package com.sc.biap.ui.hub

// #region Imports
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sc.biap.data.Design
import com.sc.biap.data.WorkKind
import com.sc.biap.data.WorkLot
import com.sc.biap.data.label
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthBackButton
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthField
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.auth.rememberBoundFieldState
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.ChoiceList
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.DesignRow
import com.sc.biap.ui.components.FormMaxWidth
import com.sc.biap.ui.components.InputFilters
import com.sc.biap.ui.components.MediaAttachments
import com.sc.biap.ui.components.SaveFailedDialog
import com.sc.biap.ui.components.SectionHeader
import com.sc.biap.ui.components.contentWidth
import com.sc.biap.ui.components.filterInput
import com.sc.biap.ui.design.DiscardChangesDialog
import com.sc.biap.ui.main.CatalogueSearchField
import com.sc.biap.ui.main.DesignThumbnail
import com.sc.biap.util.SizeUtils
import kotlinx.coroutines.launch
// #endregion

private val PickerThumbnailSize = 48.dp
private const val MAX_NAME = 80
private const val MAX_NOTE = 200
private const val NOTE_LINES = 4
private const val MAX_RUN_DIGITS = 4
private const val MAX_FIX_DIGITS = 3

// #region Adding

private enum class AddStep(val title: String) {
    CHOOSE("Add work"),
    SAMPLE("A new design"),
    PRODUCTION("Make more"),
    ALTERATION("Pieces to be fixed")
}

/** A full screen rather than a sheet: the forms are long, typed, and reached in two steps. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddWorkScreen(
    state: WorkUiState,
    onDismiss: () -> Unit,
    onSample: suspend (
        name: String,
        karigar: String,
        activity: String,
        note: String,
        photo: String?,
        voice: String?
    ) -> String?,
    onProduction: suspend (
        designId: String,
        karigar: String,
        activity: String,
        quantities: Map<String, Int>,
        batchNumber: Int,
        note: String
    ) -> String?,
    onAlteration: suspend (
        designId: String,
        size: String,
        karigar: String,
        qty: Int,
        note: String,
        photo: String?,
        voice: String?
    ) -> String?
) {
    var step by remember { mutableStateOf(AddStep.CHOOSE) }
    var dirty by remember { mutableStateOf(false) }
    var discarding by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun save(add: suspend () -> String?) {
        if (busy) return
        busy = true
        scope.launch {
            val problem = add()
            busy = false
            if (problem == null) onDismiss() else failure = problem
        }
    }

    fun toChoices() {
        dirty = false
        step = AddStep.CHOOSE
    }
    val back = {
        when {
            busy -> Unit
            step == AddStep.CHOOSE -> onDismiss()
            dirty -> discarding = true
            else -> toChoices()
        }
    }

    Dialog(
        // Back arrives here: one step back, asking first if something was entered.
        onDismissRequest = back,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)
    ) {
        Scaffold(
            topBar = { TopAppBar(title = { Text(step.title) }, navigationIcon = { AuthBackButton(back) }) },
            contentWindowInsets = WindowInsets.safeDrawing
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .contentWidth(FormMaxWidth)
                    .padding(AtelierSpacing.Base),
                verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)
            ) {
                when (step) {
                    AddStep.CHOOSE -> Choices { step = it }

                    AddStep.SAMPLE -> SampleForm(state, { dirty = it }, busy) { name, karigar, activity, note, photo, voice ->
                        save { onSample(name, karigar, activity, note, photo, voice) }
                    }

                    AddStep.PRODUCTION -> ProductionForm(state, { dirty = it }, busy) { designId, karigar, activity, quantities, batch, note ->
                        save { onProduction(designId, karigar, activity, quantities, batch, note) }
                    }

                    AddStep.ALTERATION -> AlterationForm(state, { dirty = it }, busy) { designId, size, karigar, qty, note, photo, voice ->
                        save { onAlteration(designId, size, karigar, qty, note, photo, voice) }
                    }
                }
            }
        }
        failure?.let { SaveFailedDialog(it) { failure = null } }
        if (discarding) {
            DiscardChangesDialog(
                title = "Discard this work?",
                onDiscard = {
                    discarding = false
                    toChoices()
                },
                onKeepEditing = { discarding = false }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Choices(onChoose: (AddStep) -> Unit) {
    val choices = listOf(
        Choice(Icons.Default.Lightbulb, "A new design", "A karigar is making one sample for you to look at", AddStep.SAMPLE),
        Choice(Icons.Default.LocalShipping, "Make more of a design", "A run of pieces for something already in your catalogue", AddStep.PRODUCTION),
        Choice(Icons.Default.Build, "Pieces to be fixed", "A few pieces going back to be altered or replaced", AddStep.ALTERATION)
    )
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        choices.forEachIndexed { i, choice ->
            SegmentedListItem(
                onClick = { onChoose(choice.step) },
                shapes = ListItemDefaults.segmentedShapes(i, choices.size),
                colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                leadingContent = { Icon(choice.icon, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                supportingContent = { Text(choice.body) }
            ) { Text(choice.title, style = MaterialTheme.typography.titleMediumEmphasized) }
        }
    }
    Hint("To send finished pieces out for printing or dyeing, open a design and tap a size")
}

private class Choice(val icon: ImageVector, val title: String, val body: String, val step: AddStep)

@Composable
private fun SampleForm(
    state: WorkUiState,
    onDirty: (Boolean) -> Unit,
    busy: Boolean,
    onConfirm: (
        name: String,
        karigar: String,
        activity: String,
        note: String,
        photo: String?,
        voice: String?
    ) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<String?>(null) }
    var voice by remember { mutableStateOf<String?>(null) }
    var karigar by remember { mutableStateOf(state.karigars.firstOrNull()?.name.orEmpty()) }
    var activity by remember { mutableStateOf(state.activities.firstOrNull().orEmpty()) }
    var note by remember { mutableStateOf("") }

    val entered = name.isNotEmpty() || note.isNotEmpty() || photo != null || voice != null
    LaunchedEffect(entered) { onDirty(entered) }

    Hint(
        "It is not added to your catalogue yet. When the sample comes back and you approve " +
            "it, it becomes a real design."
    )
    AuthField(
        state = rememberBoundFieldState(name) { name = it },
        label = "What shall we call it?",
        required = true,
        inputTransformation = InputTransformation.maxLength(MAX_NAME),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next)
    )
    Group("Who is making it") { NamePicker(state.karigars.map { it.name }, karigar) { karigar = it } }
    Group("What work") { NamePicker(state.activities, activity) { activity = it } }
    NoteField(note, "Note") { note = it }
    Group("A picture or a spoken note") {
        MediaAttachments(
            photoPath = photo,
            voicePath = voice,
            onPhotoChange = { photo = it },
            onVoiceChange = { voice = it }
        )
    }
    ConfirmButton(
        text = "Ask for the sample",
        busy = busy,
        enabled = name.isNotBlank() && karigar.isNotBlank(),
        onClick = { onConfirm(name, karigar, activity, note, photo, voice) }
    )
}

@Composable
private fun ProductionForm(
    state: WorkUiState,
    onDirty: (Boolean) -> Unit,
    busy: Boolean,
    onConfirm: (
        designId: String,
        karigar: String,
        activity: String,
        quantities: Map<String, Int>,
        batchNumber: Int,
        note: String
    ) -> Unit
) {
    var design by remember { mutableStateOf<Design?>(null) }
    var karigar by remember { mutableStateOf(state.karigars.firstOrNull()?.name.orEmpty()) }
    var activity by remember { mutableStateOf(state.activities.firstOrNull().orEmpty()) }
    var note by remember { mutableStateOf("") }
    val quantities = remember { mutableStateMapOf<String, String>() }

    val entered = note.isNotEmpty() || quantities.values.any { it.isNotEmpty() }
    LaunchedEffect(entered) { onDirty(entered) }

    val chosen = design
    if (chosen == null) {
        DesignPicker(state.designsById.values.toList()) { design = it }
        return
    }

    DesignChosen(chosen) { design = null }

    // Pre-filled from how the sizes actually sold. The owner edits or accepts; either way
    // they are not starting from five of everything.
    LaunchedEffect(chosen.id) {
        quantities.clear()
        chosen.sizeInventories.forEach { quantities[it.size] = "" }
    }

    Group("How many of each size") {
        chosen.sizeInventories.forEach { inv ->
            key(chosen.id, inv.size) {
                AuthField(
                    state = rememberBoundFieldState(quantities[inv.size].orEmpty()) { quantities[inv.size] = it },
                    label = "Size ${SizeUtils.label(inv.size)} · ${inv.stock} in stock",
                    suffix = "pieces",
                    inputTransformation = filterInput { InputFilters.digitsUpTo(it, MAX_RUN_DIGITS) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)
                )
            }
        }
    }

    Group("Who is making them") { NamePicker(state.karigars.map { it.name }, karigar) { karigar = it } }
    Group("What work") { NamePicker(state.activities, activity) { activity = it } }
    NoteField(note, "Note") { note = it }

    val parsed = quantities.mapValues { it.value.toIntOrNull() ?: 0 }.filterValues { it > 0 }
    ConfirmButton(
        text = if (parsed.isEmpty()) "Enter quantities" else "Order ${parsed.values.sum()} pieces",
        busy = busy,
        enabled = parsed.isNotEmpty() && karigar.isNotBlank(),
        onClick = { onConfirm(chosen.id, karigar, activity, parsed, 0, note) }
    )
}

@Composable
private fun AlterationForm(
    state: WorkUiState,
    onDirty: (Boolean) -> Unit,
    busy: Boolean,
    onConfirm: (
        designId: String,
        size: String,
        karigar: String,
        qty: Int,
        note: String,
        photo: String?,
        voice: String?
    ) -> Unit
) {
    var design by remember { mutableStateOf<Design?>(null) }
    var photo by remember { mutableStateOf<String?>(null) }
    var voice by remember { mutableStateOf<String?>(null) }
    var size by remember { mutableStateOf("") }
    var karigar by remember { mutableStateOf(state.karigars.firstOrNull()?.name.orEmpty()) }
    var qty by remember { mutableStateOf("1") }
    var note by remember { mutableStateOf("") }

    val entered = note.isNotEmpty() || photo != null || voice != null || qty != "1"
    LaunchedEffect(entered) { onDirty(entered) }

    val chosen = design
    if (chosen == null) {
        DesignPicker(state.designsById.values.toList()) {
            design = it
            size = it.sizeInventories.firstOrNull { inv -> inv.stock > 0 }?.size.orEmpty()
        }
        return
    }

    DesignChosen(chosen) { design = null }

    Group("Which size") { NamePicker(chosen.sizeInventories.map { it.size }, size, SizeUtils::label) { size = it } }
    val inStock = chosen.sizeInventories.firstOrNull { it.size == size }?.stock ?: 0

    Group("Who is fixing them") { NamePicker(state.karigars.map { it.name }, karigar) { karigar = it } }

    val count = qty.toIntOrNull() ?: 0
    val tooMany = count > inStock
    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        AuthField(
            state = rememberBoundFieldState(qty) { qty = it },
            label = "How many pieces",
            required = true,
            suffix = "pieces",
            isError = tooMany,
            supportingText = "$inStock in stock",
            inputTransformation = filterInput { InputFilters.digitsUpTo(it, MAX_FIX_DIGITS) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)
        )
        if (tooMany) AuthErrorLine("Only $inStock in stock for ${SizeUtils.label(size)}. Enter $inStock or fewer.")
    }
    NoteField(note, "What is wrong with them?") { note = it }
    // The reason this screen exists. A photograph of the fault and four spoken seconds
    // about it beat any field asking somebody to write it down, and are far likelier to
    // actually get filled in.
    Group("Show what is wrong") {
        MediaAttachments(
            photoPath = photo,
            voicePath = voice,
            onPhotoChange = { photo = it },
            onVoiceChange = { voice = it }
        )
    }
    ConfirmButton(
        text = "Send for alteration",
        busy = busy,
        enabled = count > 0 && !tooMany && size.isNotBlank() && karigar.isNotBlank(),
        onClick = { onConfirm(chosen.id, size, karigar, count, note, photo, voice) }
    )
}
// #endregion

// #region Receiving and finishing

/**
 * Taking a lot back.
 *
 * Whole-lot first, because that is how most of them arrive and making the common case one
 * tap is worth more than making the rare one short. Sizes are listed underneath for the
 * delivery that comes in parts.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ReceiveLotSheet(
    lot: WorkLot,
    onConfirmWhole: () -> Unit,
    onConfirmRow: (rowId: String, qty: Int) -> Unit,
    onDismiss: () -> Unit
) {
    AtelierSheet(onDismiss) {
        Text(
            "Back from ${lot.karigar}",
            style = MaterialTheme.typography.headlineSmallEmphasized,
            modifier = Modifier.semantics { heading() }
        )
        Hint(if (lot.kind == WorkKind.PRODUCTION) "These go into stock as a new batch" else "These go back into stock")
        if (lot.rows.size > 1) {
            Hint("If only some sizes have come, tap just those")
            val rows = lot.rows.filter { it.outstanding > 0 }
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                rows.forEachIndexed { i, row ->
                    SegmentedListItem(
                        onClick = { onConfirmRow(row.id, row.outstanding) },
                        shapes = ListItemDefaults.segmentedShapes(i, rows.size),
                        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                        supportingContent = { Text("${row.outstanding} still out") }
                    ) { Text("Size ${SizeUtils.label(row.size)}", style = MaterialTheme.typography.titleMediumEmphasized) }
                }
            }
        }
        ConfirmButton(text = "Receive all ${lot.outstanding}", enabled = true, onClick = onConfirmWhole)
    }
}

/** Finishing a lot, with the missing pieces named rather than quietly dropped. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FinishLotDialog(lot: WorkLot, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val title = "Finish this ${lot.kind.label.lowercase()}?"
    if (lot.outstanding > 0) {
        DangerDialog(
            title = title,
            body = "${lot.outstanding} of ${lot.sent} never came back. They are not put into " +
                "stock. They stay on the record as missing, so you can see it later.",
            verb = "Finish",
            onDismiss = onDismiss,
            onConfirm = onConfirm
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(title) },
            text = { Text("Everything came back. This just closes the job.") },
            confirmButton = { TextButton(onClick = onConfirm, shapes = ButtonDefaults.shapes()) { Text("Finish") } },
            dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
        )
    }
}
// #endregion

// #region Small pieces

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** A titled part of a form. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        SectionHeader(title)
        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large), content = content)
    }
}

@Composable
private fun NoteField(value: String, label: String, onChange: (String) -> Unit) {
    AuthField(
        state = rememberBoundFieldState(value, onChange),
        label = label,
        maxLines = NOTE_LINES,
        inputTransformation = InputTransformation.maxLength(MAX_NOTE),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
    )
}

/** Picked, never typed, so names stay the one name the Workshop made them. */
@Composable
private fun NamePicker(
    options: List<String>,
    selected: String,
    display: (String) -> String = { it },
    onSelect: (String) -> Unit
) {
    ChoiceList(options, selected, onSelect, display)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DesignPicker(designs: List<Design>, onPick: (Design) -> Unit) {
    val search = rememberTextFieldState()
    val query = search.text.toString().trim()
    val active = designs.filter { it.archivedAt == 0L }
    val shown = active.filter { it.name.contains(query, ignoreCase = true) }.sortedBy { it.name.lowercase() }

    Group("Which design?") {
        CatalogueSearchField(search, placeholder = "Search designs by name")
        if (shown.isEmpty()) {
            Hint(if (active.isEmpty()) "No designs yet. Add one in Inventory first." else "No design is called \"$query\"")
        }
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            shown.forEachIndexed { i, d ->
                DesignRow(d, i, shown.size, supporting = "${d.sizeInventories.sumOf { it.stock }} in stock", onClick = { onPick(d) })
            }
        }
    }
}

@Composable
private fun PickerThumbnail(design: Design) {
    Box(
        modifier = Modifier
            .size(PickerThumbnailSize)
            .clip(AtelierShapes.CornerSmall)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) { DesignThumbnail(design, PickerThumbnailSize) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DesignChosen(design: Design, onChange: () -> Unit) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(0, 1),
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        leadingContent = { PickerThumbnail(design) },
        trailingContent = { TextButton(onClick = onChange, shapes = ButtonDefaults.shapes()) { Text("Change") } }
    ) { Text(design.name, style = MaterialTheme.typography.titleMediumEmphasized) }
}

@Composable
private fun ConfirmButton(text: String, enabled: Boolean, busy: Boolean = false, onClick: () -> Unit) {
    AuthPrimaryAction(label = text, loadingLabel = "Saving…", isLoading = busy, enabled = enabled, onClick = onClick)
}
// #endregion
