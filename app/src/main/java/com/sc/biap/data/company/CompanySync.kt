/**
 * @file CompanySync.kt
 * @description Keeps this phone and the company's shared records in step, both ways, live.
 *
 * HOW A ROUND WORKS
 *   1. The company's records arrive through live listeners - only the collections this role
 *      may read, so prices and karigars never reach a phone that should not hold them.
 *   2. This phone's data is turned into the same records (CompanyDocs).
 *   3. Each record is reconciled against the last agreed version (ThreeWay): take theirs,
 *      send ours, or merge - stock adding up across phones.
 *   4. Whatever changed here is written into the phone's database in one go; whatever
 *      changed on the phone is sent. Firestore queues sends while offline and delivers them
 *      later, so a sale made without signal is never lost.
 *
 * Rounds run when the company changes, when this phone's data changes, and on request.
 * A round belongs to the account and company it started under: if either changes while it
 * is working, it stops without writing anything more.
 *
 * FIRST ROUND ON A PHONE
 *   The phone that set the company up sends everything it holds - that IS the move of the
 *   existing catalogue. Any other phone joining takes the company's copy as it stands
 *   (keeping a private copy of whatever it held before), so an old catalogue on someone's
 *   phone can never be merged into the business's real one.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. STATE
 * 3. START / STOP
 * 4. A ROUND
 * 5. SENDING
 * 6. THE AGREED VERSIONS (base)
 * 7. CONVERSIONS
 */
package com.sc.biap.data.company

// #region 1. Imports
import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.sc.biap.data.Bin
import com.sc.biap.data.BinType
import com.sc.biap.data.BusinessIntelligenceData
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.HouseSizes
import com.sc.biap.data.StockLevel
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
// #endregion

// #region 2. State
object CompanySync {
    private const val TAG = "CompanySync"
    private val db get() = FirebaseFirestore.getInstance()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val roundLock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    private var appContext: Context? = null
    private var member: MemberState.Member? = null

    /** The prefix this sync was started under; a change of prefix restarts it. */
    private var root: String = ""
    private var listeners = listOf<ListenerRegistration>()
    private var jobs = listOf<Job>()

    /** Latest records per listened collection, path -> body. */
    private val remote = HashMap<String, Map<String, JsonObject>>()
    private val fromCache = HashMap<String, Boolean>()

    /** Records with a send the server has not confirmed yet (from Firestore's own view). */
    private val pending = HashMap<String, Set<String>>()

    // THE AGREED VERSION ONLY MOVES ON THE SERVER'S WORD.
    //   A record counts as settled when the server confirms it - never when it is merely
    //   sent. Moving it at send time meant a refused send looked like "the company changed
    //   it back", and the phone dropped the work. Now a refused change simply stays on the
    //   phone, unsent, and is reported in the log.
    private var base: MutableMap<String, JsonObject>? = null
    private val inFlight = HashMap<String, JsonObject>()
    private val refused = HashMap<String, JsonObject>()

    /**
     * What [inFlight] forgets when the app closes, kept on the phone too: Firestore still delivers
     * a queued send after a restart, and the round then has to know it as this phone's own.
     */
    private val sent = HashMap<String, ThreeWay.Sent>()

    private val kicks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val _running = MutableStateFlow(false)

    /** True while a round is in progress, for the pull-to-refresh spinner. */
    val running: StateFlow<Boolean> = _running.asStateFlow()
    // #endregion

    // #region 3. Start / stop

    /** Start following the company for an active [m]. Safe to call repeatedly. */
    @OptIn(FlowPreview::class)
    @Synchronized
    fun start(context: Context, m: MemberState.Member) {
        val p = CompanyRoot.prefix.value ?: return
        if (member == m && root == p && listeners.isNotEmpty()) return
        stop()
        appContext = context.applicationContext
        member = m
        root = p
        synchronized(inFlight) { sent += loadSent(context, m.uid, p) }
        // This company's sizes and low-stock level, before any round reads them.
        com.sc.biap.data.CompanyPrefs.use(context, CompanyRoot.idFor(p))
        val caps = m.caps
        val repo = DefaultDataRepository.getInstance(context)

        listeners = buildList {
            for (collection in CompanyDocs.readable(caps)) add(listen(collection, db.collection(CompanyRoot.path(collection, p))))
            val kinds = buildList {
                add(HistoryKind.STOCK)
                if (caps.seePrices) add(HistoryKind.PRICE)
                if (caps.seeWorkshop) add(HistoryKind.WORKSHOP)
            }
            add(listen("history", db.collection(CompanyRoot.path("history", p)).whereIn("kind", kinds)))
        }
        jobs = listOf(
            scope.launch { kicks.debounce(700).collect { round() } },
            // This phone's own changes: the database, and the two business settings.
            scope.launch { repo.biData.drop(1).debounce(1500).collect { kick() } },
            scope.launch {
                androidx.compose.runtime.snapshotFlow { HouseSizes.sizes to StockLevel.low }
                    .drop(1).collect { kick() }
            }
        )
    }

