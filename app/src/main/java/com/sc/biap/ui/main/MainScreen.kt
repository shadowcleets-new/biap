package com.sc.biap.ui.main

import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.outlined.Handyman
import androidx.compose.material.icons.filled.Handyman
import com.sc.biap.WorkManagement
import com.sc.biap.KarigarActivities
import com.sc.biap.ui.hub.BusinessHubScreen
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.sc.biap.util.CataloguePdf
import com.sc.biap.util.DesignShare
import com.sc.biap.util.QrLabels
import com.sc.biap.reminders.WeeklyReminder
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.focusRequester
import com.sc.biap.data.AccessLevel
import com.sc.biap.data.AccessLevelStore
import com.sc.biap.data.SyncStatus
import com.sc.biap.security.AppLock
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.sc.biap.AddDesign
import com.sc.biap.BusinessHub
import com.sc.biap.DesignDetail
import com.sc.biap.AccessManagement
import com.sc.biap.NewOrder
import com.sc.biap.Profile
import com.sc.biap.Settings
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.bodySmallStrong
import com.sc.biap.theme.titleMediumStrong
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import com.sc.biap.ui.ProfileAvatar
import com.sc.biap.ui.orders.OrdersEmptyState
import com.sc.biap.ui.orders.OrdersList
import com.sc.biap.ui.rememberPerformanceProfile
import com.sc.biap.ui.PerformanceProfile

/**
 * The bottom navigation bar. Two destinations, filled icon when selected.
 *
 * Filled-when-selected, outlined otherwise, is Material's own convention for this component
 * and does the work a colour change alone would not: the selection is legible at a glance and
 * without relying on colour, which matters on the AMOLED theme where the indicator has very
 * little background left to contrast against.
 */
@Composable
private fun MainNavigationBar(selected: MainTab, onSelect: (MainTab) -> Unit) {
    // THE BAR FLOATS OVER THE CATALOGUE RATHER THAN CARVING A STRIP OUT OF IT.
    //
    // An opaque bar costs a band of screen permanently, on a list whose whole job is to show
    // as many designs at once as it can. Transparent, the designs run to the bottom edge and
    // scroll out underneath it.
    //
    // The gradient is what makes that readable. A label sitting directly on a scrolling
    // photograph is unreadable at exactly the wrong moments, so the content fades into the
    // surface colour as it passes behind: solid where the labels are, nothing at the top
    // edge, so there is no visible line across the screen either.
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier.background(
            Brush.verticalGradient(
                // Clear at the top so there is no line across the screen, and fully solid by
                // the time the labels start. The first attempt faded to 93% and a design
                // card read straight through the words - which looks like a bug, not like
                // space. The fade has to finish ABOVE the text, not behind it.
                0f to Color.Transparent,
                0.30f to scheme.surface.copy(alpha = 0.75f),
                0.52f to scheme.surface,
                1f to scheme.surface,
            )
        )
    ) {
    NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp) {
        NavigationBarItem(
            selected = selected == MainTab.INVENTORY,
            onClick = { onSelect(MainTab.INVENTORY) },
            icon = {
                Icon(
                    if (selected == MainTab.INVENTORY) Icons.Filled.Inventory2
                    else Icons.Outlined.Inventory2,
                    contentDescription = null,
                )
            },
            label = { Text("Inventory") },
        )
        NavigationBarItem(
            selected = selected == MainTab.ORDERS,
            onClick = { onSelect(MainTab.ORDERS) },
            icon = {
                Icon(
                    if (selected == MainTab.ORDERS) Icons.AutoMirrored.Filled.ReceiptLong
                    else Icons.AutoMirrored.Outlined.ReceiptLong,
                    contentDescription = null,
                )
            },
            label = { Text("Orders") },
        )
        // The karigars and the work out with them, a tab rather than a menu item: hidden in
        // the account menu it went unused (no batch or work item had ever been recorded).
        NavigationBarItem(
            selected = selected == MainTab.WORKSHOP,
            onClick = { onSelect(MainTab.WORKSHOP) },
            icon = {
                Icon(
                    if (selected == MainTab.WORKSHOP) Icons.Filled.Handyman else Icons.Outlined.Handyman,
                    contentDescription = null,
                )
            },
            label = { Text("Workshop") },
        )
    }
    }
}

