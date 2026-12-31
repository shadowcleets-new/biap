/**
 * @file ShopCatalogue.kt
 * @description The supplier side of buyers: the buyer-safe copies (companies/main/shopCatalogue),
 *   the buyer shops (companies/main/buyers), and their photos (Storage shop/main/<design>/).
 *   Runs on the phones of Owner, Admin and Manager once the company has moved. ShopPlan
 *   decides every change; this file only reads and writes. Writes are idempotent, so
 *   several phones running it at once is harmless.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. STATE
 * 3. ACTIONS
 * 4. WRITING
 */
package com.sc.biap.data.company

// #region 1. Imports
import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Source
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.storageMetadata
import com.sc.biap.data.Bin
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.util.DriveImageStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
// #endregion

object ShopCatalogue {
    // #region 2. State
    data class Buyer(val cid: String, val name: String, val active: Boolean)

    private const val TAG = "ShopCatalogue"
    private const val SHARE_AGAIN_WAIT_MS = 60_000L
    private const val SERVER_CHECK_MS = 1_000L
    private val root = CompanyRoot.MOVED_TO
    private val db get() = FirebaseFirestore.getInstance()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writing = Mutex()

    private val _entries = MutableStateFlow<Map<String, ShopEntry>>(emptyMap())
    val entries: StateFlow<Map<String, ShopEntry>> = _entries.asStateFlow()

    private val _buyers = MutableStateFlow<List<Buyer>>(emptyList())
    val buyers: StateFlow<List<Buyer>> = _buyers.asStateFlow()

    /** Designs an Undo is putting back in front of buyers, and who saw them before. */
    private val sharingAgain = MutableStateFlow<Map<String, Visibility>>(emptyMap())

    private var listeners = listOf<ListenerRegistration>()
    private var job: Job? = null

    /** Which of the two listeners have answered at least once since start. */
    private val loaded = MutableStateFlow(emptySet<String>())

    fun activeBuyers(): Set<String> = _buyers.value.filter { it.active }.map { it.cid }.toSet()

    @OptIn(FlowPreview::class)
    @Synchronized
    fun start(context: Context) {
        if (listeners.isNotEmpty()) return
        listeners = listOf(
            db.collection("$root/shopCatalogue").addSnapshotListener { s, e ->
                if (e != null) Log.w(TAG, "copies: ${e.message}")
                if (s != null) {
                    _entries.value = s.documents.associate { it.id to entryOf(it) }
                    loaded.value += "entries"
                }
            },
            db.collection("$root/buyers").addSnapshotListener { s, e ->
                if (e != null) Log.w(TAG, "buyers: ${e.message}")
                if (s != null) {
                    _buyers.value = s.documents
                        .map { Buyer(it.id, it.getString("name").orEmpty(), it.getString("status") == "active") }
                        .sortedBy { it.name.lowercase() }
                    loaded.value += "buyers"
                }
            }
        )
        val repo = DefaultDataRepository.getInstance(context)
        // Renames, archiving, the bin and buyer changes reach the copies on their own.
        //
        // NEVER BEFORE EVERYTHING HAS LOADED. reconcile() removes copies whose design or buyers
        // it cannot see, so running it against a catalogue still loading, or a buyer list not
        // yet arrived, would delete every copy. It waits for the database, both listeners, and
        // a non-empty catalogue or bin. With the catalogue empty, only binned designs' copies
        // are touched.
        job = scope.launch {
            // _buyers is here so that a new or removed shop reaches the copies at once.
            combine(repo.isDatabaseReady, repo.biData, _entries, loaded, _buyers) { ready, data, current, got, _ ->
                val binnedAt = ShopPlan.binnedAt(data.bin)
                if (ready && got.size == 2 && (data.designs.isNotEmpty() || binnedAt.isNotEmpty())) {
                    val seen = if (data.designs.isEmpty()) current.filterKeys { it in binnedAt } else current
                    Triple(data.designs, seen, binnedAt)
                } else {
                    null
                }
            }
                .debounce(2_000)
                .collect { picture ->
                    val (designs, current, binnedAt) = picture ?: return@collect
                    // A failed write is tried again at the next change; it must not end this job.
                    runCatching { write(context, plan(designs, current, activeBuyers(), binnedAt), current, background = true) }
                        .onFailure { Log.w(TAG, "copies not updated: ${it.message}") }
                }
        }
    }

    @Synchronized
    fun stop() {
        listeners.forEach { it.remove() }
        listeners = emptyList()
        job?.cancel()
        job = null
        _entries.value = emptyMap()
        _buyers.value = emptyList()
        loaded.value = emptySet()
        sharingAgain.value = emptyMap()
    }
    // #endregion

