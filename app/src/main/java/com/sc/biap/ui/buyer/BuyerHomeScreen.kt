/**
 * @file BuyerHomeScreen.kt
 * @description A buyer shop's Supplier tab (stage 3): its supplier's catalogue - only the
 *   designs chosen for it, with photos, name, category and sizes. No prices, no stock.
 *   An Owner, Admin or Manager picks quantities and sends an order request (BuyerRequests.kt).
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. STATE
 * 3. SCREEN
 * 4. PIECES
 */
package com.sc.biap.ui.buyer

// #region 1. Imports
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.storage.FirebaseStorage
import com.sc.biap.data.DesignPhoto
import com.sc.biap.data.company.CompanyRoot
import com.sc.biap.data.company.OrderRequest
import com.sc.biap.data.company.RequestLine
import com.sc.biap.data.company.Requests
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthBackButton
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.canShare
import com.sc.biap.ui.components.EmptyState
import com.sc.biap.ui.components.ErrorState
import com.sc.biap.ui.components.LoadingState
import com.sc.biap.ui.components.isShortWindow
import com.sc.biap.ui.design.PhotoViewer
import com.sc.biap.update.HoldUpdate
import com.sc.biap.util.SizeUtils
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
// #endregion

private val ThumbWidth = 104.dp
private val ThumbHeight = 138.dp

// #region 2. State
internal data class ShownDesign(val id: String, val name: String, val category: String, val sizes: List<String>, val photos: List<String>)

/** This shop and its supplier, by company id. */
internal data class SupplierLink(val shop: String, val supplierCid: String)

internal sealed interface Shelf {
    /** Known whenever the supplier is, so the shop's own requests stay in reach without the designs. */
    val link: SupplierLink? get() = null

    data object Loading : Shelf
    data object NoSupplier : Shelf
    data class Removed(override val link: SupplierLink, val supplier: String) : Shelf
    data class Failed(override val link: SupplierLink?, val retry: () -> Unit) : Shelf
    data class Ready(override val link: SupplierLink, val supplier: String, val designs: List<ShownDesign>) : Shelf
}

/** The buyer's shelf, followed live: supplier, link status, and the designs shown to this shop. */
@Composable
internal fun rememberShelf(): Shelf {
    val prefix by CompanyRoot.prefix.collectAsStateWithLifecycle()
    val shop = prefix.orEmpty().removePrefix("companies/").removeSuffix("/")
    var supplier by remember { mutableStateOf<Pair<String, String>?>(null) }
    var supplierKnown by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf<Boolean?>(null) }
    var designs by remember { mutableStateOf<List<ShownDesign>?>(null) }
    var failed by remember { mutableStateOf(false) }
    // An empty answer from the phone's own cache means "offline", not "nothing there".
    var suppliersOffline by remember { mutableStateOf(false) }
    var designsOffline by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val db = FirebaseFirestore.getInstance()

    DisposableEffect(shop, attempt) {
        // ponytail: the first supplier only - a shop has exactly one until stage 6.
        val l = db.collection("companies/$shop/suppliers").addSnapshotListener(MetadataChanges.INCLUDE) { s, e ->
            if (e != null) failed = true
            suppliersOffline = s != null && s.isEmpty && s.metadata.isFromCache
            supplier = s?.documents?.firstOrNull()?.let { it.id to it.getString("name").orEmpty() }
            supplierKnown = s != null && !suppliersOffline
        }
        onDispose { l.remove() }
    }
    DisposableEffect(supplier?.first, attempt) {
        val cid = supplier?.first
        val ls = mutableListOf<ListenerRegistration>()
        if (cid != null) {
            ls += db.document("companies/$cid/buyers/$shop").addSnapshotListener { s, e ->
                if (e != null) failed = true
                if (s != null) active = s.getString("status") == "active"
            }
            ls += db.collection("companies/$cid/shopCatalogue").whereArrayContains("visibleTo", shop)
                .addSnapshotListener(MetadataChanges.INCLUDE) { s, e ->
                    if (e != null) failed = true
                    designsOffline = s != null && s.isEmpty && s.metadata.isFromCache
                    designs = s?.takeUnless { designsOffline }?.documents?.map {
                        @Suppress("UNCHECKED_CAST")
                        ShownDesign(
                            id = it.id,
                            name = it.getString("name").orEmpty(),
                            category = it.getString("category").orEmpty(),
                            sizes = SizeUtils.sortSizes((it.get("sizes") as? List<String>).orEmpty()),
                            photos = (it.get("photos") as? List<String>).orEmpty()
                        )
                    }?.sortedBy { it.name.lowercase() } ?: designs
                }
        }
        onDispose { ls.forEach { it.remove() } }
    }
    val s = supplier
    val link = s?.let { SupplierLink(shop, it.first) }
    return when {
        // Before the failure: once sharing stops, the server also refuses the designs query.
        s != null && link != null && active == false -> Shelf.Removed(link, s.second)

        failed || suppliersOffline || designsOffline -> Shelf.Failed(link) {
            failed = false
            supplierKnown = false
            active = null
            designs = null
            attempt++
        }

        !supplierKnown -> Shelf.Loading

        s == null || link == null -> Shelf.NoSupplier

        active == null || designs == null -> Shelf.Loading

        else -> Shelf.Ready(link, s.second, designs.orEmpty())
    }
}

