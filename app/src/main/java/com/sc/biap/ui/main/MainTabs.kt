/**
 * @file MainTabs.kt
 * @description The top-level destinations, and the rail that shows them on wide windows.
 */
package com.sc.biap.ui.main

// #region Imports
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.outlined.Handyman
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.sc.biap.ui.components.showsNavigationRail
import com.sc.biap.ui.isShop
import com.sc.biap.ui.seesWorkshop
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
// #endregion

// #region Destinations
/**
 * A navigation bar (a rail on wide windows) rather than tabs at the top, per the Material
 * guidance: these are separate destinations, not views of one thing.
 */
enum class MainTab(val title: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    INVENTORY("Inventory", Icons.Outlined.Inventory2, Icons.Filled.Inventory2),
    ORDERS("Orders", Icons.AutoMirrored.Outlined.ReceiptLong, Icons.AutoMirrored.Filled.ReceiptLong),
    WORKSHOP("Workshop", Icons.Outlined.Handyman, Icons.Filled.Handyman),
    SUPPLIER("Supplier", Icons.Outlined.Storefront, Icons.Filled.Storefront)
}

/**
 * Workshop: the karigars and the work out with them, a tab rather than a menu item: hidden in the
 * account menu it went unused. Only for roles that may see karigars. A shop has no workshop: its
 * supplier's catalogue takes that place.
 */
@Composable
internal fun visibleTabs(): List<MainTab> = buildList {
    add(MainTab.INVENTORY)
    add(MainTab.ORDERS)
    if (seesWorkshop()) add(MainTab.WORKSHOP)
    if (isShop()) add(MainTab.SUPPLIER)
}

/** The chosen tab, held above the navigation host because the rail sits outside the main screen. */
class MainTabState(initial: MainTab = MainTab.INVENTORY) {
    var tab by mutableStateOf(initial)
        private set

    /** Order requests waiting for a decision, counted on the Orders tab. Set by the main screen, which follows them. */
    var waiting by mutableIntStateOf(0)

    private val again = Channel<MainTab>(Channel.CONFLATED)

    /** The current tab tapped once more: its list goes back to the top. */
    val reselected = again.receiveAsFlow()

    fun select(chosen: MainTab) {
        if (chosen == tab) again.trySend(chosen) else tab = chosen
    }
}

@Composable
fun rememberMainTabState(): MainTabState = rememberSaveable(
    saver = Saver(save = { it.tab.name }, restore = { MainTabState(MainTab.valueOf(it)) })
) { MainTabState() }
// #endregion

/** A destination's icon, filled when chosen, with the number of waiting requests on Orders. */
@Composable
internal fun TabIcon(tab: MainTab, selected: Boolean, waiting: Int) {
    BadgedBox(
        badge = {
            if (tab == MainTab.ORDERS && waiting > 0) {
                Badge(Modifier.semantics { contentDescription = if (waiting == 1) "1 request waiting" else "$waiting requests waiting" }) {
                    Text(waiting.toString(), Modifier.clearAndSetSemantics { })
                }
            }
        }
    ) { Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null) }
}

// #region Rail

/**
 * [content] with the navigation rail at its side when the window is wide, unchanged otherwise.
 * The same tree either way, so folding or resizing the window keeps what is on screen.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WithNavigationRail(state: MainTabState, content: @Composable () -> Unit) {
    val rail = showsNavigationRail()
    // Not the keyboard: the items would be squeezed out of a short window while typing.
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    Row(Modifier.fillMaxSize()) {
        if (rail) {
            WideNavigationRail(
                colors = WideNavigationRailDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                windowInsets = insets.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)
            ) {
                visibleTabs().forEach { tab ->
                    val selected = state.tab == tab
                    WideNavigationRailItem(
                        selected = selected,
                        onClick = { state.select(tab) },
                        icon = { TabIcon(tab, selected, state.waiting) },
                        label = { Text(tab.title, maxLines = 1) },
                        railExpanded = false
                    )
                }
            }
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(if (rail) Modifier.consumeWindowInsets(insets.only(WindowInsetsSides.Start)) else Modifier),
            propagateMinConstraints = true
        ) { content() }
    }
}
// #endregion