    // #region 3. Actions

    /** "Who can see this" on a design. Null on success, else a reason to show. */
    suspend fun setVisibility(context: Context, design: Design, v: Visibility): String? = attempt {
        // A choice made by hand outranks an Undo still on its way.
        sharingAgain.update { it - design.id }
        write(context, listOf(ShopPlan.set(design, v, activeBuyers())), _entries.value)
    }

    /** "Designs this buyer sees". Null on success, else a reason to show. */
    suspend fun setBuyerDesigns(context: Context, buyer: String, shown: Set<String>, designs: List<Design>): String? = attempt {
        val changes = ShopPlan.forBuyer(buyer, shown, designs, _entries.value, activeBuyers())
        sharingAgain.update { it - changes.map { c -> c.designId }.toSet() }
        write(context, changes, _entries.value)
    }

    /** Who sees [designId] now, to remember before it is binned or archived. Null when nobody does. */
    fun sharedWith(designId: String): Visibility? = (sharingAgain.value[designId] ?: _entries.value[designId]?.visibility)?.takeUnless { it.isNobody }

    /**
     * Undo of a move to the bin or of archiving: shares the design with exactly who saw it
     * [before]. Only for that Undo; a design restored later is shared again by hand.
     *
     * It waits until the server has the design back. A copy written earlier would be removed
     * again: by this phone, as older than the bin entry, or by one that still sees the design
     * binned or archived. Runs on when the screen is left. Null on success, or when something
     * newer replaced it; else a reason to show.
     */
    suspend fun shareAgain(context: Context, designId: String, before: Visibility): String? = scope.async {
        sharingAgain.update { it + (designId to before) }
        fun wanted() = sharingAgain.value[designId] == before
        try {
            val repo = DefaultDataRepository.getInstance(context)
            var design: Design? = null
            withTimeoutOrNull(SHARE_AGAIN_WAIT_MS) {
                while (design == null && wanted()) {
                    design = if (loaded.value.size == 2) settledOnServer(repo, designId) else null
                    if (design == null) delay(SERVER_CHECK_MS)
                }
            }
            val live = design
            when {
                // Shared by hand meanwhile, or signed out.
                !wanted() -> null

                live != null -> attempt {
                    // As if there were no copy: its photos may be gone, and it needs a newer time.
                    write(context, listOf(ShopPlan.set(live, before, activeBuyers())), emptyMap())
                }?.let { NOT_SHARED_AGAIN }

                // Binned or archived once more: nothing to share.
                repo.biData.value.designs.none { it.id == designId && !it.isArchived } -> null

                else -> NOT_SHARED_AGAIN
            }
        } finally {
            sharingAgain.update { if (it[designId] == before) it - designId else it }
        }
    }.await()

    private const val NOT_SHARED_AGAIN = "The design is back, but your buyers cannot see it. Open Who can see on its page to share it again."

    /** The design, once the server has it live with its bin entry closed and dated; null until then. */
    private suspend fun settledOnServer(repo: DefaultDataRepository, designId: String): Design? = runCatching {
        val data = repo.biData.value
        val design = data.designs.firstOrNull { it.id == designId && !it.isArchived } ?: return@runCatching null
        val doc = db.document("$root/designs/$designId").get(Source.SERVER).await()
        val live = doc.exists() && !doc.metadata.hasPendingWrites() &&
            (doc.getLong("deletedAt") ?: 0L) == 0L &&
            (doc.getLong("archivedAt") ?: 0L) == 0L &&
            (doc.getLong("archiveUpdatedAt") ?: 0L) >= design.archiveUpdatedAt
        val entry = data.bin.firstOrNull { it.id == Bin.itemEntryId(designId) }
        when {
            !live -> null

            entry == null -> design

            entry.serverAt <= 0L -> null

            else -> {
                val bin = db.document("$root/catalogue/${entry.id}").get(Source.SERVER).await()
                val closed = !bin.metadata.hasPendingWrites() &&
                    (bin.getLong("binnedAt") ?: 0L) == 0L &&
                    (bin.getLong("restoredAt") ?: 0L) >= entry.restoredAt
                design.takeIf { closed }
            }
        }
    }.getOrNull()

    /**
     * Stop sharing with a shop: its link becomes "removed", and it is taken out of every
     * copy straight away. The Storage rules rely on that second part.
     */
    suspend fun removeBuyer(context: Context, buyer: Buyer): String? = attempt {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: error("not signed in")
        db.document("$root/buyers/${buyer.cid}")
            .update(mapOf("status" to "removed", "changedBy" to uid, "changedAt" to FieldValue.serverTimestamp())).await()
        val data = DefaultDataRepository.getInstance(context).biData.value
        write(context, plan(data.designs, _entries.value, activeBuyers() - buyer.cid, ShopPlan.binnedAt(data.bin)), _entries.value)
        Audit.log("Stopped sharing the catalogue with ${buyer.name}")
    }

