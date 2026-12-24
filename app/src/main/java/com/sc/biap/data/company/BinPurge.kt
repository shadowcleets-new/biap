/**
 * @file BinPurge.kt
 * @description Deleting what is in the bin for good: the 30-day sweep, Delete forever and
 *   Empty bin. Owner and Admin only, online only. One transaction marks the bin entry purged
 *   and strips the company's records together, so a restore can never meet half an item. The
 *   photo files go afterwards, a step that is safe to repeat.
 *
 * [TABLE OF CONTENTS]
 * 1. STATE
 * 2. ENTRY POINTS
 * 3. PURGING
 * 4. PHOTO FILES
 */
package com.sc.biap.data.company

// #region Imports
import android.content.Context
import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import com.google.firebase.storage.FirebaseStorage
import com.sc.biap.data.Bin
import com.sc.biap.data.BinEntry
import com.sc.biap.data.BinType
import com.sc.biap.data.BusinessIntelligenceData
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.DiscardedData
import com.sc.biap.util.DriveImageStore
import com.sc.biap.util.isOnline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
// #endregion

/** A purge's writes, given how to mark a bin entry purged. */
private typealias Writes = ((DocumentReference, String) -> Unit) -> Unit

object BinPurge {
    // #region 1. State
    private const val TAG = "BinPurge"
    const val CLOCK = "catalogue/clock"
    private const val SWEEP_EVERY_MS = 3_600_000L

    private val db get() = FirebaseFirestore.getInstance()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    @Volatile
    private var lastSweep = 0L

    private val _busy = MutableStateFlow(false)

    /** True while Delete forever or Empty bin is running; kept here so rotation keeps it. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _failure = MutableStateFlow<String?>(null)
    val failure: StateFlow<String?> = _failure.asStateFlow()

    fun clearFailure() {
        _failure.value = null
    }

    private fun writes(block: Writes) = block

    /** Who is purging and in which company, taken once so a switch cannot mix two. */
    private class Session(val uid: String, val prefix: String, val caps: Caps) {
        fun doc(path: String) = db.document(CompanyRoot.path(path, prefix))
        fun stillCurrent() = FirebaseAuth.getInstance().currentUser?.uid == uid && CompanyRoot.prefix.value == prefix
    }

    private fun session(): Session? {
        val m = Membership.state.value as? MemberState.Member ?: return null
        val prefix = CompanyRoot.prefix.value ?: return null
        if (!m.isActive || !m.role.canManageAccess) return null
        return Session(m.uid, prefix, m.caps)
    }
    // #endregion

    // #region 2. Entry points

    /** Delete forever and Empty bin. The reason for any failure arrives in [failure]. */
    fun deleteForever(context: Context, entryIds: List<String>) {
        if (entryIds.isEmpty() || !_busy.compareAndSet(expect = false, update = true)) return
        val app = context.applicationContext
        scope.launch {
            try {
                _failure.value = purgeNow(app, entryIds)
            } finally {
                _busy.value = false
            }
        }
    }

