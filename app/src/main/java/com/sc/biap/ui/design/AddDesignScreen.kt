/**
 * @file AddDesignScreen.kt
 * @description Capture form for a brand-new design: photo, details, size matrix,
 *              karigars and custom attributes.
 *
 * READ THIS FIRST:
 *   AddDesignScreen itself is only an orchestrator - it owns the form-wide concerns
 *   (photo launchers, unsaved-changes guard, save navigation) and then calls one
 *   composable per card. Each card below is self-contained and takes plain values
 *   plus callbacks, never the ViewModel, so it can be read, changed or previewed on
 *   its own without holding the whole screen in your head.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS & DEPENDENCIES
 * 2. LOCAL CONSTANTS & GEOMETRY
 * 3. MAIN SCREEN (orchestrator)
 * 4. TOP BAR
 * 5. PHOTO
 * 6. BASIC DETAILS
 * 7. SIZES, STOCK & PRICING
 * 8. ATTRIBUTES & CUSTOM FIELDS
 * 9. DIALOGS
 * 10. HELPER UTILITIES
 */
package com.sc.biap.ui.design

// #region 1. Imports & Dependencies
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.then
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.DesignPhoto
import com.sc.biap.data.GarmentPiece
import com.sc.biap.data.GarmentPieces
import com.sc.biap.data.SizeInventory
import com.sc.biap.data.suggestValues
import com.sc.biap.scan.DuplicateMemory
import com.sc.biap.scan.ScanEngine
import com.sc.biap.security.AppLock
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.horizontalFadingEdges
import com.sc.biap.ui.auth.AuthBackButton
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthField
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.ChoiceList
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.DropLeadingZeros
import com.sc.biap.ui.components.FormMaxWidth
import com.sc.biap.ui.components.InputFilters
import com.sc.biap.ui.components.SaveFailedDialog
import com.sc.biap.ui.components.SmallAction
import com.sc.biap.ui.components.contentWidth
import com.sc.biap.ui.components.dropLeadingZerosOnLeave
import com.sc.biap.ui.components.filterInput
import com.sc.biap.ui.components.rememberPhotoCropper
import com.sc.biap.ui.components.showUndo
import com.sc.biap.util.FileUtils
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
// #endregion

// #region 2. Local Constants & Geometry

private val ChipIconSize = 16.dp

/** Input ceilings, kept together so the limits are reviewable at a glance. */
private const val MAX_NAME_LENGTH = 80
private const val MAX_CATEGORY_LENGTH = 80
private const val MAX_SIZE_LABEL_LENGTH = 10
private const val MAX_FIELD_NAME_LENGTH = 50
private const val MAX_FIELD_VALUE_LENGTH = 200
private const val MAX_STOCK_DIGITS = 6
private const val MAX_FIELD_LINES = 4

private val SaveSpinnerSize = 24.dp

/** A three-piece outfit is described garment by garment; "General" holds the rest. */
private val ScopeLabels = listOf("Top", "Bottom", "Dupatta", "General")

/**
 * Custom-field keys are namespaced by garment with a prefix, so "Fabric" can exist
 * independently on the top, the bottom and the dupatta. "General" carries no prefix.
 */
private fun scopePrefix(index: Int): String = when (index) {
    0 -> "Top - "
    1 -> "Bottom - "
    2 -> "Dupatta - "
    else -> ""
}

/** Seeded on every design, so these cannot be removed - only left blank. */
private val DefaultAttributeFields = setOf(
    "Top - Fabric", "Top - Work", "Top - Color",
    "Bottom - Fabric", "Bottom - Work", "Bottom - Color",
    "Dupatta - Fabric", "Dupatta - Work", "Dupatta - Color"
)
// #endregion

// #region 3. Main Screen (orchestrator)

@Composable
private fun defaultAddDesignViewModel(): AddDesignViewModel {
    val context = LocalContext.current.applicationContext
    return viewModel {
        val memory = DuplicateMemory(context)
        AddDesignViewModel(DefaultDataRepository.getInstance(context), ScanEngine.get(context)) { memory.thresholds }
    }
}