    @Synchronized
    fun stop() {
        listeners.forEach { it.remove() }
        listeners = emptyList()
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        remote.clear()
        fromCache.clear()
        pending.clear()
        synchronized(inFlight) {
            inFlight.clear()
            refused.clear()
            sent.clear()
        }
        base = null
        member = null
    }

    /** Ask for a round soon. */
    fun kick() {
        kicks.tryEmit(Unit)
    }

    /** A round now, for pull-to-refresh. */
    suspend fun syncNow() = round()

    /**
     * A refused listener stops for good, so it is started again a little later - a
     * membership change that has not reached the server yet must not stop the sync forever.
     */
    private fun listen(name: String, query: Query): ListenerRegistration {
        var current: ListenerRegistration? = null
        var attempt = 0
        val mine = member
        fun attach() {
            current = query.addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { snap, error ->
                if (error != null) {
                    Log.w(TAG, "$name listener: ${error.message}")
                    val wait = (2_000L shl attempt.coerceAtMost(5))
                    attempt++
                    scope.launch {
                        kotlinx.coroutines.delay(wait)
                        // Only while this start still counts: later, the paths would be another company's.
                        if (mine != null && member === mine) attach()
                    }
                    return@addSnapshotListener
                }
                attempt = 0
                onSnapshot(name, snap)
            }
        }
        attach()
        return ListenerRegistration { current?.remove() }
    }

    private fun onSnapshot(name: String, snap: com.google.firebase.firestore.QuerySnapshot?) {
        snap ?: return
        val first = synchronized(remote) {
            val first = name !in remote
            remote[name] = snap.documents.associate { CompanyRoot.relative(it.reference.path, root) to bodyOf(it) }
            fromCache[name] = snap.metadata.isFromCache
            pending[name] = snap.documents.filter { it.metadata.hasPendingWrites() }.map { CompanyRoot.relative(it.reference.path, root) }.toSet()
            first
        }
        if (first) forgetUnsent(name)
        kick()
    }

    /**
     * A send noted just before the app was closed may never have left. It is then not waiting in
     * Firestore, and the first picture, from the phone's own copy, still shows the record as it
     * was. Dropped now: once another phone changes that record it would look delivered.
     */
    private fun forgetUnsent(name: String) {
        val (records, waiting) = synchronized(remote) { remote[name].orEmpty() to pending[name].orEmpty() }
        synchronized(inFlight) {
            sent.entries.removeAll { (path, s) ->
                path.substringBefore('/') == name && path !in inFlight && path !in waiting && records[path] == s.before
            }
        }
    }

    /** Marks this phone as the one that set the company up: its first round sends everything. */
    fun markClaimedHere(context: Context, uid: String) {
        claimedFile(context.applicationContext, uid).writeText("1")
    }
    // #endregion

    // #region 4. A round

