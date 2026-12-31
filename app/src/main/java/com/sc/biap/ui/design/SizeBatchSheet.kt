/**
 * @file SizeBatchSheet.kt
 * @description One size, its batch history, and the two things you can do to it.
 *
 * [TABLE OF CONTENTS]
 * 1. THE SHEET
 * 2. BATCH HISTORY
 * 3. ADDING A BATCH
 * 4. RESETTING
 *
 * The forms replace the sheet rather than stacking a dialog or a second sheet on it; closing
 * one comes back to the size.
 *
 * WHY A SHEET RATHER THAN MORE OF THE DETAIL SCREEN:
 *   Batch history is per size, and the detail screen already shows every size at once. Laying
 *   the history under each row would multiply the longest screen in the app by five. The
 *   sheet is opened from the row it belongs to, so the context is never in doubt.
 *
 * WHY THE ROW'S OLD BEHAVIOUR IS STILL REACHABLE:
 *   Tapping a size used to jump straight into editing. That is now one button inside the
 *   sheet rather than the tap itself - the tap gained a destination, it did not lose one.
 */
package com.sc.biap.ui.design

// #region Imports
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.then
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.sc.biap.data.Batch
import com.sc.biap.data.JOB_OVERDUE_DAYS
import com.sc.biap.data.JobWork
import com.sc.biap.data.SizeInventory
import com.sc.biap.data.parseSpokenJob
import com.sc.biap.security.AppLock
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthField
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.ChoiceList
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.DropLeadingZeros
import com.sc.biap.ui.components.InputFilters
import com.sc.biap.ui.components.SaveFailedDialog
import com.sc.biap.ui.components.SectionHeader
import com.sc.biap.ui.components.dropLeadingZerosOnLeave
import com.sc.biap.ui.components.filterInput
import com.sc.biap.ui.main.rupees
import com.sc.biap.update.HoldUpdate
import com.sc.biap.util.FileUtils
import com.sc.biap.util.SizeUtils
import com.sc.biap.util.dateText
import kotlinx.coroutines.launch
// #endregion

