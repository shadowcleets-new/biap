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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddBusiness
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.InviteStore
import com.sc.biap.data.company.CompanyRoot
import com.sc.biap.data.company.ShopCatalogue
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.bodyMediumStrong
import com.sc.biap.theme.titleLargeStrong
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
// #endregion

// #region 2. Screen
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BuyersScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val buyers by ShopCatalogue.buyers.collectAsStateWithLifecycle()
    val entries by ShopCatalogue.entries.collectAsStateWithLifecycle()
    val data by DefaultDataRepository.getInstance(context).biData.collectAsStateWithLifecycle()
    var invites by remember { mutableStateOf(emptyList<InviteStore.Invite>()) }
    var inviting by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf<ShopCatalogue.Buyer?>(null) }
    var removing by remember { mutableStateOf<ShopCatalogue.Buyer?>(null) }
    var message by remember { mutableStateOf("") }
    suspend fun refreshInvites() {
        invites = InviteStore.pending().filter { it.kind == "buyer" }
    }
    LaunchedEffect(Unit) { refreshInvites() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Buyers", style = MaterialTheme.typography.titleLargeStrong) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { inviting = true },
                icon = { Icon(Icons.Default.AddBusiness, contentDescription = null) },
                text = { Text("Invite a shop") }
            )
        },
        modifier = modifier
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(AtelierSpacing.Base),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
        ) {
            item {
                Text(
                    "Each shop sees only the designs you choose for it: name, category, sizes and photos. Never prices, stock or karigars.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (message.isNotEmpty()) item { Text(message, color = MaterialTheme.colorScheme.error) }
            if (buyers.isEmpty() && invites.isEmpty()) {
                item { Text("No buyers yet. Tap Invite a shop to add your first one.", style = MaterialTheme.typography.bodyMedium) }
            }
            items(buyers, key = { it.cid }) { b ->
                val sees = entries.values.count { b.cid in it.visibleTo }
                BuyerRow(
                    buyer = b,
                    sees = sees,
                    onChoose = { choosing = b },
                    onRemove = { removing = b }
                )
            }
            if (invites.isNotEmpty()) {
                item { Text("Waiting to join", style = MaterialTheme.typography.bodyMediumStrong) }
                items(invites, key = { it.key }) { inv ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${inv.buyerShopName} · ${inv.contact}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(shapes = ButtonDefaults.shapes(), onClick = {
                            scope.launch {
                                message = InviteStore.revoke(inv.key).orEmpty()
                                refreshInvites()
                            }
                        }) { Text("Withdraw") }
                    }
                }
            }
        }
    }

    if (inviting) {
        InviteShopDialog(
            onDismiss = { inviting = false },
            onInvited = { text ->
                inviting = false
                scope.launch { refreshInvites() }
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Send the invite"))
            }
        )
    }
    choosing?.let { b ->
        ChooseDesignsSheet(
            buyer = b,
            designs = data.designs.filter { !it.isArchived }.sortedBy { it.name.lowercase() },
            shownNow = entries.filterValues { b.cid in it.visibleTo }.keys,
            onDismiss = { choosing = null }
        )
    }
    removing?.let { b ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Stop sharing with ${b.name}?") },
            text = { Text("They can no longer see any of your designs, straight away. You can invite them again later.") },
            confirmButton = {
                TextButton(shapes = ButtonDefaults.shapes(), onClick = {
                    removing = null
                    scope.launch { message = ShopCatalogue.removeBuyer(context, b).orEmpty() }
                }) { Text("Stop sharing") }
            },
            dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = { removing = null }) { Text("Cancel") } }
        )
    }
}
// #endregion