    private suspend fun round() = roundLock.withLock {
        // Who and where this round is for, taken together.
        val (m, at) = synchronized(this) { (member ?: return@withLock) to root }
        fun stale() = member !== m || !stillSame(m.uid, at, FirebaseAuth.getInstance().currentUser?.uid, CompanyRoot.prefix.value)
        val context = appContext ?: return@withLock
        val repo = DefaultDataRepository.getInstance(context)
        val caps = m.caps
        val expected = CompanyDocs.readable(caps).size + 1
        // The records and what is still on its way, from the same moment.
        val (company: Map<String, JsonObject>, unconfirmed: Set<String>) = synchronized(remote) {
            if (remote.size < expected) return@withLock // not every collection has arrived yet
            remote.values.fold(HashMap<String, JsonObject>()) { acc, part -> acc.apply { putAll(part) } } to pending.values.flatten().toSet()
        }
        _running.value = true
        try {
            val before = repo.biData.value
            val local = repo.companySnapshot() ?: return@withLock
            if (stale()) return@withLock
            val settings = CompanySettings(HouseSizes.sizes, StockLevel.low)
            val known = base ?: loadBase(context, m.uid)?.toMutableMap()

            if (known == null && !claimedFile(context, m.uid).exists()) {
                // Joining an existing company: its copy wins outright.
                if (local.designs.isNotEmpty() || local.orders.isNotEmpty() || local.binned.isNotEmpty() || local.bin.isNotEmpty()) {
                    backupFile(context, m.uid).writeText(json.encodeToString(BusinessIntelligenceData.serializer(), local))
                }
                applyLocally(repo, CompanyDocs.fromDocs(company, local, caps), CompanyDocs.settingsFrom(company, settings), context, at)
                if (stale()) return@withLock
                base = company.toMutableMap()
                synchronized(inFlight) { sent.clear() }
                savePair(context, m.uid, at, company)
                markSyncedIfLive(repo)
                return@withLock
            }
            // A copy, kept only once this round's changes are on the phone: a round that stops
            // early must not leave the other phone's change looking like one made here.
            val agreed = HashMap(known.orEmpty())

            // The first time with this version, a change may already be waiting to be sent with
            // no note of it. The phone's copy of the company's record already includes it.
            if (base == null && !sentFile(context, m.uid, at).exists()) {
                synchronized(inFlight) {
                    for (path in unconfirmed) {
                        val counted = path.startsWith("designs/") || path.startsWith("batches/")
                        if (counted && path !in inFlight) company[path]?.let { sent[path] = ThreeWay.Sent(it, agreed[path]) }
                    }
                }
            }

            // Sends from before a restart that the server has answered since.
            val answered = synchronized(inFlight) { sent.filterKeys { it !in unconfirmed && it !in inFlight } }
            for ((path, s) in answered) ThreeWay.baseAfter(s, agreed[path], company[path])?.let { agreed[path] = it }

            // Photos and sizes an older app removed since the last agreed copy, listed before
            // that copy moves on.
            val seen = BinDocs.removalsSeen(agreed, company, local.bin, caps)
            val withSeen = local.copy(bin = local.bin.filterNot { e -> seen.any { it.id == e.id } } + seen)
            val mine = CompanyDocs.toDocs(withSeen, settings, caps, m.uid, company, System.currentTimeMillis())
            val result = HashMap(company)
            // A shop keeps no karigars or work: rows an older build left behind are cleared.
            var changedHere = CompanyRoot.isShop.value && (local.karigars.isNotEmpty() || local.jobWork.isNotEmpty())
            val sends = mutableListOf<Triple<String, JsonObject, ThreeWay.Push>>()

            for (path in mine.keys + company.keys) {
                // The purge's time check, not part of the business.
                if (path == BinPurge.CLOCK) continue
                val l = mine[path]
                val r = company[path]
                // A send still on its way: decide nothing until the server has answered.
                if (path in unconfirmed || synchronized(inFlight) { path in inFlight }) {
                    l?.let { result[path] = it }
                    continue
                }
                val b = agreed[path]
                var decision = ThreeWay.decide(b, l, r, CompanyDocs.COUNTERS)
                // What this role may not change, and history once written, is the company's.
                val sendable = CompanyDocs.writable(path, caps) && !(path.startsWith("history/") && r != null)
                if (!sendable && (decision is ThreeWay.Decision.SendLocal || decision is ThreeWay.Decision.Merge)) {
                    decision = if (r == null) ThreeWay.Decision.Agreed else ThreeWay.Decision.TakeRemote(r)
                }
                when (decision) {
                    ThreeWay.Decision.Agreed -> if (l != null && l == r) agreed[path] = l

                    is ThreeWay.Decision.TakeRemote -> {
                        // Never removes anything here: records are never deleted from the
                        // company, so "the company has none" means this role cannot see it.
                        if (decision.remote != null) {
                            result[path] = decision.remote
                            agreed[path] = decision.remote
                            changedHere = true
                        }
                    }

                    is ThreeWay.Decision.SendLocal -> {
                        if (synchronized(inFlight) { refused[path] } == decision.local) {
                            // Refused, and so kept: a rebuild below must not undo it.
                            result[path] = decision.local
                            continue
                        }
                        sends += Triple(path, decision.local, ThreeWay.push(decision.local, r, CompanyDocs.COUNTERS))
                        result[path] = decision.local
                    }

                    is ThreeWay.Decision.Merge -> {
                        sends += Triple(path, decision.merged, ThreeWay.push(decision.merged, r, CompanyDocs.COUNTERS))
                        // The phone now holds the company's change too, so what is left to send
                        // is counted from the company's record: if this send is refused or never
                        // leaves, merging again from the older version would count it twice.
                        if (r != null) agreed[path] = r
                        result[path] = decision.merged
                        changedHere = true
                    }
                }
            }

            // A delete made before the bin, or by an older app, can leave every record already
            // agreed, so the bin is compared as well.
            val rebuilt = CompanyDocs.fromDocs(result, withSeen, caps)
            if (changedHere || binState(rebuilt) != binState(local)) {
                // Something was saved on this phone while the round was working it out: start
                // over, rather than overwrite that save with a picture taken before it.
                if (repo.biData.value !== before) {
                    kick()
                    return@withLock
                }
                changedHere = true
            }
            for ((path, target, push) in sends) if (push.isEmpty) agreed[path] = target
            // What is merged into the phone and what is agreed go together: stopped in between by
            // a sign-out or a new role, the next round would merge the same change once more.
            if (stale()) return@withLock // before it, as nothing below can be cancelled
            val goOn = withContext(NonCancellable) {
                if (changedHere) applyLocally(repo, rebuilt, CompanyDocs.settingsFrom(result, settings), context, at)
                val leaving = sends.filterNot { it.third.isEmpty }.associate { it.first to ThreeWay.Sent(it.second, company[it.first]) }
                keepAgreed(context, m, at, agreed, answered.keys, leaving, ::stale)
            }
            if (!goOn) return@withLock
            for ((path, target, push) in sends) {
                if (stale()) return@withLock
                send(context, m.uid, at, path, target, push)
            }
            if (stale()) return@withLock
            if (m.role.canManageAccess && isLive()) BinPurge.sweepSoon(context)
            if (claimedFile(context, m.uid).exists()) {
                // The phone that set the company up also brings every photo across, once.
                val keys = (local.designs + local.binned).flatMap { d -> listOfNotNull(d.imageRef) + d.extraImages.mapNotNull { it.ref } } +
                    Bin.photoRefs(local.bin) +
                    local.jobWork.flatMap { listOfNotNull(it.photoRef, it.voiceRef) }
                scope.launch {
                    val moved = com.sc.biap.util.DriveImageStore.copyToCompany(context, keys)
                    Log.i(TAG, "photos copied to the company: $moved of ${keys.size}")
                }
                claimedFile(context, m.uid).delete()
            }
            markSyncedIfLive(repo)
            if (sends.isNotEmpty()) Log.i(TAG, "round: sent ${sends.size}, updated here: $changedHere")
        } catch (e: Exception) {
            Log.w(TAG, "round failed: ${e.message}", e)
        } finally {
            _running.value = false
        }
    }

