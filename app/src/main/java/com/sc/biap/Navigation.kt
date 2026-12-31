/**
 * @file Navigation.kt
 * @description Every screen and how the app moves between them (Navigation 3), plus links from widgets and shortcuts.
 */
package com.sc.biap

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneDecoratorStrategy
import androidx.navigation3.scene.SceneDecoratorStrategyScope
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEvent
import com.sc.biap.ui.FirstContent
import com.sc.biap.ui.PerformanceProfile
import com.sc.biap.ui.components.EmptyState
import com.sc.biap.ui.design.AddDesignScreen
import com.sc.biap.ui.design.DesignDetailScreen
import com.sc.biap.ui.hub.BusinessHubScreen
import com.sc.biap.ui.hub.KarigarActivitiesScreen
import com.sc.biap.ui.hub.WorkManagementScreen
import com.sc.biap.ui.main.MainScreen
import com.sc.biap.ui.main.MainTab
import com.sc.biap.ui.main.MainTabState
import com.sc.biap.ui.main.WithNavigationRail
import com.sc.biap.ui.main.rememberMainTabState
import com.sc.biap.ui.orders.NewOrderScreen
import com.sc.biap.ui.profile.AccessManagementScreen
import com.sc.biap.ui.profile.MoveCompanyScreen
import com.sc.biap.ui.profile.ProfileScreen
import com.sc.biap.ui.rememberPerformanceProfile
import com.sc.biap.ui.settings.SettingsScreen
import com.sc.biap.update.HoldUpdate

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun MainNavigation() {
    val backStack = rememberNavBackStack(Main)
    val profile = rememberPerformanceProfile()
    val tabs = rememberMainTabState()
    // On a tablet or an unfolded foldable the catalogue (list) and the open design (detail) sit
    // side by side; on a phone this resolves to one screen at a time, exactly as before.
    // The other tabs have no designs to open, so they take the whole width instead of standing
    // beside "No design open". A design already open stays: it may be half edited.
    val sideBySide = paneDirective()
    val wide = sideBySide.maxHorizontalPartitions > 1
    val alone = wide && tabs.tab != MainTab.INVENTORY && backStack.lastOrNull() !is DesignDetail
    val listDetail = rememberListDetailSceneStrategy<NavKey>(
        // The default counts only a change of panes as a step back: with two panes always showing,
        // system Back then left the app instead of closing the design, as the Back button does.
        backNavigationBehavior = BackNavigationBehavior.PopUntilContentChange,
        // The same scene for one pane and two, so changing tab is not a screen change.
        shouldHandleSinglePaneLayout = wide,
        directive = if (alone) paneDirective(maxPanes = 1) else sideBySide
    )
    val rail = remember(tabs) { NavigationRailDecorator(tabs) }

    // A widget, shortcut or quick action link arriving while another screen is open. Screens
    // that open on top are pushed here; the rest belong to the catalogue, so plain screens
    // (settings, hub) are closed to reach it. Never an editor: what is typed there is kept, and
    // the link waits until the owner goes back.
    val link by com.sc.biap.reminders.LaunchLink.pending.collectAsStateWithLifecycle()
    val locked by com.sc.biap.security.AppLock.isLocked.collectAsStateWithLifecycle()
    // Someone who only looks cannot save either, so the main screen says so instead.
    val canEdit = com.sc.biap.ui.editsCatalogue()
    androidx.compose.runtime.LaunchedEffect(link, locked, canEdit, backStack.lastOrNull()) {
        val uri = link ?: return@LaunchedEffect
        if (locked) return@LaunchedEffect
        val top = backStack.last()
        val pushed: NavKey? = when (uri.lastPathSegment.takeIf { canEdit && uri.host == "open" }) {
            "add" -> AddDesign
            "order" -> NewOrder()
            else -> null
        }
        when {
            pushed != null -> {
                com.sc.biap.reminders.LaunchLink.pending.value = null
                backStack.add(pushed)
            }

            top == Main || top is AddDesign || top is NewOrder || top is DesignDetail -> {}

            // Main acts; editors keep their work
            else -> while (backStack.last() != Main) backStack.removeLastOrNull()
        }
    }

    // The same key twice would share one screen's state, so an earlier copy moves up instead.
    fun openOnce(key: DesignDetail) {
        backStack.remove(key)
        backStack.add(key)
    }

    // Side by side, the list can open a design while another is open. The one tapped takes its
    // place, once the open one has asked about anything unsaved.
    var nextDesign by remember { mutableStateOf<DesignDetail?>(null) }
    fun openFromMain(key: NavKey) {
        if (key is DesignDetail && backStack.lastOrNull() is DesignDetail) nextDesign = key else backStack.add(key)
    }

    // An update closes the app, so it waits until nothing is open on top of the main tabs. A
    // design being read is fine to close, and a tablet keeps one open: it holds only while edited.
    val top = backStack.lastOrNull()
    if (top != Main && top !is DesignDetail) HoldUpdate()

    // What a finished order says, shown by the main screen it returns to.
    var orderNotice by rememberSaveable { mutableStateOf<String?>(null) }
    var orderPlaced by rememberSaveable { mutableStateOf(false) }

    // MainScreen ends the splash once the catalogue is read. Restored onto another screen,
    // that screen is the first content.
    if (backStack.lastOrNull() != Main) FirstContent.Ready()

    val motion = MaterialTheme.motionScheme
    val slide = motion.defaultSpatialSpec<IntOffset>()
    val swipe = motion.defaultEffectsSpec<IntOffset>()
    val fade = motion.defaultEffectsSpec<Float>()
    val quickFade = motion.fastEffectsSpec<Float>()

    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        sceneStrategies = listOf(listDetail),
        sceneDecoratorStrategies = listOf(rail),
        // Scope ViewModels to the NAV ENTRY, not the Activity.
        //
        // NavDisplay's default is listOf(rememberSaveableStateHolderNavEntryDecorator()) only -
        // no ViewModelStore decorator. Without this, viewModel { } inside an entry resolves
        // against the Activity's store, so every screen's ViewModel is an Activity-lifetime
        // singleton that outlives the entry that created it. That caused two bugs:
        //
        //   * AddDesignScreen: saveDesign() sets isSaved = true and nothing ever resets it, so
        //     the second visit composed with isSaved already true, LaunchedEffect(state.isSaved)
        //     fired immediately and popped the entry on its first frame - the screen appeared
        //     not to open at all.
        //   * DesignDetailScreen: viewModel { } keys on the class, so opening design B reused
        //     design A's DesignDetailViewModel and showed the wrong design.
        //
        // Adding the decorator gives each entry its own ViewModelStore, cleared when the entry
        // pops. The default must be listed explicitly - passing this parameter replaces it.
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator()
        ),
        transitionSpec = {
            if (profile == PerformanceProfile.HIGH_FIDELITY) {
                slideInHorizontally(animationSpec = slide) { it } + fadeIn(animationSpec = fade) togetherWith
                    slideOutHorizontally(animationSpec = slide) { -it } + fadeOut(animationSpec = fade)
            } else {
                fadeIn(animationSpec = quickFade) togetherWith fadeOut(animationSpec = quickFade)
            }
        },
        popTransitionSpec = {
            if (profile == PerformanceProfile.HIGH_FIDELITY) {
                slideInHorizontally(animationSpec = slide) { -it } + fadeIn(animationSpec = fade) togetherWith
                    slideOutHorizontally(animationSpec = slide) { it } + fadeOut(animationSpec = fade)
            } else {
                fadeIn(animationSpec = quickFade) togetherWith fadeOut(animationSpec = quickFade)
            }
        },
        /**
         * The back GESTURE, scrubbed by the finger rather than played on release.
         *
         * Navigation 3 ships a sensible default for this, but it ignores which edge the swipe
         * came from and it does not know about this app's performance profile - so on a
         * low-power device it would run springs while every other transition here had already
         * dropped to a plain fade.
         *
         * The outgoing screen shrinks and slides TOWARDS the edge being dragged from, which is
         * what the platform does between activities: the screen you are leaving follows your
         * thumb, so the gesture reads as pulling it away rather than as an animation that
         * happens to you.
         */
        predictivePopTransitionSpec = { edge ->
            if (profile == PerformanceProfile.HIGH_FIDELITY) {
                val towardsThumb = if (edge == NavigationEvent.EDGE_LEFT) 1 else -1
                // Effects spec (no overshoot): the incoming screen must not bounce while a
                // finger is still deciding whether to commit.
                ContentTransform(
                    targetContentEnter = fadeIn(animationSpec = fade),
                    initialContentExit = scaleOut(targetScale = 0.9f, animationSpec = fade) +
                        slideOutHorizontally(animationSpec = swipe) {
                            (it * 0.12f).toInt() * towardsThumb
                        } + fadeOut(animationSpec = fade)
                )
            } else {
                fadeIn(animationSpec = quickFade) togetherWith fadeOut(animationSpec = quickFade)
            }
        },
        entryProvider =
            entryProvider {
                entry<Main>(
                    metadata = ListDetailSceneStrategy.listPane(
                        detailPlaceholder = { DetailPlaceholder() }
                    ) + (HAS_RAIL to true)
                ) {
                    MainScreen(
                        onItemClick = ::openFromMain,
                        // MainScreen manages its own insets so the list can scroll behind the floating
                        // bottom navigation bar while the header and horizontal cutouts stay safe.
                        modifier = Modifier.fillMaxSize(),
                        tabs = tabs,
                        onlyScreen = backStack.lastOrNull() == Main,
                        notice = orderNotice,
                        orderPlaced = orderPlaced,
                        onNoticeShown = { orderNotice = null }
                    )
                }
                entry<AddDesign> {
                    AddDesignScreen(
                        onBack = { backStack.removeLastOrNull() },
                        onOpenDesign = { openOnce(DesignDetail(it)) },
                        onReused = { id, notice ->
                            backStack.removeLastOrNull()
                            openOnce(DesignDetail(id, notice = notice))
                        }
                    )
                }
                entry<NewOrder> { key ->
                    NewOrderScreen(
                        orderId = key.orderId,
                        repeatOf = key.repeatOf,
                        onBack = { backStack.removeLastOrNull() },
                        onDone = { message, placed ->
                            orderNotice = message
                            orderPlaced = placed
                            backStack.removeLastOrNull()
                        }
                    )
                }
                entry<Profile> {
                    ProfileScreen(
                        onBack = { backStack.removeLastOrNull() }
                    )
                }
                entry<Settings> {
                    SettingsScreen(
                        onBack = { backStack.removeLastOrNull() },
                        onArchived = { backStack.add(ArchivedDesigns) },
                        onBin = { backStack.add(RecycleBin) },
                        onSizes = { backStack.add(HubSettings) },
                        onDuplicates = { backStack.add(PossibleDuplicates) },
                        onScannerCheck = { backStack.add(ScannerCheck) }
                    )
                }
                entry<FindByPhoto> {
                    com.sc.biap.ui.scan.FindByPhotoScreen(
                        onBack = { backStack.removeLastOrNull() },
                        onOpenDesign = { id, size -> backStack.add(DesignDetail(id, openSize = size)) }
                    )
                }
                entry<ArchivedDesigns> {
                    com.sc.biap.ui.settings.ArchivedDesignsScreen(
                        onBack = { backStack.removeLastOrNull() },
                        onOpenDesign = { backStack.add(DesignDetail(it)) }
                    )
                }
                entry<RecycleBin> {
                    com.sc.biap.ui.settings.BinScreen(onBack = { backStack.removeLastOrNull() })
                }
                entry<PossibleDuplicates> {
                    com.sc.biap.ui.settings.DuplicatesScreen(
                        onBack = { backStack.removeLastOrNull() },
                        onOpenDesign = { openOnce(DesignDetail(it)) }
                    )
                }
                entry<ScannerCheck> {
                    com.sc.biap.ui.settings.ScannerCheckScreen(onBack = { backStack.removeLastOrNull() })
                }
                entry<BusinessHub> {
                    WorkshopOnly(onLeave = { backStack.removeLastOrNull() }) {
                        BusinessHubScreen(
                            onBack = { backStack.removeLastOrNull() },
                            onKarigarsAndActivities = { backStack.add(KarigarActivities) },
                            onWorkManagement = { backStack.add(WorkManagement) },
                            onSettings = { backStack.add(HubSettings) }
                        )
                    }
                }
                entry<HubSettings> {
                    com.sc.biap.ui.hub.HubSettingsScreen(
                        onBack = { backStack.removeLastOrNull() }
                    )
                }
                entry<KarigarActivities> {
                    WorkshopOnly(onLeave = { backStack.removeLastOrNull() }) {
                        KarigarActivitiesScreen(
                            onBack = { backStack.removeLastOrNull() }
                        )
                    }
                }
                entry<WorkManagement> {
                    WorkshopOnly(onLeave = { backStack.removeLastOrNull() }) {
                        WorkManagementScreen(
                            onBack = { backStack.removeLastOrNull() }
                        )
                    }
                }
                entry<AccessManagement> {
                    AccessManagementScreen(
                        onBack = { backStack.removeLastOrNull() },
                        onMoveCompany = { backStack.add(MoveCompany) },
                        onBuyers = { backStack.add(Buyers) }
                    )
                }
                entry<Buyers> {
                    com.sc.biap.ui.buyers.BuyersScreen(
                        onBack = { backStack.removeLastOrNull() }
                    )
                }
                entry<MoveCompany> {
                    MoveCompanyScreen(
                        onBack = { backStack.removeLastOrNull() }
                    )
                }
                entry<DesignDetail>(metadata = ListDetailSceneStrategy.detailPane()) { key ->
                    DesignDetailScreen(
                        designId = key.designId,
                        focusSize = key.focusSize,
                        startEditing = key.startEditing,
                        openSize = key.openSize,
                        onBack = { backStack.removeLastOrNull() },
                        onOpenDesign = { id -> backStack.add(DesignDetail(id, startEditing = true)) },
                        onViewDesign = { openOnce(DesignDetail(it)) },
                        notice = key.notice,
                        nextDesign = nextDesign?.designId?.takeIf { key == backStack.lastOrNull() },
                        onNextDesign = { leave ->
                            val next = nextDesign
                            nextDesign = null
                            if (leave && next != null) {
                                backStack.removeLastOrNull()
                                openOnce(next)
                            }
                        }
                    )
                }
            }
    )
}