@Composable
fun AddDesignScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Opens a design this one looks like, leaving the form underneath. */
    onOpenDesign: (String) -> Unit = {},
    /** The typed details went to an existing design: show it, with what changed. */
    onReused: (designId: String, notice: String) -> Unit = { _, _ -> },
    viewModel: AddDesignViewModel = defaultAddDesignViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val vocabulary by viewModel.vocabulary.collectAsStateWithLifecycle()
    val hubKarigars by viewModel.hubKarigars.collectAsStateWithLifecycle()
    val workshop = com.sc.biap.ui.seesWorkshop()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val snackbars = remember { SnackbarHostState() }
    fun offerUndo(message: String, restore: () -> Unit) {
        scope.launch { snackbars.showUndo(message, restore) }
    }

    var showSourceSelector by remember { mutableStateOf(false) }
    var showKarigarPicker by rememberSaveable { mutableStateOf(false) }
    var showUnsavedChangesDialog by remember { mutableStateOf(false) }

    // Survives process death: the camera can evict us while it is in the foreground,
    // and on return we still need to know which file it was told to write into.
    var tempPhotoUriString by rememberSaveable { mutableStateOf<String?>(null) }
    val tempPhotoUri = remember(tempPhotoUriString) {
        tempPhotoUriString?.let { Uri.parse(it) }
    }

    // Every new photo goes through crop / rotate before it is kept.
    val cropPhoto = rememberPhotoCropper { cropped ->
        scope.launch {
            val localPath = FileUtils.copyUriToInternalStorage(context, cropped)
            viewModel.onImageSelected(localPath)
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

    // Anything the user has actually typed or chosen counts as work worth protecting.
    val isFormDirty = remember(state) {
        state.name.isNotEmpty() ||
            state.category != AddDesignViewModel.DEFAULT_CATEGORY ||
            state.photoPaths.isNotEmpty() ||
            state.sizes.isNotEmpty() ||
            state.karigars.isNotEmpty() ||
            state.customFields.values.any { it.isNotEmpty() }
    }

    val requestBack = {
        if (isFormDirty) showUnsavedChangesDialog = true else onBack()
    }

    BackHandler(enabled = isFormDirty, onBack = requestBack)

    LaunchedEffect(state.isSaved) {
        if (state.isSaved) {
            // Consume BEFORE navigating: the flag must not outlive the navigation it caused.
            viewModel.onSaveNavigationHandled()
            onBack()
        }
    }

    LaunchedEffect(state.reused) {
        state.reused?.let {
            viewModel.onReuseNavigationHandled()
            onReused(it.designId, it.notice)
        }
    }

    Scaffold(
        topBar = {
            AddDesignTopBar(
                canSave = state.name.isNotBlank(),
                saving = state.saving,
                sectionCount = if (workshop) 5 else 4,
                sectionsFilled = listOf(
                    state.photoPaths.isNotEmpty(),
                    state.name.isNotBlank(),
                    state.sizes.isNotEmpty(),
                    state.karigars.isNotEmpty(),
                    state.customFields.values.any { it.isNotBlank() }
                ).count { it },
                onBack = requestBack,
                onSave = viewModel::saveDesign
            )
        },
        snackbarHost = { SnackbarHost(snackbars) },
        contentWindowInsets = WindowInsets.safeDrawing,
        modifier = modifier
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .contentWidth(FormMaxWidth)
                .padding(AtelierSpacing.Base),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
        ) {
            // Five numbered sections rather than five headings. A wizard would be wrong -
            // staff photograph first and price days later - so the form stays one scroll
            // and gains rhythm from numbering, status and elevation instead of sequence.
            val namedYet = state.name.isNotBlank()
            val attributesFilled = state.customFields.values.count { it.isNotBlank() }

            FormSection(
                number = 1,
                title = "Photos",
                status = "${state.photoPaths.size} of ${com.sc.biap.data.Design.MAX_PHOTOS}",
                done = state.photoPaths.isNotEmpty(),
                active = state.photoPaths.isEmpty() && !namedYet
            ) {
                if (state.photoPaths.isEmpty()) {
                    EmptyPhotoSlot(onClick = { showSourceSelector = true })
                } else {
                    DesignPhotoStrip(
                        photos = state.photoPaths.map { DesignPhoto(localPath = it) },
                        editable = true,
                        onAdd = { showSourceSelector = true },
                        onRemove = { index ->
                            val path = state.photoPaths[index]
                            viewModel.onImageRemoved(index)
                            offerUndo("Photo removed") { viewModel.restorePhoto(index, path) }
                        }
                    )
                }
                if (state.photoPaths.isNotEmpty()) SimilarList(state.similar, state.notCompared, viewModel::lookAt, state.binnedIds)
            }

            FormSection(
                number = 2,
                title = "Basic details",
                // The only hard requirement in the whole form, and it says so until met.
                status = if (namedYet) state.category.ifBlank { "Named" } else "Required",
                required = !namedYet,
                done = namedYet,
                active = !namedYet
            ) {
                BasicDetailsCard(
                    name = viewModel.nameField,
                    category = viewModel.categoryField,
                    onNameLeft = viewModel::checkDuplicates
                )
            }

            FormSection(
                number = 3,
                title = if (com.sc.biap.ui.seesPrices()) "Sizes, stock & prices" else "Sizes & stock",
                status = if (state.sizes.isEmpty()) "None yet" else "${state.sizes.size} on",
                done = state.sizes.isNotEmpty()
            ) {
                SizeScaleAndPricingCard(
                    availableSizes = state.availableSizes,
                    sizes = state.sizes,
                    onUpdateSize = viewModel::updateSizeInventory,
                    onAddAvailableSize = viewModel::addAvailableSize
                )
            }

            if (workshop) {
                FormSection(
                    number = 4,
                    title = "Karigars",
                    status = if (state.karigars.isEmpty()) "None" else "${state.karigars.size} assigned",
                    done = state.karigars.isNotEmpty()
                ) {
                    KarigarNames(state.karigars, hubKarigars)
                    FilledTonalButton(onClick = { showKarigarPicker = true }, shapes = ButtonDefaults.shapes()) {
                        Text("Choose karigars")
                    }
                }
            }

            FormSection(
                number = if (workshop) 5 else 4,
                title = "Attributes",
                status = if (attributesFilled == 0) "Optional" else "$attributesFilled filled",
                done = attributesFilled > 0
            ) {
                AttributesAndCustomFieldsCard(
                    customFields = state.customFields,
                    globalCustomFields = state.globalCustomFields,
                    suggestionsFor = { field, typed -> suggestValues(vocabulary, field, typed) },
                    onValueChange = viewModel::updateCustomFieldValue,
                    onRemoveField = { key ->
                        val value = state.customFields[key].orEmpty()
                        val at = state.customFields.keys.indexOf(key)
                        viewModel.removeCustomField(key)
                        offerUndo("Field removed") { viewModel.restoreCustomField(key, value, at) }
                    },
                    onAddField = viewModel::addCustomField,
                    onTogglePiece = viewModel::setPiece
                )
            }
        }
    }

    if (showKarigarPicker) {
        KarigarPickerSheet(
            assigned = state.karigars,
            hubKarigars = hubKarigars,
            onAddToHub = viewModel::addKarigarToHub,
            onDone = viewModel::setKarigars,
            onDismiss = { showKarigarPicker = false }
        )
    }

    state.duplicates?.let { prompt ->
        DuplicateSheet(
            matches = prompt.matches,
            draft = remember(state) { viewModel.draft() },
            createLabel = if (prompt.fromSave) "Create new anyway" else "Keep typing",
            busy = state.reusing,
            picked = prompt.picked,
            binnedIds = state.binnedIds,
            onRestore = viewModel::restoreMatch,
            onUndoRestore = viewModel::undoRestoreMatch,
            onDismiss = viewModel::dismissDuplicates,
            onReuse = viewModel::reuse,
            onCreate = viewModel::createAnyway,
            onOpen = { id ->
                viewModel.dismissDuplicates()
                onOpenDesign(id)
            }
        )
    }
    state.reuseError?.let { SaveFailedDialog(it, viewModel::clearReuseError) }
    if (state.uncompared) {
        AlertDialog(
            onDismissRequest = viewModel::dismissUncompared,
            title = { Text("Save without comparing photos?") },
            text = { Text("The photo check is still running. Wait a little, then save again to compare") },
            confirmButton = {
                TextButton(onClick = viewModel::saveUncompared, shapes = ButtonDefaults.shapes()) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissUncompared, shapes = ButtonDefaults.shapes()) { Text("Wait") }
            }
        )
    }

    if (showUnsavedChangesDialog) {
        DiscardChangesDialog(
            onDiscard = {
                showUnsavedChangesDialog = false
                onBack()
            },
            onKeepEditing = { showUnsavedChangesDialog = false }
        )
    }

    if (showSourceSelector) {
        PhotoSourceSheet(
            onDismiss = { showSourceSelector = false },
            onPickFromGallery = {
                showSourceSelector = false
                // The picker takes the screen; returning from it is not "the user left".
                AppLock.beginTrustedFlow()
                imagePickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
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
// #endregion

// #region 4. Top Bar

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AddDesignTopBar(
    canSave: Boolean,
    saving: Boolean,
    sectionsFilled: Int,
    sectionCount: Int,
    onBack: () -> Unit,
    onSave: () -> Unit
) {
    Column {
        TopAppBar(
            title = { Text("New design") },
            navigationIcon = { AuthBackButton(onBack) },
            actions = {
                Button(onClick = onSave, enabled = canSave && !saving, shapes = ButtonDefaults.shapes()) {
                    if (saving) {
                        LoadingIndicator(Modifier.size(SaveSpinnerSize).semantics { contentDescription = "Comparing photos" })
                    } else {
                        Text("Save")
                    }
                }
            }
        )
        // The rail and the Save button say the same thing two ways: how much is filled in,
        // and whether it can be kept at all.
        Row(
            modifier = Modifier.padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Compact),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
        ) {
            StepRail(filled = sectionsFilled, total = sectionCount)
            Text(
                text = if (canSave) "$sectionsFilled of $sectionCount filled" else "Name required",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
// #endregion

// #region 5. Photo

/*
 * The old single-photo panel lived here. Replaced by DesignPhotoStrip and
 * DesignPhotoEmptyPanel in DesignPhotos.kt, which the detail screen shares.
 */
// #endregion

// #region 6. Basic Details

/** Name and category, the same on the new-design form and the edit screen. */
@Composable
internal fun BasicDetailsCard(
    name: TextFieldState,
    category: TextFieldState,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    onNameLeft: () -> Unit = {}
) {
    var nameHadFocus by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)) {
        AuthField(
            state = name,
            modifier = Modifier.onFocusChanged {
                if (nameHadFocus && !it.hasFocus) onNameLeft()
                nameHadFocus = it.hasFocus
            },
            label = "Design name / code",
            required = true,
            inputTransformation = InputTransformation.maxLengthReject(MAX_NAME_LENGTH),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            supportingText = "For example, Green Panel - Style 2",
            container = container
        )
        AuthField(
            state = category,
            label = "Category",
            inputTransformation = InputTransformation.maxLengthReject(MAX_CATEGORY_LENGTH),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            supportingText = "For example, Salwar Kameez",
            container = container
        )
    }
}
// #endregion

// #region 7. Sizes, Stock & Pricing

/**
 * The size matrix. Turning a size on reveals its own stock and price row, because
 * an atelier prices per size - an XXL is not the same money as an S.
 */
@Composable
private fun SizeScaleAndPricingCard(
    availableSizes: List<String>,
    sizes: List<SizeInventory>,
    onUpdateSize: (String, Int, Long, Boolean, Boolean) -> Unit,
    onAddAvailableSize: (String) -> Unit
) {
    var showCustomSizeDialog by remember { mutableStateOf(false) }
    var sizeToRemove by remember { mutableStateOf<String?>(null) }

    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
            SizeScaleChipRow(
                availableSizes = availableSizes,
                sizes = sizes,
                onToggleSize = { size, enable ->
                    if (enable) {
                        onUpdateSize(size, 0, 0L, true, true)
                    } else {
                        // Only interrupt when there is something to lose.
                        val inventory = sizes.find { it.size == size }
                        if (inventory != null && (inventory.stock > 0 || inventory.price > 0L)) {
                            sizeToRemove = size
                        } else {
                            onUpdateSize(size, 0, 0L, false, false)
                        }
                    }
                },
                onAddCustom = { showCustomSizeDialog = true }
            )

            val enabledSizes = availableSizes.filter { size -> sizes.any { it.size == size } }

            if (enabledSizes.isEmpty()) {
                Text(
                    if (com.sc.biap.ui.seesPrices()) "Turn on a size above to add its stock and price" else "Turn on a size above to add its stock",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = AtelierSpacing.Cozy)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)) {
                    enabledSizes.forEach { size ->
                        val inventory = sizes.first { it.size == size }
                        key(size) {
                            SizeStockPriceRow(
                                inventory = inventory,
                                canEditStock = true,
                                onEdit = { change ->
                                    val next = change(inventory)
                                    onUpdateSize(size, next.stock, next.price, true, false)
                                },
                                container = MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                        }
                    }
                }
            }
        }
    }

    sizeToRemove?.let { size ->
        RemoveSizeDialog(
            size = size,
            onConfirm = {
                onUpdateSize(size, 0, 0L, false, false)
                sizeToRemove = null
            },
            onDismiss = { sizeToRemove = null }
        )
    }

    if (showCustomSizeDialog) {
        CustomSizeDialog(
            availableSizes = availableSizes,
            onAdd = { normalizedSize ->
                onAddAvailableSize(normalizedSize)
                onUpdateSize(normalizedSize, 0, 0L, true, true)
                showCustomSizeDialog = false
            },
            onDismiss = { showCustomSizeDialog = false }
        )
    }
}

@Composable
internal fun SizeScaleChipRow(
    availableSizes: List<String>,
    sizes: List<SizeInventory>,
    onToggleSize: (size: String, enable: Boolean) -> Unit,
    onAddCustom: () -> Unit
) {
    val scrollState = rememberScrollState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalFadingEdges(scrollState)
            .horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
        verticalAlignment = Alignment.CenterVertically
    ) {
        availableSizes.forEach { size ->
            val isEnabled = sizes.any { it.size == size }
            FilterChip(
                selected = isEnabled,
                onClick = { onToggleSize(size, !isEnabled) },
                label = { Text(com.sc.biap.util.SizeUtils.label(size)) },
                leadingIcon = if (isEnabled) {
                    { Icon(Icons.Default.Done, contentDescription = null, modifier = Modifier.size(ChipIconSize)) }
                } else {
                    null
                }
            )
        }

        SmallAction("Custom", onClick = onAddCustom, icon = Icons.Default.Add)
    }
}