    /**
     * Keeps the [agreed] copy and a note of what is about to be sent, on the phone, before
     * anything leaves it. False when nothing may be sent: the person's role changed meanwhile (the
     * next round sends it under the new one), or they signed out or switched company, and then
     * only their own files are brought up to date.
     */
    private fun keepAgreed(
        context: Context,
        m: MemberState.Member,
        at: String,
        agreed: MutableMap<String, JsonObject>,
        answered: Set<String>,
        leaving: Map<String, ThreeWay.Sent>,
        stale: () -> Boolean
    ): Boolean {
        synchronized(this) {
            if (member?.uid != m.uid || root != at) {
                if (baseFile(context, m.uid, at).exists()) writePair(context, m.uid, at, agreed, loadSent(context, m.uid, at) - answered)
                return false
            }
            val mayGo = !stale()
            base = agreed
            synchronized(inFlight) {
                sent -= answered
                if (mayGo) sent += leaving
            }
            savePair(context, m.uid, at, agreed)
            return mayGo
        }
    }

    private suspend fun applyLocally(repo: DefaultDataRepository, data: BusinessIntelligenceData, s: CompanySettings, context: Context, at: String) {
        repo.importCompanyData(data)
        withContext(Dispatchers.Main) {
            // Switched company meanwhile: these settings are not the new one's.
            if (CompanyRoot.prefix.value != at) return@withContext
            if (s.sizes.isNotEmpty() && s.sizes != HouseSizes.sizes) HouseSizes.set(context, s.sizes)
            if (s.lowAt > 0 && s.lowAt != StockLevel.low) StockLevel.set(context, s.lowAt)
        }
    }

