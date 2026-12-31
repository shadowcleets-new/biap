/**
 * @file MainScreen.kt
 * @description The main screen: Inventory, Orders and Workshop tabs (a buyer shop has Supplier
 *   instead of Workshop), header, search, scanning and widget-link handling.
 */
package com.sc.biap.ui.main

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumExtendedFloatingActionButton
import androidx.compose.material3.NavigationItemIconPosition
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarArrangement
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import androidx.window.core.layout.WindowSizeClass
import com.sc.biap.AccessManagement
import com.sc.biap.AddDesign
import com.sc.biap.BusinessHub
import com.sc.biap.DesignDetail
import com.sc.biap.KarigarActivities
import com.sc.biap.NewOrder
import com.sc.biap.Profile
import com.sc.biap.Settings
import com.sc.biap.WorkManagement
import com.sc.biap.data.AccessLevel
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.data.SyncStatus
import com.sc.biap.reminders.LaunchLink
import com.sc.biap.reminders.WeeklyReminder
import com.sc.biap.security.AppLock
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.FirstContent
import com.sc.biap.ui.ProfileAvatar
import com.sc.biap.ui.buyer.Shelf
import com.sc.biap.ui.buyer.SupplierTab
import com.sc.biap.ui.buyer.rememberShelf
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.ErrorState
import com.sc.biap.ui.components.FabClearance
import com.sc.biap.ui.components.ListMaxWidth
import com.sc.biap.ui.components.LoadingState
import com.sc.biap.ui.components.contentWidth
import com.sc.biap.ui.components.isShortWindow
import com.sc.biap.ui.components.showUndo
import com.sc.biap.ui.components.showsNavigationRail
import com.sc.biap.ui.hub.BusinessHubScreen
import com.sc.biap.ui.orders.OrderRequests
import com.sc.biap.ui.orders.OrdersEmptyState
import com.sc.biap.ui.orders.OrdersList
import com.sc.biap.ui.orders.cancelledMessage
import com.sc.biap.ui.orders.rememberSupplierRequests
import com.sc.biap.update.HoldUpdate
import com.sc.biap.util.CataloguePdf
import com.sc.biap.util.DesignShare
import com.sc.biap.util.scanLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The bottom navigation bar, filled icon when selected.
 *
 * Filled-when-selected, outlined otherwise, is Material's own convention for this component
 * and does the work a colour change alone would not: the selection is legible at a glance and
 * without relying on colour, which matters on the AMOLED theme where the indicator has very
 * little background left to contrast against.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MainNavigationBar(
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
    /** Order requests waiting for a decision, counted on the Orders tab. */
    waiting: Int
) {
    val windowSize = currentWindowAdaptiveInfoV2().windowSizeClass
    // Icon beside label on a medium window. Not above it: there the list sits in a narrow pane.
    val horizontal = windowSize.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) &&
        !windowSize.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND)
    ShortNavigationBar(
        // Solid: designs scrolling behind the labels made them hard to read.
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        arrangement = if (horizontal) ShortNavigationBarArrangement.Centered else ShortNavigationBarArrangement.EqualWeight
    ) {
        visibleTabs().forEach { tab ->
            ShortNavigationBarItem(
                selected = selected == tab,
                onClick = { onSelect(tab) },
                icon = { TabIcon(tab, selected == tab, waiting) },
                label = { Text(tab.title, maxLines = 1) },
                iconPosition = if (horizontal) NavigationItemIconPosition.Start else NavigationItemIconPosition.Top
            )
        }
    }
}

@Composable
fun defaultMainScreenViewModel(): MainScreenViewModel {
    val context = LocalContext.current.applicationContext
    return viewModel {
        val repository = DefaultDataRepository.getInstance(context)
        MainScreenViewModel(repository) { repository.arrivedStock }
    }
}