// #region 3. Pieces
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BuyerRow(buyer: ShopCatalogue.Buyer, sees: Int, onChoose: () -> Unit, onRemove: () -> Unit) {
    Card(
        shape = AtelierShapes.CornerLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(AtelierSpacing.Base), verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
            Text(buyer.name, style = MaterialTheme.typography.bodyMediumStrong)
            Text(
                if (buyer.active) "Sees $sees design${if (sees == 1) "" else "s"}" else "Not sharing any more",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (buyer.active) {
                Row(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                    Button(shapes = ButtonDefaults.shapes(), onClick = onChoose) { Text("Choose designs") }
                    OutlinedButton(shapes = ButtonDefaults.shapes(), onClick = onRemove) { Text("Stop sharing") }
                }
            }
        }
    }
}

@Composable
private fun InviteShopDialog(onDismiss: () -> Unit, onInvited: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var shop by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Invite a shop") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                OutlinedTextField(
                    value = shop,
                    onValueChange = { shop = it },
                    label = { Text("Shop name") },
                    placeholder = { Text("Sharma Garments") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = contact,
                    onValueChange = { contact = it },
                    label = { Text("Buyer's phone number or Google email") },
                    placeholder = { Text("98765 43210 or name@gmail.com") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "They sign in with exactly this number (SMS code) or this Google account. " +
                        "The invite lasts 7 days; your messaging app opens with it ready to send.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(shapes = ButtonDefaults.shapes(), enabled = !busy, onClick = {
                val key = InviteStore.keyFor(contact)
                if (key == null) {
                    error = "Type a phone number or an email address."
                    return@TextButton
                }
                busy = true
                scope.launch {
                    val supplier = runCatching {
                        com.google.firebase.firestore.FirebaseFirestore.getInstance().document(CompanyRoot.MOVED_TO).get().await().getString("name")
                    }.getOrNull() ?: "us"
                    error = InviteStore.inviteBuyer(key, shop, supplier).orEmpty()
                    busy = false
                    if (error.isEmpty()) {
                        val me = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.displayName?.takeIf { it.isNotBlank() } ?: supplier
                        val invite = InviteStore.Invite(key, com.sc.biap.data.AccessLevel.OWNER, me, kind = "buyer", buyerShopName = shop.trim())
                        onInvited(InviteStore.buyerMessageFor(invite, supplier))
                    }
                }
            }) { Text(if (busy) "Inviting..." else "Invite") }
        },
        dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) { Text("Cancel") } }
    )
}

// Mirrors the Catalogue PDF sheet: expanded only, "Designs · N of M" with All / None, a list
// bounded so the Save button always stays on screen, 48 x 60 thumbnails, the row toggles.
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ChooseDesignsSheet(buyer: ShopCatalogue.Buyer, designs: List<com.sc.biap.data.Design>, shownNow: Set<String>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    var shown by remember { mutableStateOf(shownNow) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val count = designs.count { it.id in shown }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Designs ${buyer.name} sees", style = MaterialTheme.typography.headlineSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Designs · $count of ${designs.size}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(shapes = ButtonDefaults.shapes(), onClick = { shown = designs.map { it.id }.toSet() }) { Text("All") }
                TextButton(shapes = ButtonDefaults.shapes(), onClick = { shown = emptySet() }) { Text("None") }
            }
            // Bounded, so the Save button below always stays on screen.
            LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                items(designs, key = { it.id }) { d ->
                    val on = d.id in shown
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(value = on, role = Role.Checkbox) { shown = if (it) shown + d.id else shown - d.id }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(width = 48.dp, height = 60.dp).clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) { com.sc.biap.ui.main.DesignThumbnail(d, 48.dp) }
                        Text(d.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        // The row toggles; the box only shows the state.
                        Checkbox(checked = on, onCheckedChange = null)
                    }
                }
            }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            Button(
                shapes = ButtonDefaults.shapes(),
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                onClick = {
                    busy = true
                    scope.launch {
                        error = ShopCatalogue.setBuyerDesigns(context, buyer.cid, shown, designs).orEmpty()
                        busy = false
                        if (error.isEmpty()) onDismiss()
                    }
                }
            ) { Text(if (busy) "Saving..." else "Show $count design${if (count == 1) "" else "s"} to ${buyer.name}") }
        }
    }
}
// #endregion