private fun shopFile(context: Context, supplier: String, designId: String, key: String) = File(context.cacheDir, "shop/$supplier/$designId/$key")

/** A shared photo as a local file, downloaded once per phone. Null while it downloads. */
@Composable
private fun shopPhoto(supplier: String, designId: String, key: String?, attempt: Int): Result<File>? {
    val context = LocalContext.current
    return produceState<Result<File>?>(null, supplier, designId, key, attempt) {
        if (key == null) return@produceState
        value = null
        value = withContext(Dispatchers.IO) {
            val file = shopFile(context, supplier, designId, key)
            if (file.length() > 0) return@withContext Result.success(file)
            file.parentFile?.mkdirs()
            // Downloaded aside and renamed, so a cut-off download is never taken for the photo.
            val part = File(file.path + ".part")
            runCatching {
                FirebaseStorage.getInstance().reference.child("shop/$supplier/$designId/$key").getFile(part).await()
                check(part.renameTo(file)) { "could not keep $key" }
                file
            }
        }
    }.value
}
// #endregion

// #region 3. Screen

/** The Supplier tab. The main screen owns the header, so this is the list, one design, or my requests. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SupplierTab(
    shelf: Shelf,
    bottomClearance: Dp,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    /** The request a tapped notification is about, until [onRequestOpened]. */
    openRequest: String? = null,
    onRequestOpened: () -> Unit = {}
) {
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var showRequests by rememberSaveable { mutableStateOf(false) }
    var reviewing by rememberSaveable { mutableStateOf(false) }
    // "design id / size" to pieces. A HashMap so it survives rotation.
    var basket by rememberSaveable { mutableStateOf<Map<String, Int>>(HashMap()) }
    val ready = shelf as? Shelf.Ready
    val open = ready?.designs?.firstOrNull { it.id == openId }
    val canOrder = canShare()
    var retry by remember { mutableIntStateOf(0) }
    val link = shelf.link.takeIf { canOrder }
    // Once sharing stops, the server refuses the shop its own requests: show what the phone kept.
    val sharing = shelf !is Shelf.Removed
    val requests by remember<Flow<Result<List<OrderRequest>>>>(link, sharing, retry) {
        when {
            link == null -> emptyFlow()
            sharing -> Requests.follow(link.supplierCid, link.shop)
            else -> flow { emit(Requests.saved(link.supplierCid, link.shop)) }
        }
    }.collectAsStateWithLifecycle(null)
    var focusId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(openRequest, reviewing) {
        // A request being written is finished or closed first.
        if (openRequest == null || reviewing) return@LaunchedEffect
        focusId = openRequest
        openId = null
        showRequests = true
        onRequestOpened()
    }
    // Only what is still shared is sent: a design or size taken away drops out.
    val lines = ready?.designs.orEmpty().flatMap { d ->
        d.sizes.mapNotNull { size -> basket["${d.id}/$size"]?.let { RequestLine(d.id, d.name, size, it) } }
    }
    val setQuantity = { designId: String, size: String, n: Int ->
        val key = "$designId/$size"
        basket = if (n > 0) basket + (key to n) else basket - key
    }
    val leaveRequests = {
        showRequests = false
        focusId = null
    }
    val requestsOpen = showRequests && link != null
    BackHandler(enabled = open != null || requestsOpen) { if (open != null) openId = null else leaveRequests() }
    // An update closes the app, and this has not been sent yet.
    if (lines.isNotEmpty()) HoldUpdate()

    val myRequests: @Composable () -> Unit = {
        val waiting = requests?.getOrNull().orEmpty().count { it.status == "SENT" }
        SegmentedListItem(
            onClick = { showRequests = true },
            shapes = ListItemDefaults.segmentedShapes(0, 1),
            colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            supportingContent = { Text(if (waiting > 0) "$waiting waiting for your supplier" else "What you have sent, and the answers") },
            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) }
        ) { Text("My requests", style = MaterialTheme.typography.titleMediumEmphasized) }
    }

    Column(modifier.fillMaxSize().padding(bottom = bottomClearance)) {
        // The designs list has it as its first row; everything else shown in its place, above.
        if (link != null && !requestsOpen && open == null && ready?.designs.isNullOrEmpty()) {
            Box(Modifier.padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Compact)) { myRequests() }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (link != null && requestsOpen && open == null) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.padding(horizontal = AtelierSpacing.Base),
                        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AuthBackButton(leaveRequests)
                        Text("My requests", style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.semantics { heading() })
                    }
                    MyRequests(link.supplierCid, requests, sharing, focusId) { retry++ }
                }
            } else {
                when (val s = shelf) {
                    Shelf.Loading -> LoadingState()

                    is Shelf.Failed -> ErrorState("Your supplier's designs did not load. Check your connection.", s.retry)

                    Shelf.NoSupplier -> Nothing("No supplier yet", "You are not linked to a supplier. Ask your supplier for an invite.")

                    is Shelf.Removed -> Nothing("Not shared any more", "${s.supplier}'s designs are no longer shared with you. Ask them to share again.")

                    is Shelf.Ready -> when {
                        open != null -> Column(Modifier.fillMaxSize()) {
                            Box(Modifier.padding(horizontal = AtelierSpacing.Base)) { AuthBackButton { openId = null } }
                            DesignPage(s.link.supplierCid, open, canOrder, { basket["${open.id}/$it"] ?: 0 }) { size, n -> setQuantity(open.id, size, n) }
                        }

                        s.designs.isEmpty() -> Nothing("Nothing to show yet", "${s.supplier} has not chosen any designs for you. Ask them to share some.")

                        else -> LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(AtelierSpacing.Base),
                            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
                        ) {
                            if (link != null) item(key = "requests") { myRequests() }
                            items(s.designs, key = { it.id }) { d ->
                                DesignRow(s.link.supplierCid, d, picked = lines.filter { it.designId == d.id }.sumOf { it.quantity }) { openId = d.id }
                            }
                        }
                    }
                }
            }
        }
        if (lines.isNotEmpty() && !requestsOpen) {
            val total = lines.sumOf { it.quantity }
            AuthPrimaryAction(
                label = "Review request · $total ${if (total == 1) "piece" else "pieces"}",
                loadingLabel = "",
                isLoading = false,
                enabled = true,
                onClick = { reviewing = true },
                modifier = Modifier.padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Compact)
            )
        }
    }
    if (reviewing && ready != null) {
        RequestSheet(
            ready.link.supplierCid,
            ready.link.shop,
            lines,
            onQuantity = { line, n -> setQuantity(line.designId, line.size, n) },
            onDismiss = { reviewing = false }
        ) {
            reviewing = false
            basket = HashMap()
            openId = null
            showRequests = true
        }
    }
}
// #endregion

