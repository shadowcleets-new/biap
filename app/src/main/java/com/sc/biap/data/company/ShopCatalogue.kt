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
import android.os.SystemClock
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Source
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.storageMetadata
import com.sc.biap.data.Bin
import com.sc.biap.data.BinEntry
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.util.DriveImageStore
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
// #endregion

object ShopCatalogue {
    // #region 2. State
    data class Buyer(val cid: String, val name: String, val active: Boolean)

    private const val TAG = "ShopCatalogue"

    /** Said when an Undo could not put a design back in front of its buyers. */
    const val NOT_SHARED_AGAIN = "The design is back, but your buyers cannot see it. Open Who can see on its page to share it again."

    // How often an Undo that is still waiting asks the server.
    private const val QUICK_ROUNDS = 60
    private const val QUICK_CHECK_MS = 1_000L
    private const val SLOW_CHECK_MS = 15_000L
    private const val AWAY_ROUNDS = 30
    private const val MAX_REFUSALS = 3
    private val root = CompanyRoot.MOVED_TO
    private val db get() = FirebaseFirestore.getInstance()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writing = Mutex()

    private val _entries = MutableStateFlow<Map<String, ShopEntry>>(emptyMap())
    val entries: StateFlow<Map<String, ShopEntry>> = _entries.asStateFlow()

    private val _buyers = MutableStateFlow<List<Buyer>>(emptyList())
    val buyers: StateFlow<List<Buyer>> = _buyers.asStateFlow()

    /** Designs an Undo is putting back in front of buyers, by id; also in [pendingFile]. */
    private val pendingShares = MutableStateFlow<Map<String, PendingShare>>(emptyMap())

    /** Copies this phone took down, in this run of the app only. */
    private val removedHere = ConcurrentHashMap<String, RemovedCopy>()

    /** This account's own file. Not backed up: another phone must not carry on this one's Undo. */
    private var pendingFile: File? = null
    private var following = SupervisorJob()

    private var listeners = listOf<ListenerRegistration>()
    private var job: Job? = null

    /** Which of the two listeners have answered at least once since start. */
    private val loaded = MutableStateFlow(emptySet<String>())