/**
 * One size's cell, stock and price, the same on the new-design form and the edit screen.
 *
 * Both fields keep their own text rather than binding straight to the model. Money is stored as
 * whole paise, but "1." is not yet a number, so the field holds exactly what was typed while only
 * the parsed value is pushed out.
 */
@Composable
internal fun SizeStockPriceRow(
    inventory: SizeInventory,
    canEditStock: Boolean,
    onEdit: ((SizeInventory) -> SizeInventory) -> Unit,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh
) {
    // One field per size, kept across edits so typing never resets the cursor.
    val stockField = remember(inventory.size) { TextFieldState(stockFieldText(inventory.stock)) }
    val priceField = remember(inventory.size) { TextFieldState(priceFieldText(inventory.price)) }
    // What this row last wrote. An incoming value equal to it is our own edit coming back a
    // frame late, and must not overwrite newer typing.
    val pushed = remember(inventory.size) { longArrayOf(inventory.stock.toLong(), inventory.price) }
    val edit by rememberUpdatedState(onEdit)

    // Outside changes (a reset, a batch) flow into the fields.
    LaunchedEffect(inventory.stock) {
        if (inventory.stock.toLong() != pushed[0] &&
            (stockField.text.toString().toIntOrNull() ?: 0) != inventory.stock
        ) {
            stockField.setTextAndPlaceCursorAtEnd(stockFieldText(inventory.stock))
        }
    }
    LaunchedEffect(inventory.price) {
        if (inventory.price != pushed[1] &&
            FileUtils.parsePriceToCents(priceField.text.toString()) != inventory.price
        ) {
            priceField.setTextAndPlaceCursorAtEnd(priceFieldText(inventory.price))
        }
    }
    // Typing flows out to the sizes being edited.
    LaunchedEffect(stockField) {
        snapshotFlow { stockField.text.toString() }.drop(1).collect { text ->
            val stock = text.toIntOrNull() ?: 0
            pushed[0] = stock.toLong()
            edit { it.copy(stock = stock) }
        }
    }
    LaunchedEffect(priceField) {
        snapshotFlow { priceField.text.toString() }.drop(1).collect { text ->
            val paise = FileUtils.parsePriceToCents(text)
            pushed[1] = paise
            edit { it.copy(price = paise) }
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = AtelierSpacing.Micro),
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
    ) {
        // The size keeps the catalogue's own cell, coded as it is everywhere else.
        DetailSizeCell(inventory)

        if (canEditStock) {
            AuthField(
                state = stockField,
                label = "Stock",
                modifier = Modifier.weight(1f).dropLeadingZerosOnLeave(stockField),
                inputTransformation = DropLeadingZeros.then(filterInput { InputFilters.digitsUpTo(it, MAX_STOCK_DIGITS) }),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                container = container
            )
        } else {
            Text(
                "${inventory.stock} in stock",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
        }

        // Staff add designs without prices; the Owner or Accountant prices them. An unpriced
        // size stays blank: a zero would read as a decision.
        if (com.sc.biap.ui.seesPrices()) {
            AuthField(
                state = priceField,
                label = "Price",
                prefix = "₹",
                modifier = Modifier.weight(1f).dropLeadingZerosOnLeave(priceField),
                inputTransformation = DropLeadingZeros.then(filterInput(InputFilters::price)),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                container = container
            )
        }
    }
}

/** Stock as its field shows it: blank when there is none, so typing 3 never makes "03". */
private fun stockFieldText(stock: Int): String = if (stock == 0) "" else stock.toString()

/** A stored price as its field shows it: blank when unpriced, never "1150.0". */
private fun priceFieldText(paise: Long): String = if (paise == 0L) "" else FileUtils.formatPrice(paise)
// #endregion

// #region 8. Attributes & Custom Fields

/** Attributes by garment plus the composer for a new one, the same on new and edit. */
@Composable
internal fun AttributesAndCustomFieldsCard(
    customFields: Map<String, String>,
    globalCustomFields: Set<String>,
    /** What has already been typed into this field elsewhere in the catalogue. */
    suggestionsFor: (field: String, typed: String) -> List<String>,
    onValueChange: (String, String) -> Unit,
    onRemoveField: (String) -> Unit,
    onAddField: (String, Boolean) -> Unit,
    onTogglePiece: (GarmentPiece, Boolean) -> Unit,
    /** Off when editing a saved design, which cannot add a field to every design. */
    offerEveryDesign: Boolean = true,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHighest
) {
    // null is "General". Tabs exist only for the pieces this design has.
    val scopes = GarmentPiece.entries.filter { it in GarmentPieces.present(customFields) } + null
    var chosenScope by rememberSaveable { mutableStateOf<GarmentPiece?>(GarmentPiece.TOP) }
    val scope = chosenScope.takeIf { it in scopes } ?: scopes.first()

    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
            GarmentPiecesRow(fields = customFields, onToggle = onTogglePiece)

            AttributeScopeTabs(
                titles = scopes.map { it?.tabLabel ?: "General" },
                selectedTab = scopes.indexOf(scope),
                onSelectTab = { chosenScope = scopes[it] }
            )

            val prefix = scope?.prefix.orEmpty()
            val filteredFields = customFields.filter { (key, _) ->
                // "General" is everything that belongs to no single garment.
                if (scope != null) key.startsWith(prefix) else GarmentPieces.isGeneral(key)
            }

            if (filteredFields.isEmpty()) {
                Text(
                    "No attributes here yet",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = AtelierSpacing.Cozy)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)) {
                    filteredFields.forEach { (key, value) ->
                        key(key) {
                            AttributeFieldRow(
                                label = key.removePrefix(prefix),
                                value = value,
                                isGlobal = globalCustomFields.contains(key),
                                isRemovable = !DefaultAttributeFields.contains(key),
                                suggestions = suggestionsFor(key, value),
                                onValueChange = { onValueChange(key, it) },
                                onRemove = { onRemoveField(key) },
                                container = container
                            )
                        }
                    }
                }
            }

            HorizontalDivider()

            CustomFieldComposer(onAddField = onAddField, offerEveryDesign = offerEveryDesign, container = container)
        }
    }
}

