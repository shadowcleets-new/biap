/**
 * @file WorkDialogs.kt
 * @description Putting work in, and taking it back out.
 *
 * THE ADDING FLOW IS A QUESTION, NOT A FORM:
 *   It opens by asking which of four things is happening, in the workshop's own words -
 *   a new design, making more, pieces to be fixed or sent out - and only then shows the fields that
 *   question needs. A single form carrying every field for all of them would make everybody
 *   read past most of it every time, and it is the people who do not use the app all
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
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.sc.biap.data.JobWork
import com.sc.biap.data.Karigar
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
import com.sc.biap.ui.components.DialogSystemBars
import com.sc.biap.ui.components.FormMaxWidth
import com.sc.biap.ui.components.InputFilters
import com.sc.biap.ui.components.MediaAttachments
import com.sc.biap.ui.components.SaveFailedDialog
import com.sc.biap.ui.components.SectionHeader
import com.sc.biap.ui.components.VoiceRecording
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
    ALTERATION("Pieces to be fixed"),
    SEND_OUT("Printing, dyeing or other work")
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
    ) -> String?,
    onSendOut: suspend (
        designId: String,
        size: String,
        karigar: String,
        activity: String,
        qty: Int,
        note: String
    ) -> String?,
    onAddKarigar: suspend (name: String) -> String?
) {
    var step by rememberSaveable { mutableStateOf(AddStep.CHOOSE) }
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
        DialogSystemBars()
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

                    AddStep.SAMPLE -> SampleForm(state, { dirty = it }, busy, onAddKarigar) { name, karigar, activity, note, photo, voice ->
                        save { onSample(name, karigar, activity, note, photo, voice) }
                    }

                    AddStep.PRODUCTION -> ProductionForm(state, { dirty = it }, busy, onAddKarigar) { designId, karigar, activity, quantities, batch, note ->
                        save { onProduction(designId, karigar, activity, quantities, batch, note) }
                    }

                    AddStep.ALTERATION -> StockWorkForm(state, false, { dirty = it }, busy, onAddKarigar) { work ->
                        save { onAlteration(work.designId, work.size, work.karigar, work.qty, work.note, work.photo, work.voice) }
                    }

                    AddStep.SEND_OUT -> StockWorkForm(state, true, { dirty = it }, busy, onAddKarigar) { work ->
                        save { onSendOut(work.designId, work.size, work.karigar, work.activity, work.qty, work.note) }
                    }
                }
            }
        }
        failure?.let { SaveFailedDialog(it, { failure = null }) }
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
        Choice(Icons.Default.Build, "Pieces to be fixed", "A few pieces going back to be altered or replaced", AddStep.ALTERATION),
        Choice(Icons.Default.Palette, "Printing, dyeing or other work", "Finished pieces going out for more work, then back into stock", AddStep.SEND_OUT)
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
}

private class Choice(val icon: ImageVector, val title: String, val body: String, val step: AddStep)

@Composable
private fun SampleForm(
    state: WorkUiState,
    onDirty: (Boolean) -> Unit,
    busy: Boolean,
    onAddKarigar: suspend (String) -> String?,
    onConfirm: (
        name: String,
        karigar: String,
        activity: String,
        note: String,
        photo: String?,
        voice: String?
    ) -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    var voice by rememberSaveable { mutableStateOf<String?>(null) }
    var karigar by rememberSaveable { mutableStateOf(state.karigars.firstOrNull()?.name.orEmpty()) }
    var activity by rememberSaveable { mutableStateOf(state.activities.firstOrNull().orEmpty()) }
    var note by rememberSaveable { mutableStateOf("") }
    val recording = remember { VoiceRecording() }

    val entered = name.isNotEmpty() || note.isNotEmpty() || photo != null || voice != null || recording.active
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
    KarigarGroup("Who is making it", state.karigars, karigar, onAddKarigar) { karigar = it }
    ActivityGroup(state.activities, activity) { activity = it }
    NoteField(note, "Note") { note = it }
    Group("A picture or a spoken note") {
        MediaAttachments(
            photoPath = photo,
            voicePath = voice,
            onPhotoChange = { photo = it },
            onVoiceChange = { voice = it },
            recording = recording
        )
    }
    ConfirmButton(
        text = "Ask for the sample",
        busy = busy,
        enabled = name.isNotBlank() && karigar.isNotBlank(),
        onClick = {
            // Still recording: stop, and attach what was said.
            recording.stop()?.let { voice = it }
            onConfirm(name, karigar, activity, note, photo, voice)
        }
    )
}

@Composable
private fun ProductionForm(
    state: WorkUiState,
    onDirty: (Boolean) -> Unit,
    busy: Boolean,
    onAddKarigar: suspend (String) -> String?,
    onConfirm: (
        designId: String,
        karigar: String,
        activity: String,
        quantities: Map<String, Int>,
        batchNumber: Int,
        note: String
    ) -> Unit
) {
    var designId by rememberSaveable { mutableStateOf<String?>(null) }
    var karigar by rememberSaveable { mutableStateOf(state.karigars.firstOrNull()?.name.orEmpty()) }
    var activity by rememberSaveable { mutableStateOf(state.activities.firstOrNull().orEmpty()) }
    var note by rememberSaveable { mutableStateOf("") }
    // By size, and empty again for each design chosen.
    var quantities by rememberSaveable(designId) { mutableStateOf(emptyMap<String, String>()) }

    val entered = note.isNotEmpty() || quantities.values.any { it.isNotEmpty() }
    LaunchedEffect(entered) { onDirty(entered) }

    val chosen = state.designs.firstOrNull { it.id == designId }
    if (chosen == null) {
        DesignPicker(state.designs, "No designs yet. Add one in Inventory first.") { designId = it.id }
        return
    }

    DesignChosen(chosen) { designId = null }

    Group("How many of each size") {
        SizeUtils.bySize(chosen.sizeInventories) { it.size }.forEach { inv ->
            key(chosen.id, inv.size) {
                AuthField(
                    state = rememberBoundFieldState(quantities[inv.size].orEmpty()) { quantities = quantities + (inv.size to it) },
                    label = "Size ${SizeUtils.label(inv.size)} · ${inv.stock} in stock",
                    suffix = "pieces",
                    inputTransformation = filterInput { InputFilters.digitsUpTo(it, MAX_RUN_DIGITS) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)
                )
            }
        }
    }

    KarigarGroup("Who is making them", state.karigars, karigar, onAddKarigar) { karigar = it }
    ActivityGroup(state.activities, activity) { activity = it }
    NoteField(note, "Note") { note = it }

    val parsed = quantities.mapValues { it.value.toIntOrNull() ?: 0 }.filterValues { it > 0 }
    ConfirmButton(
        text = if (parsed.isEmpty()) "Enter quantities" else "Order ${parsed.values.sum()} pieces",
        busy = busy,
        enabled = parsed.isNotEmpty() && karigar.isNotBlank(),
        onClick = { onConfirm(chosen.id, karigar, activity, parsed, 0, note) }
    )
}

/** What [StockWorkForm] asks for. [activity] is only asked when sending out; a photo and note only for a fault. */
private class StockWork(
    val designId: String,
    val size: String,
    val karigar: String,
    val activity: String,
    val qty: Int,
    val note: String,
    val photo: String?,
    val voice: String?
)