    /** Designs whose Undo was given up on, and that nobody has shared since. */
    val notSharedAgain: Flow<Set<String>> = combine(pendingShares, _entries, loaded) { pending, copies, got ->
        if (got.size < 2) emptySet() else pending.values.filter { it.failed && it.designId !in copies }.map { it.designId }.toSet()
    }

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
                    // Shared since, by hand or on another phone: nothing left to say.
                    if (!s.metadata.isFromCache) {
                        val shared = _entries.value.keys
                        changePending { all -> all.filterNot { (id, p) -> p.failed && id in shared } }
                        // What was taken down before this copy says nothing about who sees it now.
                        shared.forEach { removedHere.remove(it) }
                    }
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
        resumePending(context.applicationContext)
        val repo = DefaultDataRepository.getInstance(context)
        // Renames, archiving, the bin and buyer changes reach the copies on their own.
        //
        // NEVER BEFORE EVERYTHING HAS LOADED. reconcile() removes copies whose design or buyers
        // it cannot see, so running it against a catalogue still loading, or a buyer list not
        // yet arrived, would delete every copy. It waits for the database, both listeners, and
        // a non-empty catalogue or bin. With the catalogue empty, only binned designs' copies
        // are touched.
        job = scope.launch {
            // _buyers is here so that a new or removed shop reaches the copies at once, and
            // pendingShares because a design waiting on an Undo is left alone until that ends.
            val copies = combine(_entries, pendingShares) { all, _ -> all }
            combine(repo.isDatabaseReady, repo.biData, copies, loaded, _buyers) { ready, data, current, got, _ ->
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

    /** An Undo the app was closed on, usually offline, carries on. */
    private fun resumePending(context: Context) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val file = File(context.noBackupFilesDir, "share-again-$uid-${CompanyRoot.CID}.json")
        val kept = if (file.exists()) PendingShare.decode(runCatching { file.readText() }.getOrDefault("")) else emptyList()
        synchronized(pendingShares) {
            pendingFile = file
            pendingShares.value = kept.associateBy { it.designId }
        }
        kept.filterNot { it.failed }.forEach { follow(context, it) }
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
        removedHere.clear()
        // Only from memory: the file keeps them for the next start.
        following.cancel()
        following = SupervisorJob()
        synchronized(pendingShares) {
            pendingFile = null
            pendingShares.value = emptyMap()
        }
    }
    // #endregion

    // #region 3. Actions

    /** "Who can see this" on a design. Null on success, else a reason to show. */
    suspend fun setVisibility(context: Context, design: Design, v: Visibility): String? = attempt {
        // A choice made by hand outranks an Undo still on its way.
        changePending { it - design.id }
        removedHere.remove(design.id)
        write(context, listOf(ShopPlan.set(design, v, activeBuyers())), _entries.value)
    }

    /** "Designs this buyer sees". Null on success, else a reason to show. */
    suspend fun setBuyerDesigns(context: Context, buyer: String, shown: Set<String>, designs: List<Design>): String? = attempt {
        val changes = ShopPlan.forBuyer(buyer, shown, designs, _entries.value, activeBuyers())
        changePending { it - changes.map { c -> c.designId }.toSet() }
        changes.forEach { removedHere.remove(it.designId) }
        write(context, changes, _entries.value)
    }

    /** Who sees [designId] now, to remember before it is binned or archived. Null when nobody does. */
    fun sharedWith(designId: String): Visibility? = (
        _entries.value[designId]?.visibility ?: pendingShares.value[designId]?.takeIf { !it.failed }?.before
        )?.takeUnless { it.isNobody }

    /**
     * Undo of a move to the bin or of archiving, for a design somebody saw [before]: shares it
     * again with whoever [ShopPlan.whoSeesAgain] is sure of. Only for that Undo; a design
     * restored later is shared again by hand.
     *
     * Returns at once. The work goes on in the background, over closing the app if need be, and
     * [notSharedAgain] lists the design if it cannot be done, or if who saw it is not certain.
     */
    fun shareAgain(context: Context, designId: String, before: Visibility) {
        val p = PendingShare(designId, before.allBuyers, before.chosen, at = System.currentTimeMillis())
        changePending { it + (designId to p) }
        follow(context.applicationContext, p)
    }

    /** The owner has been told that [designId] was not shared again. */
    fun saidNotShared(designId: String) = changePending { if (it[designId]?.failed == true) it - designId else it }

    /**
     * Waits, for as long as it takes, until the server has the design back, then writes its copy.
     * A copy written earlier would be removed again: by this phone, as older than the bin entry,
     * or by one that still sees the design binned or archived.
     */
    private fun follow(context: Context, p: PendingShare) = CoroutineScope(Dispatchers.IO + following).launch {
        val repo = DefaultDataRepository.getInstance(context)
        fun end() = changePending { if (it[p.designId] == p) it - p.designId else it }
        var rounds = 0
        var refusals = 0
        var awayRounds = 0
        // Ends when shared by hand meanwhile, or by a newer Undo.
        while (pendingShares.value[p.designId] == p) {
            if (repo.isDatabaseReady.value) {
                val data = repo.biData.value
                val design = (data.designs + data.binned).firstOrNull { it.id == p.designId }
                val entry = data.bin.firstOrNull { it.id == Bin.itemEntryId(p.designId) }
                val live = design != null && !design.isArchived && entry?.isBinned != true
                // The phone's own restore takes a moment to show; after that, not live means gone.
                awayRounds = if (live) 0 else awayRounds + 1
                if (p.isTakenBack(design, entry) || awayRounds > AWAY_ROUNDS) return@launch end()
                if (live && loaded.value.size == 2 && settledOnServer(design!!, entry)) {
                    when (putBack(context, design, p)) {
                        PutBack.DONE -> return@launch end()
                        PutBack.NOT_CERTAIN -> refusals = MAX_REFUSALS
                        PutBack.REFUSED -> refusals++
                        PutBack.TRY_AGAIN -> Unit
                    }
                    if (refusals >= MAX_REFUSALS) {
                        changePending { if (it[p.designId] == p) it + (p.designId to p.copy(failed = true)) else it }
                        return@launch
                    }
                }
            }
            // Quick while an answer is likely, then easy on the battery.
            delay(if (rounds++ < QUICK_ROUNDS) QUICK_CHECK_MS else SLOW_CHECK_MS)
        }
    }

    private enum class PutBack { DONE, NOT_CERTAIN, REFUSED, TRY_AGAIN }

    /** Writes the copy for a finished Undo. Everything it rests on is read from the server, and once more as it writes. */
    private suspend fun putBack(context: Context, design: Design, p: PendingShare): PutBack = writing.withLock {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@withLock PutBack.TRY_AGAIN
        val ref = db.document("$root/shopCatalogue/${design.id}")
        try {
            val seen = ref.get(Source.SERVER).await().takeIf { it.exists() }?.let(::entryOf)
            val removed = removedHere[design.id]
            val who = ShopPlan.whoSeesAgain(seen, removed, SystemClock.elapsedRealtime()) ?: return@withLock PutBack.NOT_CERTAIN
            val active = db.collection("$root/buyers").get(Source.SERVER).await()
                .documents.filter { it.getString("status") == "active" }.map { it.id }.toSet()
            val entry = (ShopPlan.set(design, who, active) as? ShopChange.Put)?.entry ?: return@withLock PutBack.DONE
            // Photos first, as in write(). One that did not upload is left to the next pass.
            val photos = entry.photos.filter { it in seen?.photos.orEmpty() || copyPhoto(context, design.id, it) }
            val written = db.runTransaction { tx ->
                val now = tx.get(ref).takeIf { it.exists() }?.let(::entryOf)
                val stillSure = now == seen && (seen != null || removed?.isFresh(SystemClock.elapsedRealtime()) == true)
                // The photos took a while: anything chosen meanwhile, here or elsewhere, comes first.
                if (!stillSure || pendingShares.value[p.designId] != p) return@runTransaction false
                val visibleTo = entry.visibleTo.filter { tx.get(db.document("$root/buyers/$it")).getString("status") == "active" }
                if (who.allBuyers || visibleTo.isNotEmpty()) {
                    val copy = entry.copy(photos = photos, visibleTo = visibleTo)
                    tx.set(ref, copy.toMap() + mapOf("updatedAt" to FieldValue.serverTimestamp(), "updatedBy" to uid))
                }
                true
            }.await()
            if (written) {
                removedHere.remove(design.id)
                PutBack.DONE
            } else {
                PutBack.TRY_AGAIN
            }
        } catch (e: FirebaseFirestoreException) {
            Log.w(TAG, "not shared again: ${e.message}")
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) PutBack.REFUSED else PutBack.TRY_AGAIN
        }
    }