@Composable
private fun AttributeScopeTabs(
    titles: List<String>,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit
) {
    PrimaryScrollableTabRow(
        selectedTabIndex = selectedTab,
        edgePadding = AtelierSpacing.None,
        indicator = {},
        divider = {}
    ) {
        titles.forEachIndexed { index, title ->
            val isSelected = selectedTab == index
            Tab(
                selected = isSelected,
                onClick = { onSelectTab(index) },
                text = {
                    Text(
                        text = title,
                        maxLines = 1,
                        style = if (isSelected) {
                            MaterialTheme.typography.labelLargeEmphasized
                        } else {
                            MaterialTheme.typography.labelLarge
                        },
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                },
                modifier = Modifier
                    .padding(horizontal = AtelierSpacing.Micro, vertical = AtelierSpacing.Micro)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                    )
            )
        }
    }
}

@Composable
private fun AttributeFieldRow(
    label: String,
    value: String,
    isGlobal: Boolean,
    isRemovable: Boolean,
    suggestions: List<String>,
    onValueChange: (String) -> Unit,
    onRemove: () -> Unit,
    container: Color
) {
    // Offered only while the field has the cursor. Shown always, they would be five rows of
    // buttons between the owner and the next field.
    var focused by remember { mutableStateOf(false) }
    val field = remember { TextFieldState(value) }
    val pushed = remember { arrayOf(value) }
    val push by rememberUpdatedState(onValueChange)
    // A value that changed elsewhere (the edit screen loading the saved design) flows in.
    LaunchedEffect(value) {
        if (value != pushed[0] && value != field.text.toString()) field.setTextAndPlaceCursorAtEnd(value)
    }
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.drop(1).collect {
            pushed[0] = it
            push(it)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
        ) {
            AuthField(
                state = field,
                label = if (isGlobal) "$label (every design)" else label,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { focused = it.hasFocus },
                inputTransformation = InputTransformation.maxLengthReject(MAX_FIELD_VALUE_LENGTH),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                maxLines = MAX_FIELD_LINES,
                container = container
            )

            if (isRemovable) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Default.Clear, contentDescription = "Remove $label")
                }
            }
        }

        if (focused && suggestions.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
            ) {
                suggestions.forEach { suggestion ->
                    SmallAction(suggestion, onClick = { field.setTextAndPlaceCursorAtEnd(suggestion) })
                }
            }
        }
    }
}