// #region 1. The sheet

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SizeBatchSheet(
    designName: String,
    inventory: SizeInventory,
    batches: List<Batch>,
    /** The next free batch number, asked for each time the form opens. */
    suggestNumber: suspend () -> Int,
    /** Open consignments of THIS size, so the sheet can say where the missing pieces are. */
    jobs: List<JobWork> = emptyList(),
    karigars: List<String> = emptyList(),
    activities: List<String> = emptyList(),
    // Each returns why it failed, or null, so its form stays open until the save is in.
    onAddBatch: suspend (number: Int, quantity: Int, price: Long, note: String) -> String?,
    onSendOut: suspend (karigar: String, activity: String, quantity: Int, note: String) -> String? = { _, _, _, _ -> null },
    onMakeMore: suspend (karigar: String, activity: String, quantity: Int, note: String) -> String? = { _, _, _, _ -> null },
    onReceive: (jobId: String, quantity: Int) -> Unit = { _, _ -> },
    onCloseJob: (jobId: String) -> Unit = {},
    onResetSize: () -> Unit,
    onEditSizes: () -> Unit,
    onDismiss: () -> Unit,
    /** Open straight onto "Add batch" - used when a size label was scanned at the rack. */
    startAdding: Boolean = false
) {
    var adding by rememberSaveable { mutableStateOf(startAdding) }
    var sending by rememberSaveable { mutableStateOf(false) }
    var makingMore by rememberSaveable { mutableStateOf(false) }
    // By id, so an open question comes back after a rotation.
    var receiving by rememberSaveable { mutableStateOf<String?>(null) }
    var closing by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmingReset by rememberSaveable { mutableStateOf(false) }
    val shown = SizeUtils.label(inventory.size)
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // An update must not close the app on a form being filled in.
    if (adding || sending || makingMore || receiving != null) HoldUpdate()

    fun save(close: () -> Unit, add: suspend () -> String?) {
        if (busy) return
        busy = true
        scope.launch {
            val problem = add()
            busy = false
            if (problem == null) close() else failure = problem
        }
    }

    when {
        adding -> AddBatchSheet(
            size = inventory.size,
            suggestNumber = suggestNumber,
            suggestedPrice = inventory.price,
            busy = busy,
            onConfirm = { number, quantity, price, note ->
                save({ adding = false }) { onAddBatch(number, quantity, price, note) }
            },
            onDismiss = { adding = false }
        )

        makingMore -> MakeMoreSheet(
            size = inventory.size,
            inStock = inventory.stock,
            karigars = karigars,
            activities = activities,
            busy = busy,
            onConfirm = { karigar, activity, quantity, note ->
                save({ makingMore = false }) { onMakeMore(karigar, activity, quantity, note) }
            },
            onDismiss = { makingMore = false }
        )

        sending -> SendOutSheet(
            size = inventory.size,
            inStock = inventory.stock,
            karigars = karigars,
            activities = activities,
            busy = busy,
            onConfirm = { karigar, activity, quantity, note ->
                save({ sending = false }) { onSendOut(karigar, activity, quantity, note) }
            },
            onDismiss = { sending = false }
        )

        else -> AtelierSheet(onDismiss) {
            val scheme = MaterialTheme.colorScheme
            SheetTitle("Size $shown")
            Text(
                designName,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AtelierShapes.CornerMedium)
                    .background(scheme.surfaceContainerHighest)
                    .padding(AtelierSpacing.Base),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Stat("In stock", "${inventory.stock}", color = if (inventory.stock == 0) scheme.error else scheme.onSurface)
                val out = jobs.sumOf { it.outstanding }
                if (out > 0) Stat("Out for work", "$out", color = scheme.tertiary)
                if (com.sc.biap.ui.seesPrices()) {
                    Stat("Price", if (inventory.price > 0L) rupees(inventory.price) else "Not set")
                }
            }

            if (jobs.isNotEmpty()) {
                OutWithKarigars(
                    jobs = jobs,
                    onReceive = { receiving = it.id },
                    onClose = { closing = it.id }
                )
            }

            BatchHistory(batches = batches, stock = inventory.stock)

            // Accountant and Viewer look only. Staff add stock but have no karigars to send to.
            val edits = com.sc.biap.ui.editsCatalogue()
            val workshop = com.sc.biap.ui.seesWorkshop()
            if (edits) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                    Button(onClick = { adding = true }, shapes = ButtonDefaults.shapes()) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text("Add batch")
                    }
                    // MAKE MORE IS NEVER DISABLED, least of all at zero.
                    //
                    // Commissioning pieces takes nothing off the shelf - the karigar is being
                    // given an instruction, not goods - so an empty size is exactly the one that
                    // should be orderable. The old single "Send out" button got this backwards
                    // and went grey precisely when it was most needed.
                    if (workshop) {
                        FilledTonalButton(onClick = { makingMore = true }, shapes = ButtonDefaults.shapes()) {
                            Text("Make more")
                        }
                    }
                }
            }

            // Handing real pieces over, which does need them to exist.
            if (edits && workshop) {
                TextButton(onClick = { sending = true }, shapes = ButtonDefaults.shapes(), enabled = inventory.stock > 0) {
                    Text("Send these pieces for work")
                }
            }

            if (edits) {
                TextButton(onClick = onEditSizes, shapes = ButtonDefaults.shapes()) { Text("Edit sizes") }
                TextButton(
                    onClick = { confirmingReset = true },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                    enabled = inventory.stock > 0 || batches.any { it.remaining > 0 }
                ) {
                    Text("Reset this size to 0")
                }
            }
        }
    }

    failure?.let { SaveFailedDialog(it, { failure = null }) }

    jobs.firstOrNull { it.id == receiving }?.let { job ->
        ReceiveBackDialog(
            job = job,
            onConfirm = { quantity ->
                onReceive(job.id, quantity)
                receiving = null
            },
            onDismiss = { receiving = null }
        )
    }

    jobs.firstOrNull { it.id == closing }?.let { job ->
        DangerDialog(
            title = "Finish this job?",
            body = "${job.outstanding} still out with ${job.karigar} are recorded as missing and do not go back into stock",
            verb = "Finish job",
            onDismiss = { closing = null },
            onConfirm = {
                onCloseJob(job.id)
                closing = null
            }
        )
    }

    if (confirmingReset) {
        val kept = if (com.sc.biap.ui.isShop()) "The price" else "The price, the karigars"
        ResetConfirmation(
            title = "Reset size $shown to 0?",
            body = "The ${inventory.stock} pieces in stock are cleared, and you would have to type them in again. " +
                "$kept and the batch history stay.",
            onConfirm = {
                onResetSize()
                confirmingReset = false
                onDismiss()
            },
            onDismiss = { confirmingReset = false }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SheetTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.headlineSmallEmphasized,
        modifier = Modifier.semantics { heading() }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Stat(label: String, value: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.headlineSmallEmphasized, color = color)
    }
}