@Composable
fun defaultMainScreenViewModel(): MainScreenViewModel {
    val context = LocalContext.current.applicationContext
    return viewModel { MainScreenViewModel(DefaultDataRepository.getInstance(context)) }
}

// Component metrics: intrinsic sizes, deliberately off the AtelierSpacing scale, which
// governs layout rhythm rather than component size.
private val SyncSpinnerSmall = 20.dp
private val SyncSpinnerLarge = 28.dp
private val SyncSpinnerStroke = 2.dp

/**
 * The two halves of the same ledger: what came in, and what went out.
 *
 * A navigation bar rather than tabs at the top, per the Material guidance: these are two
 * top-level destinations, not two views of one thing, and the bar keeps both reachable with
 * a thumb on a phone held one-handed. Two destinations is at the low end of the three-to-five
 * the guidance suggests - a third would need to be a real destination rather than one
 * invented to fill the bar.
 */
private enum class MainTab(val title: String) {
    INVENTORY("Portfolio"),
    ORDERS("Orders"),
    WORKSHOP("Workshop"),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MainScreen(
    onItemClick: (NavKey) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MainScreenViewModel = defaultMainScreenViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()

    val authManager = viewModel.authManager
    // Drive grant (may be null while the user is perfectly well signed in).
    val currentUser by authManager.currentUser.collectAsStateWithLifecycle()
    // App identity, shown when there is no Google account to describe the user.
    val appIdentityLabel = remember {
        com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
            ?.let { it.phoneNumber ?: it.email ?: it.displayName }
    }
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val syncStatus by viewModel.syncStatus.collectAsStateWithLifecycle()

    // Drives whether the access-management entry is offered at all. Hiding it is a
    // courtesy, not the control: firestore.rules refuses the writes regardless.
    val member by com.sc.biap.data.company.Membership.state.collectAsStateWithLifecycle()
    val myAccessLevel = (member as? com.sc.biap.data.company.MemberState.Member)?.role ?: AccessLevel.DEFAULT

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // Sync stopped for want of the passphrase that unwraps the sync key. Handled with a
    // dialog rather than a snackbar because it is a question, not a notification.
    var passphrasePrompt by remember { mutableStateOf<SyncStatus.PassphraseRequired?>(null) }

    LaunchedEffect(syncStatus) {
        when (val status = syncStatus) {
            is SyncStatus.PassphraseRequired -> {
                passphrasePrompt = status
                viewModel.resetSyncStatus()
            }
            is SyncStatus.Success -> {
                snackbarHostState.showSnackbar(status.message)
                viewModel.resetSyncStatus()
            }
            is SyncStatus.Error -> {
                val result = snackbarHostState.showSnackbar(
                    message = status.message,
                    actionLabel = "Retry",
                    duration = SnackbarDuration.Long
                )
                if (result == SnackbarResult.ActionPerformed) {
                    viewModel.syncWithGoogleDrive()
                }
                viewModel.resetSyncStatus()
            }
            else -> {}
        }
    }

    // Credential Manager draws its account sheet over an Activity, so not the app context.
    val activityContext = LocalContext.current

    // Google's Drive consent screen, from "Connect Drive" or a later re-approval (BUG-14).
    val driveConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        AppLock.endTrustedFlow()
        authManager.clearPendingAuthIntent()
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            viewModel.syncWithGoogleDrive()
        } else {
            scope.launch { snackbarHostState.showSnackbar("Drive access was not approved") }
        }
    }

    fun launchDriveConsent(intent: android.app.PendingIntent) {
        driveConsentLauncher.launch(IntentSenderRequest.Builder(intent.intentSender).build())
    }

    fun connectDrive() {
        scope.launch {
            AppLock.beginTrustedFlow()
            try {
                authManager.signInWithGoogle(activityContext)
                val pending = authManager.authorize()?.takeIf { it.hasResolution() }?.pendingIntent
                if (pending != null) {
                    launchDriveConsent(pending)   // the launcher ends the trusted flow
                    return@launch
                }
                viewModel.syncWithGoogleDrive()
            } catch (e: GetCredentialCancellationException) {
                snackbarHostState.showSnackbar("Google Sign-In cancelled")
            } catch (e: com.sc.biap.util.NoGoogleAccountException) {
                snackbarHostState.showSnackbar(e.message.orEmpty())
            } catch (e: Exception) {
                android.util.Log.w("MainScreen", "Connect Drive failed", e)
                snackbarHostState.showSnackbar("Google Sign-In failed: ${e.localizedMessage ?: "Unknown error"}")
            }
            AppLock.endTrustedFlow()
        }
    }

    // Google's scanner draws its own camera screen, so BIAP needs no camera permission here.
    fun scanLabel() {
        val scanner = GmsBarcodeScanning.getClient(
            activityContext,
            GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
        )
        AppLock.beginTrustedFlow()
        scanner.startScan()
            .addOnCompleteListener { AppLock.endTrustedFlow() }
            .addOnSuccessListener { code ->
                val hit = QrLabels.parse(code.rawValue.orEmpty())
                if (hit == null) {
                    scope.launch { snackbarHostState.showSnackbar("That is not a BIAP label") }
                } else {
                    onItemClick(DesignDetail(hit.first, openSize = hit.second))
                }
            }
            .addOnFailureListener {
                scope.launch { snackbarHostState.showSnackbar("Scanner is not ready yet. Try again in a minute.") }
            }
    }

    // The weekly stock reminder is on by default, so ask once for permission to show it.
    // Asked a single time ever: refusing is an answer, and Settings can switch it back on.
    val askNotifications = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}
    LaunchedEffect(Unit) {
        val prefs = activityContext.getSharedPreferences("biap_reminders", android.content.Context.MODE_PRIVATE)
        if (android.os.Build.VERSION.SDK_INT >= 33 && WeeklyReminder.isOn(activityContext) &&
            !prefs.getBoolean("asked_notifications", false)
        ) {
            prefs.edit().putBoolean("asked_notifications", true).apply()
            askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val catalogueListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val catalogueAtTop by remember {
        derivedStateOf { catalogueListState.firstVisibleItemIndex == 0 }
    }

    // Long-pressed size: design id and size. The count shown is read live from the data,
    // so each -1 / +1 is visible the moment it is saved.
    var nudging by remember { mutableStateOf<Pair<String, String>?>(null) }
    nudging?.let { (designId, size) ->
        val design = (state as? MainScreenUiState.Success)?.data?.designs?.firstOrNull { it.id == designId }
        val inventory = design?.sizeInventories?.firstOrNull { it.size == size }
        if (design == null || inventory == null) {
            nudging = null
        } else {
            StockNudgeDialog(
                designName = design.name,
                size = size,
                stock = inventory.stock,
                onNudge = { delta ->
                    scope.launch {
                        viewModel.nudgeStock(designId, size, delta)?.let { snackbarHostState.showSnackbar(it) }
                    }
                },
                onDismiss = { nudging = null },
            )
        }
    }

    var exportingCatalogue by remember { mutableStateOf(false) }
    if (exportingCatalogue) {
        val all = (state as? MainScreenUiState.Success)?.data?.designs.orEmpty()
        val inStock = remember(all) { CataloguePdf.designsFor(all) }
        if (inStock.isEmpty()) {
            LaunchedEffect(Unit) {
                exportingCatalogue = false
                snackbarHostState.showSnackbar("No designs in stock to put in a catalogue")
            }
        } else {
            CatalogueExportSheet(
                designs = inStock,
                onDismiss = { exportingCatalogue = false },
                onShare = { options, designs ->
                    exportingCatalogue = false
                    scope.launch {
                        // Photos may need fetching from Drive, so say something is happening.
                        val note = launch { snackbarHostState.showSnackbar("Preparing catalogue of ${designs.size} designs…") }
                        val pdf = CataloguePdf.build(activityContext, designs, options)
                        note.cancel()
                        DesignShare.share(activityContext, pdf, "application/pdf", title = "Share catalogue")
                    }
                },
            )
        }
    }

    passphrasePrompt?.let { prompt ->
        SyncPassphraseDialog(
            isNewPassphrase = prompt.isNewPassphrase,
            onConfirm = { entered ->
                passphrasePrompt = null
                viewModel.setSyncPassphrase(entered)
            },
            onDismiss = { passphrasePrompt = null }
        )
    }

    val pullState = rememberPullToRefreshState()
    val lastSyncAt by viewModel.lastSyncAt.collectAsStateWithLifecycle()

    // The device's own 12/24-hour setting. Read here rather than inside the formatter so
    // the formatter stays a pure function with a test.
    val use24Hour = android.text.format.DateFormat.is24HourFormat(LocalContext.current)

    /**
     * "48 DESIGNS · SYNCED AT 7:45 PM".
     *
     * Three things this deliberately gets right, having got all three wrong first time:
     *
     *  - The count is the WHOLE catalogue, not the filtered view. A number that drops when
     *    you tap a filter is indistinguishable from designs disappearing.
     *  - The time is a real sync completion, not the newest design's edit time. The old
     *    version read "UPDATED 19:08" off the last edit, so it sat frozen while syncs
     *    succeeded behind it - a header reporting success it never actually observed.
     *  - NOT SYNCED YET now means never, not "not since this launch". The time is persisted
     *    (see DataRepository), so a cold start no longer denies a sync that did happen.
     *
     * [syncStamp] carries the rest: a clock time only while it still identifies a moment on
     * its own, and an age or a date once it does not.
     */
    val piecesWithKarigars by viewModel.piecesWithKarigars.collectAsStateWithLifecycle()
    val photosNotBackedUp by viewModel.photosNotBackedUp.collectAsStateWithLifecycle()

    val catalogueStatusLine: (MainScreenUiState, Boolean, Long) -> String = { s, syncing, syncedAt ->
        if (syncing) {
            "SYNCING…"
        } else {
            when (s) {
                MainScreenUiState.Loading -> "LOADING…"
                is MainScreenUiState.Error -> "COULD NOT LOAD"
                is MainScreenUiState.Success -> {
                    val total = s.totalCount
                    if (total == 0) {
                        "NO DESIGNS YET"
                    } else {
                        val designs = if (total == 1) "1 DESIGN" else "$total DESIGNS"
                        // Said as WITH KARIGARS rather than OUT, because the Orders tab one thumb away
                        // already says OUT and means something else entirely - pieces that left in an
                        // order. Two counts both called "out" on adjacent screens would be worse than
                        // showing neither.
                        val withKarigars =
                            if (piecesWithKarigars > 0) " · $piecesWithKarigars WITH KARIGARS" else ""
                        // A photo not yet in Drive outranks the sync time: it is the one thing
                        // here that can still be lost.
                        val tail = when (photosNotBackedUp) {
                            0 -> syncStamp(syncedAt, System.currentTimeMillis(), use24Hour)
                            1 -> "1 PHOTO NOT BACKED UP"
                            else -> "$photosNotBackedUp PHOTOS NOT BACKED UP"
                        }
                        "$designs$withKarigars · $tail"
                    }
                }
            }
        }
    }
    val orders by viewModel.orders.collectAsStateWithLifecycle()
    val designsById by viewModel.designsById.collectAsStateWithLifecycle()

    /**
     * "12 ORDERS · 47 PIECES OUT".
     *
     * Counts pieces rather than rupees, because the question this tab answers is what left
     * the workshop. Money is on each order where it belongs to one order.
     */
    val ordersStatusLine: (List<com.sc.biap.data.Order>) -> String = { list ->
        val pieces = list.sumOf { it.pieces }
        when {
            list.isEmpty() -> "NO ORDERS YET"
            else -> "${list.size} ${if (list.size == 1) "ORDER" else "ORDERS"} · " +
                "$pieces ${if (pieces == 1) "PIECE" else "PIECES"} OUT"
        }
    }

    var tab by rememberSaveable { mutableStateOf(MainTab.INVENTORY) }

    // A widget, app-icon shortcut or quick action asked for a task. Acted on once the
    // catalogue has loaded and the app is unlocked, so nothing opens behind the fingerprint.
    val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val launchLink by com.sc.biap.reminders.LaunchLink.pending.collectAsStateWithLifecycle()
    val locked by AppLock.isLocked.collectAsStateWithLifecycle()
    LaunchedEffect(launchLink, locked, state is MainScreenUiState.Success) {
        val link = launchLink ?: return@LaunchedEffect
        val loaded = state as? MainScreenUiState.Success ?: return@LaunchedEffect
        if (locked) return@LaunchedEffect
        com.sc.biap.reminders.LaunchLink.pending.value = null
        when (link.host) {
            "design" -> link.lastPathSegment
                ?.takeIf { id -> loaded.data.designs.any { it.id == id } }
                ?.let { onItemClick(DesignDetail(it)) }
            else -> when (link.lastPathSegment) {
                "attention" -> { tab = MainTab.INVENTORY; viewModel.showAttention() }
                "scan" -> scanLabel()
                // "add" and "order" are opened by MainNavigation, from whatever screen is showing.
                "search" -> {
                    tab = MainTab.INVENTORY
                    // The field is composed with the tab, and the window only takes the
                    // keyboard once the app is fully in front, so ask after a beat.
                    kotlinx.coroutines.delay(600)
                    runCatching { searchFocus.requestFocus() }
                    keyboard?.show()
                }
            }
        }
    }
    var showMenu by remember { mutableStateOf(false) }
    var showMergePrompt by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    val profile = rememberPerformanceProfile()

    // BUG-14: surface Google's interactive re-approval instead of silently retrying forever.
    val pendingAuthIntent by authManager.pendingAuthIntent.collectAsStateWithLifecycle()
    LaunchedEffect(pendingAuthIntent) {
        val intent = pendingAuthIntent
        if (intent != null) {
            val result = snackbarHostState.showSnackbar(
                message = "Google Drive needs re-approval to back up your data.",
                actionLabel = "Approve",
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) {
                AppLock.beginTrustedFlow()
                launchDriveConsent(intent)
            }
        }
    }

    LaunchedEffect(currentUser) {
        if (currentUser != null) {
            if (viewModel.hasGuestData()) {
                showMergePrompt = true
            }
        }
    }

    if (showMergePrompt) {
        AlertDialog(
            onDismissRequest = { showMergePrompt = false },
            title = {
                Text(
                    "Import Offline Designs?",
                    style = MaterialTheme.typography.titleMediumStrong
                )
            },
            text = {
                Text(
                    "We found designs created in your offline guest workspace. Would you like to import them into your Google Account portfolio? This makes them available for cloud backup and syncing across other devices.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showMergePrompt = false
                        scope.launch {
                            val success = viewModel.mergeGuestData()
                            if (success) {
                                snackbarHostState.showSnackbar("Offline designs successfully imported!")
                                viewModel.syncWithGoogleDrive()
                            } else {
                                snackbarHostState.showSnackbar("Failed to import offline designs.")
                            }
                        }
                    },
                    shapes = ButtonDefaults.shapes(shape = AtelierShapes.CornerMedium),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text("Import & Sync")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showMergePrompt = false
                        showDiscardConfirm = true
                    },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text("Discard guest data")
                }
            },
            shape = AtelierShapes.CornerLarge,
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        )
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text("Delete offline designs?", style = MaterialTheme.typography.titleMediumStrong) },
            text = { Text("This permanently deletes the designs created in the offline guest workspace. This cannot be undone.", style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirm = false
                        scope.launch {
                            val cleared = viewModel.discardGuestData()
                            snackbarHostState.showSnackbar(
                                if (cleared) "Offline guest data deleted." else "Could not delete offline guest data."
                            )
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDiscardConfirm = false },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text("Keep")
                }
            },
            shape = AtelierShapes.CornerLarge,
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            CatalogueHeader(
                title = tab.title,
                statusLine = when (tab) {
                    MainTab.INVENTORY -> catalogueStatusLine(state, isSyncing, lastSyncAt)
                    MainTab.ORDERS -> if (state is MainScreenUiState.Loading) "LOADING…" else ordersStatusLine(orders)
                    MainTab.WORKSHOP -> if (piecesWithKarigars > 0) "$piecesWithKarigars PIECES WITH KARIGARS" else "NOTHING OUT WITH KARIGARS"
                },
                modifier = Modifier.windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                ),
                actions = {
                    if (currentUser != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
                        ) {
                            // Sharing the catalogue is something you do FROM the catalogue, so it
                            // sits on it rather than in the account menu.
                            if (tab == MainTab.INVENTORY) {
                                CircleAction(onClick = { exportingCatalogue = true }) {
                                    Icon(Icons.Default.PictureAsPdf, contentDescription = "Share catalogue PDF")
                                }
                            }
                            // Syncing is a STATE of this button, not a separate spinner that
                            // replaces it - so the control never disappears out from under a
                            // finger already reaching for it.
                            CircleAction(
                                onClick = { if (!isSyncing) viewModel.syncWithGoogleDrive() },
                                container = if (isSyncing) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ) {
                                if (isSyncing) {
                                    if (profile == PerformanceProfile.LOW_POWER) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(SyncSpinnerSmall),
                                            strokeWidth = SyncSpinnerStroke,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    } else {
                                        LoadingIndicator(
                                            modifier = Modifier.size(SyncSpinnerLarge),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                } else {
                                    Icon(Icons.Default.Sync, contentDescription = "Sync now")
                                }
                            }
                            Box {
                                // Sized to HeaderActionSize, matching the sync button beside
                                // it. Not wrapped in an IconButton: that adds its own padding
                                // and shrinks the avatar back inside the touch target, which
                                // is what made it look undersized in the first place.
                                ProfileAvatar(
                                    photoUrl = currentUser?.photoUrl,
                                    size = HeaderActionSize,
                                    tint = LocalContentColor.current,
                                    // Clipped before clickable so the ripple is a circle
                                    // rather than a square behind a round avatar.
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { showMenu = true },
                                )
                                AccountMenu(
                                    expanded = showMenu,
                                    onDismiss = { showMenu = false },
                                    accountLabel = currentUser?.email
                                        ?: appIdentityLabel
                                        ?: "Signed in",
                                    isSyncing = isSyncing,
                                    canManageAccess = myAccessLevel.canManageAccess,
                                    onSync = {
                                        showMenu = false
                                        viewModel.syncWithGoogleDrive()
                                    },
                                    onBusinessHub = {
                                        showMenu = false
                                        onItemClick(BusinessHub)
                                    },
                                    onProfile = {
                                        showMenu = false
                                        onItemClick(Profile)
                                    },
                                    onTeamAccess = {
                                        showMenu = false
                                        onItemClick(AccessManagement)
                                    },
                                    onSettings = {
                                        showMenu = false
                                        onItemClick(Settings)
                                    },
                                    onSignOut = {
                                        showMenu = false
                                        viewModel.signOut {}
                                    },
                                    onCataloguePdf = {
                                        showMenu = false
                                        exportingCatalogue = true
                                    },
                                )
                            }
                        }
                    } else {
                        // Drive is not connected. That says nothing about whether the user is
                        // signed IN - a phone or email identity is perfectly valid here - so the
                        // account menu (and Sign Out with it) has to be reachable in this branch
                        // too, not only once a Google account exists.
                        Button(
                            shapes = ButtonDefaults.shapes(shape = CircleShape),
                            onClick = { connectDrive() },

                            contentPadding = PaddingValues(horizontal = AtelierSpacing.Cozy, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cloud,
                                contentDescription = "Connect Drive",
                                modifier = Modifier.size(AtelierSpacing.Base)
                            )
                            Spacer(Modifier.width(AtelierSpacing.Micro))
                            Text("Connect Drive", style = MaterialTheme.typography.bodySmallStrong)
                        }
                        Box {
                            IconButton(onClick = { showMenu = true }) {
                                Icon(
                                    Icons.Default.AccountCircle,
                                    contentDescription = "Account",
                                    modifier = Modifier.size(AtelierSpacing.Double)
                                )
                            }
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Signed in as:\n${appIdentityLabel ?: "Unknown"}") },
                                    onClick = {},
                                    enabled = false
                                )
                                DropdownMenuItem(
                                    text = { Text("Profile") },
                                    onClick = {
                                        showMenu = false
                                        onItemClick(Profile)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Business Hub") },
                                    onClick = {
                                        showMenu = false
                                        onItemClick(BusinessHub)
                                    }
                                )
                                if (myAccessLevel.canManageAccess) {
                                    DropdownMenuItem(
                                        text = { Text("Team Access") },
                                        onClick = {
                                            showMenu = false
                                            onItemClick(AccessManagement)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Settings") },
                                    onClick = {
                                        showMenu = false
                                        onItemClick(Settings)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Sign out") },
                                    onClick = {
                                        showMenu = false
                                        viewModel.signOut {}
                                    }
                                )
                            }
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (tab == MainTab.WORKSHOP) return@Scaffold
            // Extended and labelled, in the saturated primary role. A bare "+" is a guess;
            // each tab has one obvious thing to add and can afford to say which.
            // Shrinks to a round "+" once the catalogue is scrolled, so it stops sitting over
            // every row's sizes; back at the top it says what it adds again.
            val label = if (tab == MainTab.INVENTORY) "Add design" else "New order"
            ExtendedFloatingActionButton(
                onClick = {
                    onItemClick(if (tab == MainTab.INVENTORY) AddDesign else NewOrder())
                },
                expanded = tab != MainTab.INVENTORY || catalogueAtTop,
                icon = { Icon(Icons.Default.Add, contentDescription = label) },
                text = { Text(label, style = MaterialTheme.typography.titleMedium) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier.height(64.dp),
            )
        },
        bottomBar = { MainNavigationBar(selected = tab, onSelect = { tab = it }) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        modifier = modifier
    ) { paddingValues ->
        val layoutDirection = LocalLayoutDirection.current
        when (state) {
            MainScreenUiState.Loading -> {
                Box(
                    modifier = Modifier.padding(paddingValues).fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    LoadingIndicator()
                }
            }
            is MainScreenUiState.Success -> {
                val success = state as MainScreenUiState.Success
                val data = success.data

                // Pull to refresh AND the toolbar button, not one or the other. Pull is the
                // gesture people reach for; the button is the only way to sync a catalogue
                // that is empty and therefore has nothing to pull.
                PullToRefreshBox(
                    isRefreshing = isSyncing,
                    onRefresh = { viewModel.syncWithGoogleDrive() },
                    state = pullState,
                    modifier = Modifier
                        // Top and horizontal safe areas only. Reserving the bottom too would put
                        // the opaque strip straight back above the nav bar, undoing 20584ce.
                        .padding(
                            top = paddingValues.calculateTopPadding(),
                            start = paddingValues.calculateStartPadding(layoutDirection),
                            end = paddingValues.calculateEndPadding(layoutDirection),
                        )
                        .fillMaxSize(),
                    indicator = {
                        // The Expressive indicator, which morphs through a sequence of shapes,
                        // rather than the legacy circular spinner.
                        PullToRefreshDefaults.LoadingIndicator(
                            state = pullState,
                            isRefreshing = isSyncing,
                            modifier = Modifier.align(Alignment.TopCenter),
                        )
                    }
                ) {
                    when (tab) {
                        MainTab.INVENTORY -> Column(modifier = Modifier.fillMaxSize()) {
                            CatalogueSearchField(
                                state = viewModel.searchField,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                                fieldModifier = Modifier.focusRequester(searchFocus),
                                onScan = { scanLabel() },
                            )

                            CatalogueMatchCount(
                                count = data.designs.size,
                                totalCount = success.totalCount,
                                query = searchQuery,
                                filters = success.filters,
                            )

                            if (data.designs.isEmpty()) {
                                CatalogueEmptyState(
                                    query = searchQuery,
                                    filters = success.filters,
                                    onAddDesign = { onItemClick(AddDesign) },
                                    onClearFilters = { viewModel.clearFilters() },
                                    onClearSearch = { viewModel.updateSearchQuery("") },
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(bottom = paddingValues.calculateBottomPadding())
                                        .consumeWindowInsets(
                                            PaddingValues(bottom = paddingValues.calculateBottomPadding())
                                        )
                                        .imePadding(),
                                )
                            } else {
                                CatalogueList(
                                    listState = catalogueListState,
                                    bottomClearance =
                                        paddingValues.calculateBottomPadding() + 96.dp,
                                    designs = data.designs,
                                    onOpenDesign = { onItemClick(DesignDetail(it.id)) },
                                    onOpenSize = { design, size ->
                                        onItemClick(DesignDetail(design.id, focusSize = size.size))
                                    },
                                    onNudgeSize = { design, size -> nudging = design.id to size.size },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        AttentionBand(
                                            summary = success.summary,
                                            isActive = success.filters.attentionOnly,
                                            onClick = { viewModel.toggleAttentionFilter() },
                                        )
                                        CatalogueFilterRow(
                                            filters = success.filters,
                                            categories = success.categories,
                                            archivedCount = success.archivedCount,
                                            onToggleAttention = { viewModel.toggleAttentionFilter() },
                                            onToggleArchived = { viewModel.toggleArchivedFilter() },
                                            onSelectCategory = { viewModel.selectCategory(it) },
                                            modifier = Modifier.padding(horizontal = 0.dp),
                                        )
                                    }
                                }
                            }
                        }

                        MainTab.WORKSHOP -> BusinessHubScreen(
                            onBack = null,
                            onKarigarsAndActivities = { onItemClick(KarigarActivities) },
                            onWorkManagement = { onItemClick(WorkManagement) },
                            onSettings = { onItemClick(com.sc.biap.HubSettings) },
                            modifier = Modifier.padding(bottom = paddingValues.calculateBottomPadding()),
                        )
                        MainTab.ORDERS -> if (orders.isEmpty()) {
                            OrdersEmptyState(
                                // Reads the whole catalogue, not the filtered view: whether
                                // there is anything to order has nothing to do with what the
                                // Inventory tab is currently narrowed to.
                                hasDesigns = designsById.isNotEmpty(),
                                onNewOrder = { onItemClick(NewOrder()) },
                                modifier = Modifier
                                    .padding(bottom = paddingValues.calculateBottomPadding())
                                    .consumeWindowInsets(
                                        PaddingValues(bottom = paddingValues.calculateBottomPadding())
                                    )
                                    .imePadding(),
                            )
                        } else {
                            OrdersList(
                                bottomClearance =
                                    paddingValues.calculateBottomPadding() + 96.dp,
                                orders = orders,
                                designs = designsById,
                                onEdit = { onItemClick(NewOrder(orderId = it.id)) },
                                onRepeat = { onItemClick(NewOrder(repeatOf = it.id)) },
                                onCancel = { viewModel.cancelOrder(it.id) },
                            )
                        }
                    }
                }
            }
            is MainScreenUiState.Error -> {
                Box(
                    modifier = Modifier.padding(paddingValues).fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Error loading data: ${(state as MainScreenUiState.Error).throwable.message}",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}