/** Composes a new attribute: name, which garment it belongs to, and whether it is global. */
@Composable
private fun CustomFieldComposer(
    onAddField: (String, Boolean) -> Unit,
    offerEveryDesign: Boolean,
    container: Color
) {
    val name = rememberTextFieldState()
    var isGlobalToggle by rememberSaveable { mutableStateOf(false) }
    var selectedScopeIndex by rememberSaveable { mutableIntStateOf(0) }

    Text(
        "Add a custom field",
        style = MaterialTheme.typography.titleMediumEmphasized,
        modifier = Modifier.semantics { heading() }
    )

    AuthField(
        state = name,
        label = "Field name",
        inputTransformation = InputTransformation.maxLengthReject(MAX_FIELD_NAME_LENGTH),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        supportingText = "For example, sleeve style or lining",
        container = container
    )

    Text(
        "Add it to",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    ChoiceList(
        options = ScopeLabels,
        selected = ScopeLabels[selectedScopeIndex],
        onSelect = { selectedScopeIndex = ScopeLabels.indexOf(it) },
        container = container
    )

    if (offerEveryDesign) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = isGlobalToggle, role = Role.Switch, onValueChange = { isGlobalToggle = it }),
            horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Base)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Use on every design", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Adds this field to every design, new and old",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = isGlobalToggle, onCheckedChange = null)
        }
    }

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        FilledTonalButton(
            onClick = {
                val typed = name.text.toString().trim()
                if (typed.isNotEmpty()) {
                    onAddField(scopePrefix(selectedScopeIndex) + typed, isGlobalToggle)
                    name.clearText()
                    isGlobalToggle = false
                }
            },
            shapes = ButtonDefaults.shapes()
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(AtelierSpacing.Compact))
            Text("Add field")
        }
    }
}
// #endregion

