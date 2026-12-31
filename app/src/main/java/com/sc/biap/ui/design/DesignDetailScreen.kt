/**
 * @file DesignDetailScreen.kt
 * @description The design page: photos, stock matrix, editing (prices only for an Accountant), history and insights.
 *
 * [TABLE OF CONTENTS]
 * Extracted dialogs
 * What the records say
 */
package com.sc.biap.ui.design

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sc.biap.data.Bin
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.data.DesignPhoto
import com.sc.biap.data.DuplicateCheck
import com.sc.biap.data.GarmentPieces
import com.sc.biap.data.Lookalikes
import com.sc.biap.data.SizeInventory
import com.sc.biap.data.company.ShopCatalogue
import com.sc.biap.data.company.Visibility
import com.sc.biap.data.stats
import com.sc.biap.data.suggestValues
import com.sc.biap.scan.DuplicateMemory
import com.sc.biap.scan.ScanEngine
import com.sc.biap.security.AppLock
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.success
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.EmptyState
import com.sc.biap.ui.components.FormMaxWidth
import com.sc.biap.ui.components.LoadingState
import com.sc.biap.ui.components.ScreenScaffold
import com.sc.biap.ui.components.SectionHeader
import com.sc.biap.ui.components.contentWidth
import com.sc.biap.ui.components.isShortWindow
import com.sc.biap.ui.components.rememberPhotoCropper
import com.sc.biap.ui.components.showUndo
import com.sc.biap.ui.main.rupees
import com.sc.biap.update.HoldUpdate
import com.sc.biap.util.FileUtils
import com.sc.biap.util.SizeUtils
import com.sc.biap.util.dateText
import com.sc.biap.util.dateTimeText
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun defaultDesignDetailViewModel(designId: String): DesignDetailViewModel {
    val context = LocalContext.current.applicationContext
    return viewModel {
        val memory = DuplicateMemory(context)
        DesignDetailViewModel(designId, DefaultDataRepository.getInstance(context), ScanEngine.get(context)) { memory.thresholds }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DesignDetailScreen(
    designId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * Open with this size already selected, set when a size cell in the catalogue was tapped.
     *
     * The inventory card already picks one size at a time, so a deep link is simply a
     * different starting selection - no scrolling, no highlight overlay, no second way of
     * showing the same thing.
     */
    focusSize: String? = null,
    startEditing: Boolean = false,
    /** A size whose stock sheet opens once the design has loaded (a scanned size label). */
    openSize: String? = null,
    /** Opens another design, used to show a fresh duplicate. */
    onOpenDesign: (String) -> Unit = {},
    /** Opens a design this one looks like, to read. */
    onViewDesign: (String) -> Unit = {},
    /** Said once on arrival, such as what a reused design gained. */
    notice: String? = null,
    /** On a wide window: the design just tapped in the list beside this one, waiting for its place. */
    nextDesign: String? = null,
    /** True to give it the place, false to stay here. */
    onNextDesign: (leave: Boolean) -> Unit = {},
    viewModel: DesignDetailViewModel = defaultDesignDetailViewModel(designId)
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Moved to the bin from here: offer Undo until it is answered.
    var movedHere by rememberSaveable { mutableStateOf(false) }
    // Binning takes the design away from buyers; Undo gives it back to exactly these.
    var sharedBefore by rememberSaveable { mutableStateOf<Visibility?>(null) }
    fun binHere() {
        sharedBefore = ShopCatalogue.sharedWith(designId)
        viewModel.moveToBin()
        movedHere = true
    }
    // Everything typed lives in the view model, so it survives rotation and a theme change.
    val edit = viewModel.edit
    // A fresh copy opens already being edited, once only.
    var openedForEditing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (startEditing && !openedForEditing) {
            openedForEditing = true
            edit.isEditing = true
        }
    }
    val isEditing = edit.isEditing
    // Installing an update closes the app, so it waits for the edit; only reading holds nothing up.
    if (isEditing) HoldUpdate()
    // An Accountant edits prices only; everything else on the design stays as it is.
    val canEditDetails = com.sc.biap.ui.editsCatalogue()
    var sharing by rememberSaveable { mutableStateOf(false) }
    var labelling by rememberSaveable { mutableStateOf(false) }

    // Stages 2 and 3: which buyer shops see this design (Owner, Admin, Manager; after the move).
    val shopEntries by com.sc.biap.data.company.ShopCatalogue.entries.collectAsStateWithLifecycle()
    val shopBuyers by com.sc.biap.data.company.ShopCatalogue.buyers.collectAsStateWithLifecycle()
    val companyPrefix by com.sc.biap.data.company.CompanyRoot.prefix.collectAsStateWithLifecycle()
    var showWhoCanSee by rememberSaveable { mutableStateOf(false) }

    var photoPage by rememberSaveable { mutableIntStateOf(0) }
    var viewingPhoto by rememberSaveable { mutableStateOf<Int?>(null) }
    var showEditKarigarsDialog by rememberSaveable { mutableStateOf(false) }

    // Edit mode opens at the top, or at the sizes when a size or a missing price led here.
    val scroll = rememberScrollState()
    var sizesTop by remember { mutableIntStateOf(0) }
    var openAtSizes by remember { mutableStateOf(false) }
    val editSizes = {
        openAtSizes = true
        edit.isEditing = true
    }
    var nameMissing by rememberSaveable { mutableStateOf(false) }
    val nameFocus = remember { FocusRequester() }

    var showSourceSelector by rememberSaveable { mutableStateOf(false) }
    var tempPhotoUriString by rememberSaveable { mutableStateOf<String?>(null) }
    val tempPhotoUri = remember(tempPhotoUriString) {
        tempPhotoUriString?.let { Uri.parse(it) }
    }
    var showConflictDialog by rememberSaveable { mutableStateOf(false) }

    // The size whose sheet is open, by name, so a half-filled form comes back after a rotation.
    var sheetSize by rememberSaveable { mutableStateOf<String?>(null) }
    // Once only, so closing the sheet does not reopen it on the next recomposition.
    var openedScannedSize by rememberSaveable { mutableStateOf(false) }
    // A scanned size label means "I am at the rack with new pieces": open on Add batch.
    var scannedToRestock by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state) {
        val design = (state as? DesignDetailUiState.Success)?.design ?: return@LaunchedEffect
        if (openSize != null && !openedScannedSize) {
            openedScannedSize = true
            sheetSize = design.sizeInventories.firstOrNull { it.size.equals(openSize, ignoreCase = true) }?.size
            scannedToRestock = sheetSize != null
        }
    }
    var confirmingResetAll by rememberSaveable { mutableStateOf(false) }

    val batchesBySize by viewModel.batchesBySize.collectAsStateWithLifecycle()
    val insights by viewModel.insights.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val vocabulary by viewModel.vocabulary.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val jobsBySize by viewModel.jobsBySize.collectAsStateWithLifecycle()
    val hubActivities by viewModel.hubActivities.collectAsStateWithLifecycle()
    val hubKarigars by viewModel.hubKarigars.collectAsStateWithLifecycle()
    val detailMessage by viewModel.message.collectAsStateWithLifecycle()

    // Automatic assignment from the Business Hub.
    //
    // When the work written on a design names something a karigar is assigned to - "Block
    // Printing" against Printing - that karigar goes onto the design without being asked
    // for. Only while editing, because it writes into the edit buffer rather than saving.
    //
    // ADDITIVE ONLY, and the asymmetry is deliberate. Changing a work value never removes
    // anybody: somebody put there by hand is a deliberate act, and "this is no longer block
    // printing" is not a statement that the person who was doing it has stopped. Taking
    // someone off stays a manual decision, which is what the chips in the dialog are for.
    LaunchedEffect(edit.customFields, hubKarigars, edit.loaded) {
        val now = edit.customFields to hubKarigars
        if (!edit.loaded || edit.impliedFrom == now) return@LaunchedEffect
        edit.impliedFrom = now
        val implied = viewModel.impliedKarigars(edit.customFields, edit.karigars)
        if (implied.isNotEmpty()) edit.karigars = edit.karigars + implied
    }

    // A refused batch, job or reset: a failed save, so it is said in a dialog (the size sheet
    // would cover a snackbar).
    detailMessage?.let { text ->
        AlertDialog(
            onDismissRequest = { viewModel.clearMessage() },
            title = { Text("Not saved") },
            text = { Text(text) },
            confirmButton = {
                TextButton(shapes = ButtonDefaults.shapes(), onClick = { viewModel.clearMessage() }) { Text("OK") }
            }
        )
    }

    val scope = rememberCoroutineScope()
    val snackbars = remember { SnackbarHostState() }

    // Archive and restore are reversible, so they act at once and offer Undo.
    fun setArchivedWithUndo(archived: Boolean) {
        // Archiving takes it away from buyers as well.
        val before = if (archived) ShopCatalogue.sharedWith(designId) else null
        viewModel.setArchived(archived)
        scope.launch {
            snackbars.currentSnackbarData?.dismiss()
            val result = snackbars.showSnackbar(
                message = if (archived) "Design archived" else "Design restored",
                actionLabel = "Undo",
                withDismissAction = true,
                duration = SnackbarDuration.Indefinite
            )
            when (result) {
                SnackbarResult.ActionPerformed -> {
                    viewModel.setArchived(!archived)
                    before?.let { viewModel.shareAgain(context, it) }
                }

                SnackbarResult.Dismissed -> Unit
            }
        }
    }

    var noticeShown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(notice) {
        if (notice != null && !noticeShown) {
            noticeShown = true
            snackbars.showSnackbar(notice)
        }
    }

    // Designs said to be different from this one.
    var keptApart by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val similar by viewModel.similar.collectAsStateWithLifecycle()
    val catalogue by viewModel.catalogue.collectAsStateWithLifecycle()

    fun say(message: String) {
        scope.launch {
            snackbars.currentSnackbarData?.dismiss()
            snackbars.showSnackbar(message)
        }
    }

    // Every new photo goes through crop / rotate before it is kept.
    val cropPhoto = rememberPhotoCropper { cropped ->
        scope.launch {
            val localPath = FileUtils.copyUriToInternalStorage(context, cropped)
            if (localPath == null) {
                say(PHOTO_NOT_ADDED)
            } else if (edit.photos.size < Design.MAX_PHOTOS) {
                edit.photos = edit.photos + DesignPhoto(localPath = localPath)
                // The name answers at once; the photo may take a while.
                val named = viewModel.lookAlikes(edit.name.text.toString(), emptyList(), keptApart).prompt
                edit.picked = false
                edit.duplicates = named
                val found = viewModel.lookAlikes(edit.name.text.toString(), listOf(localPath), keptApart)
                // Saved or left while comparing: nothing to ask any more.
                if (edit.isEditing) {
                    // The sheet may have been answered while comparing.
                    val now = found.afterAnswers(keptApart.toSet(), named.map { it.id }.toSet(), edit.duplicates.map { it.id }.toSet())
                    viewModel.similar.value = now
                    if (now.prompt.isNotEmpty()) {
                        edit.picked = false
                        edit.duplicates = now.prompt
                    }
                }
            }
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        AppLock.endTrustedFlow()
        if (uri != null) cropPhoto(uri)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        AppLock.endTrustedFlow()
        val captured = tempPhotoUri
        if (success && captured != null) cropPhoto(captured)
    }

    // Read from the design each time, so stock and price in the sheet follow a batch being added.
    val sheetInventory = (state as? DesignDetailUiState.Success)
        ?.design?.sizeInventories?.firstOrNull { it.size == sheetSize }
    sheetInventory?.let { live ->
        SizeBatchSheet(
            designName = (state as? DesignDetailUiState.Success)?.design?.name.orEmpty(),
            inventory = live,
            batches = batchesBySize[live.size].orEmpty(),
            suggestNumber = { viewModel.suggestBatchNumber(live.size) },
            jobs = if (com.sc.biap.ui.isShop()) emptyList() else jobsBySize[live.size].orEmpty(),
            karigars = hubKarigars.map { it.name },
            activities = hubActivities,
            onAddBatch = { number, quantity, price, note ->
                viewModel.addBatch(live.size, number, quantity, price, note)
            },
            onSendOut = { karigar, activity, quantity, note ->
                viewModel.sendOut(live.size, karigar, activity, quantity, note)
            },
            onMakeMore = { karigar, activity, quantity, note ->
                viewModel.makeMore(live.size, karigar, activity, quantity, note)
            },
            onReceive = { jobId, quantity -> viewModel.receiveJob(jobId, quantity) },
            onCloseJob = { viewModel.closeJob(it) },
            onResetSize = { viewModel.resetSize(live.size) },
            onEditSizes = {
                sheetSize = null
                editSizes()
            },
            onDismiss = {
                sheetSize = null
                scannedToRestock = false
            },
            startAdding = scannedToRestock
        )
    }

    if (confirmingResetAll) {
        val kept = if (com.sc.biap.ui.isShop()) "Prices" else "Prices, karigars"
        ResetConfirmation(
            title = "Reset all stock to 0?",
            body = "Every size of this design goes to 0, and you would have to type the stock in again. " +
                "$kept, photos and the batch history stay.",
            onConfirm = {
                viewModel.resetWholeDesign()
                confirmingResetAll = false
            },
            onDismiss = { confirmingResetAll = false }
        )
    }

    // Back exits EDIT MODE first, exactly as the discard button beside it does - leaving
    // the screen mid-edit would drop the changes with nothing said.
    //
    // enabled = isEditing on purpose: outside edit mode this handler is transparent, so the
    // predictive back gesture keeps working and the catalogue peeks through under the
    // finger. Intercepting unconditionally is what turns predictive back back into a plain
    // button, which is the whole thing the platform is trying to stop apps doing.
    // Leaving edit mode with changes asks first, from Back and from the discard button alike.
    // Compared after the same trimming and blank-key filtering Save applies, so an untouched
    // edit never prompts.
    var confirmingDiscard by rememberSaveable { mutableStateOf(false) }

    // Evaluated when Back or discard is pressed, so it always sees the latest edit buffer.
    fun hasUnsavedEdits(): Boolean {
        val design = (state as? DesignDetailUiState.Success)?.design ?: return false
        // The Hub may or may not have added its automatic karigars yet (it does so on the
        // first entry only); either list counts as untouched.
        val withImplied = design.karigars +
            viewModel.impliedKarigars(edit.customFields, design.karigars)
        return edit.isEditing && edit.loaded && (
            edit.name.text.toString().trim() != design.name.trim() ||
                edit.category.text.toString().trim() != design.category.trim() ||
                edit.photos != design.photos ||
                edit.sizes != design.sizeInventories ||
                edit.customFields.filterKeys { it.isNotBlank() } != design.customFields ||
                (edit.karigars != design.karigars && edit.karigars != withImplied)
            )
    }
    // A duplicate is saved the moment it is made. Leaving it without ever saving an edit
    // would leave a stray "(copy)" in the catalogue, so that exit asks first.
    var unsavedCopy by rememberSaveable { mutableStateOf(startEditing) }
    var askingKeepCopy by rememberSaveable { mutableStateOf(false) }
    val leaveEditMode = {
        when {
            hasUnsavedEdits() -> confirmingDiscard = true
            unsavedCopy -> askingKeepCopy = true
            else -> edit.end()
        }
    }

    // The same questions as Back. Runs again once the edit has ended, and then makes way.
    LaunchedEffect(nextDesign, isEditing) {
        when {
            nextDesign == null -> Unit

            !isEditing -> onNextDesign(true)

            // Its own row tapped: the edit is already on screen.
            nextDesign == designId -> onNextDesign(false)

            else -> leaveEditMode()
        }
    }

    if (askingKeepCopy) {
        // A choice, not a warning: the bin gives the copy back for 30 days.
        AlertDialog(
            onDismissRequest = {
                askingKeepCopy = false
                onNextDesign(false)
            },
            title = { Text("Keep this copy?") },
            text = { Text("You have not changed the copy yet") },
            confirmButton = {
                TextButton(
                    shapes = ButtonDefaults.shapes(),
                    onClick = {
                        askingKeepCopy = false
                        unsavedCopy = false
                        edit.end()
                    }
                ) { Text("Keep") }
            },
            dismissButton = {
                TextButton(
                    shapes = ButtonDefaults.shapes(),
                    onClick = {
                        askingKeepCopy = false
                        unsavedCopy = false
                        edit.end()
                        binHere()
                    }
                ) { Text("Move to bin") }
            }
        )
    }

    if (confirmingDiscard) {
        DiscardChangesDialog(
            title = "Discard changes?",
            onDiscard = {
                confirmingDiscard = false
                // Discarding edits to a never-saved copy still leaves the copy; ask about it.
                if (unsavedCopy) askingKeepCopy = true else edit.end()
            },
            onKeepEditing = {
                confirmingDiscard = false
                onNextDesign(false)
            }
        )
    }

    BackHandler(enabled = isEditing, onBack = leaveEditMode)

    var restoredHere by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(restoredHere) {
        if (!restoredHere) return@LaunchedEffect
        snackbars.showUndo("Restored from the bin") { binHere() }
        restoredHere = false
    }

    LaunchedEffect(movedHere) {
        if (!movedHere) return@LaunchedEffect
        snackbars.showUndo("Moved to bin") {
            viewModel.restoreFromBin { sharedBefore?.let { viewModel.shareAgain(context, it) } }
        }
        movedHere = false
    }

    when (val uiState = state) {
        DesignDetailUiState.Loading -> {
            DetailStatusScaffold(title = "Design", onBack = onBack, modifier = modifier) {
                LoadingState()
            }
        }

        DesignDetailUiState.NotFound -> {
            val inBin = catalogue.binned.firstOrNull { it.id == designId }
            DetailStatusScaffold(
                title = inBin?.name ?: "Not found",
                onBack = onBack,
                modifier = modifier,
                snackbarHost = { SnackbarHost(snackbars) }
            ) {
                if (inBin == null) {
                    EmptyState(Icons.Default.Checkroom, "Design not found", "It may have been deleted on another phone")
                } else {
                    EmptyState(
                        Icons.Default.Delete,
                        "In the bin",
                        "This design is deleted forever after ${Bin.KEEP_DAYS} days in the bin. Restore it from here or from Settings, Bin.",
                        actionLabel = "Restore".takeIf { canEditDetails },
                        onAction = {
                            movedHere = false
                            viewModel.restoreFromBin { restoredHere = true }
                        }
                    )
                }
            }
        }

        is DesignDetailUiState.Success -> {
            val design = uiState.design

            // Entering edit mode takes a copy of the design; coming back to one keeps what was typed.
            var wasEditing by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(isEditing) {
                if (!isEditing) viewModel.similar.value = Lookalikes()
                if (!isEditing) snackbars.currentSnackbarData?.takeIf { it.visuals.message.endsWith(" removed") }?.dismiss()
                if (isEditing && !edit.loaded) edit.load(design)
                if (isEditing == wasEditing) return@LaunchedEffect
                wasEditing = isEditing
                nameMissing = false
                val atSizes = isEditing && openAtSizes
                openAtSizes = false
                // Two frames: the form has to be laid out before it knows where the sizes are.
                if (atSizes) repeat(2) { withFrameNanos { } }
                scroll.scrollTo(if (atSizes) sizesTop else 0)
            }

            val asking = DuplicateCheck.current(edit.duplicates, catalogue.withBinned)
            if (asking.isNotEmpty()) {
                DuplicateSheet(
                    matches = asking,
                    draft = null,
                    createLabel = "Keep here",
                    picked = edit.picked,
                    binnedIds = catalogue.binned.map { it.id }.toSet(),
                    onRestore = { viewModel.restoreFromBin(it) },
                    onUndoRestore = viewModel::undoRestoreMatch,
                    onDismiss = { edit.duplicates = emptyList() },
                    onCreate = {
                        keptApart = keptApart + edit.duplicates.map { it.id }
                        viewModel.similar.value = Lookalikes(similar = viewModel.similar.value.similar.filterNot { it.id in keptApart })
                        edit.duplicates = emptyList()
                    },
                    onOpen = { id ->
                        edit.duplicates = emptyList()
                        onViewDesign(id)
                    }
                )
            }

            val save = {
                viewModel.updateDesign(edit.applyTo(design))
                unsavedCopy = false
                edit.end()
                say("Changes saved")
            }

            if (showConflictDialog) {
                SaveConflictDialog(
                    onDismiss = { showConflictDialog = false },
                    onOverwrite = {
                        showConflictDialog = false
                        save()
                    }
                )
            }

            val scrollBehavior = if (isShortWindow()) {
                TopAppBarDefaults.pinnedScrollBehavior()
            } else {
                TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
            }
            Scaffold(
                topBar = {
                    if (isEditing) {
                        // The mode change is LOUD on purpose. Editing happens in place on the
                        // same screen, so without a signal you can be one careless tap from
                        // changing a record while believing you are reading it. The bar fills
                        // with primaryContainer, back becomes discard, and Save is the only
                        // saturated thing on the screen.
                        EditingTopBar(
                            name = design.name,
                            dirty = hasUnsavedEdits(),
                            onDiscard = leaveEditMode,
                            onSave = {
                                if (edit.name.text.isBlank()) {
                                    nameMissing = true
                                    // Brings the field into view, with its message under it.
                                    runCatching { nameFocus.requestFocus() }
                                } else if (design.updatedAt != edit.baseUpdatedAt) {
                                    showConflictDialog = true
                                } else {
                                    save()
                                }
                            }
                        )
                    } else {
                        ReadingTopBar(
                            scrollBehavior = scrollBehavior,
                            canEditDetails = canEditDetails,
                            canEditPrices = com.sc.biap.ui.seesPrices(),
                            archived = design.isArchived,
                            onBack = onBack,
                            onEdit = { edit.isEditing = true },
                            onArchive = { setArchivedWithUndo(true) },
                            onRestore = { setArchivedWithUndo(false) },
                            onDelete = { binHere() },
                            onResetStock = { confirmingResetAll = true },
                            onDuplicate = { viewModel.duplicate()?.let(onOpenDesign) }
                        )
                    }
                },
                snackbarHost = { SnackbarHost(snackbars) },
                contentWindowInsets = WindowInsets.safeDrawing,
                modifier = if (isEditing) modifier else modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
            ) { paddingValues ->
                Column(
                    modifier = Modifier
                        .padding(paddingValues)
                        .fillMaxSize()
                        .verticalScroll(scroll)
                        .contentWidth(FormMaxWidth)
                        .padding(AtelierSpacing.Base),
                    verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)
                ) {
                    val photoCard: @Composable () -> Unit = {
                        DesignImageCard(
                            design = design,
                            isEditing = isEditing && canEditDetails,
                            editPhotos = edit.photos,
                            page = photoPage,
                            onPageChange = { photoPage = it },
                            onPickImage = { showSourceSelector = true },
                            onRemovePhoto = { index ->
                                val removed = edit.photos[index]
                                viewModel.similar.value = Lookalikes()
                                edit.photos = edit.photos.filterIndexed { i, _ -> i != index }
                                photoPage = photoPage.coerceAtMost(maxOf(0, edit.photos.size - 1))
                                scope.launch {
                                    snackbars.showUndo("Photo removed") {
                                        edit.photos = edit.photos.toMutableList().apply { add(index.coerceAtMost(size), removed) }
                                    }
                                }
                            },
                            onMakeCover = { index ->
                                edit.photos = edit.photos.withCover(index)
                                photoPage = 0
                            },
                            onOpenPhoto = { viewingPhoto = it }
                        )
                    }
                    val titleCard: @Composable () -> Unit = {
                        TitleCategoryCard(
                            design = design,
                            isEditing = isEditing && canEditDetails,
                            editName = edit.name,
                            editCategory = edit.category,
                            nameMissing = nameMissing,
                            nameFocus = nameFocus,
                            categories = categories,
                            onShare = { sharing = true },
                            buyersLabel = if (companyPrefix == com.sc.biap.data.company.CompanyRoot.MOVED_TO + "/") {
                                when (val n = shopEntries[design.id]?.visibleTo?.size ?: 0) {
                                    0 -> "Who can see"
                                    else -> "Who can see ($n)"
                                }
                            } else {
                                null
                            },
                            onBuyers = { showWhoCanSee = true },
                            onLabels = { labelling = true }
                        )
                    }
                    if (isShortWindow() && !isEditing) {
                        // A phone on its side: beside the photo, the name and stock are on the first screen.
                        Row(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Base)) {
                            Box(Modifier.weight(SHORT_PHOTO_SHARE)) { photoCard() }
                            Box(Modifier.weight(1f - SHORT_PHOTO_SHARE)) { titleCard() }
                        }
                    } else {
                        photoCard()
                        if (isEditing) {
                            SimilarList(
                                DuplicateCheck.current(similar.similar, catalogue.withBinned),
                                similar.notCompared,
                                onPick = {
                                    edit.picked = true
                                    edit.duplicates = listOf(it)
                                },
                                binnedIds = catalogue.binned.map { it.id }.toSet()
                            )
                        }
                        titleCard()
                    }
                    viewingPhoto?.let { at ->
                        PhotoViewer(
                            photos = if (isEditing && canEditDetails) edit.photos else design.photos,
                            startAt = at,
                            name = design.name,
                            onClose = { page ->
                                photoPage = page
                                viewingPhoto = null
                            }
                        )
                    }

                    if (showWhoCanSee) {
                        com.sc.biap.ui.buyers.WhoCanSeeSheet(
                            design = design,
                            current = shopEntries[design.id]?.visibility ?: com.sc.biap.data.company.Visibility.NOBODY,
                            buyers = shopBuyers,
                            onDismiss = { showWhoCanSee = false }
                        )
                    }

                    if (sharing) ShareDesignSheet(design, onDismiss = { sharing = false })
                    if (labelling) QrLabelsSheet(design, onDismiss = { labelling = false })

                    // Inventory & Pricing
                    if (isEditing) {
                        Box(Modifier.onPlaced { sizesTop = it.positionInParent().y.toInt() }) {
                            SizeStockPriceEditorCard(
                                editSizes = edit.sizes,
                                onEditSizesChange = { edit.sizes = it }
                            )
                        }
                    } else {
                        if (design.isArchived) {
                            ArchivedBanner()
                        }
                        // The WHOLE matrix, every size, always. This screen used to show one
                        // size at a time behind chips, which made it thinner than the
                        // catalogue row it was opened from.
                        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                            SectionHeading(if (com.sc.biap.ui.seesPrices()) "Inventory & pricing" else "Inventory")
                            MatrixHeader(design)
                            SizeMatrix(
                                design = design,
                                focusSize = focusSize,
                                // Tapping a size opens its batch history, where adding a
                                // batch and resetting that size both live. Editing is one
                                // button inside the sheet, so the tap gained a destination
                                // rather than losing the one it had.
                                onSizeClick = if (design.isArchived) null else ({ sheetSize = it.size })
                            )
                            if (com.sc.biap.ui.seesPrices()) {
                                UnpricedBanner(
                                    sizes = SizeUtils.sortSizes(design.sizeInventories.filter { it.price <= 0L }.map { it.size }),
                                    onSetPrices = editSizes.takeIf { !design.isArchived }
                                )
                            }
                        }
                    }

                    if (!com.sc.biap.ui.seesWorkshop()) {
                        // Karigars are not this role's to see.
                    } else if (isEditing && canEditDetails) {
                        AssignedKarigarsCard(
                            editKarigars = edit.karigars,
                            hubKarigars = hubKarigars,
                            onManageKarigars = { showEditKarigarsDialog = true }
                        )
                    } else if (design.karigars.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SectionHeading("Karigars", modifier = Modifier.weight(1f))
                                if (!design.isArchived) {
                                    TextButton(shapes = ButtonDefaults.shapes(), onClick = { edit.isEditing = true }) {
                                        Text("Edit")
                                    }
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
                                verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
                            ) {
                                design.karigars.forEach { name -> KarigarChip(name) }
                            }
                        }
                    }

                    if (showEditKarigarsDialog) {
                        KarigarPickerSheet(
                            assigned = if (isEditing) edit.karigars else design.karigars,
                            hubKarigars = hubKarigars,
                            onAddToHub = viewModel::addKarigarToHub,
                            onDone = { if (isEditing) edit.karigars = it else viewModel.updateKarigars(it) },
                            onDismiss = { showEditKarigarsDialog = false }
                        )
                    }

                    if (isEditing && canEditDetails) {
                        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                            SectionHeading("Attributes")
                            AttributesAndCustomFieldsCard(
                                customFields = edit.customFields,
                                suggestionsFor = { field, typed -> suggestValues(vocabulary, field, typed) },
                                onValueChange = { key, value -> edit.customFields = edit.customFields + (key to value) },
                                onRemoveField = { key ->
                                    val value = edit.customFields[key].orEmpty()
                                    val at = edit.customFields.keys.indexOf(key)
                                    edit.customFields = edit.customFields - key
                                    scope.launch {
                                        snackbars.showUndo("Field removed") { edit.customFields = edit.customFields.withFieldAt(key, value, at) }
                                    }
                                },
                                onAddField = { key, _ ->
                                    edit.customFields = edit.customFields + (key to "")
                                },
                                onTogglePiece = { piece, on ->
                                    edit.customFields = GarmentPieces.toggle(edit.customFields, piece, on)
                                },
                                offerEveryDesign = false,
                                container = MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                        }
                    } else {
                        val groups = remember(design.customFields) {
                            groupAttributes(design.customFields)
                        }
                        if (groups.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                                SectionHeading("Attributes")
                                groups.forEach { (title, rows) ->
                                    AttributeGroup(title = title, rows = rows, editing = false)
                                }
                            }
                        }
                    }

                    if (!isEditing && !insights.isEmpty) {
                        LedgerSaysCard(insights)
                    }

                    if (!isEditing && history.isNotEmpty()) {
                        HistorySection(history)
                    }

                    if (showSourceSelector) {
                        PhotoSourceSheet(
                            onDismiss = { showSourceSelector = false },
                            onPickFromGallery = {
                                showSourceSelector = false
                                AppLock.beginTrustedFlow()
                                runCatching {
                                    imagePickerLauncher.launch(
                                        androidx.activity.result.PickVisualMediaRequest(
                                            ActivityResultContracts.PickVisualMedia.ImageOnly
                                        )
                                    )
                                }.onFailure {
                                    AppLock.endTrustedFlow()
                                    say(GALLERY_NOT_OPENED)
                                }
                            },
                            onTakePhoto = {
                                showSourceSelector = false
                                try {
                                    val uri = FileUtils.createCameraTempUri(context)
                                    tempPhotoUriString = uri.toString()
                                    AppLock.beginTrustedFlow()
                                    cameraLauncher.launch(uri)
                                } catch (e: Exception) {
                                    AppLock.endTrustedFlow()
                                    e.printStackTrace()
                                    say(CAMERA_NOT_OPENED)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

// #region Extracted dialogs

/**
 * Edit mode for sizes, stock and per-size price.
 *
 * Self-contained: the size catalogue, the custom-size dialog, the pending removal and the
 * per-row stock/price text buffers are all local. Only the resulting size list crosses the
 * boundary, so the parent still owns what gets saved.
 */
@Composable
private fun SizeStockPriceEditorCard(
    editSizes: List<SizeInventory>,
    onEditSizesChange: (List<SizeInventory>) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
            SectionHeading(if (com.sc.biap.ui.seesPrices()) "Sizes, stock & prices" else "Sizes & stock")

            var showCustomSizeDialog by remember { mutableStateOf(false) }
            var sizeToRemove by remember { mutableStateOf<String?>(null) }
            val availableSizes = remember { mutableStateListOf(*com.sc.biap.data.HouseSizes.sizes.toTypedArray()) }
            val sizeCache = remember { mutableMapOf<String, SizeInventory>() }

            LaunchedEffect(editSizes) {
                var addedAny = false
                editSizes.forEach {
                    if (!availableSizes.contains(it.size)) {
                        availableSizes.add(it.size)
                        addedAny = true
                    }
                }
                if (addedAny) {
                    val sorted = SizeUtils.sortSizes(availableSizes.toList())
                    availableSizes.clear()
                    availableSizes.addAll(sorted)
                }
            }

            fun remove(size: String) {
                editSizes.find { it.size == size }?.let { sizeCache[size] = it }
                onEditSizesChange(editSizes.filterNot { it.size == size })
            }
            // Adding or removing sizes is a catalogue change, not the Accountant's.
            if (com.sc.biap.ui.editsCatalogue()) {
                SizeScaleChipRow(
                    availableSizes = availableSizes,
                    sizes = editSizes,
                    onToggleSize = { size, enable ->
                        val inventory = editSizes.find { it.size == size }
                        if (enable) {
                            onEditSizesChange(editSizes + (sizeCache[size] ?: SizeInventory(size, 0, 0L)))
                        } else if (inventory != null && (inventory.stock > 0 || inventory.price > 0L)) {
                            sizeToRemove = size
                        } else {
                            remove(size)
                        }
                    },
                    onAddCustom = { showCustomSizeDialog = true }
                )
            }

            if (editSizes.isEmpty()) {
                Text(
                    if (com.sc.biap.ui.seesPrices()) "Turn on a size above to add its stock and price" else "Turn on a size above to add its stock",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = AtelierSpacing.Cozy)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)) {
                    FillPriceAction(editSizes) { paise -> onEditSizesChange(editSizes.map { if (it.price <= 0L) it.copy(price = paise) else it }) }
                    SizeUtils.bySize(editSizes) { it.size }.forEach { inv ->
                        key(inv.size) {
                            SizeStockPriceRow(
                                inventory = inv,
                                canEditStock = com.sc.biap.ui.editsCatalogue(),
                                onEdit = { change ->
                                    onEditSizesChange(editSizes.map { if (it.size == inv.size) change(it) else it })
                                }
                            )
                        }
                    }
                }
            }

            if (showCustomSizeDialog) {
                CustomSizeDialog(
                    availableSizes = availableSizes,
                    onAdd = { size ->
                        if (size !in availableSizes) {
                            val sorted = SizeUtils.sortSizes(availableSizes + size)
                            availableSizes.clear()
                            availableSizes.addAll(sorted)
                        }
                        if (editSizes.none { it.size == size }) onEditSizesChange(editSizes + SizeInventory(size, 0, 0L))
                        showCustomSizeDialog = false
                    },
                    onDismiss = { showCustomSizeDialog = false }
                )
            }

            sizeToRemove?.let { size ->
                RemoveSizeDialog(
                    size = size,
                    onConfirm = {
                        remove(size)
                        sizeToRemove = null
                    },
                    onDismiss = { sizeToRemove = null }
                )
            }
        }
    }
}

/**
 * Design name and category - an editable form in edit mode, a heading otherwise.
 */
@Composable
private fun TitleCategoryCard(
    design: Design,
    isEditing: Boolean,
    editName: TextFieldState,
    editCategory: TextFieldState,
    nameMissing: Boolean = false,
    nameFocus: FocusRequester = remember { FocusRequester() },
    categories: List<String> = emptyList(),
    onShare: () -> Unit = {},
    onLabels: () -> Unit = {},
    buyersLabel: String? = null,
    onBuyers: () -> Unit = {}
) {
    if (isEditing) {
        BasicDetailsCard(
            name = editName,
            category = editCategory,
            container = MaterialTheme.colorScheme.surfaceContainerHigh,
            nameMissing = nameMissing,
            nameFocus = nameFocus,
            categories = categories
        )
    } else {
        // No card around the name. It is the title of the page, not an item on it - boxing it
        // made it read as one more row rather than the thing every row belongs to.
        val stats = design.stats()
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = AtelierSpacing.Micro),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
        ) {
            Text(
                text = design.name,
                style = MaterialTheme.typography.headlineSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() }
            )
            // The two figures people open a design for, on the first screen.
            Text(
                text = buildString {
                    append("${stats.units} ${if (stats.units == 1) "piece" else "pieces"}")
                    if (com.sc.biap.ui.seesPrices()) {
                        append(" · ")
                        append(
                            when {
                                stats.minPrice == null || stats.maxPrice == null -> "No price yet"
                                stats.minPrice == stats.maxPrice -> rupees(stats.minPrice)
                                else -> "${rupees(stats.minPrice)} – ${rupees(stats.maxPrice)}"
                            }
                        )
                    }
                },
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
                verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
            ) {
                if (design.category.isNotBlank()) OutlinePill(design.category)
                // Sizes with no price are said beside the prices, with the way to set them.
                if (stats.outSizes > 0) {
                    StatePill("${stats.outSizes} size${if (stats.outSizes == 1) "" else "s"} out of stock")
                }
            }
            // Things that send this design out of the app, kept apart from the top bar's record
            // actions (edit, archive) so the two kinds never sit side by side.
            // Sharing is for Owner, Admin and Manager.
            if (com.sc.biap.ui.canShare()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                    SmallShare(Icons.Default.Share, "Share", onShare)
                    SmallShare(Icons.Default.QrCode2, "QR labels", onLabels)
                    if (buyersLabel != null) SmallShare(Icons.Default.Groups, buyersLabel, onBuyers)
                }
            }
        }
    }
}