    /**
     * What is in the bin, as far as moving items in and out goes. A removed size's count too:
     * another phone's sale of it must reach this phone, or a restore would undo the sale.
     */
    internal fun binState(data: BusinessIntelligenceData) = data.bin.map {
        val count = if (it.type == BinType.SIZE && it.isBinned) Bin.number(Bin.payloadOf(it), "stock") else 0L
        Triple(it.id, it.isBinned to it.isPurged, count)
    }.toSet() to data.binned.map { it.id }.toSet()

    /** Whether the account and company a round started under are still the ones in use. */
    internal fun stillSame(uid: String, at: String, nowUid: String?, nowAt: String?): Boolean = uid == nowUid && at == nowAt

    /** Everything came from the server and nothing is still on its way there. */
    private fun isLive(): Boolean = synchronized(remote) { fromCache.values.none { it } && pending.values.all { it.isEmpty() } } &&
        synchronized(inFlight) { inFlight.isEmpty() }

    private fun markSyncedIfLive(repo: DefaultDataRepository) {
        if (isLive()) repo.markCompanySynced()
    }
    // #endregion

    // #region 5. Sending

    /**
     * One record at a time, so one refusal cannot take the others with it. Not awaited:
     * offline, Firestore keeps the send and delivers it later. The record counts as agreed
     * only when the server confirms it; a refusal leaves the change on this phone, unsent,
     * and it is not tried again until it changes.
     */
    private fun send(context: Context, uid: String, at: String, path: String, target: JsonObject, push: ThreeWay.Push) {
        if (push.isEmpty) return
        synchronized(inFlight) { inFlight[path] = target }
        val ref = db.document(CompanyRoot.path(path, at))
        val stamp = !path.startsWith("history/")
        val task = if (push.create != null) {
            var body = fromJson(push.create) as Map<*, *>
            if (needsServerTime(path, target)) body = body + (BinDocs.SERVER_AT to FieldValue.serverTimestamp())
            ref.set(if (stamp) body + (CompanyDocs.WRITER to uid) else body)
        } else {
            val fields = ArrayList<Any?>()
            push.set.forEach { (field, value) ->
                fields += FieldPath.of(*field.toTypedArray())
                fields += when {
                    value == null -> FieldValue.delete()
                    field == listOf(BinDocs.SERVER_AT) && needsServerTime(path, target) -> FieldValue.serverTimestamp()
                    else -> fromJson(value)
                }
            }
            push.add.forEach { (field, delta) ->
                fields += FieldPath.of(*field.toTypedArray())
                fields += FieldValue.increment(delta)
            }
            if (stamp) {
                fields += FieldPath.of(CompanyDocs.WRITER)
                fields += uid
            }
            ref.update(fields[0] as FieldPath, fields[1], *fields.drop(2).toTypedArray())
        }
        task.addOnSuccessListener {
            scope.launch {
                roundLock.withLock {
                    synchronized(this@CompanySync) {
                        // Answered after an account or company switch: not this session's record.
                        // With no agreed copy loaded yet, the next round settles it from its note.
                        val b = base
                        if (member?.uid != uid || root != at || b == null) return@withLock
                        val last = synchronized(inFlight) {
                            // Settled already, and a newer send of this record is on its way.
                            if (sent[path]?.target != target) return@withLock
                            inFlight.remove(path)
                            refused.remove(path)
                            sent.remove(path)
                            inFlight.isEmpty()
                        }
                        b[path] = target
                        // Both files at once, after the last answer: until then the older pair on
                        // the phone is still right, and hundreds are not written out each time.
                        if (last) savePair(context, uid, at, b)
                    }
                }
                kick()
            }
        }.addOnFailureListener { e ->
            Log.w(TAG, "$path refused, kept on this phone: ${e.message}")
            if (member?.uid != uid || root != at) return@addOnFailureListener
            // At once, or a round could take it for delivered.
            synchronized(inFlight) {
                if (sent[path]?.target != target) return@addOnFailureListener
                inFlight.remove(path)
                sent.remove(path)
                refused[path] = target
            }
            scope.launch {
                roundLock.withLock {
                    synchronized(this@CompanySync) {
                        val b = base
                        if (member?.uid != uid || root != at || b == null) return@withLock
                        if (synchronized(inFlight) { inFlight.isEmpty() }) savePair(context, uid, at, b)
                    }
                }
            }
        }
    }