// #region 9. Dialogs

@Composable
internal fun DiscardChangesDialog(
    onDiscard: () -> Unit,
    onKeepEditing: () -> Unit,
    title: String = "Discard design?"
) {
    DangerDialog(
        title = title,
        body = "What you have typed and changed here is lost",
        verb = "Discard",
        onDismiss = onKeepEditing,
        onConfirm = onDiscard,
        dismissLabel = "Keep editing"
    )
}

/** Gallery or camera, asked the same way on new and edit. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PhotoSourceSheet(
    onDismiss: () -> Unit,
    onPickFromGallery: () -> Unit,
    onTakePhoto: () -> Unit
) {
    val rows = listOf(
        Triple("Choose from gallery", Icons.Default.PhotoLibrary, onPickFromGallery),
        Triple("Take a photo", Icons.Default.PhotoCamera, onTakePhoto)
    )
    AtelierSheet(onDismiss) {
        Text(
            "Add a photo",
            style = MaterialTheme.typography.headlineSmallEmphasized,
            modifier = Modifier.semantics { heading() }
        )
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            rows.forEachIndexed { index, (label, icon, action) ->
                SegmentedListItem(
                    onClick = action,
                    shapes = ListItemDefaults.segmentedShapes(index, rows.size),
                    colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                    leadingContent = { Icon(icon, contentDescription = null) }
                ) { Text(label, style = MaterialTheme.typography.titleMediumEmphasized) }
            }
        }
    }
}

/** Asked only when the size has stock or a price typed (owner's choice). */
@Composable
internal fun RemoveSizeDialog(
    size: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    DangerDialog(
        title = "Remove size ${com.sc.biap.util.SizeUtils.label(size)}?",
        body = "The stock and price typed for this size are cleared",
        verb = "Remove",
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}

@Composable
internal fun CustomSizeDialog(
    availableSizes: List<String>,
    onAdd: (normalizedSize: String) -> Unit,
    onDismiss: () -> Unit
) {
    val field = rememberTextFieldState()

    // Sizes are matched case-insensitively, and "2XL" is the same size as "XXL".
    val typed = field.text.toString()
    val normalizedInput = com.sc.biap.util.SizeUtils.stored(typed)
    val sizeExists = normalizedInput.isNotEmpty() && availableSizes.contains(normalizedInput)
    val canAdd = typed.isNotBlank() && !sizeExists
    val add = { if (canAdd) onAdd(normalizedInput) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add custom size") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                AuthField(
                    state = field,
                    label = "Size label",
                    isError = sizeExists,
                    inputTransformation = InputTransformation.maxLengthReject(MAX_SIZE_LABEL_LENGTH),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    onKeyboardAction = { add() },
                    supportingText = "For example 3XL, 6XL or 42",
                    container = MaterialTheme.colorScheme.surfaceContainerHighest
                )
                if (sizeExists) AuthErrorLine("This size is already in the list. Turn it on in the row of sizes")
            }
        },
        confirmButton = {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = add, enabled = canAdd) { Text("Add") }
        },
        dismissButton = {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) { Text("Cancel") }
        }
    )
}
// #endregion

// #region 10. Helper Utilities

/** [this] with [key] put back where it was, so Undo does not move a field to the end. */
internal fun Map<String, String>.withFieldAt(key: String, value: String, index: Int): Map<String, String> {
    val entries = entries.map { it.key to it.value }.toMutableList()
    entries.add(index.coerceIn(0, entries.size), key to value)
    return entries.toMap()
}

/** Every card on this form shares one silhouette; defined once so they cannot drift apart. */
@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    // Was a Card. FormSection is the container now, so a second one here would be a card
    // inside a card - the exact doubling the redesign set out to remove.
    content()
}
// #endregion
