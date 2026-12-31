/**
 * @file BuyersScreen.kt
 * @description Owner and Admin: the shops this company supplies. Invite a shop, choose the
 *   designs each one sees, stop sharing with one. Buyers never see prices or stock.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. SCREEN
 * 3. PIECES
 */
package com.sc.biap.ui.buyers

// #region 1. Imports
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddBusiness
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumExtendedFloatingActionButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.data.InviteStore
import com.sc.biap.data.company.CompanyRoot
import com.sc.biap.data.company.ShopCatalogue
import com.sc.biap.security.AppLock
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthField
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.DesignRow
import com.sc.biap.ui.components.EmptyState
import com.sc.biap.ui.components.FabClearance
import com.sc.biap.ui.components.LoadingState
import com.sc.biap.ui.components.ScreenScaffold
import com.sc.biap.ui.components.SectionHeader
import com.sc.biap.ui.components.isShortWindow
import com.sc.biap.ui.components.itemMotion
import com.sc.biap.util.isOnline
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
// #endregion

// #region 2. Screen
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BuyersScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val buyers by ShopCatalogue.buyers.collectAsStateWithLifecycle()
    val entries by ShopCatalogue.entries.collectAsStateWithLifecycle()
    val data by DefaultDataRepository.getInstance(context).biData.collectAsStateWithLifecycle()
    // Null until the first read answers, so "No buyers yet" never flashes first.
    var invites by remember { mutableStateOf<List<InviteStore.Invite>?>(null) }
    var inviting by rememberSaveable { mutableStateOf(false) }
    // Held by id, so an open sheet or question survives turning the phone.
    var choosing by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var withdrawing by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbars = remember { SnackbarHostState() }
    fun report(failure: String?) {
        if (!failure.isNullOrEmpty()) scope.launch { snackbars.showSnackbar(failure) }
    }
    suspend fun refreshInvites() {
        invites = InviteStore.pending().filter { it.kind == "buyer" }
    }
    LaunchedEffect(Unit) { refreshInvites() }

    // Sharing leaves BIAP; without this bracket the app lock would greet you on the way back.
    val share = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { AppLock.endTrustedFlow() }

    val listState = rememberLazyListState()
    val atTop by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }
    val short = isShortWindow()

    ScreenScaffold(
        title = "Buyers",
        onBack = onBack,
        floatingActionButton = {
            MediumExtendedFloatingActionButton(
                onClick = { inviting = true },
                expanded = atTop && !short,
                icon = { Icon(Icons.Default.AddBusiness, contentDescription = "Invite a shop") },
                text = { Text("Invite a shop") }
            )
        },
        snackbarHost = { SnackbarHost(snackbars) },
        modifier = modifier
    ) { padding ->
        val waiting = invites
        if (waiting == null && buyers.isEmpty()) {
            LoadingState(Modifier.fillMaxSize().padding(padding))
            return@ScreenScaffold
        }
        if (buyers.isEmpty() && waiting.isNullOrEmpty()) {
            EmptyState(
                Icons.Default.AddBusiness,
                "No buyers yet",
                "Invite a shop to share your designs with it. It never sees prices, stock or karigars",
                modifier = Modifier.fillMaxSize().padding(padding)
            )
            return@ScreenScaffold
        }
        val (active, stopped) = buyers.partition { it.active }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(
                start = AtelierSpacing.Base,
                end = AtelierSpacing.Base,
                top = AtelierSpacing.Compact,
                bottom = FabClearance
            ),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            item {
                Text(
                    "Each shop sees only the designs you choose for it: name, category, sizes and photos. Never prices, stock or karigars",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = AtelierSpacing.Compact)
                )
            }
            itemsIndexed(active, key = { _, it -> it.cid }) { i, b ->
                BuyerRow(
                    modifier = itemMotion(),
                    buyer = b,
                    index = i,
                    count = active.size,
                    sees = entries.values.count { b.cid in it.visibleTo },
                    onChoose = { choosing = b.cid },
                    onRemove = { removing = b.cid }
                )
            }
            if (!waiting.isNullOrEmpty()) {
                item { SectionHeader("Waiting to join") }
                itemsIndexed(waiting, key = { _, it -> it.key }) { i, invite ->
                    SegmentedListItem(
                        modifier = itemMotion(),
                        shapes = ListItemDefaults.segmentedShapes(i, waiting.size),
                        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        supportingContent = { Text(invite.contact) },
                        trailingContent = {
                            TextButton(shapes = ButtonDefaults.shapes(), onClick = { withdrawing = invite.key }) { Text("Withdraw") }
                        }
                    ) { Text(invite.buyerShopName.orEmpty(), style = MaterialTheme.typography.titleMediumEmphasized) }
                }
            }
            if (stopped.isNotEmpty()) {
                item { SectionHeader("No longer sharing") }
                itemsIndexed(stopped, key = { _, it -> it.cid }) { i, b ->
                    SegmentedListItem(
                        modifier = itemMotion(),
                        shapes = ListItemDefaults.segmentedShapes(i, stopped.size),
                        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        supportingContent = { Text("Sees none of your designs. Invite them to share again.") }
                    ) { Text(b.name, style = MaterialTheme.typography.titleMediumEmphasized) }
                }
            }
        }
    }

    if (inviting) {
        InviteShopSheet(
            onDismiss = { inviting = false },
            onInvited = { text ->
                inviting = false
                scope.launch { refreshInvites() }
                AppLock.beginTrustedFlow()
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                runCatching { share.launch(Intent.createChooser(send, "Send the invite")) }.onFailure {
                    AppLock.endTrustedFlow()
                    report("Invite saved, but no app could send it")
                }
            }
        )
    }
    buyers.firstOrNull { it.cid == choosing }?.let { b ->
        ChooseDesignsSheet(
            buyer = b,
            designs = data.designs.filter { !it.isArchived }.sortedBy { it.name.lowercase() },
            // A plain set, which can be kept while the phone turns.
            shownNow = entries.filterValues { b.cid in it.visibleTo }.keys.toSet(),
            onDismiss = { choosing = null }
        )
    }
    buyers.firstOrNull { it.cid == removing }?.let { b ->
        DangerDialog(
            title = "Stop sharing with ${b.name}?",
            body = "They can no longer see any of your designs, straight away. You can invite them again later.",
            verb = "Stop sharing",
            onDismiss = { removing = null },
            onConfirm = {
                removing = null
                scope.launch { report(ShopCatalogue.removeBuyer(context, b)) }
            }
        )
    }
    invites?.firstOrNull { it.key == withdrawing }?.let { invite ->
        DangerDialog(
            title = "Withdraw this invite?",
            body = "${invite.contact} can no longer join with it. You can invite them again",
            verb = "Withdraw",
            onDismiss = { withdrawing = null },
            onConfirm = {
                withdrawing = null
                scope.launch {
                    report(InviteStore.revoke(invite.key))
                    refreshInvites()
                }
            }
        )
    }
}
// #endregion