// #endregion

// #region 2. Batch history

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BatchHistory(batches: List<Batch>, stock: Int) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        SectionHeader("Batches")
        if (batches.isEmpty()) {
            // Said plainly rather than shown as an empty list, because "no batches" and "no
            // stock" are different facts and this size may well have plenty of stock.
            Text(
                if (stock > 0) {
                    "No batches recorded yet. This size has $stock in stock from before " +
                        "batches were tracked. The next one you add starts the history."
                } else {
                    "No batches recorded yet"
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            return@Column
        }

        batches.forEach { batch ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AtelierShapes.CornerSmall)
                    .background(
                        if (batch.isSpent) scheme.surfaceContainerHigh else scheme.surfaceContainerHighest
                    )
                    .padding(horizontal = AtelierSpacing.Cozy, vertical = AtelierSpacing.Compact),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(AtelierShapes.CornerSmall)
                        .background(if (batch.isSpent) scheme.surfaceContainerLow else scheme.primaryContainer)
                        .padding(horizontal = AtelierSpacing.Cozy, vertical = AtelierSpacing.Compact)
                ) {
                    Text(
                        "#${batch.number}",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        color = if (batch.isSpent) scheme.onSurfaceVariant else scheme.onPrimaryContainer
                    )
                }
                Spacer(Modifier.width(AtelierSpacing.Cozy))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (batch.isSpent) {
                            "${batch.quantity} made, none left"
                        } else {
                            "${batch.remaining} left of ${batch.quantity}"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurface
                    )
                    Text(
                        dateText(batch.createdAt) +
                            (if (batch.note.isNotBlank()) " · ${batch.note}" else ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                if (com.sc.biap.ui.seesBatchCosts() && batch.price > 0L) {
                    Text(
                        rupees(batch.price),
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface
                    )
                }
            }
        }
    }
}

// #endregion

// #region 3. Adding a batch

private const val MAX_NUMBER_DIGITS = 6
private const val MAX_SEND_DIGITS = 5
private const val MAX_ORDER_DIGITS = 4
private const val MAX_BATCH_NOTE = 60
private const val MAX_JOB_NOTE = 120

@Composable
private fun AddBatchSheet(
    size: String,
    suggestNumber: suspend () -> Int,
    suggestedPrice: Long,
    busy: Boolean,
    onConfirm: (number: Int, quantity: Int, price: Long, note: String) -> Unit,
    onDismiss: () -> Unit
) {
    // Pre-filled, not fixed. The suggestion is one past the highest number this size has
    // used; typing over it is the manual override, which is why this is a text field
    // rather than a label.
    val number = rememberTextFieldState()
    var numbered by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (numbered) return@LaunchedEffect
        val next = suggestNumber()
        if (number.text.isEmpty()) number.setTextAndPlaceCursorAtEnd(next.toString())
        numbered = true
    }
    val quantity = rememberTextFieldState()
    val price = rememberTextFieldState(if (suggestedPrice > 0L) FileUtils.formatPrice(suggestedPrice) else "")
    val note = rememberTextFieldState()
    // A shop records no batch cost, so the pre-filled selling price must not be saved as one.
    val costed = com.sc.biap.ui.seesBatchCosts()
    val shown = SizeUtils.label(size)

    val parsedNumber = number.text.toString().toIntOrNull()
    val parsedQuantity = quantity.text.toString().toIntOrNull()
    val valid = parsedNumber != null && parsedNumber > 0 &&
        parsedQuantity != null && parsedQuantity > 0

    val typed = quantity.text.isNotEmpty() || note.text.isNotEmpty()
    AtelierSheet(onDismiss, busy = busy, dirty = typed) {
        SheetTitle("Add batch for size $shown")
        Text(
            "These pieces are added to stock for size $shown",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)) {
            Row(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                NumberField(number, "Batch number", MAX_NUMBER_DIGITS, Modifier.weight(1f), required = true)
                NumberField(quantity, "Pieces", MAX_NUMBER_DIGITS, Modifier.weight(1f), required = true)
            }
            // Staff add batches without a cost; the Owner or Accountant fills it in.
            if (costed) {
                AuthField(
                    state = price,
                    label = "Price per piece",
                    prefix = "₹",
                    modifier = Modifier.fillMaxWidth().dropLeadingZerosOnLeave(price),
                    inputTransformation = DropLeadingZeros.then(filterInput(InputFilters::price)),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    container = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            }
            NoteField(note, MAX_BATCH_NOTE)
        }
        AuthPrimaryAction(
            label = "Add batch",
            loadingLabel = "Saving…",
            isLoading = busy,
            enabled = valid,
            onClick = {
                val paise = if (costed) FileUtils.parsePriceToCents(price.text.toString()) else 0L
                onConfirm(parsedNumber ?: 0, parsedQuantity ?: 0, paise, note.text.toString().trim())
            },
            modifier = Modifier.padding(top = AtelierSpacing.Base)
        )
    }
}