    /** A new bin entry starts its 30 days on the server's clock, not this phone's. */
    private fun needsServerTime(path: String, target: JsonObject) = BinDocs.isEntryPath(path) && (target[BinDocs.SERVER_AT] as? JsonPrimitive)?.longOrNull == 0L
    // #endregion

    // #region 6. The agreed versions

    private fun dir(context: Context) = File(context.filesDir, "company").apply { mkdirs() }

    // Per company as well as account: a login that moves shops must not bring its old base.
    private fun baseFile(context: Context, uid: String, at: String = root) = File(dir(context), baseName(uid, CompanyRoot.idFor(at)))

    internal fun baseName(uid: String, cid: String) = if (cid == CompanyRoot.CID) "$uid.base.json" else "$uid@$cid.base.json"
    private fun claimedFile(context: Context, uid: String) = File(dir(context), "$uid.claimed")
    private fun backupFile(context: Context, uid: String) = File(dir(context), "$uid.before-join-${System.currentTimeMillis()}.json")

    private fun loadBase(context: Context, uid: String): Map<String, JsonObject>? {
        val f = baseFile(context, uid)
        if (!f.exists()) return null
        return runCatching {
            (json.parseToJsonElement(f.readText()) as JsonObject).mapValues { it.value as JsonObject }
        }.getOrNull()
    }

    private fun sentFile(context: Context, uid: String, at: String) = baseFile(context, uid, at).let { File(it.parentFile, it.name.removeSuffix("base.json") + "sent.json") }

    private fun loadSent(context: Context, uid: String, at: String): Map<String, ThreeWay.Sent> = runCatching {
        (json.parseToJsonElement(sentFile(context, uid, at).readText()) as JsonObject).mapValues { (_, v) ->
            v as JsonObject
            ThreeWay.Sent(v["target"] as JsonObject, v["before"] as? JsonObject)
        }
    }.getOrDefault(emptyMap())

    /** The agreed copy first: closed between the two, the kept sends only settle a second time. */
    private fun savePair(context: Context, uid: String, at: String, base: Map<String, JsonObject>) = writePair(context, uid, at, base, synchronized(inFlight) { HashMap(sent) })

    private fun writePair(context: Context, uid: String, at: String, base: Map<String, JsonObject>, now: Map<String, ThreeWay.Sent>) {
        write(baseFile(context, uid, at), JsonObject(base))
        write(sentFile(context, uid, at), JsonObject(now.mapValues { (_, s) -> JsonObject(mapOf("target" to s.target, "before" to (s.before ?: JsonNull))) }))
    }

    /** Written to a side file and moved into place, so a crash mid-write cannot corrupt it. */
    private fun write(f: File, body: JsonObject) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(body.toString())
        if (!tmp.renameTo(f)) {
            f.delete()
            tmp.renameTo(f)
        }
    }
    // #endregion

    // #region 7. Conversions

    private fun bodyOf(d: DocumentSnapshot): JsonObject = JsonObject((toJson(d.data ?: emptyMap<String, Any?>()) as JsonObject) - CompanyDocs.WRITER)

    internal fun toJson(v: Any?): JsonElement = when (v) {
        null -> JsonNull
        is String -> JsonPrimitive(v)
        is Boolean -> JsonPrimitive(v)
        is Long -> JsonPrimitive(v)
        is Int -> JsonPrimitive(v.toLong())
        is Double -> if (v % 1.0 == 0.0 && kotlin.math.abs(v) < 9e15) JsonPrimitive(v.toLong()) else JsonPrimitive(v)
        is Number -> JsonPrimitive(v.toLong())
        is Map<*, *> -> JsonObject(v.entries.associate { it.key.toString() to toJson(it.value) })
        is List<*> -> JsonArray(v.map(::toJson))
        is com.google.firebase.Timestamp -> JsonPrimitive(v.toDate().time)
        else -> JsonPrimitive(v.toString())
    }

    internal fun fromJson(e: JsonElement): Any? = when (e) {
        is JsonNull -> null

        is JsonObject -> e.mapValues { fromJson(it.value) }

        is JsonArray -> e.map(::fromJson)

        is JsonPrimitive -> when {
            e.isString -> e.content
            e.booleanOrNull != null -> e.booleanOrNull
            e.longOrNull != null -> e.longOrNull
            else -> e.doubleOrNull
        }
    }
    // #endregion
}