    private suspend fun purgeNow(context: Context, entryIds: List<String>): String? {
        if (!isOnline(context)) return "You are offline. Connect to the internet to delete forever."
        val s = session() ?: return "Only an Owner or Admin can delete forever"
        return lock.withLock {
            val done = mutableListOf<BinEntry>()
            var failed = 0
            val all = DefaultDataRepository.getInstance(context).biData.value.bin.associateBy { it.id }
            // Designs first: their removed photos and sizes go with them.
            for (entry in entryIds.mapNotNull(all::get).sortedBy { it.type != BinType.DESIGN }) {
                if (!s.stillCurrent()) return@withLock "The account changed, so deleting stopped"
                try {
                    if (purge(context, s, entry, dueAt = null)) done += entry else failed++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "${entry.id} not deleted: ${e.message}")
                    failed++
                }
            }
            deletePhotos(context, s, done)
            CompanySync.kick()
            when {
                failed == 0 -> null
                entryIds.size == 1 -> "It was not deleted. It may still be syncing, or was restored on another phone. Try again in a moment."
                else -> "$failed of ${entryIds.size} items were not deleted. Try again in a moment."
            }
        }
    }

    /** Called after a live sync. Purges what has been in the bin for 30 days of server time. */
    fun sweepSoon(context: Context) {
        val now = System.currentTimeMillis()
        if (now - lastSweep < SWEEP_EVERY_MS) return
        val app = context.applicationContext
        scope.launch {
            try {
                sweep(app)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "sweep failed, it runs again later: ${e.message}")
            }
        }
    }

    private suspend fun sweep(context: Context) = lock.withLock {
        val s = session() ?: return@withLock
        if (!isOnline(context)) return@withLock
        purgeDiscarded(context, s)
        val data = DefaultDataRepository.getInstance(context).biData.value
        // A type from a newer build is left for that build: its records are not known here.
        val binned = data.bin.filter { it.isBinned && it.serverAt > 0L && it.type in BinType.ALL }
        val earlier = data.bin.filter { it.isPurged && (it.type == BinType.DESIGN || it.type == BinType.PHOTO) }
        if (binned.isEmpty() && earlier.isEmpty()) return@withLock
        lastSweep = System.currentTimeMillis()

        val done = mutableListOf<BinEntry>()
        if (binned.isNotEmpty()) {
            val serverNow = serverNow(s) ?: return@withLock
            for (entry in binned.filter { Bin.isDue(it.serverAt, serverNow) }.sortedBy { it.type != BinType.DESIGN }) {
                if (!s.stillCurrent()) return@withLock
                if (purge(context, s, entry, dueAt = serverNow)) done += entry
            }
        }
        // Earlier purges too: one cut short left its files behind.
        deletePhotos(context, s, earlier + done)
        if (done.isNotEmpty()) CompanySync.kick()
    }
    // #endregion

    // #region 3. Purging

    /** Discarded offline data, after 30 days by this phone's clock and only if the server agrees. */
    private suspend fun purgeDiscarded(context: Context, s: Session) {
        val dir = context.getDatabasePath(DiscardedData.GUEST).parentFile ?: return
        val now = System.currentTimeMillis()
        val due = DiscardedData.list(dir).filter { Bin.isDue(it.at, now) }
        if (due.isEmpty()) return
        val serverNow = serverNow(s) ?: return
        due.filter { Bin.isDue(it.at, serverNow) }.forEach { DiscardedData.delete(dir, it.file) }
    }

    /** The server's own time, written and read back. */
    private suspend fun serverNow(s: Session): Long? {
        val clock = s.doc(CLOCK)
        clock.set(mapOf("at" to FieldValue.serverTimestamp(), CompanyDocs.WRITER to s.uid)).await()
        return millis(clock.get(Source.SERVER).await(), "at").takeIf { it > 0L }
    }

    private fun millis(doc: DocumentSnapshot, field: String): Long = when (val v = doc.get(field)) {
        is Timestamp -> v.toDate().time
        is Number -> v.toLong()
        else -> 0L
    }

    /**
     * False when the company no longer has it in the bin (restored, or not synced yet). With
     * [dueAt], also false unless the server still counts 30 days. A transaction needs the
     * server, so nothing here is queued while offline.
     */
    private suspend fun purge(context: Context, s: Session, item: BinEntry, dueAt: Long?): Boolean {
        val bin = DefaultDataRepository.getInstance(context).biData.value.bin
        // A design's removed photos and sizes go with it; a size's other removals are looked at.
        val parts = when (item.type) {
            BinType.DESIGN -> bin.filter { it.parentId == item.itemId && !it.isPurged }
            BinType.SIZE -> sameSize(bin, item)
            else -> emptyList()
        }
        val entryRef = s.doc(BinDocs.path(item))
        return db.runTransaction { tx ->
            val entry = tx.get(entryRef)
            if (!entry.exists() || millis(entry, "purgedAt") > 0L) return@runTransaction millis(entry, "purgedAt") > 0L
            if (millis(entry, "binnedAt") <= 0L) return@runTransaction false
            if (dueAt != null && !Bin.isDue(millis(entry, BinDocs.SERVER_AT), dueAt)) return@runTransaction false
            val now = System.currentTimeMillis()

            fun mark(ref: DocumentReference, type: String) {
                val fields = mutableMapOf<String, Any>("purgedAt" to now, "updatedAt" to now, CompanyDocs.WRITER to s.uid)
                if (!Bin.keepsPayload(type)) fields["payload"] = FieldValue.delete()
                tx.update(ref, fields)
            }
            // Every read of [strip] comes before its writes, as a transaction requires.
            val write = strip(tx, s, item, parts, now)
            write(::mark)
            mark(entryRef, item.type)
            true
        }.await()
    }

    /** Reads what deleting [item] touches and returns the writes that strip it. */
    private fun strip(
        tx: Transaction,
        s: Session,
        item: BinEntry,
        parts: List<BinEntry>,
        now: Long
    ): Writes {
        val id = item.itemId
        return when (item.type) {
            BinType.DESIGN -> {
                val designRef = s.doc("designs/$id")
                val design = tx.get(designRef)
                val sent = parts.filter { tx.get(s.doc(BinDocs.path(it))).exists() }
                // A removed size keeps its price in a record of its own.
                val saved = if (!s.caps.seePrices) {
                    emptyList()
                } else {
                    parts.filter { it.type == BinType.SIZE }.map { tx.get(s.doc("designPrices/${it.id}")) }.filter { it.exists() }
                }
                writes { mark ->
                    sent.forEach { mark(s.doc(BinDocs.path(it)), it.type) }
                    // Whole records replaced: only the fact that it was deleted stays.
                    tx.set(designRef, mapOf("deletedAt" to maxOf(now, millis(design, "deletedAt")), CompanyDocs.WRITER to s.uid))
                    saved.forEach { tx.set(it.reference, mapOf("price" to 0L, "updatedAt" to now, CompanyDocs.WRITER to s.uid)) }
                    if (s.caps.seePrices) {
                        tx.set(s.doc("designPrices/$id"), mapOf("prices" to emptyMap<String, Long>(), "updatedAt" to now, CompanyDocs.WRITER to s.uid))
                    }
                    if (s.caps.seeWorkshop) {
                        tx.set(s.doc("designWorkshop/$id"), mapOf("karigars" to emptyList<String>(), "updatedAt" to now, CompanyDocs.WRITER to s.uid))
                    }
                }
            }

            // No stock moves: the pieces went back when it was cancelled.
            BinType.ORDER -> {
                val ref = s.doc("orders/$id")
                val order = tx.get(ref)
                writes { _ ->
                    tx.set(ref, mapOf("deletedAt" to maxOf(now, millis(order, "deletedAt")), CompanyDocs.WRITER to s.uid))
                    if (s.caps.seePrices) {
                        tx.set(s.doc("orderPrices/$id"), mapOf("unitPrices" to emptyList<Long>(), "updatedAt" to now, CompanyDocs.WRITER to s.uid))
                    }
                }
            }

            BinType.KARIGAR -> {
                val ref = s.doc("karigars/$id")
                val karigar = tx.get(ref)
                writes { _ -> tx.set(ref, mapOf("deletedAt" to maxOf(now, millis(karigar, "deletedAt")), CompanyDocs.WRITER to s.uid)) }
            }

            BinType.SIZE -> {
                val designRef = s.doc("designs/${item.parentId}")
                val design = tx.get(designRef)
                // Added again since, or removed again and still binned: the company's count and
                // price are that one's.
                val stays = design.get("sizes").let { it is List<*> && id in it } ||
                    parts.map { tx.get(s.doc(BinDocs.path(it))) }.any { millis(it, "binnedAt") > 0L && millis(it, "purgedAt") <= 0L }
                val prices = if (s.caps.seePrices) tx.get(s.doc("designPrices/${item.parentId}")) else null
                val saved = if (s.caps.seePrices) tx.get(s.doc("designPrices/${item.id}")) else null
                writes { _ ->
                    if (!stays && design.contains("name")) {
                        tx.update(designRef, FieldPath.of("stock", id), FieldValue.delete(), CompanyDocs.WRITER, s.uid)
                    }
                    if (!stays && prices != null && prices.exists()) {
                        tx.update(prices.reference, FieldPath.of("prices", id), FieldValue.delete(), CompanyDocs.WRITER, s.uid)
                    }
                    if (saved != null && saved.exists()) {
                        tx.set(saved.reference, mapOf("price" to 0L, "updatedAt" to now, CompanyDocs.WRITER to s.uid))
                    }
                }
            }

            // Nothing beyond the entry itself.
            else -> writes { _ -> }
        }
    }
    // #endregion

    /** The other entries for the same removed size of the same design. */
    internal fun sameSize(bin: List<BinEntry>, item: BinEntry) = bin.filter {
        it.id != item.id && it.type == BinType.SIZE && it.parentId == item.parentId && it.itemId == item.itemId && !it.isPurged
    }

    // #region 4. Photo files

    /** Best effort: a file left behind is picked up by the next sweep. */
    private suspend fun deletePhotos(context: Context, s: Session, gone: List<BinEntry>) {
        val designs = gone.filter { it.type == BinType.DESIGN }.map { it.itemId }.toSet()
        val photos = gone.filter { it.type == BinType.PHOTO }
        if ((designs.isEmpty() && photos.isEmpty()) || !s.stillCurrent()) return
        val data = DefaultDataRepository.getInstance(context).biData.value
        // The round that brings the purge here may not have run yet.
        val ids = photos.map { it.id }.toSet()
        val now = data.copy(bin = data.bin.map { if (it.id in ids && !it.isPurged) it.copy(purgedAt = 1L) else it })
        val theirs = photoKeys(now, designs, of = true) + photos.mapNotNull { Bin.text(Bin.payloadOf(it), "ref") }
        val stillUsed = photoKeys(now, designs, of = false)
        try {
            val folder = FirebaseStorage.getInstance().reference.child(DriveImageStore.mediaFolder(s.prefix))
            val names = folder.listAll().await().items.map { it.name }
            for (name in Bin.photosToDelete(names, designs, theirs, stillUsed)) {
                runCatching { folder.child(name).delete().await() }
                    .onSuccess { DriveImageStore.cachedFile(context, name).delete() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "photo files left for later: ${e.message}")
        }
    }

    /** Photo keys the [purged] designs point at ([of] true), or everything else does. */
    internal fun photoKeys(data: BusinessIntelligenceData, purged: Set<String>, of: Boolean): Set<String> {
        val designs = (data.designs + data.binned).filter { (it.id in purged) == of }
        val entries = data.bin.filter { (it.parentId in purged) == of }
        val jobs = if (of) emptyList() else data.jobWork.mapNotNull { it.photoRef }
        return (designs.flatMap { d -> d.photos.mapNotNull { it.ref } } + Bin.photoRefs(entries) + jobs).toSet()
    }
    // #endregion
}