@Composable
private fun NumberField(
    state: TextFieldState,
    label: String,
    maxDigits: Int,
    // Full width unless it shares a row.
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    supportingText: String? = null,
    imeAction: ImeAction = ImeAction.Next,
    required: Boolean = false
) {
    AuthField(
        required = required,
        state = state,
        label = label,
        modifier = modifier.fillMaxWidth().dropLeadingZerosOnLeave(state),
        isError = isError,
        supportingText = supportingText,
        inputTransformation = DropLeadingZeros.then(filterInput { InputFilters.digitsUpTo(it, maxDigits) }),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction),
        container = MaterialTheme.colorScheme.surfaceContainerHighest
    )
}

@Composable
private fun NoteField(state: TextFieldState, maxLength: Int) {
    AuthField(
        state = state,
        label = "Note (optional)",
        inputTransformation = InputTransformation.maxLengthReject(maxLength),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        container = MaterialTheme.colorScheme.surfaceContainerHighest
    )
}

// #endregion

// #region 4. Resetting

/**
 * Shared by the single-size and the whole-design reset.
 *
 * Both spell out what is NOT touched. "Reset stock" sounds like it could mean the design,
 * and the whole point of the feature is that everything except the number survives.
 */
@Composable
fun ResetConfirmation(
    title: String,
    body: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    DangerDialog(title = title, body = body, verb = "Reset", onDismiss = onDismiss, onConfirm = onConfirm)
}

// #endregion

// #region 5. Job work