/** Pieces leaving the shelf: to be fixed, or ([sendOut]) for printing, dyeing and other further work. */
@Composable
private fun StockWorkForm(
    state: WorkUiState,
    sendOut: Boolean,
    onDirty: (Boolean) -> Unit,
    busy: Boolean,
    onAddKarigar: suspend (String) -> String?,
    onConfirm: (StockWork) -> Unit
) {
    var designId by rememberSaveable { mutableStateOf<String?>(null) }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    var voice by rememberSaveable { mutableStateOf<String?>(null) }
    var size by rememberSaveable { mutableStateOf("") }
    var karigar by rememberSaveable { mutableStateOf(state.karigars.firstOrNull()?.name.orEmpty()) }
    var activity by rememberSaveable { mutableStateOf("") }
    var qty by rememberSaveable { mutableStateOf("1") }
    var note by rememberSaveable { mutableStateOf("") }
    val recording = remember { VoiceRecording() }

    val entered = note.isNotEmpty() || photo != null || voice != null || qty != "1" || recording.active
    LaunchedEffect(entered) { onDirty(entered) }

    // Only what is on the shelf can leave it.
    val chosen = state.designs.firstOrNull { it.id == designId }
    val sizes = SizeUtils.bySize(chosen?.sizeInventories.orEmpty().filter { it.stock > 0 }) { it.size }
    if (chosen == null || sizes.isEmpty()) {
        DesignPicker(
            state.designs.filter { d -> d.sizeInventories.any { it.stock > 0 } },
            "No design has pieces in stock, so there is nothing to send"
        ) { picked ->
            designId = picked.id
            size = SizeUtils.bySize(picked.sizeInventories.filter { it.stock > 0 }) { it.size }.firstOrNull()?.size.orEmpty()
        }
        return
    }

    DesignChosen(chosen) {
        recording.stop()?.let { voice = it }
        designId = null
    }

    Group("Which size") { ChoiceList(sizes.map { it.size }, size, { size = it }, SizeUtils::label) }
    val inStock = sizes.firstOrNull { it.size == size }?.stock ?: 0

    KarigarGroup(if (sendOut) "Who is doing the work" else "Who is fixing them", state.karigars, karigar, onAddKarigar) { karigar = it }
    if (sendOut) ActivityGroup(state.activities, activity) { activity = it }

    val count = qty.toIntOrNull() ?: 0
    // Only once a size is chosen: with none, there is no stock to compare with.
    val tooMany = inStock in 1 until count
    val problem = "Only $inStock in stock for ${SizeUtils.label(size)}. Enter $inStock or fewer."
    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        AuthField(
            state = rememberBoundFieldState(qty) { qty = it },
            label = "How many pieces",
            required = true,
            suffix = "pieces",
            isError = tooMany,
            errorText = problem,
            supportingText = if (inStock > 0) "$inStock in stock" else "Choose a size first",
            inputTransformation = filterInput { InputFilters.digitsUpTo(it, MAX_FIX_DIGITS) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)
        )
        if (tooMany) AuthErrorLine(problem)
    }
    NoteField(note, if (sendOut) "Note" else "What is wrong with them?") { note = it }
    if (!sendOut) {
        // The reason this form exists. A photograph of the fault and four spoken seconds
        // about it beat any field asking somebody to write it down, and are far likelier to
        // actually get filled in.
        Group("Show what is wrong") {
            MediaAttachments(
                photoPath = photo,
                voicePath = voice,
                onPhotoChange = { photo = it },
                onVoiceChange = { voice = it },
                recording = recording
            )
        }
    }
    val needsActivity = sendOut && activity.isBlank() && state.activities.isNotEmpty()
    ConfirmButton(
        text = when {
            needsActivity -> "Choose the work"
            sendOut -> "Send out"
            else -> "Send for alteration"
        },
        busy = busy,
        enabled = count in 1..inStock && karigar.isNotBlank() && !needsActivity,
        onClick = {
            // Still recording: stop, and attach what was said.
            recording.stop()?.let { voice = it }
            onConfirm(StockWork(chosen.id, size, karigar, activity, count, note, photo, voice))
        }
    )
}
// #endregion

