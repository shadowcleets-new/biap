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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.data.DesignPhoto
import com.sc.biap.data.GarmentPiece
import com.sc.biap.data.GarmentPieces
import com.sc.biap.data.SizeInventory
import com.sc.biap.data.stats
import com.sc.biap.data.suggestValues
import com.sc.biap.security.AppLock
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.bodyMediumStrong
import com.sc.biap.theme.horizontalFadingEdges
import com.sc.biap.theme.labelLargeStrong
import com.sc.biap.theme.success
import com.sc.biap.theme.titleLargeStrong
import com.sc.biap.theme.titleMediumStrong
import com.sc.biap.theme.warning
import com.sc.biap.ui.components.InputFilters
import com.sc.biap.ui.components.ShareOptionsDialog
import com.sc.biap.ui.components.filterInput
import com.sc.biap.ui.components.rememberPhotoCropper
import com.sc.biap.ui.hub.KarigarIcon
import com.sc.biap.util.DesignShare
import com.sc.biap.util.FileUtils
import com.sc.biap.util.QrLabels
import com.sc.biap.util.SizeUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@Composable
fun defaultDesignDetailViewModel(designId: String): DesignDetailViewModel {
    val context = LocalContext.current.applicationContext
    return viewModel { DesignDetailViewModel(designId, DefaultDataRepository.getInstance(context)) }
}

// Stock at or below this count reads as low rather than healthy.

// Artwork and control geometry: intrinsic sizes, deliberately off the AtelierSpacing
// scale, which governs layout rhythm rather than how big an image or glyph is.
private val HeroImageHeight = 280.dp
private val SizeTokenWidth = 56.dp
private val EmptyStateIconSize = 40.dp
private val OverlayIconSize = 20.dp
private val RemoveIconSize = 18.dp