// #region 3. Pieces
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BuyerRow(
    buyer: ShopCatalogue.Buyer,
    index: Int,
    count: Int,
    sees: Int,
    onChoose: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    SegmentedListItem(
        modifier = modifier,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        supportingContent = {
            // The slot lays its children over each other, so they need a column of their own.
            Column {
                Text("Sees $sees design${if (sees == 1) "" else "s"}")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                    FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = onChoose) { Text("Choose designs") }
                    TextButton(shapes = ButtonDefaults.shapes(), onClick = onRemove) { Text("Stop sharing") }
                }
            }
        }
    ) { Text(buyer.name, style = MaterialTheme.typography.titleMediumEmphasized) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InviteShopSheet(onDismiss: () -> Unit, onInvited: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shop = rememberTextFieldState()
    val contact = rememberTextFieldState()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    AtelierSheet(onDismiss, openFully = true, busy = busy, dirty = shop.text.isNotEmpty() || contact.text.isNotEmpty()) {
        Text("Invite a shop", style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.semantics { heading() })
        Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)) {
            AuthField(
                shop,
                "Shop name",
                required = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                supportingText = "For example Sharma Garments",
                container = MaterialTheme.colorScheme.surfaceContainerHighest
            )
            AuthField(
                contact,
                "Phone number or Google email",
                required = true,
                isError = error.isNotEmpty(),
                errorText = error,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
                supportingText = "The buyer's, for example 98765 43210 or name@gmail.com",
                container = MaterialTheme.colorScheme.surfaceContainerHighest
            )
        }
        Text(
            "They sign in with exactly this number (SMS code) or this Google account. " +
                "The invite lasts 7 days; your messaging app opens with it ready to send.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        AuthErrorLine(error)
        AuthPrimaryAction(
            label = "Create invite",
            loadingLabel = "Creating…",
            isLoading = busy,
            enabled = true,
            onClick = {
                val key = InviteStore.keyFor(contact.text.toString())
                if (key == null) {
                    error = "Type a phone number or an email address"
                    return@AuthPrimaryAction
                }
                if (!isOnline(context)) {
                    error = "You are offline. Connect to the internet to create an invite"
                    return@AuthPrimaryAction
                }
                val shopName = shop.text.toString()
                busy = true
                error = ""
                scope.launch {
                    val supplier = runCatching {
                        com.google.firebase.firestore.FirebaseFirestore.getInstance().document(CompanyRoot.MOVED_TO).get().await().getString("name")
                    }.getOrNull() ?: "us"
                    error = InviteStore.inviteBuyer(key, shopName, supplier).orEmpty()
                    busy = false
                    if (error.isEmpty()) {
                        val me = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.displayName?.takeIf { it.isNotBlank() } ?: supplier
                        val invite = InviteStore.Invite(key, com.sc.biap.data.AccessLevel.OWNER, me, kind = "buyer", buyerShopName = shopName.trim())
                        onInvited(InviteStore.buyerMessageFor(invite, supplier))
                    }
                }
            }
        )
        TextButton(shapes = ButtonDefaults.shapes(), enabled = !busy, onClick = onDismiss, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Cancel")
        }
    }
}