// #region 4. Pieces
@Composable
private fun Nothing(title: String, body: String) {
    EmptyState(Icons.Default.Storefront, title, body)
}

private fun sizeLine(sizes: List<String>): String = sizes.joinToString(" · ") { SizeUtils.label(it) }

// Same shape as the catalogue's CatalogueRow, so a buyer's list reads as the same app.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DesignRow(supplier: String, d: ShownDesign, picked: Int, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AtelierShapes.CornerLarge)
            .background(scheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(AtelierSpacing.Base),
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Base)
    ) {
        Photo(
            supplier,
            d.id,
            d.photos.firstOrNull(),
            d.name,
            Modifier.size(width = ThumbWidth, height = ThumbHeight).clip(AtelierShapes.CornerSmall).background(scheme.surfaceContainerHighest)
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro)) {
            Text(
                d.name,
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (d.category.isNotBlank()) {
                Text(d.category, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
            Text(sizeLine(d.sizes), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            if (picked > 0) Text("$picked picked", style = MaterialTheme.typography.labelLargeEmphasized, color = scheme.primary)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DesignPage(supplier: String, d: ShownDesign, canOrder: Boolean, quantity: (String) -> Int, onQuantity: (String, Int) -> Unit) {
    val pager = rememberPagerState { d.photos.size.coerceAtLeast(1) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // The page a tapped photo is on, while it is open full screen.
    var viewing by rememberSaveable(d.id) { mutableStateOf<Int?>(null) }
    viewing?.let { at ->
        // Only the photos already on this phone, with the pages they are on.
        val onPhone = remember(at) {
            d.photos.withIndex().filter { (_, key) -> shopFile(context, supplier, d.id, key).length() > 0 }
        }
        if (onPhone.isEmpty()) viewing = null
        PhotoViewer(
            photos = onPhone.map { DesignPhoto(localPath = shopFile(context, supplier, d.id, it.value).path) },
            startAt = onPhone.indexOfFirst { it.index == at }.coerceAtLeast(0),
            name = d.name
        ) { page ->
            viewing = null
            onPhone.getOrNull(page)?.let { scope.launch { pager.scrollToPage(it.index) } }
        }
    }
    val photos = @Composable { modifier: Modifier ->
        HorizontalPager(pager, modifier) { i ->
            Photo(
                supplier,
                d.id,
                d.photos.getOrNull(i),
                d.name,
                Modifier.fillMaxSize().clip(AtelierShapes.CornerLarge).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                canRetry = true,
                onOpen = { viewing = i }
            )
        }
    }
    val details = @Composable {
        // The same move as a swipe, for anyone who cannot swipe.
        if (d.photos.size > 1) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                    enabled = pager.currentPage > 0
                ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous photo") }
                Text("Photo ${pager.currentPage + 1} of ${d.photos.size}", style = MaterialTheme.typography.bodyMedium)
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                    enabled = pager.currentPage < d.photos.lastIndex
                ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next photo") }
            }
        }
        Text(d.name, style = MaterialTheme.typography.headlineMediumEmphasized, modifier = Modifier.semantics { heading() })
        if (d.category.isNotBlank()) Text(d.category, style = MaterialTheme.typography.bodyMedium)
        if (canOrder) {
            d.sizes.forEach { size -> QuantityRow(size, d.name, quantity(size), { onQuantity(size, it) }) }
        } else {
            Text("Sizes: " + sizeLine(d.sizes).ifBlank { "none listed" }, style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            if (canOrder) {
                "Prices are not shown here. Ask your supplier for them."
            } else {
                "Prices are not shown here. An Owner, Admin or Manager of your shop can send an order request."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (isShortWindow()) {
        // On its side: the photo stays put beside the sizes, instead of pushing them off the screen.
        Row(Modifier.fillMaxSize().padding(horizontal = AtelierSpacing.Base), horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Base)) {
            photos(Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.weight(2f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)) { details() }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(AtelierSpacing.Base), verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)) {
            photos(Modifier.fillMaxWidth().aspectRatio(3f / 4f))
            details()
        }
    }
}

/** [canRetry] and [onOpen] are off in a list row, where the whole row is already one tap target. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Photo(
    supplier: String,
    designId: String,
    key: String?,
    name: String,
    modifier: Modifier,
    canRetry: Boolean = false,
    onOpen: (() -> Unit)? = null
) {
    var attempt by remember(key) { mutableIntStateOf(0) }
    val result = shopPhoto(supplier, designId, key, attempt)
    val file = result?.getOrNull()
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            key == null -> Text("No photo", style = MaterialTheme.typography.bodySmall)

            result == null -> LoadingIndicator()

            file != null -> AsyncImage(
                model = file,
                contentDescription = name,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (onOpen == null) Modifier else Modifier.clickable(onClickLabel = "Open full screen", role = Role.Button, onClick = onOpen)),
                contentScale = ContentScale.Crop
            )

            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Photo did not load", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                if (canRetry) FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = { attempt++ }) { Text("Try again") }
            }
        }
    }
}
// #endregion