// #region Receiving and finishing

/**
 * Taking a lot back.
 *
 * Whole-lot first, because that is how most of them arrive and making the common case one
 * tap is worth more than making the rare one short. Tapping a size, or a lot of one size,
 * asks how many came: the rest stays out until it does.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ReceiveLotSheet(lot: WorkLot, onReceive: suspend (Map<String, Int>) -> String?, onDismiss: () -> Unit) {
    val rows = SizeUtils.bySize(lot.rows.filter { it.outstanding > 0 }) { it.size }
    var partId by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val part = rows.singleOrNull() ?: rows.firstOrNull { it.id == partId }

    fun receive(pieces: Map<String, Int>) {
        if (busy) return
        busy = true
        scope.launch {
            val problem = onReceive(pieces)
            busy = false
            if (problem == null) onDismiss() else failure = problem
        }
    }

    AtelierSheet(onDismiss, openFully = true, busy = busy) {
        Text(
            "Back from ${lot.karigar}",
            style = MaterialTheme.typography.headlineSmallEmphasized,
            modifier = Modifier.semantics { heading() }
        )
        Hint(
            when (lot.kind) {
                WorkKind.PRODUCTION -> "These go into stock as a new batch"
                WorkKind.SAMPLE -> "A sample does not go into stock. You approve or reject it next."
                else -> "These go back into stock"
            }
        )
        if (part != null) {
            key(part.id) { PartBack(part, busy) { receive(mapOf(part.id to it)) } }
            if (rows.size > 1) {
                TextButton(
                    onClick = { partId = null },
                    enabled = !busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) { Text("All sizes") }
            }
        } else {
            Hint("If only some have come, tap a size to say how many")
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                rows.forEachIndexed { i, row ->
                    SegmentedListItem(
                        onClick = { partId = row.id },
                        enabled = !busy,
                        shapes = ListItemDefaults.segmentedShapes(i, rows.size),
                        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                        supportingContent = { Text("${row.outstanding} still out") }
                    ) { Text("Size ${SizeUtils.label(row.size)}", style = MaterialTheme.typography.titleMediumEmphasized) }
                }
            }
            ConfirmButton(
                text = "Receive all ${lot.outstanding}",
                busy = busy,
                enabled = true,
                onClick = { receive(rows.associate { it.id to it.outstanding }) }
            )
        }
    }
    failure?.let { SaveFailedDialog(it, { failure = null }, title = "Not received") }
}

/** How many of one size came back. Starts at everything still out, since that is the usual return. */
@Composable
private fun PartBack(row: JobWork, busy: Boolean, onReceive: (Int) -> Unit) {
    val quantity = rememberTextFieldState(row.outstanding.toString())
    val count = quantity.text.toString().toIntOrNull() ?: 0
    val tooMany = count > row.outstanding
    val problem = "Only ${row.outstanding} are out. Enter ${row.outstanding} or fewer."
    // One piece needs no counting.
    if (row.sentQuantity > 1) {
        AuthField(
            state = quantity,
            label = "How many came back",
            required = true,
            suffix = "pieces",
            isError = tooMany,
            errorText = problem,
            supportingText = listOfNotNull(
                row.size.takeIf { it.isNotBlank() }?.let { "Size ${SizeUtils.label(it)}" },
                "${row.outstanding} still out"
            ).joinToString(" · "),
            inputTransformation = filterInput { InputFilters.digitsUpTo(it, MAX_RUN_DIGITS) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            container = MaterialTheme.colorScheme.surfaceContainerHighest
        )
        if (tooMany) AuthErrorLine(problem)
    }
    ConfirmButton(
        text = if (count == 1) "Receive 1 piece" else "Receive $count pieces",
        busy = busy,
        enabled = count in 1..row.outstanding,
        onClick = { onReceive(count) }
    )
}

/** Finishing a lot, with the missing pieces named rather than quietly dropped. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FinishLotDialog(lot: WorkLot, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val title = if (lot.kind == WorkKind.OUTWORK) "Finish this work?" else "Finish this ${lot.kind.label.lowercase()}?"
    if (lot.outstanding > 0) {
        DangerDialog(
            title = title,
            body = "${lot.outstanding} of ${lot.sent} never came back. They are not put into " +
                "stock. You can see them later under Finished, counted as missing.",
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

/** Picked, never typed, so names stay the one name the Workshop made them. The first one is added here. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun KarigarGroup(
    title: String,
    karigars: List<Karigar>,
    selected: String,
    onAdd: suspend (String) -> String?,
    onSelect: (String) -> Unit
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Group(title) {
        if (karigars.isEmpty()) {
            Hint("No karigars yet. Add the person who will do this work.")
            FilledTonalButton(onClick = { adding = true }, shapes = ButtonDefaults.shapes()) { Text("Add karigar") }
        } else {
            ChoiceList(karigars.map { it.name }, selected, onSelect)
        }
    }
    if (adding) {
        NameDialog(
            title = "Add karigar",
            label = "Name",
            confirmLabel = "Add",
            error = problem,
            onConfirm = { name ->
                scope.launch {
                    problem = onAdd(name)
                    if (problem == null) {
                        adding = false
                        onSelect(name.trim())
                    }
                }
            },
            onDismiss = {
                adding = false
                problem = null
            }
        )
    }
}

@Composable
private fun ActivityGroup(activities: List<String>, selected: String, onSelect: (String) -> Unit) {
    if (activities.isNotEmpty()) Group("What work") { ChoiceList(activities, selected, onSelect) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DesignPicker(designs: List<Design>, whenNone: String, onPick: (Design) -> Unit) {
    val search = rememberTextFieldState()
    val query = search.text.toString().trim()
    val active = designs.filter { it.archivedAt == 0L }
    val shown = active.filter { it.name.contains(query, ignoreCase = true) }.sortedBy { it.name.lowercase() }

    Group("Which design?") {
        CatalogueSearchField(search, placeholder = "Search designs by name")
        if (shown.isEmpty()) {
            Hint(if (active.isEmpty()) whenNone else "No design is called \"$query\"")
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