    /** Whether the server has the design live, with its bin entry closed and dated. False offline. */
    private suspend fun settledOnServer(design: Design, entry: BinEntry?): Boolean = runCatching {
        val doc = db.document("$root/designs/${design.id}").get(Source.SERVER).await()
        val live = doc.exists() && !doc.metadata.hasPendingWrites() &&
            (doc.getLong("deletedAt") ?: 0L) == 0L &&
            (doc.getLong("archivedAt") ?: 0L) == 0L &&
            (doc.getLong("archiveUpdatedAt") ?: 0L) >= design.archiveUpdatedAt
        when {
            !live -> false

            entry == null -> true

            entry.serverAt <= 0L -> false

            else -> {
                val bin = db.document("$root/catalogue/${entry.id}").get(Source.SERVER).await()
                !bin.metadata.hasPendingWrites() &&
                    (bin.getLong("binnedAt") ?: 0L) == 0L &&
                    (bin.getLong("restoredAt") ?: 0L) >= entry.restoredAt
            }
        }
    }.getOrDefault(false)

    /** Changes what is pending, in memory and on the phone together. */
    private fun changePending(change: (Map<String, PendingShare>) -> Map<String, PendingShare>) {
        synchronized(pendingShares) {
            val next = change(pendingShares.value)
            if (next == pendingShares.value) return
            pendingShares.value = next
            val file = pendingFile ?: return
            runCatching {
                val temp = File(file.path + ".tmp")
                temp.writeText(PendingShare.encode(next.values))
                check(temp.renameTo(file)) { "rename failed" }
            }.onFailure { Log.w(TAG, "pending shares not kept: ${it.message}") }
        }
    }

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
            // An Undo is deciding about this one, from what the server's copy says.
            if (background && pendingShares.value[c.designId]?.failed == false) continue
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
                    val seen = current[c.designId]
                    if (background && seen != null) {
                        if (!takeDown(c.designId, seen)) continue
                    } else {
                        db.document("$root/shopCatalogue/${c.designId}").delete().await()
                    }
                    before.forEach { deletePhoto(c.designId, it) }
                }
            }
        }
    }

    /**
     * Removes the copy only if it is still the one [seen], and remembers it, so an Undo knows for
     * certain who saw the design. False when it had changed: the change brings a fresh pass.
     */
    private suspend fun takeDown(designId: String, seen: ShopEntry): Boolean {
        val ref = db.document("$root/shopCatalogue/$designId")
        val removed = try {
            db.runTransaction { tx ->
                val copy = tx.get(ref)
                (copy.exists() && entryOf(copy) == seen).also { if (it) tx.delete(ref) }
            }.await()
        } catch (e: FirebaseFirestoreException) {
            // Offline: queued instead, and then nothing is certain about it.
            Log.i(TAG, "copy removed without a check: ${e.message}")
            ref.delete().await()
            return true
        }
        if (removed) removedHere[designId] = RemovedCopy(seen.visibility, SystemClock.elapsedRealtime())
        return removed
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