/**
 * What of this size is out, and with whom.
 *
 * Days out is shown on every line, not only the late ones, because the number the owner
 * wants is not "is this late" but "how long has he had them".
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OutWithKarigars(
    jobs: List<JobWork>,
    onReceive: (JobWork) -> Unit,
    onClose: (JobWork) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val now = remember { System.currentTimeMillis() }

    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        SectionHeader("Out with karigars")
        jobs.forEach { job ->
            val days = job.daysOut(now)
            val late = days >= JOB_OVERDUE_DAYS
            val ink = if (late) scheme.onErrorContainer else scheme.onSurface
            val quietInk = if (late) scheme.onErrorContainer else scheme.onSurfaceVariant
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AtelierShapes.CornerMedium)
                    .background(if (late) scheme.errorContainer else scheme.surfaceContainerHighest)
                    .padding(AtelierSpacing.Base),
                verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(job.karigar, style = MaterialTheme.typography.titleSmallEmphasized, color = ink)
                    Text("${job.outstanding} out", style = MaterialTheme.typography.titleSmall, color = ink)
                }
                Text(
                    buildString {
                        append(job.activity)
                        append(" · ")
                        append(
                            when (days) {
                                0 -> "sent today"
                                1 -> "1 day"
                                else -> "$days days"
                            }
                        )
                        // Said in words, not only by the colour.
                        if (late) append(" · late")
                        if (job.receivedQuantity > 0) {
                            append(" · ${job.receivedQuantity} of ${job.sentQuantity} back")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = quietInk
                )
                if (job.note.isNotBlank()) {
                    Text(job.note, style = MaterialTheme.typography.bodySmall, color = quietInk)
                }
                val buttonColors = ButtonDefaults.textButtonColors(contentColor = if (late) scheme.onErrorContainer else scheme.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                    TextButton(onClick = { onReceive(job) }, shapes = ButtonDefaults.shapes(), colors = buttonColors) { Text("Received") }
                    // Named for what it means rather than for what it does to a row: the
                    // pieces that never came back stay on the record as missing.
                    TextButton(onClick = { onClose(job) }, shapes = ButtonDefaults.shapes(), colors = buttonColors) { Text("Finish job") }
                }
            }
        }
    }
}

/** Sending pieces out. Names are picked from the Workshop list, never typed, so they stay one name. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SendOutSheet(
    size: String,
    inStock: Int,
    karigars: List<String>,
    activities: List<String>,
    busy: Boolean,
    onConfirm: (karigar: String, activity: String, quantity: Int, note: String) -> Unit,
    onDismiss: () -> Unit
) {
    var karigar by rememberSaveable { mutableStateOf(karigars.firstOrNull().orEmpty()) }
    var activity by rememberSaveable { mutableStateOf(activities.firstOrNull().orEmpty()) }
    // Pre-filled with the whole stock, which is the usual case, and editable because it is
    // not the only one.
    val quantity = rememberTextFieldState(inStock.toString())
    val note = rememberTextFieldState()
    var heard by rememberSaveable { mutableStateOf<String?>(null) }

    // Only what the sentence actually said is filled in. A sentence that names no activity
    // leaves the activity alone rather than overwriting a correct choice with a guess.
    val dictate = rememberDictation(languageTag = "hi-IN") { spoken ->
        heard = spoken
        val parsed = parseSpokenJob(spoken, karigars, activities)
        parsed.karigar?.let { karigar = it }
        parsed.activity?.let { activity = it }
        parsed.quantity?.let { quantity.setTextAndPlaceCursorAtEnd(it.toString()) }
    }

    val count = quantity.text.toString().toIntOrNull() ?: 0
    val tooMany = count > inStock
    val valid = count > 0 && !tooMany && karigar.isNotBlank() && activity.isNotBlank()

    AtelierSheet(onDismiss, busy = busy, dirty = heard != null || note.text.isNotEmpty() || quantity.text.toString() != inStock.toString()) {
        SheetTitle("Send size ${SizeUtils.label(size)} out")
        Text(
            "These come off the shelf and stay yours until they are back",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        dictate?.let { speak ->
            FilledTonalButton(onClick = speak, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text("Bol kar bhariye")
            }
            // Shown back so a misheard sentence is obvious at a glance rather than
            // being discovered in the fields one at a time.
            heard?.let {
                Text(
                    "Heard: $it",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        SectionHeader("To")
        ChoiceList(karigars, karigar, { karigar = it }, container = MaterialTheme.colorScheme.surfaceContainerHighest)
        SectionHeader("For")
        ChoiceList(activities, activity, { activity = it }, container = MaterialTheme.colorScheme.surfaceContainerHighest)
        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)) {
            NumberField(quantity, "How many", MAX_SEND_DIGITS, required = true, isError = tooMany, supportingText = "$inStock in stock")
            if (tooMany) AuthErrorLine("Only $inStock in stock. Enter $inStock or fewer")
            NoteField(note, MAX_JOB_NOTE)
        }
        AuthPrimaryAction(
            label = "Send out",
            loadingLabel = "Saving…",
            isLoading = busy,
            enabled = valid,
            onClick = { onConfirm(karigar, activity, count, note.text.toString()) },
            modifier = Modifier.padding(top = AtelierSpacing.Base)
        )
    }
}

/** Recording a return. Defaults to everything still out, since that is the usual return. */
@Composable
private fun ReceiveBackDialog(job: JobWork, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    val quantity = rememberTextFieldState(job.outstanding.toString())
    val count = quantity.text.toString().toIntOrNull() ?: 0
    val tooMany = count > job.outstanding

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Back from ${job.karigar}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)) {
                Text(
                    "${job.outstanding} still out of the ${job.sentQuantity} sent. Put back only " +
                        "what has actually arrived. The rest stays out until it does.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                NumberField(quantity, "How many came back", MAX_SEND_DIGITS, isError = tooMany, imeAction = ImeAction.Done)
                if (tooMany) AuthErrorLine("Only ${job.outstanding} are out. Enter ${job.outstanding} or fewer")
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(count) }, shapes = ButtonDefaults.shapes(), enabled = count > 0 && !tooMany) {
                Text("Put back in stock")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
    )
}

