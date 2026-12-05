/**
 * @file BuyerHomeScreen.kt
 * @description What a buyer shop sees (stage 3): its supplier's catalogue - only the designs
 *   chosen for it, with photos, name, category and sizes. No prices, no stock. Read-only;
 *   the basket and order requests come in stage 4.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. STATE
 * 3. SCREEN
 * 4. PIECES
 */
package com.sc.biap.ui.buyer

// #region 1. Imports
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.storage.FirebaseStorage
import com.sc.biap.data.company.CompanyRoot
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.titleLargeStrong
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
// #endregion

// #region 2. State
data class ShownDesign(val id: String, val name: String, val category: String, val sizes: List<String>, val photos: List<String>)

private sealed interface Shelf {
    data object Loading : Shelf
    data object NoSupplier : Shelf
    data class Removed(val supplier: String) : Shelf
    data class Ready(val supplierCid: String, val supplier: String, val designs: List<ShownDesign>) : Shelf
}

/** The buyer's shelf, followed live: supplier, link status, and the designs shown to this shop. */
@Composable
private fun rememberShelf(shop: String): Shelf {
    var supplier by remember { mutableStateOf<Pair<String, String>?>(null) }
    var supplierKnown by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf<Boolean?>(null) }
    var designs by remember { mutableStateOf<List<ShownDesign>?>(null) }
    val db = FirebaseFirestore.getInstance()

    DisposableEffect(shop) {
        // ponytail: the first supplier only - a shop has exactly one until stage 6.
        val l = db.collection("companies/$shop/suppliers").addSnapshotListener { s, _ ->
            supplier = s?.documents?.firstOrNull()?.let { it.id to it.getString("name").orEmpty() }
            supplierKnown = s != null
        }
        onDispose { l.remove() }
    }
    DisposableEffect(supplier?.first) {
        val cid = supplier?.first
        val ls = mutableListOf<ListenerRegistration>()
        if (cid != null) {
            ls += db.document("companies/$cid/buyers/$shop").addSnapshotListener { s, _ ->
                active = s?.getString("status") == "active"
            }
            ls += db.collection("companies/$cid/shopCatalogue").whereArrayContains("visibleTo", shop)
                .addSnapshotListener { s, _ ->
                    designs = s?.documents?.map {
                        @Suppress("UNCHECKED_CAST")
                        ShownDesign(
                            id = it.id,
                            name = it.getString("name").orEmpty(),
                            category = it.getString("category").orEmpty(),
                            sizes = (it.get("sizes") as? List<String>).orEmpty(),
                            photos = (it.get("photos") as? List<String>).orEmpty()
                        )
                    }?.sortedBy { it.name.lowercase() } ?: designs
                }
        }
        onDispose { ls.forEach { it.remove() } }
    }
    val s = supplier
    return when {
        !supplierKnown -> Shelf.Loading
        s == null -> Shelf.NoSupplier
        active == false -> Shelf.Removed(s.second)
        active == null || designs == null -> Shelf.Loading
        else -> Shelf.Ready(s.first, s.second, designs.orEmpty())
    }
}

/** A shared photo as a local file, downloaded once per phone. */
@Composable
private fun shopPhoto(supplier: String, designId: String, key: String?): File? {
    val context = LocalContext.current
    return produceState<File?>(null, supplier, designId, key) {
        if (key == null) return@produceState
        value = withContext(Dispatchers.IO) {
            val file = File(context.cacheDir, "shop/$supplier/$designId/$key")
            if (file.length() > 0) return@withContext file
            file.parentFile?.mkdirs()
            runCatching {
                FirebaseStorage.getInstance().reference.child("shop/$supplier/$designId/$key").getFile(file).await()
                file
            }.getOrNull()
        }
    }.value
}
// #endregion

// #region 3. Screen
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BuyerHomeScreen() {
    val prefix by CompanyRoot.prefix.collectAsStateWithLifecycle()
    val shop = prefix.orEmpty().removePrefix("companies/").removeSuffix("/")
    val shelf = rememberShelf(shop)
    var open by remember { mutableStateOf<ShownDesign?>(null) }
    BackHandler(enabled = open != null) { open = null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            open != null -> open!!.name
                            shelf is Shelf.Ready -> shelf.supplier
                            else -> "Catalogue"
                        },
                        style = MaterialTheme.typography.titleLargeStrong
                    )
                },
                navigationIcon = {
                    if (open != null) IconButton(onClick = { open = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = { FirebaseAuth.getInstance().signOut() }) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign out")
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val s = shelf) {
                Shelf.Loading -> LoadingIndicator(Modifier.align(Alignment.Center))

                Shelf.NoSupplier -> Message("You are not linked to a supplier yet.")

                is Shelf.Removed -> Message("${s.supplier}'s catalogue is no longer shared with you.")

                is Shelf.Ready -> when {
                    open != null -> DesignPage(s.supplierCid, open!!)

                    s.designs.isEmpty() -> Message("Nothing to show yet. ${s.supplier} hasn't chosen any designs for you.")

                    else -> LazyColumn(
                        contentPadding = PaddingValues(AtelierSpacing.Base),
                        verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
                    ) {
                        items(s.designs, key = { it.id }) { d -> DesignRow(s.supplierCid, d) { open = d } }
                    }
                }
            }
        }
    }
}
// #endregion

// #region 4. Pieces
@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(AtelierSpacing.Base), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

// Same shape as the catalogue's CatalogueRow, so a buyer's list reads as the same app.
@Composable
private fun DesignRow(supplier: String, d: ShownDesign, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(scheme.surfaceContainer)
            .clickable(onClick = onOpen)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Photo(
            supplier,
            d.id,
            d.photos.firstOrNull(),
            d.name,
            Modifier.size(width = 104.dp, height = 138.dp).clip(RoundedCornerShape(26.dp)).background(scheme.surfaceContainerHighest)
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                d.name,
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                letterSpacing = (-0.5).sp
            )
            if (d.category.isNotBlank()) {
                Text(d.category.uppercase(), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, letterSpacing = 1.2.sp)
            }
            Text(d.sizes.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DesignPage(supplier: String, d: ShownDesign) {
    val pager = rememberPagerState { d.photos.size.coerceAtLeast(1) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(AtelierSpacing.Base), verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)) {
        HorizontalPager(pager, Modifier.fillMaxWidth().aspectRatio(3f / 4f)) { i ->
            Photo(supplier, d.id, d.photos.getOrNull(i), d.name, Modifier.fillMaxSize().clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
        }
        Text(d.name, style = MaterialTheme.typography.headlineMediumEmphasized, letterSpacing = (-0.8).sp)
        if (d.category.isNotBlank()) Text(d.category, style = MaterialTheme.typography.bodyMedium)
        Text("Sizes: " + d.sizes.joinToString(" · ").ifBlank { "-" }, style = MaterialTheme.typography.bodyMedium)
        Text("Call your supplier for prices and to order.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Photo(supplier: String, designId: String, key: String?, name: String, modifier: Modifier) {
    val file = shopPhoto(supplier, designId, key)
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            key == null -> Text("No photo", style = MaterialTheme.typography.bodySmall)
            file == null -> LoadingIndicator()
            else -> AsyncImage(model = file, contentDescription = name, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}
// #endregion