// Component metrics: intrinsic sizes, deliberately off the AtelierSpacing scale, which
// governs layout rhythm rather than component size.
private const val SEARCH_FOCUS_DELAY_MS = 600L
private const val NEW_ORDER_WAIT_MS = 1_500L

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MainScreen(
    onItemClick: (NavKey) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MainScreenViewModel = defaultMainScreenViewModel(),
    tabs: MainTabState = rememberMainTabState(),
    /** Said once, after an order was placed, changed or cancelled on its own screen. */
    notice: String? = null,
    /** With [notice]: it was a new order, so the list goes to the top where its card is. */
    orderPlaced: Boolean = false,
    onNoticeShown: () -> Unit = {},
    /** False on a wide window while a design or another screen is open beside this one. */
    onlyScreen: Boolean = true
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (state !is MainScreenUiState.Loading) FirstContent.Ready()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()

    val authManager = viewModel.authManager
    // Drive grant (may be null while the user is perfectly well signed in).
    val currentUser by authManager.currentUser.collectAsStateWithLifecycle()
    // App identity, shown when there is no Google account to describe the user.
    val appIdentityLabel = remember {
        com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
            // Firebase gives "", not null, for a number or email the account does not have.
            ?.let { user -> listOf(user.phoneNumber, user.email, user.displayName).firstOrNull { !it.isNullOrBlank() } }
    }
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val syncStatus by viewModel.syncStatus.collectAsStateWithLifecycle()

    // Drives whether the access-management entry is offered at all. Hiding it is a
    // courtesy, not the control: firestore.rules refuses the writes regardless.
    val member by com.sc.biap.data.company.Membership.state.collectAsStateWithLifecycle()
    val myAccessLevel = (member as? com.sc.biap.data.company.MemberState.Member)?.role ?: AccessLevel.DEFAULT

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // When a sync last failed, for the header: the message about it goes away by itself.
    var syncFailedAt by rememberSaveable { mutableLongStateOf(0L) }

    var showNewest by remember { mutableStateOf(false) }
    LaunchedEffect(notice) {
        if (notice == null) return@LaunchedEffect
        // Not in this effect, which ends as the notice is cleared.
        scope.launch { snackbarHostState.showSnackbar(notice) }
        if (orderPlaced) showNewest = true
        onNoticeShown()
    }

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
                syncFailedAt = 0L
                snackbarHostState.showSnackbar(status.message)
                viewModel.resetSyncStatus()
            }

            is SyncStatus.Error -> {
                syncFailedAt = System.currentTimeMillis()
                // Not Indefinite: every later message would wait behind it. The header keeps saying so.
                val result = snackbarHostState.showSnackbar(
                    message = status.message,
                    actionLabel = "Try again",
                    withDismissAction = true,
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
                    launchDriveConsent(pending) // the launcher ends the trusted flow
                    return@launch
                }
                viewModel.syncWithGoogleDrive()
            } catch (e: GetCredentialCancellationException) {
                snackbarHostState.showSnackbar("Google sign-in cancelled")
            } catch (e: com.sc.biap.util.NoGoogleAccountException) {
                snackbarHostState.showSnackbar(e.message.orEmpty())
            } catch (e: Exception) {
                android.util.Log.w("MainScreen", "Connect Drive failed", e)
                snackbarHostState.showSnackbar("Google sign-in failed. Try again.")
            }
            AppLock.endTrustedFlow()
        }
    }

    fun openScanner() = scanLabel(
        activityContext,
        onFound = { id, size ->
            if ((state as? MainScreenUiState.Success)?.all?.any { it.id == id } == true) {
                onItemClick(DesignDetail(id, openSize = size))
            } else {
                scope.launch { snackbarHostState.showSnackbar("The design on that label is not in Inventory") }
            }
        },
        onProblem = { scope.launch { snackbarHostState.showSnackbar(it) } }
    )

    // The weekly stock reminder is on by default, so ask once for permission to show it -
    // the first time something is actually low, and saying why before Android asks.
    // Asked a single time ever: refusing is an answer, and Settings can switch it back on.
    val askNotifications = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}
    val reminderPrefs = remember {
        activityContext.getSharedPreferences("biap_reminders", android.content.Context.MODE_PRIVATE)
    }
    val somethingLow = (state as? MainScreenUiState.Success)?.summary?.isClear == false
    var explainReminders by rememberSaveable { mutableStateOf(false) }
    // Never over a design being read or edited beside the list, or over another tab.
    val mayAsk = onlyScreen && tabs.tab == MainTab.INVENTORY
    LaunchedEffect(somethingLow, mayAsk) {
        if (somethingLow && mayAsk && android.os.Build.VERSION.SDK_INT >= 33 && WeeklyReminder.isOn(activityContext) &&
            !reminderPrefs.getBoolean("asked_notifications", false)
        ) {
            // Not over the very first look at Inventory: the next time it opens.
            if (reminderPrefs.getBoolean("seen_low_stock", false)) {
                explainReminders = true
            } else {
                reminderPrefs.edit().putBoolean("seen_low_stock", true).apply()
            }
        }
    }
    if (explainReminders && mayAsk) {
        val answered = {
            explainReminders = false
            reminderPrefs.edit().putBoolean("asked_notifications", true).apply()
        }
        AlertDialog(
            onDismissRequest = answered,
            title = { Text("Get low stock reminders?") },
            text = { Text("BIAP can tell you every Monday at 10 am how many designs are running low or out of stock. You can change this later in Settings.") },
            confirmButton = {
                TextButton(
                    shapes = ButtonDefaults.shapes(),
                    onClick = {
                        answered()
                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                            askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                ) { Text("Allow") }
            },
            dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = answered) { Text("Not now") } }
        )
    }

    val catalogueListState = rememberLazyListState()
    val catalogueAtTop by remember {
        derivedStateOf { catalogueListState.firstVisibleItemIndex == 0 }
    }

    // Long-pressed size: design id and size. The count shown is read live from the data,
    // so each -1 / +1 is visible the moment it is saved.
    var nudging by remember { mutableStateOf<Pair<String, String>?>(null) }

    // The dialog would cover a snackbar, so its messages wait until it is closed.
    suspend fun sayAfterNudging(message: String) {
        snapshotFlow { nudging }.first { it == null }
        snackbarHostState.showSnackbar(message)
    }
    LaunchedEffect(viewModel) { viewModel.moved.collectLatest { sayAfterNudging(it) } }
    LaunchedEffect(viewModel) { viewModel.cancelled.collect { snackbarHostState.showSnackbar(it) } }
    nudging?.let { (designId, size) ->
        val design = (state as? MainScreenUiState.Success)?.all?.firstOrNull { it.id == designId }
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
                        viewModel.nudgeStock(designId, size, delta)?.let { sayAfterNudging(it) }
                    }
                },
                onDismiss = { nudging = null }
            )
        }
    }

    var exportingCatalogue by rememberSaveable { mutableStateOf(false) }
    val exportable = (state as? MainScreenUiState.Success)?.matching
    if (exportingCatalogue && exportable != null) {
        val all: List<Design> = exportable
        val inStock = remember(all) { CataloguePdf.designsFor(all) }
        if (inStock.isEmpty()) {
            LaunchedEffect(Unit) {
                exportingCatalogue = false
                // Not in this effect, which ends with the line above.
                scope.launch { snackbarHostState.showSnackbar("No designs in stock to put in a catalogue") }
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
                        try {
                            val pdf = CataloguePdf.build(activityContext, designs, options)
                            DesignShare.share(activityContext, pdf, "application/pdf", title = "Share catalogue")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            android.util.Log.w("MainScreen", "catalogue not shared", e)
                            note.cancel()
                            snackbarHostState.showSnackbar("The catalogue could not be made. Check the space on this phone and try again.")
                        } finally {
                            note.cancel()
                        }
                    }
                }
            )
        }
    }

    passphrasePrompt?.let { prompt ->
        HoldUpdate()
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
     * "48 designs · Synced at 7:45 PM".
     *
     * Three things this deliberately gets right, having got all three wrong first time:
     *
     *  - The count is the WHOLE catalogue, not the filtered view. A number that drops when
     *    you tap a filter is indistinguishable from designs disappearing.
     *  - The time is a real sync completion, not the newest design's edit time. The old
     *    version read "Updated 19:08" off the last edit, so it sat frozen while syncs
     *    succeeded behind it - a header reporting success it never actually observed.
     *  - "Not synced yet" now means never, not "not since this launch". The time is persisted
     *    (see DataRepository), so a cold start no longer denies a sync that did happen.
     *
     * [syncStamp] carries the rest: a clock time only while it still identifies a moment on
     * its own, and an age or a date once it does not.
     */
    val piecesOut by viewModel.piecesWithKarigars.collectAsStateWithLifecycle()
    val piecesWithKarigars = if (com.sc.biap.ui.isShop()) 0 else piecesOut
    val photosNotBackedUp by viewModel.photosNotBackedUp.collectAsStateWithLifecycle()

    val catalogueStatusLine: (MainScreenUiState, Boolean, Long) -> String = { s, syncing, syncedAt ->
        if (syncing) {
            "Syncing…"
        } else {
            when (s) {
                MainScreenUiState.Loading -> "Loading…"

                is MainScreenUiState.Error -> "Could not load"

                is MainScreenUiState.Success -> {
                    val total = s.totalCount
                    if (total == 0) {
                        "No designs yet"
                    } else {
                        val designs = if (total == 1) "1 design" else "$total designs"
                        // Said as "with karigars" rather than "out", because the Orders tab one thumb away
                        // already says "out" and means something else entirely - pieces that left in an
                        // order. Two counts both called "out" on adjacent screens would be worse than
                        // showing neither.
                        val withKarigars =
                            if (piecesWithKarigars > 0) " · $piecesWithKarigars with karigars" else ""
                        // A photo not yet in Drive outranks the sync time: it is the one thing
                        // here that can still be lost.
                        val tail = when {
                            photosNotBackedUp == 1 -> "1 photo not backed up"
                            photosNotBackedUp > 1 -> "$photosNotBackedUp photos not backed up"
                            syncFailedAt > syncedAt -> "Could not sync. Pull down to try again"
                            else -> syncStamp(syncedAt, System.currentTimeMillis(), use24Hour)
                        }
                        "$designs$withKarigars · $tail"
                    }
                }
            }
        }
    }
    // Followed here rather than in the tabs, so switching tabs does not load them again.
    val requests = rememberSupplierRequests()
    SideEffect { tabs.waiting = requests?.waiting.orEmpty().size }
    val requestsById = remember(requests) { requests?.all.orEmpty().associateBy { it.id } }
    // The request a tapped notification is about, until its tab has shown it.
    var openRequest by rememberSaveable { mutableStateOf<String?>(null) }
    val shelf = if (com.sc.biap.ui.isShop()) rememberShelf() else null
    val supplierStatusLine = when (shelf) {
        is Shelf.Ready -> shelf.supplier.ifBlank { "Your supplier" } +
            " · ${shelf.designs.size} ${if (shelf.designs.size == 1) "design" else "designs"}"

        Shelf.Loading -> "Loading…"

        is Shelf.Failed -> "Could not load"

        else -> "Nothing shared"
    }
    val loadedOrders by viewModel.orders.collectAsStateWithLifecycle()
    val orders = loadedOrders.orEmpty()
    val designsById by viewModel.designsById.collectAsStateWithLifecycle()

    /**
     * "12 orders · 47 pieces out".
     *
     * Counts pieces rather than rupees, because the question this tab answers is what left
     * the workshop. Money is on each order where it belongs to one order.
     */
    val ordersStatusLine: (List<com.sc.biap.data.Order>) -> String = { list ->
        val pieces = list.sumOf { it.pieces }
        when {
            list.isEmpty() -> "No orders yet"

            else -> "${list.size} ${if (list.size == 1) "order" else "orders"} · " +
                "$pieces ${if (pieces == 1) "piece" else "pieces"} out"
        }
    }

    val tab = tabs.tab
    // Keeps each tab's scroll position and open item while another tab is showing.
    val tabStates = rememberSaveableStateHolder()
    val ordersListState = rememberLazyListState()
    val supplierListState = rememberLazyListState()
    var openedOrders by rememberSaveable { mutableStateOf<List<String>>(ArrayList()) }
    val ordersAtTop by remember { derivedStateOf { !ordersListState.canScrollBackward } }
    // The new card can arrive a moment after the screen, above whatever was at the top: so once
    // now, and again if the first order changes.
    LaunchedEffect(showNewest, orders.firstOrNull()?.id) {
        if (!showNewest) return@LaunchedEffect
        ordersListState.scrollToItem(0)
        delay(NEW_ORDER_WAIT_MS)
        showNewest = false
    }

    // Re-tapping the current tab goes back to the top.
    LaunchedEffect(tabs) {
        tabs.reselected.collect {
            // Its own coroutine: a touch cancels the scroll, which must not end the collector.
            launch {
                when (it) {
                    MainTab.INVENTORY -> catalogueListState.animateScrollToItem(0)
                    MainTab.ORDERS -> ordersListState.animateScrollToItem(0)
                    MainTab.SUPPLIER -> supplierListState.animateScrollToItem(0)
                    MainTab.WORKSHOP -> Unit // three rows, nothing to scroll back over
                }
            }
        }
    }

    // A widget, app-icon shortcut or quick action asked for a task. Acted on once the
    // catalogue has loaded and the app is unlocked, so nothing opens behind the fingerprint.
    val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val launchLink by com.sc.biap.reminders.LaunchLink.pending.collectAsStateWithLifecycle()
    val locked by AppLock.isLocked.collectAsStateWithLifecycle()
    val shop = com.sc.biap.ui.isShop()
    val canEdit = com.sc.biap.ui.editsCatalogue()
    LaunchedEffect(launchLink, locked, state is MainScreenUiState.Success) {
        val link = launchLink ?: return@LaunchedEffect
        val loaded = state as? MainScreenUiState.Success ?: return@LaunchedEffect
        if (locked) return@LaunchedEffect
        com.sc.biap.reminders.LaunchLink.pending.value = null
        when (link.host) {
            "design" ->
                link.lastPathSegment
                    ?.takeIf { id -> loaded.all.any { it.id == id } }
                    ?.let { onItemClick(DesignDetail(it)) }

            LaunchLink.REQUEST_HOST -> LaunchLink.requestId(link.lastPathSegment)?.let {
                tabs.select(if (shop) MainTab.SUPPLIER else MainTab.ORDERS)
                openRequest = it
            }

            else -> when (link.lastPathSegment) {
                "attention" -> {
                    tabs.select(MainTab.INVENTORY)
                    viewModel.showAttention()
                }

                "scan" -> openScanner()

                // MainNavigation opens these, from whatever screen is showing, for those who may.
                "add", "order" -> if (!canEdit) {
                    scope.launch { snackbarHostState.showSnackbar("Your role can look at designs and orders, but not add them") }
                }

                "search" -> {
                    tabs.select(MainTab.INVENTORY)
                    // The field is composed with the tab, and the window only takes the
                    // keyboard once the app is fully in front, so ask after a beat. In its
                    // own coroutine: clearing the link above restarts this effect, which
                    // would cancel a wait made here before it finished.
                    scope.launch {
                        delay(SEARCH_FOCUS_DELAY_MS)
                        runCatching { searchFocus.requestFocus() }
                        keyboard?.show()
                    }
                }
            }
        }
    }
    var showMenu by remember { mutableStateOf(false) }
    var showMergePrompt by remember { mutableStateOf(false) }

    // BUG-14: surface Google's interactive re-approval instead of silently retrying forever.
    val pendingAuthIntent by authManager.pendingAuthIntent.collectAsStateWithLifecycle()
    LaunchedEffect(pendingAuthIntent) {
        val intent = pendingAuthIntent
        if (intent != null) {
            val result = snackbarHostState.showSnackbar(
                message = "Google Drive needs re-approval to back up your data",
                actionLabel = "Approve",
                withDismissAction = true,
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
            title = { Text("Import offline designs?") },
            text = {
                Text(
                    "These designs were added in the offline guest workspace. Import them into your Google account " +
                        "so they are backed up and synced to your other devices."
                )
            },
            confirmButton = {
                TextButton(
                    shapes = ButtonDefaults.shapes(),
                    onClick = {
                        showMergePrompt = false
                        scope.launch {
                            val success = viewModel.mergeGuestData()
                            if (success) {
                                snackbarHostState.showSnackbar("Offline designs imported")
                                viewModel.syncWithGoogleDrive()
                            } else {
                                snackbarHostState.showSnackbar("Could not import the offline designs")
                            }
                        }
                    }
                ) { Text("Import and sync") }
            },
            dismissButton = {
                TextButton(
                    shapes = ButtonDefaults.shapes(),
                    onClick = {
                        showMergePrompt = false
                        // Reversible for 30 days, so no confirm (rules 39 and 125).
                        scope.launch {
                            val file = viewModel.discardGuestData()
                            if (file == null) {
                                snackbarHostState.showSnackbar("Could not move the offline designs to the bin")
                            } else {
                                snackbarHostState.showUndo("Offline designs moved to the bin") {
                                    scope.launch { viewModel.undoDiscard(file) }
                                }
                            }
                        }
                    }
                ) { Text("Discard") }
            }
        )
    }

    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    if (confirmSignOut) {
        DangerDialog(
            title = "Sign out?",
            body = "You need to sign in again to see your designs on this phone",
            verb = "Sign out",
            onDismiss = { confirmSignOut = false },
            onConfirm = {
                confirmSignOut = false
                viewModel.signOut {}
            }
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            CatalogueHeader(
                title = tab.title,
                statusLine = when (tab) {
                    MainTab.INVENTORY -> catalogueStatusLine(state, isSyncing, lastSyncAt)

                    MainTab.ORDERS -> if (state is MainScreenUiState.Loading || loadedOrders == null) "Loading…" else ordersStatusLine(orders)

                    MainTab.WORKSHOP -> when (piecesWithKarigars) {
                        0 -> "Nothing out with karigars"
                        1 -> "1 piece with karigars"
                        else -> "$piecesWithKarigars pieces with karigars"
                    }

                    MainTab.SUPPLIER -> supplierStatusLine
                },
                modifier = Modifier.windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                ),
                actions = {
                    // The company, not a Google Drive grant, holds the catalogue now, so the
                    // sync button and account menu are there for everyone signed in.
                    run {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
                        ) {
                            if (tab == MainTab.INVENTORY) {
                                CircleAction(onClick = { onItemClick(com.sc.biap.FindByPhoto) }) {
                                    Icon(Icons.Default.ImageSearch, contentDescription = "Find by photo")
                                }
                            }
                            // Sharing the catalogue is something you do FROM the catalogue, so it
                            // sits on it rather than in the account menu.
                            if (tab == MainTab.INVENTORY && com.sc.biap.ui.canShare()) {
                                CircleAction(onClick = { exportingCatalogue = true }) {
                                    Icon(Icons.Default.PictureAsPdf, contentDescription = "Share catalogue PDF")
                                }
                            }
                            Box {
                                // Sized to HeaderActionSize, matching the button beside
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
                                        .clickable(role = Role.Button) { showMenu = true }
                                        .semantics { contentDescription = "Account" }
                                )
                                AccountMenu(
                                    expanded = showMenu,
                                    onDismiss = { showMenu = false },
                                    accountLabel = currentUser?.email
                                        ?: appIdentityLabel
                                        ?: "your BIAP account",
                                    isSyncing = isSyncing,
                                    canManageAccess = myAccessLevel.canManageAccess,
                                    canSeeWorkshop = com.sc.biap.ui.seesWorkshop(),
                                    canShare = myAccessLevel.canShare,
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
                                        confirmSignOut = true
                                    },
                                    onCataloguePdf = {
                                        showMenu = false
                                        exportingCatalogue = true
                                    }
                                )
                            }
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (tab == MainTab.WORKSHOP || tab == MainTab.SUPPLIER) return@Scaffold
            // Accountant and Viewer look; only those who change the catalogue add to it.
            if (!myAccessLevel.canEditCatalogue) return@Scaffold
            // Extended and labelled. A bare "+" is a guess; each tab has one obvious thing to
            // add and can afford to say which.
            // Shrinks to a round "+" once the catalogue is scrolled, so it stops sitting over
            // every row's sizes; back at the top it says what it adds again.
            val label = if (tab == MainTab.INVENTORY) "Add design" else "New order"
            // The same once an order is open, so it does not sit over the order's own buttons.
            // And always on a phone on its side, where the label would cover the first design.
            val expanded = !isShortWindow() &&
                if (tab == MainTab.INVENTORY) catalogueAtTop else ordersAtTop && orders.none { it.id in openedOrders }
            MediumExtendedFloatingActionButton(
                onClick = {
                    onItemClick(if (tab == MainTab.INVENTORY) AddDesign else NewOrder())
                },
                expanded = expanded,
                icon = { Icon(Icons.Default.Add, contentDescription = label) },
                text = { Text(label) }
            )
        },
        bottomBar = {
            // A wide window has the rail instead, outside this screen.
            if (!showsNavigationRail()) MainNavigationBar(selected = tab, onSelect = tabs::select, waiting = tabs.waiting)
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        modifier = modifier
    ) { paddingValues ->
        val layoutDirection = LocalLayoutDirection.current
        when (state) {
            MainScreenUiState.Loading -> {
                LoadingState(Modifier.padding(paddingValues).fillMaxSize())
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
                            end = paddingValues.calculateEndPadding(layoutDirection)
                        )
                        .fillMaxSize(),
                    indicator = {
                        // The Expressive indicator, which morphs through a sequence of shapes,
                        // rather than the legacy circular spinner.
                        PullToRefreshDefaults.LoadingIndicator(
                            state = pullState,
                            isRefreshing = isSyncing,
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                    }
                ) {
                    tabStates.SaveableStateProvider(tab) {
                        when (tab) {
                            MainTab.INVENTORY -> Column(modifier = Modifier.fillMaxSize()) {
                                CatalogueSearchField(
                                    state = viewModel.searchField,
                                    modifier = Modifier.padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Micro),
                                    fieldModifier = Modifier.focusRequester(searchFocus),
                                    onScan = { openScanner() }
                                )

                                val hasDesigns = success.totalCount + success.archivedCount > 0
                                if (hasDesigns) {
                                    StockViewSwitcher(
                                        selected = success.filters.view,
                                        counts = success.viewCounts,
                                        onSelect = { viewModel.showView(it) },
                                        modifier = Modifier.padding(horizontal = AtelierSpacing.Base)
                                    )
                                }

                                CatalogueMatchCount(
                                    count = data.designs.size,
                                    // "Showing X of Y" is within the open view.
                                    totalCount = success.viewTotal,
                                    query = searchQuery,
                                    filters = success.filters
                                )

                                if (data.designs.isEmpty()) {
                                    CatalogueEmptyState(
                                        query = searchQuery,
                                        filters = success.filters,
                                        onClearFilters = { viewModel.clearFilters() },
                                        onClearSearch = { viewModel.updateSearchQuery("") },
                                        hasDesigns = hasDesigns,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(bottom = paddingValues.calculateBottomPadding())
                                            .consumeWindowInsets(
                                                PaddingValues(bottom = paddingValues.calculateBottomPadding())
                                            )
                                            .imePadding()
                                    )
                                } else {
                                    CatalogueList(
                                        listState = catalogueListState,
                                        bottomClearance =
                                            paddingValues.calculateBottomPadding() + FabClearance,
                                        designs = data.designs,
                                        onOpenDesign = { onItemClick(DesignDetail(it.id)) },
                                        onOpenSize = { design, size ->
                                            onItemClick(DesignDetail(design.id, focusSize = size.size))
                                        },
                                        onNudgeSize = { design, size -> nudging = design.id to size.size },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)) {
                                            // It counts the whole of Inventory, so only over the whole list.
                                            if (searchQuery.isBlank() && success.filters.view == StockView.IN_STOCK && success.filters.category == null) {
                                                AttentionBand(
                                                    summary = success.summary,
                                                    isActive = success.filters.attentionOnly,
                                                    onClick = { viewModel.toggleAttentionFilter() }
                                                )
                                            }
                                            CatalogueFilterRow(
                                                filters = success.filters,
                                                categories = success.categories,
                                                onToggleAttention = { viewModel.toggleAttentionFilter() },
                                                onSelectCategory = { viewModel.selectCategory(it) }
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
                                modifier = Modifier.contentWidth(ListMaxWidth).padding(bottom = paddingValues.calculateBottomPadding())
                            )

                            MainTab.SUPPLIER -> shelf?.let {
                                SupplierTab(
                                    it,
                                    bottomClearance = paddingValues.calculateBottomPadding(),
                                    modifier = Modifier.contentWidth(ListMaxWidth),
                                    listState = supplierListState,
                                    openRequest = openRequest,
                                    onRequestOpened = { openRequest = null }
                                )
                            }

                            MainTab.ORDERS -> Column(Modifier.fillMaxSize().contentWidth(ListMaxWidth)) {
                                // The supplier decides buyers' requests; a shop's tab is its own sales.
                                if (requests != null) {
                                    OrderRequests(
                                        requests,
                                        openId = openRequest,
                                        onOpened = { openRequest = null },
                                        onMessage = { scope.launch { snackbarHostState.showSnackbar(it) } }
                                    )
                                }
                                Box(Modifier.weight(1f)) {
                                    if (loadedOrders == null) {
                                        LoadingState(Modifier.fillMaxSize())
                                    } else if (orders.isEmpty()) {
                                        OrdersEmptyState(
                                            // Reads the whole catalogue, not the filtered view: whether
                                            // there is anything to order has nothing to do with what the
                                            // Inventory tab is currently narrowed to.
                                            hasDesigns = success.totalCount + success.archivedCount > 0,
                                            modifier = Modifier
                                                .padding(bottom = paddingValues.calculateBottomPadding())
                                                .consumeWindowInsets(
                                                    PaddingValues(bottom = paddingValues.calculateBottomPadding())
                                                )
                                                .imePadding()
                                        )
                                    } else {
                                        OrdersList(
                                            listState = ordersListState,
                                            bottomClearance =
                                                paddingValues.calculateBottomPadding() + FabClearance,
                                            orders = orders,
                                            designs = designsById,
                                            requests = requestsById,
                                            opened = openedOrders,
                                            onOpened = { openedOrders = it },
                                            onEdit = { onItemClick(NewOrder(orderId = it.id)) },
                                            onRepeat = { onItemClick(NewOrder(repeatOf = it.id)) },
                                            onCancel = { viewModel.cancelOrder(it.id, cancelledMessage(it.pieces)) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            is MainScreenUiState.Error -> {
                ErrorState(
                    message = "Your designs could not be read from this phone",
                    onRetry = { viewModel.retryLoad() },
                    modifier = Modifier.padding(paddingValues).fillMaxSize()
                )
            }
        }
    }
}