// #endregion

// #region 6. Speaking instead of typing

/**
 * Dictate a sentence and fill in the form from it.
 *
 * Uses the phone's own recogniser rather than anything of ours: it is already installed,
 * already knows the owner's languages, and already shows a listening screen they recognise.
 *
 * It FILLS A FORM, it does not act. Whatever it mishears is one tap to correct and nothing
 * moves until the owner presses Send out. That is the entire reason it is allowed to guess.
 */
@Composable
private fun rememberDictation(
    languageTag: String,
    onHeard: (String) -> Unit
): (() -> Unit)? {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val spoken = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
            .orEmpty()
        if (spoken.isNotBlank()) onHeard(spoken)
    }

    val intent = remember(languageTag) {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            // The phone's own language is offered alongside, because a workshop sentence
            // mixes them: a Hindi sentence carrying an English word for the work.
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Kehiye")
        }
    }

    // No recogniser installed is a real state on a stripped-down phone. Returning null lets
    // the caller leave the button out rather than show one that does nothing.
    val available = remember {
        intent.resolveActivity(context.packageManager) != null
    }
    return if (!available) {
        null
    } else {
        {
            AppLock.beginTrustedFlow()
            runCatching { launcher.launch(intent) }
                .onFailure { AppLock.endTrustedFlow() }
        }
    }
}
// #endregion

/**
 * Ordering more of a size.
 *
 * Deliberately says nothing about stock running out, because the pieces being ordered are not
 * coming off the shelf - it is an instruction to a karigar, and the shelf is untouched until
 * they arrive. The quantity is NOT pre-filled from stock for the same reason: what is there
 * now says nothing about how many to make.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MakeMoreSheet(
    size: String,
    inStock: Int,
    karigars: List<String>,
    activities: List<String>,
    busy: Boolean,
    onConfirm: (karigar: String, activity: String, quantity: Int, note: String) -> Unit,
    onDismiss: () -> Unit
) {
    var karigar by rememberSaveable { mutableStateOf(karigars.firstOrNull().orEmpty()) }
    var activity by rememberSaveable { mutableStateOf(activities.firstOrNull().orEmpty()) }
    val quantity = rememberTextFieldState()
    val note = rememberTextFieldState()

    val count = quantity.text.toString().toIntOrNull() ?: 0
    val valid = count > 0 && karigar.isNotBlank()

    AtelierSheet(onDismiss, busy = busy, dirty = quantity.text.isNotEmpty() || note.text.isNotEmpty()) {
        SheetTitle("Make more of size ${SizeUtils.label(size)}")
        Text(
            if (inStock == 0) {
                "This size is out of stock. Nothing comes off the shelf: these are " +
                    "being made, and they go into stock when they arrive."
            } else {
                "$inStock in stock now. These are additional, and go into stock when " +
                    "they arrive."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SectionHeader("Who is making them")
        ChoiceList(karigars, karigar, { karigar = it }, container = MaterialTheme.colorScheme.surfaceContainerHighest)
        SectionHeader("What work")
        ChoiceList(activities, activity, { activity = it }, container = MaterialTheme.colorScheme.surfaceContainerHighest)
        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)) {
            NumberField(quantity, "How many to make", MAX_ORDER_DIGITS, required = true)
            NoteField(note, MAX_JOB_NOTE)
        }
        AuthPrimaryAction(
            label = "Order them",
            loadingLabel = "Saving…",
            isLoading = busy,
            enabled = valid,
            onClick = { onConfirm(karigar, activity, count, note.text.toString()) },
            modifier = Modifier.padding(top = AtelierSpacing.Base)
        )
    }
}