    // An action built on a half-loaded picture would overwrite other buyers' access.
    private suspend fun attempt(block: suspend () -> Unit): String? = if (loaded.value.size < 2) {
        "Still loading your buyers. Try again in a moment."
    } else {
        try {
            block()
            null
        } catch (e: Exception) {
            Log.w(TAG, "refused: ${e.message}")
            "That did not go through. Check the internet and try again."
        }
    }
    // #endregion

    // #region 4. Writing

    /** ShopPlan's changes, less the deletions that only this phone being behind would cause. */
    private suspend fun plan(designs: List<Design>, current: Map<String, ShopEntry>, buyers: Set<String>, binnedAt: Map<String, Long>): List<ShopChange> {
        val local = designs.map { it.id }.toSet()
        return ShopPlan.reconcile(designs, current, buyers, binnedAt).filterNot {
            ShopPlan.needsServerCheck(it, local, current, binnedAt) && aliveOnServer(it.designId)
        }
    }

    // Unknown (offline) counts as alive: keeping a copy a little longer beats deleting a share.
    private suspend fun aliveOnServer(designId: String): Boolean = runCatching {
        val doc = db.document("$root/designs/$designId").get(Source.SERVER).await()
        doc.exists() && (doc.getLong("deletedAt") ?: 0L) == 0L
    }.getOrDefault(true)

    private suspend fun write(
        context: Context,
        changes: List<ShopChange>,
        current: Map<String, ShopEntry>,
        background: Boolean = false
    ) = writing.withLock {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@withLock
        for (c in changes) {
            // Worked out before waiting for the lock: a copy written since must not be undone by
            // it. That write brings a fresh round of its own.
            if (background && _entries.value[c.designId] != current[c.designId]) continue
            val before = current[c.designId]?.photos.orEmpty()
            when (c) {
                is ShopChange.Put -> {
                    // Photos first: a buyer must never see a copy whose photo is not there yet.
                    // A photo that did not upload is left out, so the next pass tries it again.
                    val missing = (c.entry.photos - before.toSet()).filterNot { copyPhoto(context, c.designId, it) }
                    val entry = c.entry.copy(photos = c.entry.photos - missing.toSet())
                    // Writing an unchanged copy would wake this job again, endlessly.
                    if (entry.toMap() == current[c.designId]?.toMap()) continue
                    db.document("$root/shopCatalogue/${c.designId}")
                        .set(entry.toMap() + mapOf("updatedAt" to FieldValue.serverTimestamp(), "updatedBy" to uid)).await()
                    (before - entry.photos.toSet()).forEach { deletePhoto(c.designId, it) }
                }

                is ShopChange.Delete -> {
                    db.document("$root/shopCatalogue/${c.designId}").delete().await()
                    before.forEach { deletePhoto(c.designId, it) }
                }
            }
        }
    }

    private fun photoRef(designId: String, key: String) = FirebaseStorage.getInstance().reference.child("shop/${CompanyRoot.CID}/$designId/$key")

    // Write-once: an existing copy is refused by the rules, and that counts as done.
    private suspend fun copyPhoto(context: Context, designId: String, key: String): Boolean {
        val file = DriveImageStore.ensureLocal(context, key) ?: run {
            Log.w(TAG, "no local copy of $key to share")
            return false
        }
        return runCatching { photoRef(designId, key).putFile(Uri.fromFile(file), storageMetadata { contentType = "image/jpeg" }).await() }
            .fold(
                onSuccess = { true },
                onFailure = {
                    Log.i(TAG, "$key not copied: ${it.message}")
                    (it as? StorageException)?.errorCode == StorageException.ERROR_NOT_AUTHORIZED
                }
            )
    }

    private suspend fun deletePhoto(designId: String, key: String) {
        runCatching { photoRef(designId, key).delete().await() }
    }

    @Suppress("UNCHECKED_CAST")
    private fun entryOf(d: DocumentSnapshot) = ShopEntry(
        name = d.getString("name").orEmpty(),
        category = d.getString("category").orEmpty(),
        sizes = (d.get("sizes") as? List<String>).orEmpty(),
        photos = (d.get("photos") as? List<String>).orEmpty(),
        allBuyers = d.getBoolean("allBuyers") == true,
        visibleTo = (d.get("visibleTo") as? List<String>).orEmpty(),
        // Estimated while this phone's own write is in flight, or it would read as very old.
        updatedAt = d.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L
    )
    // #endregion
}