/** The rupee column keeps one edge while typing, so the prices still read down. */
private val PriceWellWidth = 110.dp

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

    // Anything the batch or reset paths needed to say. Shown as a dialog rather than a
    // snackbar because this screen has no scaffold to host one, and every message here is
    // a refusal the owner has to act on rather than a passing note.
    detailMessage?.let { text ->
        AlertDialog(
            onDismissRequest = { viewModel.clearMessage() },
            title = { Text("Could not do that") },
            text = { Text(text) },
            confirmButton = {
                TextButton(onClick = { viewModel.clearMessage() }) { Text("OK") }
            }
        )
    }

    val scope = rememberCoroutineScope()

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
            jobs = jobsBySize[live.size].orEmpty(),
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
        ResetConfirmation(
            title = "Reset all stock to 0?",
            body = "Every size of " + (design?.name ?: "this design") + " goes to 0. Prices, " +
                "karigars, photographs and every other detail stay exactly as they are, and " +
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
        AlertDialog(
            onDismissRequest = { askingKeepCopy = false },
            title = { Text("Keep this copy?") },
            text = { Text("You have not changed the copy yet. Delete it, or keep it to finish later.") },
            confirmButton = {
                TextButton(onClick = {
                    askingKeepCopy = false
                    viewModel.deleteDesign()
                    onBack()
                }) { Text("Delete copy", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = {
                    askingKeepCopy = false
                    unsavedCopy = false
                    isEditing = false
                }) { Text("Keep") }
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
            DetailStatusScaffold(title = "Loading...", onBack = onBack, modifier = modifier) {
                LoadingIndicator()
            }
        }

        DesignDetailUiState.NotFound -> {
            DetailStatusScaffold(title = "Not Found", onBack = onBack, modifier = modifier) {
                Text("Design not found", style = MaterialTheme.typography.titleMedium)
            }
        }

        is DesignDetailUiState.Success -> {
            val design = uiState.design

            // Sync with actual design when edit mode is activated
            LaunchedEffect(isEditing) {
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

            Scaffold(
                topBar = {
                    if (isEditing) {
                        // The mode change is LOUD on purpose. Editing happens in place on the
                        // same screen, so without a signal you can be one careless tap from
                        // changing a record while believing you are reading it. The bar fills
                        // with primaryContainer, back becomes discard, and Save is the only
                        // saturated thing on the screen.
                        EditingTopBar(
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
                                        unsavedCopy = false
                                        isEditing = false
                                    }
                                }
                            }
                        )
                    } else {
                        ReadingTopBar(
                            canEditDetails = canEditDetails,
                            canEditPrices = com.sc.biap.ui.seesPrices(),
                            archived = design.isArchived,
                            onBack = onBack,
                            onEdit = { isEditing = true },
                            onArchive = { viewModel.setArchived(true) },
                            onRestore = { viewModel.setArchived(false) },
                            onDelete = { showDeleteDialog = true },
                            onResetStock = { confirmingResetAll = true },
                            onDuplicate = { viewModel.duplicate()?.let(onOpenDesign) }
                        )
                    }
                },
                // The page drops a surface step while editing, so even the background says
                // which mode you are in.
                containerColor = if (isEditing) {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                } else if (design.isArchived) {
                    MaterialTheme.colorScheme.surfaceContainerLow
                } else {
                    MaterialTheme.colorScheme.surface
                },
                modifier = modifier
            ) { paddingValues ->
                Column(
                    modifier = Modifier
                        .padding(paddingValues)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(AtelierSpacing.Base),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    DesignImageCard(
                        design = design,
                        isEditing = isEditing && canEditDetails,
                        editPhotos = editPhotos,
                        page = photoPage,
                        onPageChange = { photoPage = it },
                        onPickImage = { showSourceSelector = true },
                        onRemovePhoto = { index ->
                            editPhotos = editPhotos.filterIndexed { i, _ -> i != index }
                            photoPage = photoPage.coerceAtMost(maxOf(0, editPhotos.size - 2))
                        }
                    )

                    TitleCategoryCard(
                        design = design,
                        isEditing = isEditing && canEditDetails,
                        editName = editName,
                        editCategory = editCategory,
                        onShare = { sharing = true },
                        onLabels = {
                            scope.launch {
                                val sheet = QrLabels.sheetPdf(context, design)
                                DesignShare.share(context, sheet, "application/pdf", title = "Print or share labels")
                            }
                        }
                    )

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
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionHeading(if (com.sc.biap.ui.seesPrices()) "Inventory & pricing" else "Inventory")
                            MatrixHeader(design)
                            SizeMatrix(
                                design = design,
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
                            design = design,
                            hubKarigars = hubKarigars,
                            isEditing = true,
                            editKarigars = editKarigars,
                            onManageKarigars = { showEditKarigarsDialog = true }
                        )
                    } else if (design.karigars.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SectionHeading("Karigars", modifier = Modifier.weight(1f))
                                if (!design.isArchived) {
                                    Text(
                                        "Edit",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.clickable { isEditing = true }
                                    )
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                design.karigars.forEach { name ->
                                    KarigarChip(name = name, editing = false, onRemove = {})
                                }
                            }
                        }
                    }

                    if (showEditKarigarsDialog) {
                        KarigarEditorDialog(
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
                        SpecificationsCard(
                            design = design,
                            isEditing = true,
                            editCustomFields = editCustomFields,
                            suggestionsFor = { field, typed ->
                                suggestValues(vocabulary, field, typed)
                            },
                            onEditCustomFieldsChange = { editCustomFields = it }
                        )
                    } else {
                        val groups = remember(design.customFields) {
                            groupAttributes(design.customFields)
                        }
                        if (groups.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        ImageSourceSelectorDialog(
                            onDismiss = { showSourceSelector = false },
                            onChooseGallery = {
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
 * Asks whether to pick an existing photo or take a new one.
 *
 * Each action is passed as a whole lambda rather than being reconstructed here, so the
 * caller keeps ownership of the exact statement order - dismissing before launching is
 * load-bearing, and splitting it into "dismiss, then act" would change behaviour.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ImageSourceSelectorDialog(
    onDismiss: () -> Unit,
    onChooseGallery: () -> Unit,
    onTakePhoto: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select image source", style = MaterialTheme.typography.titleLargeStrong) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)) {
                Button(
                    onClick = onChooseGallery,
                    modifier = Modifier.fillMaxWidth(),
                    shapes = ButtonDefaults.shapes(shape = AtelierShapes.CornerMedium)
                ) {
                    Text("Choose from Gallery")
                }

                Button(
                    onClick = onTakePhoto,
                    modifier = Modifier.fillMaxWidth(),
                    shapes = ButtonDefaults.shapes(shape = AtelierShapes.CornerMedium)
                ) {
                    Text("Take Photo with Camera")
                }
            }
        },
        confirmButton = {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
// #endregion

/**
 * Three-piece attributes and custom fields, in both read and edit modes.
 *
 * Owns its own tab selection and new-field inputs; only the field map crosses the
 * boundary, hoisted so the parent still drives the save.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SpecificationsCard(
    design: Design,
    isEditing: Boolean,
    editCustomFields: Map<String, String>,
    /** What this field already holds elsewhere in the catalogue, to pick instead of retype. */
    suggestionsFor: (field: String, typed: String) -> List<String> = { _, _ -> emptyList() },
    onEditCustomFieldsChange: (Map<String, String>) -> Unit
) {
    // Specifications Card
    val specsToUse = if (isEditing) editCustomFields else design.customFields

    if (specsToUse.isNotEmpty() || isEditing) {
        Card(
            shape = AtelierShapes.CornerLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(AtelierSpacing.Base),
                verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
            ) {
                Text("Specifications", style = MaterialTheme.typography.titleMediumStrong)

                if (isEditing) {
                    GarmentPiecesRow(
                        fields = editCustomFields,
                        onToggle = { piece, on ->
                            onEditCustomFieldsChange(GarmentPieces.toggle(editCustomFields, piece, on))
                        }
                    )
                }

                // null is "General". Tabs exist only for the pieces this design has.
                val scopes = GarmentPiece.entries.filter { it in GarmentPieces.present(specsToUse) } + null
                val specTabs = scopes.map { it?.tabLabel ?: "General" }
                var chosenScope by remember { mutableStateOf<GarmentPiece?>(GarmentPiece.TOP) }
                val scope = chosenScope.takeIf { it in scopes } ?: scopes.first()
                val selectedSpecTab = scopes.indexOf(scope)

                PrimaryScrollableTabRow(
                    selectedTabIndex = selectedSpecTab,
                    edgePadding = AtelierSpacing.None,
                    indicator = {},
                    divider = {}
                ) {
                    specTabs.forEachIndexed { index, title ->
                        val isSelected = selectedSpecTab == index
                        Tab(
                            selected = isSelected,
                            onClick = { chosenScope = scopes[index] },
                            text = {
                                Text(
                                    text = title,
                                    maxLines = 1,
                                    style = if (isSelected) MaterialTheme.typography.labelLargeStrong else MaterialTheme.typography.labelLarge,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            modifier = Modifier
                                .padding(horizontal = AtelierSpacing.Micro, vertical = 6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                                )
                        )
                    }
                }

                val prefix = scope?.prefix.orEmpty()
                val filteredSpecs = specsToUse.filter { (key, _) ->
                    if (scope != null) key.startsWith(prefix) else GarmentPieces.isGeneral(key)
                }

                if (filteredSpecs.isEmpty()) {
                    Text(
                        "No specifications under this category.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = AtelierSpacing.Cozy)
                    )
                } else {
                    filteredSpecs.forEach { (key, value) ->
                        val cleanLabel = key.removePrefix(prefix)
                        if (isEditing) {
                            var fieldFocused by remember(key) { mutableStateOf(false) }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(vertical = AtelierSpacing.Micro),
                                horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
                            ) {
                                OutlinedTextField(
                                    value = value,
                                    onValueChange = { newValue ->
                                        if (newValue.length <= 200) {
                                            val updated = editCustomFields.toMutableMap()
                                            updated[key] = newValue
                                            onEditCustomFieldsChange(updated)
                                        }
                                    },
                                    label = { Text(cleanLabel) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .onFocusChanged { fieldFocused = it.isFocused },
                                    shape = AtelierShapes.CornerMedium
                                )
                                val defaultFields = setOf(
                                    "Top - Fabric", "Top - Work", "Top - Color",
                                    "Bottom - Fabric", "Bottom - Work", "Bottom - Color",
                                    "Dupatta - Fabric", "Dupatta - Work", "Dupatta - Color"
                                )
                                if (!defaultFields.contains(key)) {
                                    IconButton(
                                        onClick = {
                                            val updated = editCustomFields.toMutableMap()
                                            updated.remove(key)
                                            onEditCustomFieldsChange(updated)
                                        }
                                    ) {
                                        Icon(Icons.Default.Clear, contentDescription = "Remove")
                                    }
                                }
                            }
                            val picks = if (fieldFocused) suggestionsFor(key, value) else emptyList()
                            if (picks.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(bottom = AtelierSpacing.Compact),
                                    horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro)
                                ) {
                                    picks.forEach { pick ->
                                        SuggestionChip(
                                            onClick = {
                                                val updated = editCustomFields.toMutableMap()
                                                updated[key] = pick
                                                onEditCustomFieldsChange(updated)
                                            },
                                            label = { Text(pick) }
                                        )
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = AtelierSpacing.Micro),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = cleanLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = value.ifBlank { "Not Specified" },
                                    style = MaterialTheme.typography.bodyMediumStrong
                                )
                            }
                        }
                    }
                }

                if (isEditing) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = AtelierSpacing.Compact))

                    var newKey by remember { mutableStateOf("") }
                    var selectedScopeIndex by remember { mutableStateOf(0) }
                    val scopes = listOf("Top", "Bottom", "Dupatta", "General")

                    Text("Add a custom field", style = MaterialTheme.typography.bodyMediumStrong)

                    OutlinedTextField(
                        value = newKey,
                        onValueChange = { if (it.length <= 50) newKey = it },
                        label = { Text("Field Name (e.g. Sleeve Style, Lining)") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = AtelierShapes.CornerMedium
                    )

                    Text("Add it to", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
                    ) {
                        scopes.forEachIndexed { idx, scopeName ->
                            FilterChip(
                                selected = selectedScopeIndex == idx,
                                onClick = { selectedScopeIndex = idx },
                                label = { Text(scopeName) }
                            )
                        }
                    }

                    Button(
                        onClick = {
                            if (newKey.isNotBlank()) {
                                val scopedKey = when (selectedScopeIndex) {
                                    0 -> "Top - ${newKey.trim()}"
                                    1 -> "Bottom - ${newKey.trim()}"
                                    2 -> "Dupatta - ${newKey.trim()}"
                                    else -> newKey.trim()
                                }
                                if (!editCustomFields.containsKey(scopedKey)) {
                                    val updated = editCustomFields.toMutableMap()
                                    updated[scopedKey] = ""
                                    onEditCustomFieldsChange(updated)
                                }
                                newKey = ""
                            }
                        },
                        modifier = Modifier.align(Alignment.End),
                        shapes = ButtonDefaults.shapes(shape = AtelierShapes.CornerMedium),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add")
                        Spacer(Modifier.width(AtelierSpacing.Micro))
                        Text("Add field")
                    }
                }
            }
        }
    }
}

/**
 * Edit mode for sizes, stock and per-size price.
 *
 * Self-contained: the size catalogue, the custom-size dialog, the pending removal and the
 * per-row stock/price text buffers are all local. Only the resulting size list crosses the
 * boundary, so the parent still owns what gets saved.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SizeStockPriceEditorCard(
    editSizes: List<SizeInventory>,
    onEditSizesChange: (List<SizeInventory>) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
            SectionHeading(if (com.sc.biap.ui.seesPrices()) "Sizes, stock & prices" else "Sizes & stock")

            var showCustomSizeDialog by remember { mutableStateOf(false) }
            var newSizeInput by remember { mutableStateOf("") }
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

            val editSizesScrollState = rememberScrollState()
            // Adding or removing sizes is a catalogue change, not the Accountant's.
            if (com.sc.biap.ui.editsCatalogue()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalFadingEdges(editSizesScrollState)
                        .horizontalScroll(editSizesScrollState),
                    horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    availableSizes.forEach { size ->
                        val isEnabled = editSizes.any { it.size == size }
                        TonalPill(
                            text = com.sc.biap.util.SizeUtils.label(size),
                            selected = isEnabled,
                            onClick = {
                                if (isEnabled) {
                                    val inventory = editSizes.find { it.size == size }
                                    if (inventory != null) {
                                        sizeCache[size] = inventory
                                    }
                                    if (inventory != null && (inventory.stock > 0 || inventory.price > 0L)) {
                                        sizeToRemove = size
                                    } else {
                                        val updated = editSizes.toMutableList()
                                        updated.removeAll { it.size == size }
                                        onEditSizesChange(updated)
                                    }
                                } else {
                                    val cached = sizeCache[size]
                                    val updated = editSizes.toMutableList()
                                    updated.add(cached ?: SizeInventory(size, 0, 0L))
                                    onEditSizesChange(updated)
                                }
                            },
                            leading = if (isEnabled) {
                                {
                                    Icon(
                                        Icons.Default.Done,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else {
                                null
                            }
                        )
                    }
                    TonalPill(
                        text = "Custom",
                        selected = false,
                        onClick = { showCustomSizeDialog = true },
                        leading = {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }

            if (editSizes.isEmpty()) {
                Text(
                    "Select sizes above to configure stock and pricing.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = AtelierSpacing.Cozy)
                )
            } else {
                editSizes.sortedBy { SizeUtils.getSizeSortWeight(it.size) }.forEach { inv ->
                    // One field per size, kept across edits so typing never resets the cursor.
                    val stockField = remember(inv.size) { TextFieldState(inv.stock.toString()) }
                    val priceField = remember(inv.size) { TextFieldState(priceFieldText(inv.price)) }
                    // What this row last wrote. An incoming value equal to it is our own edit
                    // coming back a frame late, and must not overwrite newer typing.
                    val pushed = remember(inv.size) { longArrayOf(inv.stock.toLong(), inv.price) }
                    val sizesNow by rememberUpdatedState(editSizes)
                    val onSizesNow by rememberUpdatedState(onEditSizesChange)
                    fun pushEdit(change: (SizeInventory) -> SizeInventory) {
                        val updated = sizesNow.toMutableList()
                        val idx = updated.indexOfFirst { it.size == inv.size }
                        if (idx >= 0) {
                            updated[idx] = change(updated[idx])
                            onSizesNow(updated)
                        }
                    }

                    // Outside changes (a reset, a batch) flow into the fields.
                    LaunchedEffect(inv.stock) {
                        if (inv.stock.toLong() != pushed[0] &&
                            (stockField.text.toString().toIntOrNull() ?: 0) != inv.stock
                        ) {
                            stockField.setTextAndPlaceCursorAtEnd(inv.stock.toString())
                        }
                    }
                    LaunchedEffect(inv.price) {
                        if (inv.price != pushed[1] &&
                            FileUtils.parsePriceToCents(priceField.text.toString()) != inv.price
                        ) {
                            priceField.setTextAndPlaceCursorAtEnd(priceFieldText(inv.price))
                        }
                    }
                    // Typing flows out to the sizes being edited.
                    LaunchedEffect(stockField) {
                        snapshotFlow { stockField.text.toString() }.drop(1).collect { text ->
                            val stock = text.toIntOrNull() ?: 0
                            pushed[0] = stock.toLong()
                            pushEdit { it.copy(stock = stock) }
                        }
                    }
                    LaunchedEffect(priceField) {
                        snapshotFlow { priceField.text.toString() }.drop(1).collect { text ->
                            val cents = FileUtils.parsePriceToCents(text)
                            pushed[1] = cents
                            pushEdit { it.copy(price = cents) }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = AtelierSpacing.Micro),
                        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
                    ) {
                        // The size keeps the catalogue's own cell, coded exactly as it is
                        // everywhere else. Editing the numbers must not change what the size
                        // looks like, or the shape stops being a reliable signal.
                        DetailSizeCell(inv)

                        if (!com.sc.biap.ui.editsCatalogue()) {
                            Text(
                                "${inv.stock} in stock",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            WellTextField(
                                label = "Stock",
                                state = stockField,
                                placeholder = "0",
                                inputTransformation = filterInput { InputFilters.digitsUpTo(it, 6) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (com.sc.biap.ui.seesPrices()) {
                            WellTextField(
                                label = "Price",
                                state = priceField,
                                // Never "0". An unpriced size is a size nobody has decided on,
                                // and a zero in the field would read as a decision.
                                placeholder = "Set",
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                // Fixed rather than weighted, so the rupee column stays put while
                                // the stock beside it grows a digit.
                                modifier = Modifier.width(PriceWellWidth),
                                inputTransformation = filterInput(InputFilters::price)
                            )
                        }
                    }
                }
            }

            if (showCustomSizeDialog) {
                val normInput = newSizeInput.trim().uppercase()
                val sizeExists = remember(newSizeInput, availableSizes) {
                    normInput.isNotEmpty() && availableSizes.contains(normInput)
                }
                AlertDialog(
                    onDismissRequest = { showCustomSizeDialog = false },
                    title = { Text("Add custom size", style = MaterialTheme.typography.titleLargeStrong) },
                    text = {
                        OutlinedTextField(
                            value = newSizeInput,
                            onValueChange = { if (it.length <= 10) newSizeInput = it },
                            label = { Text("Size Label (e.g. 3XL)") },
                            singleLine = true,
                            shape = AtelierShapes.CornerMedium,
                            isError = sizeExists,
                            supportingText = if (sizeExists) {
                                { Text("This size is already configured!", color = MaterialTheme.colorScheme.error) }
                            } else {
                                null
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    confirmButton = {
                        Button(
                            shapes = ButtonDefaults.shapes(),
                            onClick = {
                                if (newSizeInput.isNotBlank() && !sizeExists) {
                                    val norm = com.sc.biap.util.SizeUtils.stored(newSizeInput)
                                    if (!availableSizes.contains(norm)) {
                                        availableSizes.add(norm)
                                        val sorted = SizeUtils.sortSizes(availableSizes.toList())
                                        availableSizes.clear()
                                        availableSizes.addAll(sorted)
                                    }
                                    val updated = editSizes.toMutableList()
                                    if (!updated.any { it.size == norm }) {
                                        updated.add(SizeInventory(norm, 0, 0L))
                                        onEditSizesChange(updated)
                                    }
                                    newSizeInput = ""
                                    showCustomSizeDialog = false
                                }
                            },
                            enabled = newSizeInput.isNotBlank() && !sizeExists,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("Add")
                        }
                    },
                    dismissButton = {
                        TextButton(
                            shapes = ButtonDefaults.shapes(),
                            onClick = { showCustomSizeDialog = false },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("Cancel")
                        }
                    }
                )
            }

            if (sizeToRemove != null) {
                AlertDialog(
                    onDismissRequest = { sizeToRemove = null },
                    title = { Text("Remove Size $sizeToRemove?") },
                    text = { Text("This will clear the price and stock values configured for this size. Are you sure you want to remove it?") },
                    confirmButton = {
                        TextButton(
                            shapes = ButtonDefaults.shapes(),
                            onClick = {
                                val inventory = editSizes.find { it.size == sizeToRemove }
                                if (inventory != null) {
                                    sizeCache[sizeToRemove!!] = inventory
                                }
                                val updated = editSizes.toMutableList()
                                updated.removeAll { it.size == sizeToRemove }
                                onEditSizesChange(updated)
                                sizeToRemove = null
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("Remove")
                        }
                    },
                    dismissButton = {
                        TextButton(
                            shapes = ButtonDefaults.shapes(),
                            onClick = { sizeToRemove = null },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("Cancel")
                        }
                    }
                )
            }
        }
    }
}

/**
 * Read-only inventory and pricing, with the size selector.
 *
 * Reads nothing but the design. The selected-size index is local and keyed on design.id
 * rather than the design object, so a background sync refresh does not reset the choice.
 */

/**
 * Says plainly that this design is out of the working catalogue, and why that is reversible.
 *
 * Tonal rather than an error colour: archiving is a normal, intended act, not a fault.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ArchivedNotice() {
    Card(
        shape = AtelierShapes.CornerLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AtelierSpacing.Base),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
        ) {
            Icon(
                Icons.Default.Archive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column {
                Text("Archived", style = MaterialTheme.typography.titleMediumStrong)
                Text(
                    "Hidden from the catalogue. Its stock and prices are kept, and it can be " +
                        "restored at any time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InventoryPricingCard(design: Design, focusSize: String? = null) {
    Card(
        shape = AtelierShapes.CornerLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AtelierSpacing.Base),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
        ) {
            Text("Inventory & Pricing", style = MaterialTheme.typography.titleMediumStrong)

            if (design.sizeInventories.isEmpty()) {
                Text(
                    "No size options configured for this design.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val sortedInventories = design.sizeInventories.sortedBy { SizeUtils.getSizeSortWeight(it.size) }
                // Keyed on the design ID (not the object) so a background sync
                // refresh does not reset the user's selection; clamped as a
                // value instead of writing state during composition (BUG-16).
                var selectedSizeIndexRaw by remember(design.id) {
                    // Start on the size the catalogue was asking about, if it was asking.
                    // coerceAtLeast(0) covers a size that has since been renamed or removed -
                    // arriving at the first size is better than arriving at nothing.
                    mutableStateOf(
                        sortedInventories
                            .indexOfFirst { it.size.equals(focusSize, ignoreCase = true) }
                            .coerceAtLeast(0)
                    )
                }
                val selectedSizeIndex = selectedSizeIndexRaw.coerceIn(0, (sortedInventories.size - 1).coerceAtLeast(0))

                val activeInventory = sortedInventories.getOrNull(selectedSizeIndex)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = AtelierSpacing.Micro),
                    horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
                ) {
                    sortedInventories.forEachIndexed { index, inv ->
                        val isSelected = selectedSizeIndex == index
                        InputChip(
                            selected = isSelected,
                            onClick = { selectedSizeIndexRaw = index },
                            label = { Text(com.sc.biap.util.SizeUtils.label(inv.size), style = MaterialTheme.typography.labelLargeStrong) },
                            colors = InputChipDefaults.inputChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                }

                Spacer(Modifier.height(AtelierSpacing.Compact))

                if (activeInventory != null) {
                    val stockColor = when {
                        activeInventory.stock == 0 -> MaterialTheme.colorScheme.error

                        activeInventory.stock <= com.sc.biap.data.StockLevel.low ->
                            MaterialTheme.colorScheme.warning

                        else -> MaterialTheme.colorScheme.success
                    }

                    Card(
                        shape = AtelierShapes.CornerMedium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(AtelierSpacing.Base),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Price", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = "₹${FileUtils.formatPrice(activeInventory.price)}",
                                    style = MaterialTheme.typography.titleMediumStrong,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text("Availability", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = if (activeInventory.stock == 0) "Out of Stock" else "${activeInventory.stock} items",
                                    style = MaterialTheme.typography.titleMediumStrong,
                                    color = stockColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Add and remove karigars for this design.
 *
 * Its working copy and the new-name input are local; only the confirmed list crosses
 * back out, so the parent still owns what gets saved.
 */

/**
 * Pick this design's karigars from the Business Hub list.
 *
 * WHY THIS IS A PICKER AND NOT A TEXT FIELD ANY MORE:
 *   Typed names cannot be matched across designs. "Deen Mohd." on one and "Deen Mohd" on
 *   another are two people to the app and one to the workshop, which is exactly what breaks
 *   assigning work by activity. The Hub is the master list, so the ordinary path is tapping
 *   a name that already exists.
 *
 *   Adding someone new is still here, because the alternative is being unable to record a
 *   karigar until you have visited another screen. A name added here joins the Hub, so the
 *   two lists never diverge.
 *
 * The design keeps NAMES rather than ids, deliberately: a design is a historical record and
 * should still read correctly if somebody is later removed from the Hub.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun KarigarEditorDialog(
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
    var newKarigarInput by remember { mutableStateOf("") }
    val scheme = MaterialTheme.colorScheme

    fun toggle(name: String) {
        tempKarigars = if (tempKarigars.any { it.equals(name, ignoreCase = true) }) {
            tempKarigars.filterNot { it.equals(name, ignoreCase = true) }
        } else {
            tempKarigars + name
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Assign karigars", style = MaterialTheme.typography.titleLargeStrong) },
        text = {
            val addNew = {
                val trimmed = newKarigarInput.trim()
                if (trimmed.isNotBlank() &&
                    tempKarigars.none { it.equals(trimmed, ignoreCase = true) }
                ) {
                    tempKarigars = tempKarigars + trimmed
                    // Joins the Hub too, so the master list stays master.
                    onAddToHub(trimmed)
                    newKarigarInput = ""
                }
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (hubKarigars.isEmpty()) {
                    Text(
                        "Nobody on the Hub list yet. Add someone below, or open Business Hub " +
                            "from the account menu.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        "Tap a name to put them on this design.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
                        verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        hubKarigars.forEach { karigar ->
                            val on = tempKarigars.any { it.equals(karigar.name, ignoreCase = true) }
                            FilterChip(
                                selected = on,
                                onClick = { toggle(karigar.name) },
                                label = { Text(karigar.name) },
                                leadingIcon = if (on) {
                                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else {
                                    null
                                }
                            )
                        }
                    }
                }

                // Anyone on this design who is no longer on the Hub - removed since, or
                // typed in before the Hub existed. Shown so they can still be taken off,
                // rather than being stuck on the design with no control for them.
                val offHub = tempKarigars.filterNot { name ->
                    hubKarigars.any { it.name.equals(name, ignoreCase = true) }
                }
                if (offHub.isNotEmpty()) {
                    Text(
                        "Not on the Hub list",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
                        verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
                    ) {
                        offHub.forEach { name ->
                            FilterChip(
                                selected = true,
                                onClick = { toggle(name) },
                                label = { Text(name) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = newKarigarInput,
                    onValueChange = { if (it.length <= 50) newKarigarInput = it },
                    label = { Text("Add someone new") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { addNew() }),
                    shape = AtelierShapes.CornerMedium,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        IconButton(onClick = addNew) {
                            Icon(Icons.Default.Add, contentDescription = "Add karigar")
                        }
                    }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (isEditing) {
                    onEditKarigarsChange(tempKarigars)
                } else {
                    viewModel.updateKarigars(tempKarigars)
                }
                onDismiss()
            }) { Text("Done") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Shows the karigars assigned to this design, with an edit affordance.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AssignedKarigarsCard(
    design: Design,
    isEditing: Boolean,
    editKarigars: List<String>,
    hubKarigars: List<com.sc.biap.data.Karigar>,
    onManageKarigars: () -> Unit
) {
// Assigned Karigars Card
    Card(
        shape = AtelierShapes.CornerLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AtelierSpacing.Base),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Assigned karigars", style = MaterialTheme.typography.titleMediumStrong)
                IconButton(onClick = onManageKarigars) {
                    Icon(
                        Icons.Default.Edit,
                        contentDescription = "Edit Karigars",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            val karigarsListToUse = if (isEditing) editKarigars else design.karigars

            if (karigarsListToUse.isEmpty()) {
                Text(
                    "No Karigars assigned to this design.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = AtelierSpacing.Micro),
                    horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    karigarsListToUse.forEach { karigar ->
                        // On the Hub or not. After the one-time linking pass every name should
                        // be, but somebody removed from the Hub later still shows on the designs
                        // they actually worked on - and that wants saying rather than hiding.
                        val onHub = hubKarigars.any {
                            it.name.equals(karigar, ignoreCase = true)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (onHub) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    }
                                )
                                .padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp)
                        ) {
                            KarigarIcon(
                                modifier = Modifier.size(17.dp),
                                tint = if (onHub) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                karigar,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (onHub) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            if (!onHub) {
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    Icons.AutoMirrored.Filled.HelpOutline,
                                    contentDescription = "Not on the Business Hub list",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Design name and category - an editable form in edit mode, a heading otherwise.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TitleCategoryCard(
    design: Design,
    isEditing: Boolean,
    editName: TextFieldState,
    editCategory: TextFieldState,
    onShare: () -> Unit = {},
    onLabels: () -> Unit = {}
) {
// Product Title & Category Card
    if (isEditing) {
        // Wells, not outlined fields - the same ones the capture form uses, because this is
        // the same job. A stroke here would also collide with the dashed edge that now means
        // "empty" everywhere in the app.
        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
            WellTextField(
                label = "Design name / code",
                state = editName,
                inputTransformation = InputTransformation.maxLengthReject(80),
                placeholder = "e.g. Green Panel - Style 2"
            )
            WellTextField(
                label = "Category",
                state = editCategory,
                inputTransformation = InputTransformation.maxLengthReject(80),
                placeholder = "e.g. Salwar Kameez"
            )
        }
    } else {
        // No card around the name. It is the title of the page, not an item on it - boxing it
        // made it read as one more row rather than the thing every row belongs to.
        val stats = design.stats()
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = design.name,
                style = MaterialTheme.typography.headlineMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                letterSpacing = (-0.8).sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (design.category.isNotBlank()) OutlinePill(design.category)
                // At most ONE state pill, and the unpriced one wins. A size nobody can quote is
                // a worse problem than a size running low, and it is the one the catalogue row
                // has no room to say.
                when {
                    stats.unpricedSizes > 0 && com.sc.biap.ui.seesPrices() -> StatePill(
                        "${stats.unpricedSizes} size${if (stats.unpricedSizes == 1) "" else "s"} unpriced"
                    )

                    stats.outSizes > 0 -> StatePill(
                        "${stats.outSizes} size${if (stats.outSizes == 1) "" else "s"} out"
                    )
                }
            }
            // Things that send this design out of the app, kept apart from the top bar's record
            // actions (edit, archive) so the two kinds never sit side by side.
            // Sharing is for Owner, Admin and Manager.
            if (com.sc.biap.ui.canShare()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onShare, shapes = ButtonDefaults.shapes()) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Share")
                    }
                    FilledTonalButton(onClick = onLabels, shapes = ButtonDefaults.shapes()) {
                        Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("QR labels")
                    }
                }
            }
        }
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
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
 * Shown when a design HAS a photo that this device could not fetch.
 *
 * Deliberately worded as a temporary problem rather than a missing one: the bytes are in
 * Storage, so telling someone their photo is gone would send them off to re-shoot a design
 * that never needed it. The retry is here because the earlier behaviour - resolve once, then
 * stay blank forever - turned a moment without signal into a permanently empty frame.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PhotoUnavailable(onRetry: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
    ) {
        Icon(
            Icons.Default.CloudOff,
            contentDescription = null,
            modifier = Modifier.size(EmptyStateIconSize),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "Photo could not be loaded",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "It is saved in the cloud - check your connection.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TextButton(
            shapes = ButtonDefaults.shapes(),
            onClick = onRetry,
            modifier = Modifier.minimumInteractiveComponentSize()
        ) {
            Icon(
                Icons.Default.Refresh,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize)
            )
            Spacer(Modifier.width(AtelierSpacing.Micro))
            Text("Try again")
        }
    }
}

/**
 * Shown when the design changed underneath an in-progress edit.
 *
 * The overwrite action is passed in whole rather than reconstructed here, so the caller
 * keeps ownership of what "overwrite" means and in what order it happens.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SaveConflictDialog(
    onDismiss: () -> Unit,
    onOverwrite: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("This design changed while you were editing") },
        text = { Text("This design was updated by a sync while you were editing. Save anyway and overwrite those changes?") },
        confirmButton = {
            TextButton(
                shapes = ButtonDefaults.shapes(),
                onClick = onOverwrite,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Text("Overwrite")
            }
        },
        dismissButton = {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Delete confirmation.
 *
 * The confirm action is ONE lambda supplied by the caller. Splitting it into "confirm" plus
 * an automatic dismiss would reorder the statements, and the order matters: deleteDesign()
 * flips uiState to NotFound on the next emission.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DeleteDesignDialog(
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete permanently?") },
        text = {
            Text(
                "This destroys the design and its whole size, price and karigar history on " +
                    "every device. It cannot be undone. If you only want it out of the " +
                    "catalogue, close this and leave it archived instead."
            )
        },
        confirmButton = {
            TextButton(
                shapes = ButtonDefaults.shapes(),
                onClick = onConfirmDelete,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

/**
 * The chrome shared by the Loading and Not-Found states: a titled bar with a back action
 * and a centred body. Both states rendered identical scaffolds; this removes the duplicate.
 *
 * Carries its own @OptIn because TopAppBar is experimental and a top-level composable does
 * NOT inherit the file-level opt-in.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DetailStatusScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, style = MaterialTheme.typography.titleLargeStrong) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        modifier = modifier
    ) { paddingValues ->
        Box(modifier = Modifier.padding(paddingValues).fillMaxSize(), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

// #region What the records say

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
    val dateOf = remember { SimpleDateFormat("d MMM yyyy", Locale.getDefault()) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeading("What the records say")

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(scheme.surfaceVariant.copy(alpha = 0.5f))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val h = insights.history
            if (h.runs > 0) {
                Text(
                    buildString {
                        append(if (h.runs == 1) "Made once" else "Made ${h.runs} times")
                        append(" · ${h.totalMade} pieces in all")
                        h.lastMadeAt?.let { append("\nLast cut on ${dateOf.format(Date(it))}") }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurface
                )
            }

            val p = insights.pace
            Text(
                when {
                    p.sold == 0 -> "Nothing sold yet."
                    p.soldPerMonth <= 0.0 -> "${p.sold} sold."
                    else -> "${p.sold} sold · about ${formatPace(p.soldPerMonth)} a month"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )

            // Only worth saying once enough time has passed that silence means something.
            p.daysSinceLastSale?.takeIf { it >= 90 }?.let {
                Text(
                    "Nothing sold in $it days.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.error
                )
            }

            if (insights.suggestedCut.isNotEmpty() && insights.suggestedTotal > 0) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "NEXT CUT OF ${insights.suggestedTotal}",
                    style = MaterialTheme.typography.labelSmall,
                    letterSpacing = 1.1.sp,
                    color = scheme.onSurfaceVariant
                )
                Spacer(Modifier.height(2.dp))
                insights.suggestedCut.forEach { c ->
                    val was = insights.demand.firstOrNull { it.size == c.size }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            com.sc.biap.util.SizeUtils.label(c.size),
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.width(52.dp)
                        )
                        Text(
                            "${c.pieces}",
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                            modifier = Modifier.width(40.dp)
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

/** How a stored price shows in its field: blank when unpriced, rupees otherwise. */

/** "1150" for whole rupees, "1150.50" otherwise - never "1150.0". */
private fun priceFieldText(paise: Long): String = when {
    paise == 0L -> ""
    paise % 100 == 0L -> (paise / 100).toString()
    else -> "${paise / 100}." + (paise % 100).toString().padStart(2, '0')
}

/**
 * What was changed on this design, and when. Three entries until asked for more, so a long
 * history never pushes the rest of the record out of reach.
 */
@Composable
private fun HistorySection(history: List<com.sc.biap.data.DesignChange>) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    val shown = if (showAll) history else history.take(3)
    val format = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeading("History")
        shown.forEach { change ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AtelierShapes.CornerLarge)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    format.format(java.util.Date(change.at)) + (change.by?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                change.summary.lines().forEach { line ->
                    Text(com.sc.biap.util.SizeUtils.labels(line), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        if (history.size > 3) {
            TextButton(onClick = { showAll = !showAll }) {
                Text(if (showAll) "Show less" else "Show all (${history.size})")
            }
        }
    }
}