/** The designs one shop sees: the row toggles, and Save stays pinned under the list. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ChooseDesignsSheet(buyer: ShopCatalogue.Buyer, designs: List<Design>, shownNow: Set<String>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shown by rememberSaveable(buyer.cid) { mutableStateOf(shownNow) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val count = designs.count { it.id in shown }
    AtelierSheet(onDismiss, scrollable = false, openFully = true, busy = busy, dirty = shown != shownNow) {
        Text("Designs ${buyer.name} sees", style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.semantics { heading() })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$count of ${designs.size} chosen", style = MaterialTheme.typography.titleMediumEmphasized, modifier = Modifier.weight(1f))
            TextButton(shapes = ButtonDefaults.shapes(), onClick = { shown = designs.map { it.id }.toSet() }) { Text("All") }
            TextButton(shapes = ButtonDefaults.shapes(), onClick = { shown = emptySet() }) { Text("None") }
        }
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            itemsIndexed(designs, key = { _, it -> it.id }) { i, d ->
                DesignRow(
                    d,
                    i,
                    designs.size,
                    modifier = itemMotion(),
                    checked = d.id in shown,
                    onCheckedChange = { shown = if (it) shown + d.id else shown - d.id },
                    container = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            }
        }
        AuthErrorLine(error)
        AuthPrimaryAction(
            label = "Show $count design${if (count == 1) "" else "s"} to ${buyer.name}",
            loadingLabel = "Saving…",
            isLoading = busy,
            enabled = true,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                busy = true
                scope.launch {
                    error = ShopCatalogue.setBuyerDesigns(context, buyer.cid, shown, designs).orEmpty()
                    busy = false
                    if (error.isEmpty()) onDismiss()
                }
            }
        )
    }
}
// #endregion
