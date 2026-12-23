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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.data.DesignPhoto
import com.sc.biap.data.GarmentPieces
import com.sc.biap.data.SizeInventory
import com.sc.biap.data.stats
import com.sc.biap.data.suggestValues
import com.sc.biap.security.AppLock
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.success
import com.sc.biap.ui.auth.AuthField
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.EmptyState
import com.sc.biap.ui.components.LoadingState
import com.sc.biap.ui.components.ScreenScaffold
import com.sc.biap.ui.components.SectionHeader
import com.sc.biap.ui.components.ShareOptionsDialog
import com.sc.biap.ui.components.rememberPhotoCropper
import com.sc.biap.ui.components.showUndo
import com.sc.biap.util.DesignShare
import com.sc.biap.util.FileUtils
import com.sc.biap.util.QrLabels
import com.sc.biap.util.SizeUtils
import com.sc.biap.util.dateText
import com.sc.biap.util.dateTimeText
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun defaultDesignDetailViewModel(designId: String): DesignDetailViewModel {
    val context = LocalContext.current.applicationContext
    return viewModel { DesignDetailViewModel(designId, DefaultDataRepository.getInstance(context)) }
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
    viewModel: DesignDetailViewModel = defaultDesignDetailViewModel(designId)
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var showDeleteDialog by remember { mutableStateOf(false) }
    var isEditing by remember { mutableStateOf(startEditing) }
    // An Accountant edits prices only; everything else on the design stays as it is.
    val canEditDetails = com.sc.biap.ui.editsCatalogue()
    var sharing by remember { mutableStateOf(false) }

    // Stages 2 and 3: which buyer shops see this design (Owner, Admin, Manager; after the move).
    val shopEntries by com.sc.biap.data.company.ShopCatalogue.entries.collectAsStateWithLifecycle()
    val shopBuyers by com.sc.biap.data.company.ShopCatalogue.buyers.collectAsStateWithLifecycle()
    val companyPrefix by com.sc.biap.data.company.CompanyRoot.prefix.collectAsStateWithLifecycle()
    var showWhoCanSee by remember { mutableStateOf(false) }

    // Edit states
    val editName = rememberTextFieldState()
    val editCategory = rememberTextFieldState()
    // The whole set of photographs being edited, cover first. Was a single path; a design
    // may now hold up to Design.MAX_PHOTOS.
    var editPhotos by remember { mutableStateOf<List<DesignPhoto>>(emptyList()) }
    var photoPage by remember { mutableIntStateOf(0) }
    var editSizes by remember { mutableStateOf<List<SizeInventory>>(emptyList()) }
    var editCustomFields by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var editKarigars by remember { mutableStateOf<List<String>>(emptyList()) }
    var showEditKarigarsDialog by remember { mutableStateOf(false) }

    var showSourceSelector by remember { mutableStateOf(false) }
    var tempPhotoUriString by rememberSaveable { mutableStateOf<String?>(null) }
    val tempPhotoUri = remember(tempPhotoUriString) {
        tempPhotoUriString?.let { Uri.parse(it) }
    }
    var editBaseUpdatedAt by rememberSaveable { mutableStateOf(0L) }
    var showConflictDialog by remember { mutableStateOf(false) }

    // The size whose batch sheet is open, and the number to pre-fill in it. The number is
    // fetched when the sheet opens rather than held for every size, because it is a database
    // read and only one sheet is ever open.
    var sheetSize by remember { mutableStateOf<SizeInventory?>(null) }
    // Once only, so closing the sheet does not reopen it on the next recomposition.
    var openedScannedSize by rememberSaveable { mutableStateOf(false) }
    // A scanned size label means "I am at the rack with new pieces": open on Add batch.
    var scannedToRestock by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        val design = (state as? DesignDetailUiState.Success)?.design ?: return@LaunchedEffect
        if (openSize != null && !openedScannedSize) {
            openedScannedSize = true
            sheetSize = design.sizeInventories.firstOrNull { it.size.equals(openSize, ignoreCase = true) }
            scannedToRestock = sheetSize != null
        }
    }
    var suggestedBatchNumber by remember { mutableStateOf(1) }
    var confirmingResetAll by remember { mutableStateOf(false) }

    val batchesBySize by viewModel.batchesBySize.collectAsStateWithLifecycle()
    val insights by viewModel.insights.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val vocabulary by viewModel.vocabulary.collectAsStateWithLifecycle()
    val jobsBySize by viewModel.jobsBySize.collectAsStateWithLifecycle()
    val hubActivities by viewModel.hubActivities.collectAsStateWithLifecycle()
    val hubKarigars by viewModel.hubKarigars.collectAsStateWithLifecycle()
    val detailMessage by viewModel.message.collectAsStateWithLifecycle()

    LaunchedEffect(sheetSize?.size) {
        sheetSize?.let { suggestedBatchNumber = viewModel.suggestBatchNumber(it.size) }
    }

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
    LaunchedEffect(editCustomFields, hubKarigars, isEditing) {
        if (!isEditing) return@LaunchedEffect
        val implied = viewModel.impliedKarigars(editCustomFields, editKarigars)
        if (implied.isNotEmpty()) editKarigars = editKarigars + implied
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
                SnackbarResult.ActionPerformed -> viewModel.setArchived(!archived)
                SnackbarResult.Dismissed -> Unit
            }
        }
    }

    // Every new photo goes through crop / rotate before it is kept.
    val cropPhoto = rememberPhotoCropper { cropped ->
        scope.launch {
            val localPath = FileUtils.copyUriToInternalStorage(context, cropped)
            if (localPath != null && editPhotos.size < Design.MAX_PHOTOS) {
                editPhotos = editPhotos + DesignPhoto(localPath = localPath)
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

    sheetSize?.let { inventory ->
        // Re-read from the design rather than using the captured copy, so stock and price in
        // the sheet follow a batch being added instead of freezing at the moment it opened.
        val live = (state as? DesignDetailUiState.Success)
            ?.design?.sizeInventories?.firstOrNull { it.size == inventory.size }
            ?: inventory
        SizeBatchSheet(
            designName = (state as? DesignDetailUiState.Success)?.design?.name.orEmpty(),
            inventory = live,
            batches = batchesBySize[live.size].orEmpty(),
            suggestedNumber = suggestedBatchNumber,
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
                isEditing = true
            },
            onDismiss = {
                sheetSize = null
                scannedToRestock = false
            },
            startAdding = scannedToRestock
        )
    }

    if (confirmingResetAll) {
        val design = (state as? DesignDetailUiState.Success)?.design
        val kept = if (com.sc.biap.ui.isShop()) "Prices" else "Prices, karigars"
        ResetConfirmation(
            title = "Reset all stock to 0?",
            body = "Every size of " + (design?.name ?: "this design") + " goes to 0. $kept, " +
                "photographs and every other detail stay exactly as they are, and " +
                "the batch history is kept - each batch just shows nothing left.",
            onConfirm = {
                viewModel.resetWholeDesign()
                confirmingResetAll = false
            },
            onDismiss = { confirmingResetAll = false }
        )
    }

    if (showDeleteDialog) {
        DeleteDesignDialog(
            onDismiss = { showDeleteDialog = false },
            onConfirmDelete = {
                // Order is load-bearing: deleteDesign() flips uiState to NotFound on the
                // next emission, so it must run before the dialog is dismissed and before
                // navigating back.
                viewModel.deleteDesign()
                showDeleteDialog = false
                onBack()
            }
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
    var confirmingDiscard by remember { mutableStateOf(false) }

    // Evaluated when Back or discard is pressed, so it always sees the latest edit buffer.
    fun hasUnsavedEdits(): Boolean {
        val design = (state as? DesignDetailUiState.Success)?.design ?: return false
        // The Hub may or may not have added its automatic karigars yet (it does so on the
        // first entry only); either list counts as untouched.
        val withImplied = design.karigars +
            viewModel.impliedKarigars(editCustomFields, design.karigars)
        return isEditing && (
            editName.text.toString().trim() != design.name.trim() ||
                editCategory.text.toString().trim() != design.category.trim() ||
                editPhotos != design.photos ||
                editSizes != design.sizeInventories ||
                editCustomFields.filterKeys { it.isNotBlank() } != design.customFields ||
                (editKarigars != design.karigars && editKarigars != withImplied)
            )
    }
    // A duplicate is saved the moment it is made. Leaving it without ever saving an edit
    // would leave a stray "(copy)" in the catalogue, so that exit asks first.
    var unsavedCopy by rememberSaveable { mutableStateOf(startEditing) }
    var askingKeepCopy by remember { mutableStateOf(false) }
    val leaveEditMode = {
        when {
            hasUnsavedEdits() -> confirmingDiscard = true
            unsavedCopy -> askingKeepCopy = true
            else -> isEditing = false
        }
    }

    if (askingKeepCopy) {
        DangerDialog(
            title = "Keep this copy?",
            body = "You have not changed the copy yet. Delete it, or keep it to finish later",
            verb = "Delete copy",
            dismissLabel = "Keep",
            onDismiss = { askingKeepCopy = false },
            onDismissButton = {
                askingKeepCopy = false
                unsavedCopy = false
                isEditing = false
            },
            onConfirm = {
                askingKeepCopy = false
                viewModel.deleteDesign()
                onBack()
            }
        )
    }

    if (confirmingDiscard) {
        DiscardChangesDialog(
            title = "Discard changes?",
            onDiscard = {
                confirmingDiscard = false
                // Discarding edits to a never-saved copy still leaves the copy; ask about it.
                if (unsavedCopy) askingKeepCopy = true else isEditing = false
            },
            onKeepEditing = { confirmingDiscard = false }
        )
    }

    BackHandler(enabled = isEditing, onBack = leaveEditMode)

    when (val uiState = state) {
        DesignDetailUiState.Loading -> {
            DetailStatusScaffold(title = "Design", onBack = onBack, modifier = modifier) {
                LoadingState()
            }
        }

        DesignDetailUiState.NotFound -> {
            DetailStatusScaffold(title = "Not found", onBack = onBack, modifier = modifier) {
                EmptyState(Icons.Default.Checkroom, "Design not found", "It may have been deleted on another phone")
            }
        }

        is DesignDetailUiState.Success -> {
            val design = uiState.design

            // Sync with actual design when edit mode is activated
            LaunchedEffect(isEditing) {
                if (!isEditing) snackbars.currentSnackbarData?.takeIf { it.visuals.message.endsWith(" removed") }?.dismiss()
                if (isEditing) {
                    editBaseUpdatedAt = design.updatedAt
                    editName.setTextAndPlaceCursorAtEnd(design.name)
                    editCategory.setTextAndPlaceCursorAtEnd(design.category)
                    editPhotos = design.photos
                    editSizes = design.sizeInventories
                    editCustomFields = design.customFields
                    editKarigars = design.karigars
                }
            }

            if (showConflictDialog) {
                SaveConflictDialog(
                    onDismiss = { showConflictDialog = false },
                    onOverwrite = {
                        showConflictDialog = false
                        val updated = design.copy(
                            name = editName.text.toString().trim(),
                            category = editCategory.text.toString().trim(),
                            sizeInventories = editSizes,
                            customFields = editCustomFields.filterKeys { it.isNotBlank() },
                            karigars = editKarigars
                        ).withPhotos(editPhotos)
                        viewModel.updateDesign(updated)
                        unsavedCopy = false
                        isEditing = false
                    }
                )
            }

            val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
            Scaffold(
                topBar = {
                    if (isEditing) {
                        // The mode change is LOUD on purpose. Editing happens in place on the
                        // same screen, so without a signal you can be one careless tap from
                        // changing a record while believing you are reading it. The bar fills
                        // with primaryContainer, back becomes discard, and Save is the only
                        // saturated thing on the screen.
                        EditingTopBar(
                            dirty = hasUnsavedEdits(),
                            canSave = editName.text.isNotBlank(),
                            onDiscard = leaveEditMode,
                            onSave = {
                                if (editName.text.isNotBlank()) {
                                    if (design.updatedAt != editBaseUpdatedAt) {
                                        showConflictDialog = true
                                    } else {
                                        val updated = design.copy(
                                            name = editName.text.toString().trim(),
                                            category = editCategory.text.toString().trim(),
                                            sizeInventories = editSizes,
                                            customFields = editCustomFields.filterKeys { it.isNotBlank() },
                                            karigars = editKarigars
                                            // withPhotos carries each photo's own ref, so a
                                            // newly picked one arrives with a null ref and is
                                            // marked for upload while the previous object
                                            // stays intact until the new bytes land.
                                        ).withPhotos(editPhotos)
                                        viewModel.updateDesign(updated)
                                        unsavedCopy = false
                                        isEditing = false
                                    }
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
                            onEdit = { isEditing = true },
                            onArchive = { setArchivedWithUndo(true) },
                            onRestore = { setArchivedWithUndo(false) },
                            onDelete = { showDeleteDialog = true },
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
                        .verticalScroll(rememberScrollState())
                        .padding(AtelierSpacing.Base),
                    verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)
                ) {
                    DesignImageCard(
                        design = design,
                        isEditing = isEditing && canEditDetails,
                        editPhotos = editPhotos,
                        page = photoPage,
                        onPageChange = { photoPage = it },
                        onPickImage = { showSourceSelector = true },
                        onRemovePhoto = { index ->
                            val removed = editPhotos[index]
                            editPhotos = editPhotos.filterIndexed { i, _ -> i != index }
                            photoPage = photoPage.coerceAtMost(maxOf(0, editPhotos.size - 1))
                            scope.launch {
                                snackbars.showUndo("Photo removed") {
                                    editPhotos = editPhotos.toMutableList().apply { add(index.coerceAtMost(size), removed) }
                                }
                            }
                        }
                    )

                    TitleCategoryCard(
                        design = design,
                        isEditing = isEditing && canEditDetails,
                        editName = editName,
                        editCategory = editCategory,
                        onShare = { sharing = true },
                        buyersLabel = if (companyPrefix == com.sc.biap.data.company.CompanyRoot.MOVED_TO + "/") {
                            when (val n = shopEntries[design.id]?.visibleTo?.size ?: 0) {
                                0 -> "Buyers"
                                else -> "Seen by $n"
                            }
                        } else {
                            null
                        },
                        onBuyers = { showWhoCanSee = true },
                        onLabels = {
                            scope.launch {
                                val sheet = QrLabels.sheetPdf(context, design)
                                DesignShare.share(context, sheet, "application/pdf", title = "Print or share labels")
                            }
                        }
                    )

                    if (showWhoCanSee) {
                        com.sc.biap.ui.buyers.WhoCanSeeSheet(
                            design = design,
                            current = shopEntries[design.id]?.visibility ?: com.sc.biap.data.company.Visibility.NOBODY,
                            buyers = shopBuyers,
                            onDismiss = { showWhoCanSee = false }
                        )
                    }

                    if (sharing) {
                        ShareOptionsDialog(
                            title = "Share ${design.name}",
                            onDismiss = { sharing = false },
                            onShare = { options ->
                                sharing = false
                                scope.launch {
                                    val card = DesignShare.cardFile(context, design, options)
                                    DesignShare.share(
                                        context,
                                        card,
                                        "image/png",
                                        text = DesignShare.caption(design, options),
                                        title = "Share design"
                                    )
                                }
                            }
                        )
                    }

                    // Inventory & Pricing
                    if (isEditing) {
                        SizeStockPriceEditorCard(
                            editSizes = editSizes,
                            onEditSizesChange = { editSizes = it }
                        )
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
                                onSizeClick = { inventory ->
                                    if (!design.isArchived) sheetSize = inventory
                                }
                            )
                            if (com.sc.biap.ui.seesPrices()) {
                                UnpricedBanner(
                                    sizes = design.sizeInventories
                                        .filter { it.price <= 0L }
                                        .sortedBy { SizeUtils.getSizeSortWeight(it.size) }
                                        .map { it.size }
                                )
                            }
                        }
                    }

                    if (!com.sc.biap.ui.seesWorkshop()) {
                        // Karigars are not this role's to see.
                    } else if (isEditing && canEditDetails) {
                        AssignedKarigarsCard(
                            editKarigars = editKarigars,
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
                                    TextButton(shapes = ButtonDefaults.shapes(), onClick = { isEditing = true }) {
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
                            design = design,
                            isEditing = isEditing,
                            editKarigars = editKarigars,
                            hubKarigars = hubKarigars,
                            onAddToHub = { viewModel.addKarigarToHub(it) },
                            viewModel = viewModel,
                            onEditKarigarsChange = { editKarigars = it },
                            onDismiss = { showEditKarigarsDialog = false }
                        )
                    }

                    if (isEditing && canEditDetails) {
                        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                            SectionHeading("Attributes")
                            AttributesAndCustomFieldsCard(
                                customFields = editCustomFields,
                                globalCustomFields = emptySet(),
                                suggestionsFor = { field, typed -> suggestValues(vocabulary, field, typed) },
                                onValueChange = { key, value -> editCustomFields = editCustomFields + (key to value) },
                                onRemoveField = { key ->
                                    val value = editCustomFields[key].orEmpty()
                                    val at = editCustomFields.keys.indexOf(key)
                                    editCustomFields = editCustomFields - key
                                    scope.launch {
                                        snackbars.showUndo("Field removed") { editCustomFields = editCustomFields.withFieldAt(key, value, at) }
                                    }
                                },
                                onAddField = { key, _ ->
                                    if (key !in editCustomFields) editCustomFields = editCustomFields + (key to "")
                                },
                                onTogglePiece = { piece, on ->
                                    editCustomFields = GarmentPieces.toggle(editCustomFields, piece, on)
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
                                imagePickerLauncher.launch(
                                    androidx.activity.result.PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly
                                    )
                                )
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
                    editSizes.sortedBy { SizeUtils.getSizeSortWeight(it.size) }.forEach { inv ->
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
 * Pick this design's karigars from the Workshop list.
 *
 * WHY THIS IS A PICKER AND NOT A TEXT FIELD:
 *   Typed names cannot be matched across designs. "Deen Mohd." on one and "Deen Mohd" on
 *   another are two people to the app and one to the workshop, which is exactly what breaks
 *   assigning work by activity. Workshop holds the master list, so the ordinary path is tapping
 *   a name that already exists. A name added here joins it, so the two lists never diverge.
 *
 * The design keeps NAMES rather than ids, deliberately: a design is a historical record and
 * should still read correctly if somebody is later removed from Workshop.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun KarigarPickerSheet(
    design: Design,
    isEditing: Boolean,
    editKarigars: List<String>,
    hubKarigars: List<com.sc.biap.data.Karigar>,
    onAddToHub: (String) -> Unit,
    viewModel: DesignDetailViewModel,
    onEditKarigarsChange: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val karigarsListToUse = if (isEditing) editKarigars else design.karigars
    var tempKarigars by remember(karigarsListToUse) { mutableStateOf(karigarsListToUse) }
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

    val changed = tempKarigars != karigarsListToUse || newName.text.isNotBlank()
    AtelierSheet(onDismiss, scrollable = false, dirty = changed) {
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
            inputTransformation = InputTransformation.maxLengthReject(50),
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
                if (isEditing) {
                    onEditKarigarsChange(tempKarigars)
                } else {
                    viewModel.updateKarigars(tempKarigars)
                }
                onDismiss()
            }
        )
    }
}

/**
 * Shows the karigars assigned to this design while editing, with the way to change them.
 */
@Composable
private fun AssignedKarigarsCard(
    editKarigars: List<String>,
    hubKarigars: List<com.sc.biap.data.Karigar>,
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

        if (editKarigars.isEmpty()) {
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
                editKarigars.forEach { karigar ->
                    KarigarChip(karigar, notInWorkshop = hubKarigars.none { it.name.equals(karigar, ignoreCase = true) })
                }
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
    onShare: () -> Unit = {},
    onLabels: () -> Unit = {},
    buyersLabel: String? = null,
    onBuyers: () -> Unit = {}
) {
    if (isEditing) {
        BasicDetailsCard(name = editName, category = editCategory, container = MaterialTheme.colorScheme.surfaceContainerHigh)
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
                style = MaterialTheme.typography.headlineMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() }
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
                verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
            ) {
                if (design.category.isNotBlank()) OutlinePill(design.category)
                // At most ONE state pill, and the unpriced one wins. A size nobody can quote is
                // a worse problem than a size running low, and it is the one the catalogue row
                // has no room to say.
                when {
                    stats.unpricedSizes > 0 && com.sc.biap.ui.seesPrices() -> StatePill(
                        "${stats.unpricedSizes} size${if (stats.unpricedSizes == 1) "" else "s"} unpriced"
                    )

                    stats.outSizes > 0 -> StatePill(
                        "${stats.outSizes} size${if (stats.outSizes == 1) "" else "s"} out of stock"
                    )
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
    onRemovePhoto: (Int) -> Unit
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
                onSelect = onPageChange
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

/**
 * Delete confirmation.
 *
 * The confirm action is ONE lambda supplied by the caller. Splitting it into "confirm" plus
 * an automatic dismiss would reorder the statements, and the order matters: deleteDesign()
 * flips uiState to NotFound on the next emission.
 */
@Composable
private fun DeleteDesignDialog(
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    val history = if (com.sc.biap.ui.isShop()) "size and price" else "size, price and karigar"
    DangerDialog(
        title = "Delete this design forever?",
        body = "This destroys the design and its whole $history history on every device. " +
            "It cannot be undone. If you only want it out of Inventory, cancel and leave it archived",
        verb = "Delete forever",
        onDismiss = onDismiss,
        onConfirm = onConfirmDelete
    )
}

/** The chrome shared by the Loading and Not-Found states: the bar with Back and a centred body. */
@Composable
private fun DetailStatusScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    ScreenScaffold(title = title, onBack = onBack, modifier = modifier) { paddingValues ->
        Box(modifier = Modifier.padding(paddingValues).fillMaxSize(), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

// #region What the records say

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
                        append(" · ${h.totalMade} pieces in all")
                        h.lastMadeAt?.let { append("\nLast cut on ${dateText(it)}") }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurface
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