@Composable
private fun SmallShare(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, shapes = ButtonDefaults.shapes()) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(label)
    }
}

/**
 * The photographs, swipeable, with a strip underneath while editing.
 *
 * WHAT WAS WRONG BEFORE: a single frame at a fixed 280dp with ContentScale.Crop. These are
 * full-length shots of a garment on a model, so cropping to a squat landscape box took the
 * head and the hem - the two ends of the thing the screen exists to show. It now fits the
 * whole photo into a tall frame and letterboxes onto the panel instead.
 *
 * While editing, a freshly picked LOCAL photo outranks the uploaded one automatically: it
 * arrives as a DesignPhoto carrying a local path and no ref, so there is no longer a
 * special case for it.
 */
@Composable
private fun DesignImageCard(
    design: Design,
    isEditing: Boolean,
    editPhotos: List<DesignPhoto>,
    page: Int,
    onPageChange: (Int) -> Unit,
    onPickImage: () -> Unit,
    onRemovePhoto: (Int) -> Unit,
    onMakeCover: (Int) -> Unit,
    onOpenPhoto: (Int) -> Unit
) {
    val photos = if (isEditing) editPhotos else design.photos

    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        if (photos.isEmpty()) {
            // A record, not a gap. The detail screen says the design has no photograph and
            // offers to fix it; the capture form's panel is a different message for a
            // different moment and does not belong here.
            NoPhotoBlock(
                canAdd = isEditing,
                onAdd = onPickImage,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            DesignPhotoPager(
                photos = photos,
                contentDescription = design.name,
                page = page,
                onPageChange = onPageChange,
                onOpen = onOpenPhoto,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // The strip appears only while editing. Outside edit mode the pager and its dots
        // already say how many photographs there are, and a row of tiles carrying remove
        // badges you cannot use would be furniture.
        if (isEditing) {
            DesignPhotoStrip(
                photos = photos,
                editable = true,
                onAdd = onPickImage,
                onRemove = onRemovePhoto,
                selected = page,
                onSelect = onPageChange,
                onMakeCover = onMakeCover
            )
        }
    }
}

/**
 * Shown when the design changed underneath an in-progress edit.
 *
 * The overwrite action is passed in whole rather than reconstructed here, so the caller
 * keeps ownership of what "overwrite" means and in what order it happens.
 */
@Composable
private fun SaveConflictDialog(
    onDismiss: () -> Unit,
    onOverwrite: () -> Unit
) {
    DangerDialog(
        title = "Overwrite newer changes?",
        body = "A sync updated this design while you were editing. Saving now replaces those changes",
        verb = "Overwrite",
        onDismiss = onDismiss,
        onConfirm = onOverwrite
    )
}

/** The chrome shared by the Loading and Not-Found states: the bar with Back and a centred body. */
@Composable
private fun DetailStatusScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHost: @Composable () -> Unit = {},
    content: @Composable () -> Unit
) {
    ScreenScaffold(title = title, onBack = onBack, modifier = modifier, snackbarHost = snackbarHost) { paddingValues ->
        Box(modifier = Modifier.padding(paddingValues).fillMaxSize(), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

// What goes wrong between tapping "Add a photo" and seeing it, said the same on both forms.
internal const val PHOTO_NOT_ADDED = "That photo could not be added. Try again"
internal const val CAMERA_NOT_OPENED = "The camera could not be opened. Choose a photo from the gallery instead"
internal const val GALLERY_NOT_OPENED = "The gallery could not be opened. Take a photo instead"

// #region What the records say

private const val SHORT_PHOTO_SHARE = 0.4f
private val CutSizeWidth = 56.dp
private val CutCountWidth = 40.dp

/**
 * Advice drawn from the ledger, shown only when the ledger has something to say.
 *
 * Deliberately quiet. A design cut once last week gets no card at all, because a confident
 * looking suggestion built on one run would send real cloth to the cutting table on the
 * strength of nothing.
 */
@Composable
private fun LedgerSaysCard(insights: DesignInsights) {
    val scheme = MaterialTheme.colorScheme

    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        SectionHeading("What the records say")

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AtelierShapes.CornerMedium)
                .background(scheme.surfaceContainer)
                .padding(AtelierSpacing.Base),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
        ) {
            val h = insights.history
            if (h.runs > 0) {
                Text(
                    buildString {
                        append(if (h.runs == 1) "Made once" else "Made ${h.runs} times")
                        append(" · ${h.totalMade} ${if (h.totalMade == 1) "piece" else "pieces"} in batches")
                        h.lastMadeAt?.let { append("\nLast cut on ${dateText(it)}") }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurface
                )
            }

            // Stock typed in by hand is in no batch, so the two totals would seem to disagree.
            val outside = insights.outsideBatches
            if (outside != 0) {
                Text(
                    when {
                        outside == 1 -> "1 piece in stock was typed in by hand, outside any batch"
                        outside > 1 -> "$outside pieces in stock were typed in by hand, outside any batch"
                        else -> "Stock is ${-outside} lower than the batches show, as it was changed by hand"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant
                )
            }

            val p = insights.pace
            Text(
                when {
                    p.sold == 0 -> "Nothing sold yet"
                    p.soldPerMonth <= 0.0 -> "${p.sold} sold"
                    else -> "${p.sold} sold · about ${formatPace(p.soldPerMonth)} a month"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )

            // Only worth saying once enough time has passed that silence means something.
            p.daysSinceLastSale?.takeIf { it >= 90 }?.let {
                Text(
                    "Nothing sold in $it days",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.error
                )
            }

            if (insights.suggestedCut.isNotEmpty() && insights.suggestedTotal > 0) {
                SectionHeader("Next cut of ${insights.suggestedTotal}")
                Text(
                    "The size of your last cut, shared out by what each size has sold",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant
                )
                insights.suggestedCut.forEach { c ->
                    val was = insights.demand.firstOrNull { it.size == c.size }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = AtelierSpacing.Micro),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            SizeUtils.label(c.size),
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.widthIn(min = CutSizeWidth)
                        )
                        Text(
                            "${c.pieces}",
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                            modifier = Modifier.widthIn(min = CutCountWidth)
                        )
                        Text(
                            buildString {
                                append("was ${c.previously}")
                                was?.let { append(" · sold ${it.sold}") }
                                if (was?.soldOut == true) append(" · ran out")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/** "2" rather than "2.0", but "1.5" kept, because half a piece a month is a real difference. */
private fun formatPace(v: Double): String = if (v >= 10 || v == v.toInt().toDouble()) {
    v.toInt().toString()
} else {
    String.format(Locale.getDefault(), "%.1f", v)
}
// #endregion

/**
 * What was changed on this design, and when. Three entries until asked for more, so a long
 * history never pushes the rest of the record out of reach.
 */
@Composable
private fun HistorySection(history: List<com.sc.biap.data.DesignChange>) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    val shown = if (showAll) history else history.take(3)
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        SectionHeading("History")
        shown.forEach { change ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AtelierShapes.CornerLarge)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Cozy),
                verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro)
            ) {
                Text(
                    dateTimeText(context, change.at) + (change.by?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                change.summary.lines().forEach { line ->
                    Text(SizeUtils.labels(line), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        if (history.size > 3) {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = { showAll = !showAll }) {
                Text(if (showAll) "Show less" else "Show all (${history.size})")
            }
        }
    }
}