/**
 * The library's own directive, minus moving focus into a pane when the panes change: unfolding
 * or turning the phone put the cursor in the search field and raised the keyboard.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun paneDirective(maxPanes: Int = Int.MAX_VALUE): PaneScaffoldDirective {
    val default = calculatePaneScaffoldDirective(currentWindowAdaptiveInfoV2())
    return PaneScaffoldDirective(
        maxHorizontalPartitions = default.maxHorizontalPartitions.coerceAtMost(maxPanes),
        horizontalPartitionSpacerSize = default.horizontalPartitionSpacerSize,
        maxVerticalPartitions = default.maxVerticalPartitions,
        verticalPartitionSpacerSize = default.verticalPartitionSpacerSize,
        defaultPanePreferredWidth = default.defaultPanePreferredWidth,
        defaultPanePreferredHeight = default.defaultPanePreferredHeight,
        excludedBounds = default.excludedBounds,
        shouldAutoFocusCurrentDestination = false
    )
}

private const val HAS_RAIL = "com.sc.biap.navigationRail"

/**
 * Puts the navigation rail beside the whole scene that holds the main screen, so it is outside
 * the list-detail panes and moves with them. Screens that open on top have none, like the bar.
 */
private class NavigationRailDecorator(private val tabs: MainTabState) : SceneDecoratorStrategy<NavKey> {
    override fun SceneDecoratorStrategyScope<NavKey>.decorateScene(scene: Scene<NavKey>): Scene<NavKey> = if (scene.entries.any { HAS_RAIL in it.metadata }) RailScene(scene, tabs) else scene
}

/** A data class, so NavDisplay sees the same scene again after recomposing. */
private data class RailScene(private val scene: Scene<NavKey>, private val tabs: MainTabState) : Scene<NavKey> {
    override val key get() = scene.key
    override val entries get() = scene.entries
    override val previousEntries get() = scene.previousEntries
    override val metadata get() = scene.metadata
    override val content: @Composable () -> Unit = { WithNavigationRail(tabs) { scene.content() } }
}

/** A shop has no workshop: a route to one, however it was reached, closes at once. */
@Composable
private fun WorkshopOnly(onLeave: () -> Unit, content: @Composable () -> Unit) {
    if (com.sc.biap.ui.isShop()) {
        androidx.compose.runtime.LaunchedEffect(Unit) { onLeave() }
    } else {
        content()
    }
}

/** The empty right-hand pane on a wide screen, before any design is opened. */
@Composable
private fun DetailPlaceholder() {
    EmptyState(Icons.Default.Checkroom, "No design open", "Pick a design to see it here")
}
