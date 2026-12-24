/**
 * @file DefaultDataRepository.kt
 * @description The data layer's implementation: opens the per-account database, exposes the catalogue as flows, and performs every write.
 *
 * [TABLE OF CONTENTS]
 * Last sync time, persisted
 * Company sync hooks
 * Batches
 * Job work (v10), grown to four kinds (v11)
 * Business Hub
 */
package com.sc.biap.data
import android.content.Context
import androidx.room.Room
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.workDataOf
import com.google.firebase.auth.FirebaseAuth
import com.sc.biap.data.company.BinRestoreOnline
import com.sc.biap.data.room.ActivityEntity
import com.sc.biap.data.room.AppDatabase
import com.sc.biap.data.room.BatchEntity
import com.sc.biap.data.room.DeletedCustomFieldEntity
import com.sc.biap.data.room.DesignChangeEntity
import com.sc.biap.data.room.DesignDao
import com.sc.biap.data.room.GlobalCustomFieldEntity
import com.sc.biap.data.room.KarigarEntity
import com.sc.biap.data.room.toDomain
import com.sc.biap.data.room.toEntity
import com.sc.biap.security.DatabaseKey
import com.sc.biap.security.LegacyDatabaseMigrator
import com.sc.biap.security.PassphraseStore
import com.sc.biap.util.AuthManager
import com.sc.biap.util.DriveImageStore
import com.sc.biap.util.FileUtils
import com.sc.biap.util.GoogleDriveSyncManager
import com.sc.biap.util.ImageUploadWorker
import com.sc.biap.util.OrphanImageCleanupWorker
import com.sc.biap.util.VoiceNotes
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DefaultDataRepository(private val context: Context) : DataRepository {
    companion object {
        @Volatile
        private var instance: DefaultDataRepository? = null

        // Drive filenames for the sync key (the legacy one held it in plain text), where the last
        // sync time is kept, and the one-off karigar-link marker.
        internal const val KEY_FILE_WRAPPED = "sync_key.enc"
        internal const val KEY_FILE_LEGACY = "sync_key.txt"
        private const val SYNC_PREFS = "biap_sync"
        private const val KEY_LAST_SYNC_AT = "last_sync_at"
        private const val KEY_KARIGARS_LINKED = "karigars_linked"

        fun getInstance(context: Context): DefaultDataRepository = instance ?: synchronized(this) {
            instance ?: DefaultDataRepository(context.applicationContext).also { instance = it }
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    // Drive filenames for the sync key. The legacy one held the key in plain text and is
    // migrated away from on the first sync that finds it.

    // Where the last successful sync time is kept so it survives a restart. Suffixed per
    // identity exactly like the database file, so the two always describe the same catalogue.

    /** Set once the hand-typed karigar names on existing designs have been tied to the Hub. */
    private val dbLock = Mutex()
    private val backupLock = Mutex()

    private val _biData = MutableStateFlow(BusinessIntelligenceData())
    override val biData: StateFlow<BusinessIntelligenceData> = _biData.asStateFlow()

    private val _isDatabaseReady = MutableStateFlow(false)
    override val isDatabaseReady: StateFlow<Boolean> = _isDatabaseReady.asStateFlow()

    override val authManager = AuthManager(context)

    // Also used by DriveImageStore: photos travel over the same transport as the data.
    val driveSyncManager = GoogleDriveSyncManager()

    private val drivePassphrase = DrivePassphrase(
        context = context,
        authManager = authManager,
        drive = driveSyncManager,
        json = json,
        catalogue = { _biData.value },
        onReset = { recordSyncCompleted() }
    )

    private val repositoryScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val _isSyncing = MutableStateFlow(false)
    override val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    /**
     * When a sync last actually completed. 0 means never, for this identity.
     *
     * Kept because the catalogue header claims to show it. It previously showed the newest
     * design's edit time instead, which looks identical most of the time and is wrong exactly
     * when it matters - after a sync that changed nothing, or a sync that silently failed.
     * A header that reports success it cannot observe is worse than one that says nothing.
     *
     * IT IS PERSISTED, and that is the point. This used to be memory-only, so 0 meant "not
     * since this launch" and the header announced NOT SYNCED YET on every cold start no
     * matter how recently the owner had synced. That is the same lie in the other direction:
     * a header denying a success that did happen. Stored under the same suffix as the
     * database, so signing into another account reports that account's sync rather than
     * inheriting the previous one's.
     */
    private val _lastSyncAt = MutableStateFlow(0L)
    override val lastSyncAt: StateFlow<Long> = _lastSyncAt.asStateFlow()
    private val _syncStatus = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    override val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    private var currentDb: AppDatabase? = null
    private val currentDaoFlow = MutableStateFlow<DesignDao?>(null)

    /**
     * The signed-in person's own details.
     *
     * Follows the active DAO rather than being read once, so switching accounts swaps the
     * profile along with the catalogue instead of leaving the previous person's name on
     * screen. Empty while no database is open.
     */
    override val profile: StateFlow<UserProfile> =
        currentDaoFlow
            .flatMapLatest { dao ->
                dao?.getProfileFlow()?.map { it?.toDomain() ?: UserProfile() }
                    ?: flowOf(UserProfile())
            }
            .stateIn(repositoryScope, SharingStarted.Eagerly, UserProfile())

    override suspend fun saveProfile(profile: UserProfile) {
        val dao = awaitDao() ?: return
        // Stamped here rather than by the caller: the timestamp decides which side wins a
        // merge, so it must reflect when the write actually happened.
        dao.upsertProfile(profile.copy(updatedAt = System.currentTimeMillis()).toEntity())
    }
    private var dbCollectionJob: Job? = null

    init {
        followCompany()
        repositoryScope.launch {
            signedInUserKeyFlow().collect { userKey ->
                val user = FirebaseAuth.getInstance().currentUser
                com.sc.biap.data.company.CompanyRoot.follow(user?.uid)
                com.sc.biap.data.company.Membership.follow(user)
                dbLock.withLock {
                    _isDatabaseReady.value = false
                    _biData.value = BusinessIntelligenceData()
                    // Close previous database connections and cancel current collections
                    dbCollectionJob?.cancelAndJoin()
                    currentDb?.close()
                    currentDb = null
                    currentDaoFlow.value = null

                    val suffix = getDatabaseSuffix(userKey)
                    // First: a database written under the old MD5 name is carried over, with
                    // its sync stamp. Must precede the read below, or the stamp is read from
                    // the new key before the old one has been moved to it.
                    adoptMd5NamedDatabaseIfPresent(userKey, suffix)
                    // Before the database opens, so the header never flashes NOT SYNCED YET
                    // on the way in.
                    _lastSyncAt.value = readLastSyncAt(suffix)
                    adoptLegacyGuestDatabaseIfPresent(suffix)
                    val db = openDatabaseForUser(suffix)
                    currentDb = db
                    val dao = db.designDao()
                    currentDaoFlow.value = dao

                    // Populate defaults if globals table is empty (one-off check on opening database)
                    val defaultGlobals = listOf(
                        "Top - Fabric", "Top - Work", "Top - Color",
                        "Bottom - Fabric", "Bottom - Work", "Bottom - Color",
                        "Dupatta - Fabric", "Dupatta - Work", "Dupatta - Color"
                    )

                    repositoryScope.launch {
                        try {
                            val currentFields = dao.getAllGlobalCustomFields()
                            if (currentFields.isEmpty()) {
                                dao.insertGlobalCustomFields(defaultGlobals.map { GlobalCustomFieldEntity(it) })
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }

                    // Seed the Business Hub the first time this database is opened.
                    //
                    // Guarded on BOTH tables being empty AND no tombstones, rather than just
                    // "no rows". Without the tombstone check, deleting every activity would
                    // look identical to a fresh database and the app would helpfully put
                    // them all back on the next launch - the deletion would never stick.
                    repositoryScope.launch {
                        try {
                            if (dao.activitiesOnce().isEmpty() && dao.deletedActivitiesOnce().isEmpty()) {
                                val now = System.currentTimeMillis()
                                dao.upsertActivities(Activities.DEFAULTS.map { ActivityEntity(it, now) })
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }

                    // Tie the karigar names already on designs to the Hub list. Runs once
                    // per database, after the seeding above so there is a list to tie them to.
                    repositoryScope.launch { linkDesignKarigarsToHub(dao, suffix) }

                    // Retry any photo that exists on this device but never reached Storage.
                    repositoryScope.launch { backfillPendingImageUploads(dao) }

                    // Announce this account in the access directory so an admin can find
                    // and grade them. Creates the record at VIEWER; the role itself is only
                    // ever written by an access manager, and only server-side rules decide
                    // whether that write is allowed.
                    if (userKey != null) {
                        repositoryScope.launch { AccessLevelStore.publishIdentity() }
                    }

                    // Start collecting from Room Flow and updating UI state Flow
                    dbCollectionJob = repositoryScope.launch {
                        // The two order flows are paired first because combine tops out at
                        // five sources; six would fall back to the untyped vararg overload.
                        val ordersFlow = combine(
                            dao.getAllOrdersFlow(),
                            dao.getAllDeletedOrdersFlow()
                        ) { orders, deletedOrders -> orders to deletedOrders }

                        val jobWorkFlow = combine(
                            dao.allJobWorkFlow(),
                            dao.deletedJobWorkFlow()
                        ) { jobs, deleted -> jobs to deleted }

                        val hubFlow = combine(
                            dao.allBatchesFlow(),
                            dao.karigarsFlow(),
                            dao.activitiesFlow()
                        ) { batches, karigars, activities -> Triple(batches, karigars, activities) }

                        combine(
                            dao.getAllDesignsFlow(),
                            dao.getAllGlobalCustomFieldsFlow(),
                            dao.getAllDeletedDesignsFlow(),
                            dao.getAllDeletedCustomFieldsFlow(),
                            ordersFlow
                        ) { designsList, globalsList, deletedList, deletedFieldsList, orders ->
                            val (ordersList, deletedOrdersList) = orders
                            BusinessIntelligenceData(
                                designs = designsList.map { it.toDomain() },
                                globalCustomFields = globalsList.map { it.field }.toSet(),
                                globalCustomFieldsMetadata = globalsList.associate { it.field to it.updatedAt },
                                deletedDesignIds = deletedList.map { it.designId }.toSet(),
                                deletedDesigns = deletedList.associate { it.designId to it.deletedAt },
                                deletedCustomFields = deletedFieldsList.associate { it.field to it.deletedAt },
                                orders = ordersList.map { it.toDomain() },
                                deletedOrders = deletedOrdersList.associate { it.orderId to it.deletedAt }
                            )
                        }
                            // The Hub and the batch ledger ride in on a second combine for
                            // the same reason the orders pair do: five sources is the typed
                            // limit, and an untyped vararg here would turn four different
                            // row types into List<Any?> at the exact point they are mapped.
                            .combine(hubFlow) { data, hub ->
                                val (batchRows, karigarRows, activityRows) = hub
                                data.copy(
                                    batches = batchRows.map { it.toDomain() },
                                    karigars = karigarRows.map { it.toDomain() },
                                    activities = activityRows.associate { it.name to it.updatedAt }
                                )
                            }
                            // Job work rides in on a third combine for the same reason again.
                            .combine(jobWorkFlow) { data, jobs ->
                                val (jobRows, deletedJobRows) = jobs
                                data.copy(
                                    jobWork = jobRows.map { it.toDomain() },
                                    deletedJobWork = deletedJobRows.associate { it.id to it.deletedAt }
                                )
                            }
                            // Design history, so every path that uploads this live copy
                            // (a passphrase reset, for one) carries it as well.
                            .combine(dao.designHistoryFlow()) { data, history ->
                                data.copy(designHistory = history.map { it.toDomain() })
                            }
                            // Last, so binned designs leave the live list before anyone sees it.
                            .combine(dao.binEntriesFlow()) { data, rows ->
                                val bin = rows.map { it.toDomain() }
                                val (live, binned) = Bin.split(data.designs, bin)
                                data.copy(designs = live, binned = binned, bin = bin)
                            }
                            .collect { merged ->
                                _biData.value = merged
                                _isDatabaseReady.value = true
                            }
                    }
                }
            }
        }

        // Schedule periodic unreferenced design images cleanup task (runs every 24 hours)
        val cleanupConstraints = Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .build()
        val cleanupRequest = PeriodicWorkRequestBuilder<OrphanImageCleanupWorker>(24, TimeUnit.HOURS)
            .setConstraints(cleanupConstraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "OrphanImageCleanup",
            ExistingPeriodicWorkPolicy.KEEP,
            cleanupRequest
        )
    }

    // The database is keyed by the app identity (Firebase uid), NOT by the Google account.
    // Google sign-in is an authorisation for Drive, not a statement of who the user is;
    // keying on it meant every phone/email user fell through to the shared guest DB.
    private fun getDatabaseSuffix(userKey: String?): String = if (!userKey.isNullOrBlank()) {
        "_" + nameHash(userKey)
    } else {
        ""
    }

    /** Current app identity, or null when signed out. Drive state is deliberately not consulted. */
    private fun currentUserKey(): String? = FirebaseAuth.getInstance().currentUser?.uid

    // #region Last sync time, persisted

    private fun syncPrefs() = context.applicationContext.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE)

    private fun readLastSyncAt(suffix: String): Long = syncPrefs().getLong(KEY_LAST_SYNC_AT + suffix, 0L)

    /**
     * One place that both publishes and stores the time, so the two can never disagree.
     *
     * Written synchronously with commit() rather than apply(): a sync often finishes as the
     * app is being put away, and apply() can lose the write if the process dies before the
     * background flush. Losing it puts the header straight back to its old lie.
     */
    private fun recordSyncCompleted() {
        val at = System.currentTimeMillis()
        _lastSyncAt.value = at
        syncPrefs().edit()
            .putLong(KEY_LAST_SYNC_AT + getDatabaseSuffix(currentUserKey()), at)
            .commit()
    }
    // #endregion

    /** Emits the app identity on sign-in/sign-out so the active database follows it. */
    private fun signedInUserKeyFlow(): Flow<String?> = callbackFlow {
        val auth = FirebaseAuth.getInstance()
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser?.uid) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }.distinctUntilChanged()

    /**
     * The uid, turned into something usable as a filename.
     *
     * SHA-256 rather than MD5, which is what this used to be. The hash protects nothing here
     * - it names a file, and the database behind it is encrypted with a key that has nothing
     * to do with this - so MD5 was not a weakness so much as a word that makes every scanner
     * stop. Truncated to sixteen bytes to keep the filename the length it always was.
     */
    private fun nameHash(userKey: String): String = sha256NameHash(userKey)

    /**
     * Carry a database written under the old MD5 name over to the new one.
     *
     * CHANGING A HASH RENAMES EVERY FILE IT NAMED. Without this, the day this shipped, every
     * phone in the workshop would have opened an empty catalogue and the real one would have
     * sat on disk under a name nothing looks for any more. That is a far worse outcome than
     * the finding it answers.
     *
     * Deliberately the same shape as [adoptLegacyGuestDatabaseIfPresent]: it runs only when
     * the destination does NOT exist, so it can never overwrite a real database, and it
     * renames rather than deletes, so nothing is destroyed even if the move is wrong. Also
     * carries `.db.bak` when present and missing at the destination.
     */
    private fun adoptMd5NamedDatabaseIfPresent(userKey: String?, suffix: String) {
        if (suffix.isEmpty()) return
        val old = legacyMd5DatabaseSuffix(userKey)
        if (old.isEmpty() || old == suffix) return
        val from = context.getDatabasePath("bi_database$old.db")
        val to = context.getDatabasePath("bi_database$suffix.db")
        try {
            if (adoptDatabaseFilesWithSuffix(
                    fromDb = from,
                    toDb = to,
                    prefs = syncPrefs(),
                    oldPrefKey = KEY_LAST_SYNC_AT + old,
                    newPrefKey = KEY_LAST_SYNC_AT + suffix
                )
            ) {
                android.util.Log.i("DataRepository", "Renamed MD5-named database to $suffix")
            }
        } catch (e: Exception) {
            e.printStackTrace() // leave the old file untouched on failure
        }
    }

    /**
     * One-time adoption of the pre-identity database.
     *
     * Before the database was keyed on the Firebase uid, every phone/email user shared the
     * unsuffixed "bi_database.db". On the first authenticated open we hand that file to the
     * signed-in user rather than stranding it.
     *
     * Deliberately conservative: it only ever runs when the destination does NOT exist, so it
     * cannot overwrite a real per-user database, and it renames rather than deletes - nothing
     * is destroyed even if the move is wrong.
     */
    private fun adoptLegacyGuestDatabaseIfPresent(suffix: String) {
        if (suffix.isEmpty()) return // signed out: guest DB IS the active DB
        val legacy = context.getDatabasePath("bi_database.db")
        val target = context.getDatabasePath("bi_database$suffix.db")
        if (!legacy.exists() || target.exists()) return // nothing to adopt, or already keyed
        try {
            // Move the WAL/SHM sidecars with the main file or SQLite will reject the result.
            for (ext in listOf("", "-wal", "-shm")) {
                val from = File(legacy.parentFile, "${legacy.name}$ext")
                if (from.exists()) {
                    from.renameTo(File(target.parentFile, "${target.name}$ext"))
                }
            }
            android.util.Log.i("DataRepository", "Adopted legacy guest database into $suffix")
        } catch (e: Exception) {
            e.printStackTrace() // leave the legacy file untouched on failure
        }
    }

    private fun openDatabaseForUser(suffix: String): AppDatabase {
        val dbName = "bi_database$suffix.db"
        val dbFile = context.getDatabasePath(dbName)
        val backupDbFile = File(dbFile.parentFile, "$dbName.bak")
        val walFile = File(dbFile.parentFile, "$dbName-wal")
        val shmFile = File(dbFile.parentFile, "$dbName-shm")

        fun deleteActiveDbFiles() {
            dbFile.delete()
            walFile.delete()
            shmFile.delete()
        }

        // A plaintext database can arrive at any time - Google Auto Backup restored one
        // during testing, right after the app was reinstalled. Encrypt it in place BEFORE
        // Room sees it, so it is never preserved as a readable copy by the recovery path
        // below. Cheap no-op when the file is already encrypted or absent.
        LegacyDatabaseMigrator.migrateIfPlaintext(context, dbFile, DatabaseKey.getOrCreate(context))

        fun buildAndVerify(): AppDatabase {
            val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
                .addMigrations(*AppDatabase.ALL_MIGRATIONS)
                // Encrypted at rest with SQLCipher. Previously this was plain SQLite, so a
                // copy of the file handed over every design, cost price and margin in the
                // business to anyone who could read app storage. The passphrase is random
                // per install and sealed in the Android Keystore, so a copied database is
                // useless without the phone it came from.
                .openHelperFactory(SupportOpenHelperFactory(DatabaseKey.getOrCreate(context)))
                // NO fallbackToDestructiveMigration: a missing migration used to wipe the
                // catalogue silently and call it success. Now the open throws, and the
                // caller below preserves a copy of the file before recreating anything -
                // so a schema mistake costs a support conversation, not the business's data.
                .build()
            // Force eager connection to check integrity immediately at start-up
            db.openHelper.writableDatabase.query("SELECT 1").close()
            return db
        }

        return try {
            buildAndVerify()
        } catch (e: Exception) {
            e.printStackTrace()
            // Proactively prevent data loss: backup corrupted database before recreating
            try {
                if (dbFile.exists()) {
                    val corruptFile = File(dbFile.parentFile, "$dbName.corrupt_${System.currentTimeMillis()}")
                    dbFile.copyTo(corruptFile, overwrite = true)
                }
            } catch (ex: Exception) {
                ex.printStackTrace()
            }

            // Re-attempt opening from .bak backup file
            if (backupDbFile.exists()) {
                try {
                    // Must purge auxiliary write-ahead logging files before copy
                    deleteActiveDbFiles()
                    backupDbFile.copyTo(dbFile, overwrite = true)
                    buildAndVerify()
                } catch (ex: Exception) {
                    ex.printStackTrace()
                    deleteActiveDbFiles()
                    buildAndVerify()
                }
            } else {
                deleteActiveDbFiles()
                buildAndVerify()
            }
        }
    }

    /**
     * Waits briefly for the active account's DAO (it is null for a moment during
     * account switches). BUG-02 fix: writes no longer silently vanish in that window.
     */
    private suspend fun awaitDao(timeoutMs: Long = 5_000): DesignDao? = withTimeoutOrNull(timeoutMs) { currentDaoFlow.filterNotNull().first() }

    /**
     * BUG-01 fix: sync snapshots are read from the database, never from the UI StateFlow
     * (which can be empty right after an account switch and would nuke the merge).
     */
    private suspend fun snapshotFromDao(dao: DesignDao): BusinessIntelligenceData = buildSnapshotFromDao(dao)

    /**
     * Re-enqueue uploads for photos and voice notes that exist on this device but never
     * reached Storage.
     *
     * An upload used to be enqueued in exactly ONE place: the instant a design or job was
     * saved. If that upload failed - no network, an unregistered App Check debug token, rules
     * still propagating - the worker gave up after its attempt cap and NOTHING ever tried
     * again. `imageRef` / `photoRef` / `voiceRef` stayed null forever, so the media existed
     * only as a local file. Reinstalling the app then lost it, even though the record itself
     * synced back intact.
     *
     * Running this every time a database is opened turns a permanent silent loss into a
     * retry on the next launch.
     *
     * Deliberately conservative: it only enqueues when the local file is actually present,
     * so it can never fabricate an upload for media this device does not have.
     */
    private suspend fun backfillPendingImageUploads(dao: DesignDao) {
        try {
            // Sweeps every photograph on every design, not just the cover. A design's second
            // photo can fail to upload exactly as easily as its first, and would have been
            // just as permanently and silently local.
            val pending = dao.getAllDesignsOnce()
                .map { it.toDomain() }
                .flatMap { design -> design.photos.map { design.id to it } }
                .filter { (_, photo) -> photo.ref.isNullOrBlank() && !photo.localPath.isNullOrBlank() }
                .mapNotNull { (designId, photo) ->
                    val file = FileUtils.resolveImageFile(context, photo.localPath)
                    if (file != null && file.exists()) designId to file.absolutePath else null
                }

            if (pending.isNotEmpty()) {
                android.util.Log.i(
                    "DataRepository",
                    "Image backfill: re-queueing ${pending.size} photo(s) that never reached Storage"
                )
                pending.forEach { (designId, path) -> enqueueImageUpload(designId, path) }
            }

            // Re-enqueue JobWork fault/sample photos and spoken notes whose remote ref is missing.
            var jobMediaQueued = 0
            for (job in dao.allJobWorkOnce().map { it.toDomain() }) {
                if (job.photoRef.isNullOrBlank() && !job.photoPath.isNullOrBlank()) {
                    val file = FileUtils.resolveImageFile(context, job.photoPath)
                    if (file != null && file.exists()) {
                        enqueueJobMediaUpload(job.id, file.absolutePath, isVoice = false)
                        jobMediaQueued++
                    }
                }
                if (job.voiceRef.isNullOrBlank() && !job.voicePath.isNullOrBlank()) {
                    val file = VoiceNotes.resolve(context, job.voicePath)
                    if (file != null && file.exists()) {
                        enqueueJobMediaUpload(job.id, file.absolutePath, isVoice = true)
                        jobMediaQueued++
                    }
                }
            }
            if (jobMediaQueued > 0) {
                android.util.Log.i(
                    "DataRepository",
                    "JobWork backfill: re-queueing $jobMediaQueued media file(s) that never reached Drive"
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun triggerLocalBackup() {
        val suffix = getDatabaseSuffix(currentUserKey())
        repositoryScope.launch(Dispatchers.IO) {
            backupLock.withLock {
                val dbFile = context.getDatabasePath("bi_database$suffix.db")
                val backupDbFile = File(dbFile.parentFile, "${dbFile.name}.bak")
                if (dbFile.exists()) {
                    try {
                        // Trigger checkpoint to ensure SQLite WAL logs are merged to main file
                        currentDb?.openHelper?.writableDatabase?.query("PRAGMA wal_checkpoint(FULL)")?.close()
                        dbFile.copyTo(backupDbFile, overwrite = true)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }
        }
    }

    override fun setSyncPassphrase(passphrase: CharArray) {
        PassphraseStore.save(context, passphrase)
        syncWithGoogleDrive()
    }

    override fun hasSyncPassphrase(): Boolean = PassphraseStore.isSet(context)

    override fun localDesignCount(): Int = _biData.value.designs.size

    override suspend fun exportBackupFile(passphrase: CharArray): String? = withContext(Dispatchers.IO) {
        val dao = awaitDao(timeoutMs = 10_000) ?: return@withContext null
        BackupFile.seal(json.encodeToString(snapshotFromDao(dao)), passphrase)
    }

    override suspend fun restoreBackupFile(contents: String, passphrase: CharArray): String? = withContext(Dispatchers.IO) {
        // A file can hold the manufacturer's catalogue, and a restore would send it to the shop.
        if (com.sc.biap.data.company.CompanyRoot.isShop.value) return@withContext "A shop cannot restore a backup file"
        val dao = awaitDao(timeoutMs = 10_000)
            ?: return@withContext "The catalogue is still opening. Try again in a moment."
        when (val opened = BackupFile.open(contents, passphrase)) {
            BackupFile.Opened.NotABackup -> "This is not a BIAP backup file"

            BackupFile.Opened.WrongPassphrase -> "That passphrase does not open this file"

            is BackupFile.Opened.Ok -> {
                val fromFile = LegacyBackupDecoder.decode(opened.payloadJson)
                    ?: return@withContext "This backup could not be read"
                // Merged, never replaced: a file older than the phone cannot roll it back.
                dao.importData(SyncMerger.merge(snapshotFromDao(dao), fromFile))
                triggerLocalBackup()
                null
            }
        }
    }

    override suspend fun changeSyncPassphrase(current: CharArray, new: CharArray): String? = drivePassphrase.change(current, new)

    override suspend fun resetSyncPassphrase(new: CharArray): String? = drivePassphrase.reset(new)

    override fun resetSyncStatus() {
        _syncStatus.value = SyncStatus.Idle
    }

    // The catalogue now lives with the company (CompanySync), which follows changes live.
    // These two only nudge it: on opening and leaving the app, and from pull-to-refresh.
    override fun autoSync() = com.sc.biap.data.company.CompanySync.kick()

    override fun syncWithGoogleDrive() {
        if (_isSyncing.value) return
        val m = com.sc.biap.data.company.Membership.state.value
        if (m !is com.sc.biap.data.company.MemberState.Member || !m.isActive) {
            _syncStatus.value = SyncStatus.Error("You are not part of the company yet")
            return
        }
        repositoryScope.launch {
            _isSyncing.value = true
            com.sc.biap.data.company.CompanySync.syncNow()
            _isSyncing.value = false
            _syncStatus.value = SyncStatus.Success("Up to date with the company")
        }
    }

    // #region Company sync hooks

    /** This phone's catalogue as one snapshot, for the company sync. */
    suspend fun companySnapshot(): BusinessIntelligenceData? = awaitDao()?.let { snapshotFromDao(it) }

    /** Replace this phone's catalogue with the reconciled one, in a single transaction. */
    suspend fun importCompanyData(data: BusinessIntelligenceData) {
        awaitDao()?.importData(data)
    }

    /**
     * Remove the company's catalogue, photos and widget summary from this phone. The person's
     * own profile stays. Run when their access is paused or removed.
     */
    private suspend fun wipeCompanyData(uid: String) {
        // The supplier's photos a shop phone downloaded, even when the shop holds nothing itself.
        File(context.cacheDir, "shop").deleteRecursively()
        val dao = awaitDao() ?: return
        if (dao.getAllDesignsOnce().isEmpty() && dao.getAllOrdersOnce().isEmpty() && dao.binEntriesOnce().isEmpty()) return
        dao.importData(BusinessIntelligenceData())
        File(context.filesDir, "company").listFiles()?.filter { it.name.startsWith(uid) }?.forEach { it.delete() }
        listOf("cloud_images", "cloud_voice").forEach { File(context.filesDir, it).deleteRecursively() }
        runCatching { com.sc.biap.reminders.WidgetSnapshots.refresh(context) }
        android.util.Log.i("DataRepository", "access ended: company data removed from this phone")
    }

    /** The header's "synced at": the company has confirmed everything this phone holds. */
    fun markCompanySynced() = recordSyncCompleted()

    private fun followCompany() {
        repositoryScope.launch {
            combine(
                com.sc.biap.data.company.Membership.state,
                _isDatabaseReady,
                // The company move changes where the records are, not who you are: restart there.
                com.sc.biap.data.company.CompanyRoot.prefix
            ) { m, ready, _ -> m to ready }.collect { (m, ready) ->
                if (ready && m is com.sc.biap.data.company.MemberState.Member && m.isActive) {
                    com.sc.biap.data.company.CompanySync.start(context, m)
                } else {
                    com.sc.biap.data.company.CompanySync.stop()
                    // Paused, removed or replaced, as the server confirms: this phone stops
                    // holding the company's data. It comes back if access is given again.
                    if (ready && m is com.sc.biap.data.company.MemberState.Member) wipeCompanyData(m.uid)
                }
                // Stages 2 and 3: the buyer-safe copies, kept by Owner, Admin and Manager of the
                // main company once it has moved.
                val sharing = ready && m is com.sc.biap.data.company.MemberState.Member && m.isActive &&
                    m.role.canShare && com.sc.biap.data.company.CompanyRoot.prefix.value == com.sc.biap.data.company.CompanyRoot.MOVED_TO + "/"
                if (sharing) com.sc.biap.data.company.ShopCatalogue.start(context) else com.sc.biap.data.company.ShopCatalogue.stop()
            }
        }
    }
    // #endregion

    override fun signOut(onComplete: () -> Unit) {
        // Signing out of the app clears the identity as well as the Drive grant,
        // so the two can never drift apart.
        FirebaseAuth.getInstance().signOut()
        authManager.signOut {
            repositoryScope.launch {
                dbLock.withLock {
                    _syncStatus.value = SyncStatus.Idle
                }
                withContext(Dispatchers.Main) {
                    onComplete()
                }
            }
        }
    }

    override fun enqueueImageUpload(designId: String, localPath: String): String {
        val key = DriveImageStore.newVersionKey(designId)
        val resolvedPath = FileUtils.resolveImageFile(context, localPath)?.absolutePath ?: localPath
        enqueueUploadRequest(
            workName = ImageUploadWorker.workName(designId, resolvedPath),
            inputData = workDataOf(
                ImageUploadWorker.KEY_TARGET_TYPE to ImageUploadWorker.TARGET_DESIGN,
                ImageUploadWorker.KEY_DESIGN_ID to designId,
                ImageUploadWorker.KEY_LOCAL_PATH to resolvedPath,
                ImageUploadWorker.KEY_STORAGE_KEY to key,
                ImageUploadWorker.KEY_UID to currentUserKey()
            )
        )
        return key
    }

    override fun enqueueJobMediaUpload(jobId: String, localPath: String, isVoice: Boolean): String {
        val key = if (isVoice) {
            DriveImageStore.newVoiceKey(jobId)
        } else {
            DriveImageStore.newJobPhotoKey(jobId)
        }
        val targetType = if (isVoice) {
            ImageUploadWorker.TARGET_JOB_VOICE
        } else {
            ImageUploadWorker.TARGET_JOB_PHOTO
        }
        val resolvedPath = if (isVoice) {
            VoiceNotes.resolve(context, localPath)?.absolutePath ?: localPath
        } else {
            FileUtils.resolveImageFile(context, localPath)?.absolutePath ?: localPath
        }
        enqueueUploadRequest(
            workName = ImageUploadWorker.jobWorkName(jobId, targetType, resolvedPath),
            inputData = workDataOf(
                ImageUploadWorker.KEY_TARGET_TYPE to targetType,
                ImageUploadWorker.KEY_JOB_ID to jobId,
                ImageUploadWorker.KEY_LOCAL_PATH to resolvedPath,
                ImageUploadWorker.KEY_STORAGE_KEY to key,
                ImageUploadWorker.KEY_UID to currentUserKey()
            )
        )
        return key
    }

    private fun enqueueUploadRequest(workName: String, inputData: androidx.work.Data) {
        val request = OneTimeWorkRequestBuilder<ImageUploadWorker>()
            .setInputData(inputData)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                WorkRequest.MIN_BACKOFF_MILLIS,
                TimeUnit.MILLISECONDS
            )
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            workName,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    /**
     * Point one photograph at its uploaded bytes.
     *
     * [localPath] says WHICH photograph. The design may hold five, and the cover lives in
     * different columns from the rest, so the key alone cannot say where the pointer belongs.
     *
     * Returns true when the photo is no longer on the design at all - removed or replaced
     * while the upload was in flight. The bytes are safely stored and simply unreferenced;
     * the orphan sweep collects them. Reporting that as a failure would make the worker retry
     * to its limit over a job that has nothing left to do.
     */
    override suspend fun applyUploadedImage(
        designId: String,
        localPath: String,
        key: String,
        uploadedBy: String?
    ): Boolean = withContext(Dispatchers.IO) {
        return@withContext try {
            val dao = awaitDao() ?: return@withContext false
            val applied = applyUploadedImageToDao(dao, designId, localPath, key, uploadedBy)
            if (applied) triggerLocalBackup()
            applied
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    override suspend fun applyUploadedJobMedia(
        jobId: String,
        isVoice: Boolean,
        key: String
    ): Boolean = withContext(Dispatchers.IO) {
        return@withContext try {
            val dao = awaitDao() ?: return@withContext false
            val applied = applyUploadedJobMediaToDao(dao, jobId, isVoice, key)
            if (applied) triggerLocalBackup()
            applied
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /**
     * Every storage key this design currently points at, for the retention sweep to spare.
     *
     * Empty on any failure, which makes the sweep protect nothing - so callers must treat an
     * empty result as "do not prune" rather than "prune everything".
     */
    override suspend fun referencedImageKeys(designId: String): Set<String> = withContext(Dispatchers.IO) {
        return@withContext try {
            val dao = awaitDao() ?: return@withContext emptySet()
            val design = dao.getDesignById(designId)?.toDomain() ?: return@withContext emptySet()
            val inBin = Bin.photoRefs(dao.binEntriesOnce().map { it.toDomain() }.filter { it.parentId == designId })
            (design.photos.mapNotNull { it.ref } + inBin).filter { it.isNotBlank() }.toSet()
        } catch (e: Exception) {
            e.printStackTrace()
            emptySet()
        }
    }

    override fun addOrUpdateDesign(design: Design) {
        repositoryScope.launch {
            val dao = awaitDao() ?: return@launch
            val designWithTime = design.copy(updatedAt = System.currentTimeMillis())
            val before = dao.getDesignById(design.id)?.toDomain()
            recordChange(dao, design.id, DesignHistory.describe(before, designWithTime), designWithTime.updatedAt)
            if (before != null) dao.binRemovedParts(before, designWithTime, designWithTime.updatedAt)
            dao.insertDesignWithInventories(
                designWithTime.toEntity(),
                designWithTime.sizeInventories.map { it.toEntity(design.id) }
            )
            dao.deleteDeletedDesignTombstone(design.id)
            triggerLocalBackup()

            uploadNewPhotos(designWithTime)
        }
    }

    override suspend fun reuseDesign(id: String, draft: Design, mode: ReuseMode): ReuseResult = repositoryScope.async {
        val dao = awaitDao() ?: return@async ReuseResult.Failed("Still opening your catalogue, try again in a moment")
        try {
            val now = System.currentTimeMillis()
            val (before, after) = dao.changeDesign(id, signedInName()) { saved ->
                DesignReuse.apply(saved, draft, mode, now)?.copy(updatedAt = now)
            } ?: return@async ReuseResult.Failed("That design has changed or is gone. Close this and check it.")
            triggerLocalBackup()
            uploadNewPhotos(after)
            ReuseResult.Done(DesignReuse.notice(before, after))
        } catch (e: Exception) {
            e.printStackTrace()
            ReuseResult.Failed("Could not save the design")
        }
    }.await()

    /**
     * A local photo with no remote pointer is one that has not been uploaded yet - either brand
     * new, or a replacement (picking a new photo clears its ref). Hooked at the save rather than
     * in each ViewModel so a save path added later cannot silently skip uploading. Sync does not
     * come through here; it uses importData.
     */
    private fun uploadNewPhotos(design: Design) {
        design.photos
            .filter { !it.localPath.isNullOrBlank() && it.ref.isNullOrBlank() }
            .forEach { photo ->
                val file = FileUtils.resolveImageFile(context, photo.localPath)
                if (file != null && file.exists()) {
                    enqueueImageUpload(design.id, file.absolutePath)
                }
            }
    }

    /**
     * Retire a design without destroying it.
     *
     * This is what the delete button now does. A discontinued style is history worth keeping -
     * its costs, prices and karigars are the record of what the workshop actually made - so
     * the ordinary action hides it rather than erasing it. [deleteDesign] still exists for
     * genuine mistakes, reachable only once a design is already archived.
     */

    /**
     * Take pieces out of stock and write the order that accounts for them.
     *
     * The prices are read HERE, from the database, rather than taken from whatever the screen
     * was showing: the screen may have been open a while, and the price an order records has
     * to be the price at the moment it was placed.
     */
    override suspend fun placeOrder(lines: List<OrderLine>): String? {
        if (lines.isEmpty()) return "Nothing selected"
        val dao = awaitDao() ?: return "Still opening your catalogue - try again in a moment"
        return try {
            val now = System.currentTimeMillis()
            val priced = lines.map { line ->
                val design = dao.getDesignById(line.designId)
                    ?: return "A design in this order no longer exists"
                val inventory = design.inventories.firstOrNull { it.size == line.size }
                    ?: return "Size ${com.sc.biap.util.SizeUtils.label(line.size)} is no longer on ${design.design.name}"
                line.copy(unitPrice = inventory.price)
            }
            dao.placeOrder(
                Order(
                    id = java.util.UUID.randomUUID().toString(),
                    createdAt = now,
                    lines = priced,
                    updatedAt = now
                ).toEntity()
            )
            triggerLocalBackup()
            null
        } catch (e: IllegalArgumentException) {
            // Thrown by DesignDao.placeOrder when a line outruns the stock left, which rolls
            // the whole order back. Reported rather than swallowed: the number on screen was
            // stale, and the person needs to know that before they pack anything.
            e.message ?: "Not enough stock left for this order"
        } catch (e: Exception) {
            e.printStackTrace()
            "Could not save the order"
        }
    }

    /**
     * Change what is on an existing order.
     *
     * PRICES STAY AS THE ORDER RECORDED THEM. A line that was already on the order keeps the
     * price it went out at, however many pieces it now carries - raising a size from two to
     * three pieces on a June order bills the third at June's rate, because the order is a
     * record of one sale at one set of prices, not a live quotation. A design's price rising
     * between batches must not silently revalue what was already sold.
     *
     * A genuinely NEW line is the exception, and it has no alternative: the catalogue keeps
     * only the current price, so a size that was never on this order has no historic price
     * to inherit and takes today's.
     */
    override suspend fun editOrder(orderId: String, lines: List<OrderLine>): String? {
        if (lines.isEmpty()) return "An order needs at least one piece. Cancel it instead."
        val dao = awaitDao() ?: return "Still opening your catalogue - try again in a moment"
        return try {
            val existing = dao.getOrderById(orderId)?.toDomain()
                ?: return "That order no longer exists"

            // Lines the order already had come back carrying their own recorded price; a size
            // it never had comes back untouched at zero, and only those read the catalogue.
            val priced = keepRecordedPrices(lines, existing.lines).map { line ->
                if (line.unitPrice > 0L) return@map line
                val design = dao.getDesignById(line.designId)
                    ?: return "A design in this order no longer exists"
                val inventory = design.inventories.firstOrNull { it.size == line.size }
                    ?: return "Size ${com.sc.biap.util.SizeUtils.label(line.size)} is no longer on ${design.design.name}"
                line.copy(unitPrice = inventory.price)
            }

            dao.editOrder(orderId, priced, System.currentTimeMillis())
            triggerLocalBackup()
            null
        } catch (e: IllegalArgumentException) {
            // Thrown by DesignDao.editOrder when a size outruns what is left, which rolls the
            // whole edit back. Reported rather than swallowed: the numbers on screen were
            // stale, and that has to be said before anything is packed.
            e.message ?: "Not enough stock left for this order"
        } catch (e: Exception) {
            e.printStackTrace()
            "Could not save the changes"
        }
    }

    override suspend fun orderById(orderId: String): Order? = withContext(Dispatchers.IO) {
        return@withContext try {
            awaitDao()?.getOrderById(orderId)?.toDomain()
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    override suspend fun cancelOrder(orderId: String): String? = withContext(Dispatchers.IO) {
        return@withContext try {
            val dao = awaitDao()
                ?: return@withContext "Still opening your catalogue - try again in a moment"
            dao.cancelOrder(orderId, System.currentTimeMillis())
            triggerLocalBackup()
            null
        } catch (e: Exception) {
            e.printStackTrace()
            "Could not cancel the order"
        }
    }

    // #region Batches

    override suspend fun suggestBatchNumber(designId: String, size: String): Int = withContext(Dispatchers.IO) {
        val dao = awaitDao() ?: return@withContext 1
        dao.suggestBatchNumber(designId, size)
    }

    // #region Job work (v10), grown to four kinds (v11)

    /**
     * Hand finished pieces to a karigar for further work.
     *
     * The shelf is reduced in the same transaction that writes the job, because the pieces
     * are no longer on it - and the job is what says where they went. Refusing to send more
     * than is in stock is the guard that matters: the alternative is negative stock standing
     * in for somebody's counting mistake.
     */
    override suspend fun sendOutForJobWork(
        designId: String,
        size: String,
        karigar: String,
        activity: String,
        quantity: Int,
        note: String
    ): String? = withContext(Dispatchers.IO) {
        if (quantity <= 0) return@withContext "Enter how many pieces are going out"
        if (karigar.isBlank()) return@withContext "Choose who they are going to"
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"
        val row = dao.liveDesignById(designId) ?: return@withContext "That design is gone"
        val inStock = row.inventories.firstOrNull { it.size == size }?.stock ?: 0
        if (quantity > inStock) return@withContext "Only $inStock in stock for ${com.sc.biap.util.SizeUtils.label(size)}"

        val now = System.currentTimeMillis()
        val job = JobWork(
            kind = WorkKind.OUTWORK,
            designId = designId,
            size = size,
            karigar = karigar.trim(),
            activity = activity.trim(),
            sentQuantity = quantity,
            sentAt = now,
            note = note.trim()
        )
        try {
            dao.sendOutWork(job.toEntity(), now, takeFromStock = true)
            null
        } catch (e: Exception) {
            e.printStackTrace()
            "Could not send those out"
        }
    }

    /**
     * Commission pieces that do not exist yet.
     *
     * NOTHING COMES OFF THE SHELF. The karigar is being given an instruction, not goods, so
     * this works on a size standing at zero - which is the whole point, since an empty size
     * is the one most likely to need making.
     *
     * Every size of one order shares a lot id, so the four rows show as one card and come
     * back one size at a time, which is how they actually arrive.
     */
    override suspend fun startProduction(
        designId: String,
        karigar: String,
        activity: String,
        quantities: Map<String, Int>,
        batchNumber: Int,
        note: String
    ): String? = withContext(Dispatchers.IO) {
        val wanted = quantities.filterValues { it > 0 }
        if (wanted.isEmpty()) return@withContext "Enter how many of each size to make"
        if (karigar.isBlank()) return@withContext "Choose who is making them"
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"
        dao.liveDesignById(designId) ?: return@withContext "That design is gone"

        val now = System.currentTimeMillis()
        val lotId = java.util.UUID.randomUUID().toString()
        val rows = wanted.map { (size, qty) ->
            JobWork(
                kind = WorkKind.PRODUCTION, lotId = lotId, designId = designId, size = size,
                karigar = karigar.trim(), activity = activity.trim(), sentQuantity = qty,
                batchNumber = batchNumber, sentAt = now, note = note.trim()
            ).toEntity()
        }
        try {
            dao.insertJobWorks(rows)
            null
        } catch (e: Exception) {
            e.printStackTrace()
            "Could not start that production"
        }
    }

    /**
     * Ask for one sample of a design that does not exist yet.
     *
     * It has a working name and no design id, because half the ideas discussed never become
     * anything and a catalogue full of those is worse than no record of them. The design is
     * created when the sample is approved, not before.
     */
    override suspend fun startSample(
        designName: String,
        karigar: String,
        activity: String,
        note: String,
        photoPath: String?,
        voicePath: String?
    ): String? = withContext(Dispatchers.IO) {
        val name = designName.trim()
        if (name.isEmpty()) return@withContext "Give the new design a name to call it by"
        if (karigar.isBlank()) return@withContext "Choose who is making the sample"
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"

        val now = System.currentTimeMillis()
        val id = java.util.UUID.randomUUID().toString()
        // Save with null remote refs first; ImageUploadWorker populates photoRef/voiceRef only
        // after encrypted bytes are confirmed on Drive.
        val job = JobWork(
            id = id, kind = WorkKind.SAMPLE, designName = name, karigar = karigar.trim(),
            activity = activity.trim(), sentQuantity = 1, sentAt = now, note = note.trim(),
            photoPath = photoPath,
            photoRef = null,
            voicePath = voicePath,
            voiceRef = null
        )
        try {
            dao.insertJobWork(job.toEntity())
            triggerLocalBackup()
            enqueueJobMediaIfPresent(id, photoPath, voicePath)
            null
        } catch (e: Exception) {
            e.printStackTrace()
            "Could not record that sample"
        }
    }

    /**
     * Send defective pieces back to be put right.
     *
     * These DO come off the shelf - they are real pieces being handed over - and they are
     * the ones that get forgotten, which is why their patience runs out in ten days rather
     * than thirty.
     */
    override suspend fun startAlteration(
        designId: String,
        size: String,
        karigar: String,
        quantity: Int,
        note: String,
        photoPath: String?,
        voicePath: String?
    ): String? = withContext(Dispatchers.IO) {
        if (quantity <= 0) return@withContext "Enter how many pieces need altering"
        if (karigar.isBlank()) return@withContext "Choose who is altering them"
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"
        val row = dao.liveDesignById(designId) ?: return@withContext "That design is gone"
        val inStock = row.inventories.firstOrNull { it.size == size }?.stock ?: 0
        if (quantity > inStock) return@withContext "Only $inStock in stock for ${com.sc.biap.util.SizeUtils.label(size)}"

        val now = System.currentTimeMillis()
        val id = java.util.UUID.randomUUID().toString()
        val job = JobWork(
            id = id, kind = WorkKind.ALTERATION, designId = designId, size = size,
            karigar = karigar.trim(), activity = "Alteration", sentQuantity = quantity,
            sentAt = now, note = note.trim(),
            photoPath = photoPath,
            photoRef = null,
            voicePath = voicePath,
            voiceRef = null
        )
        try {
            dao.sendOutWork(job.toEntity(), now, takeFromStock = true)
            triggerLocalBackup()
            enqueueJobMediaIfPresent(id, photoPath, voicePath)
            null
        } catch (e: Exception) {
            e.printStackTrace()
            "Could not record that alteration"
        }
    }

    private fun enqueueJobMediaIfPresent(jobId: String, photoPath: String?, voicePath: String?) {
        if (!photoPath.isNullOrBlank()) {
            val photoFile = FileUtils.resolveImageFile(context, photoPath)
            if (photoFile != null && photoFile.exists()) {
                enqueueJobMediaUpload(jobId, photoFile.absolutePath, isVoice = false)
            }
        }
        if (!voicePath.isNullOrBlank()) {
            val voiceFile = VoiceNotes.resolve(context, voicePath)
            if (voiceFile != null && voiceFile.exists()) {
                enqueueJobMediaUpload(jobId, voiceFile.absolutePath, isVoice = true)
            }
        }
    }

    /**
     * Record pieces coming back.
     *
     * Where they go depends on where they came from. Produced pieces are NEW and become a
     * batch of their own; returned pieces go back into the batch they left. Putting produced
     * pieces back into an old batch would inflate it past the quantity it was made at, and
     * the batch history would stop describing anything that happened.
     */
    override suspend fun receiveJobWork(jobId: String, quantity: Int): String? = withContext(Dispatchers.IO) {
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"
        val row = dao.jobWorkById(jobId) ?: return@withContext "That job is gone"
        val now = System.currentTimeMillis()
        val job = row.toDomain()
        val updated = receive(job, quantity, now)
            ?: return@withContext "That is more than went out"
        try {
            when {
                !job.kind.addsToStockOnReceive -> dao.insertJobWork(updated.toEntity())

                job.kind == WorkKind.PRODUCTION -> {
                    val number = job.batchNumber.takeIf { it > 0 }
                        ?: dao.suggestBatchNumber(job.designId, job.size)
                    dao.receiveProducedWork(
                        updated.toEntity(),
                        BatchEntity(
                            id = java.util.UUID.randomUUID().toString(),
                            designId = job.designId, size = job.size, number = number,
                            quantity = quantity, remaining = quantity,
                            price = dao.priceFor(job.designId, job.size) ?: 0L,
                            createdAt = now, updatedAt = now,
                            note = "From ${job.karigar}"
                        ),
                        quantity
                    )
                }

                else -> dao.receiveReturnedWork(updated.toEntity(), quantity, now)
            }
            null
        } catch (e: Exception) {
            e.printStackTrace()
            "Could not record that"
        }
    }

    /**
     * Finish a job. Anything never returned stays on the record as a shortfall.
     *
     * The missing pieces are NOT put back on the shelf. They did not come back, and writing
     * them into stock would be the ledger telling the owner a comfortable lie about cloth
     * that is not there.
     */
    override suspend fun closeJobWork(jobId: String): String? = withContext(Dispatchers.IO) {
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"
        val row = dao.jobWorkById(jobId) ?: return@withContext "That job is gone"
        try {
            dao.insertJobWork(close(row.toDomain(), System.currentTimeMillis()).toEntity())
            null
        } catch (e: Exception) {
            e.printStackTrace()
            "Could not close that"
        }
    }

    /**
     * Judge a sample.
     *
     * Approving it creates the design, because that is the moment it becomes a real thing the
     * workshop makes - before that it is an idea, and after it the owner will want to show it
     * to a customer whether or not any stock exists yet. It is created with no sizes and no
     * stock, which is honest: nothing has been made.
     */
    override suspend fun decideSample(jobId: String, approved: Boolean): String? = withContext(Dispatchers.IO) {
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"
        val row = dao.jobWorkById(jobId) ?: return@withContext "That sample is gone"
        val job = row.toDomain()
        val now = System.currentTimeMillis()
        try {
            dao.insertJobWork(decideSample(job, approved, now).toEntity())
            if (approved) {
                val designId = java.util.UUID.randomUUID().toString()
                val designEntity = approvedDesignFromSample(
                    job = job,
                    designId = designId,
                    now = now,
                    imageUpdatedBy = currentUserKey()
                )
                // No sizes and no stock, which is honest: nothing has been made yet.
                // The owner prices it and sets its sizes when the first run is ordered.
                dao.insertDesign(designEntity)
                if (designEntity.imageRef == null && !designEntity.imagePath.isNullOrBlank()) {
                    val file = FileUtils.resolveImageFile(context, designEntity.imagePath)
                    if (file != null && file.exists()) {
                        enqueueImageUpload(designId, file.absolutePath)
                    }
                }
            }
            triggerLocalBackup()
            null
        } catch (e: Exception) {
            e.printStackTrace()
            "Could not record that decision"
        }
    }
    // #endregion

    override suspend fun addBatch(
        designId: String,
        size: String,
        number: Int,
        quantity: Int,
        price: Long,
        note: String
    ): String? = withContext(Dispatchers.IO) {
        if (quantity <= 0) return@withContext "A batch needs at least one piece"
        if (number <= 0) return@withContext "A batch number has to be 1 or more"
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"
        try {
            val design = dao.liveDesignById(designId)
                ?: return@withContext "That design no longer exists"
            if (design.inventories.none { it.size == size }) {
                return@withContext "Size " + size + " is no longer on " + design.design.name + "."
            }
            val existing = dao.batchesFor(designId, size).map { it.toDomain() }
            if (!isBatchNumberFree(existing, number)) {
                return@withContext "Batch " + number + " already exists for size " + size + "."
            }
            val now = System.currentTimeMillis()
            dao.addBatch(
                Batch(
                    id = java.util.UUID.randomUUID().toString(),
                    designId = designId,
                    size = size,
                    number = number,
                    quantity = quantity,
                    remaining = quantity,
                    price = price,
                    createdAt = now,
                    updatedAt = now,
                    note = note.trim()
                ).toEntity()
            )
            null
        } catch (e: Exception) {
            e.printStackTrace()
            "Could not add that batch. Try again"
        }
    }

    override suspend fun nudgeStock(designId: String, size: String, delta: Int): String? = withContext(Dispatchers.IO) {
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"
        val now = System.currentTimeMillis()
        if (dao.isBinned(designId)) return@withContext "That design is in the bin"
        if (!dao.nudgeStock(designId, size, delta, now)) return@withContext "There are none left in ${com.sc.biap.util.SizeUtils.label(size)}"
        val after = dao.getDesignById(designId)?.toDomain()
        val stock = after?.sizeInventories?.firstOrNull { it.size == size }?.stock
        recordChange(dao, designId, listOf("Stock $size: ${stock?.minus(delta)} → $stock (quick ${if (delta > 0) "+" else ""}$delta)"), now)
        triggerLocalBackup()
        null
    }

    override suspend fun resetSizeStock(designId: String, size: String): String? = withContext(Dispatchers.IO) {
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"
        try {
            dao.resetSizeStock(designId, size, System.currentTimeMillis())
            null
        } catch (e: Exception) {
            e.printStackTrace()
            "Could not reset that size. Try again"
        }
    }

    override suspend fun resetDesignStock(designId: String): String? = withContext(Dispatchers.IO) {
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"
        try {
            dao.resetDesignStock(designId, System.currentTimeMillis())
            null
        } catch (e: Exception) {
            e.printStackTrace()
            "Could not reset that design. Try again"
        }
    }

    // #endregion

    /**
     * Tie the karigar names typed on existing designs to the Hub list.
     *
     * Before the Hub existed, every design carried names typed by hand, so the same person
     * appears as "Mohd. Yusuf" on one design and "Mohd Yusuf" on another and the app could
     * not tell they were one man. That is exactly what assigning work by activity needs to
     * know, so the old records are brought onto the list rather than left behind.
     *
     * NOTHING IS DROPPED. A name the Hub has never heard of joins the Hub; it is not removed
     * from the design. A design records who actually made it, and deleting a name to tidy a
     * list would be losing history.
     *
     * ONCE PER DATABASE, not on every launch. Re-running it would undo a deliberate removal:
     * take somebody off the Hub while a design still names them, and a second pass would put
     * them straight back. A design is only written when its names actually change, so the
     * pass is also harmless if it does run twice.
     */
    private suspend fun linkDesignKarigarsToHub(dao: DesignDao, suffix: String) {
        if (syncPrefs().getBoolean(KEY_KARIGARS_LINKED + suffix, false)) return
        try {
            val designs = dao.getAllDesignsOnce()
            val hub = dao.karigarsOnce().map { it.toDomain() }
            val plan = planKarigarLinks(designs.flatMap { it.design.karigars }, hub)

            if (!plan.isEmpty) {
                val now = System.currentTimeMillis()
                if (plan.toAdd.isNotEmpty()) {
                    dao.upsertKarigars(
                        plan.toAdd.map {
                            KarigarEntity(java.util.UUID.randomUUID().toString(), it, emptyList(), now)
                        }
                    )
                }
                for (row in designs) {
                    val linked = applyKarigarLinks(row.design.karigars, plan)
                    if (linked != row.design.karigars) {
                        dao.setDesignKarigars(row.design.id, linked, now)
                    }
                }
                android.util.Log.i(
                    "DataRepository",
                    "Linked karigars to the Hub: ${plan.renames.size} renamed, ${plan.toAdd.size} added"
                )
            }
            syncPrefs().edit().putBoolean(KEY_KARIGARS_LINKED + suffix, true).apply()
        } catch (e: Exception) {
            // Left unflagged on failure, so the next launch tries again rather than leaving
            // the catalogue half-linked for good.
            e.printStackTrace()
        }
    }

    // #region Business Hub

    override suspend fun addKarigar(name: String): String? = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isEmpty()) return@withContext "A name cannot be blank"
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"
        // Case-insensitive, because two rows differing only in capitals are one person to
        // the workshop and would silently split their work between them.
        if (dao.karigarsOnce().map { it.toDomain() }.any { it.key == clean.lowercase() }) {
            return@withContext clean + " is already on the list"
        }
        dao.upsertKarigar(
            KarigarEntity(
                java.util.UUID.randomUUID().toString(),
                clean,
                emptyList(),
                System.currentTimeMillis()
            )
        )
        null
    }

    override suspend fun renameKarigar(id: String, name: String): String? = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isEmpty()) return@withContext "A name cannot be blank"
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"
        val all = dao.karigarsOnce().map { it.toDomain() }
        if (all.any { it.id != id && it.key == clean.lowercase() }) {
            return@withContext clean + " is already on the list"
        }
        val current = all.firstOrNull { it.id == id }
            ?: return@withContext "That karigar is no longer on the list"
        dao.upsertKarigar(current.copy(name = clean, updatedAt = System.currentTimeMillis()).toEntity())
        null
    }

    override suspend fun deleteKarigar(id: String): Unit = withContext(Dispatchers.IO) {
        val dao = awaitDao() ?: return@withContext
        dao.deleteKarigar(id, System.currentTimeMillis())
    }

    override suspend fun setKarigarActivities(id: String, activities: List<String>): Unit = withContext(Dispatchers.IO) {
        val dao = awaitDao() ?: return@withContext
        val current = dao.karigarsOnce().firstOrNull { it.id == id } ?: return@withContext
        dao.upsertKarigar(
            current.copy(
                activities = activities.distinct(),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    /**
     * Fold one karigar into another.
     *
     * The same man turns up as "Umesh" on an old design and "Umesh Devaliya" on the Hub, and
     * no amount of matching can safely decide that on its own - "Babli" and "Bablu" differ by
     * as little and are two people. So the app refuses to guess and this is how the owner
     * says so.
     *
     * Every design naming the one being folded away is rewritten to the survivor, the
     * survivor inherits both sets of activities, and only then does the duplicate leave the
     * Hub. Order matters: dropping the duplicate first would leave any design still naming
     * it pointing at somebody the Hub no longer has.
     */
    override suspend fun mergeKarigar(fromId: String, intoId: String): String? = withContext(Dispatchers.IO) {
        if (fromId == intoId) return@withContext "Those are the same person already"
        val dao = awaitDao()
            ?: return@withContext "Still opening your catalogue - try again in a moment"
        try {
            val all = dao.karigarsOnce().map { it.toDomain() }
            val from = all.firstOrNull { it.id == fromId }
                ?: return@withContext "That karigar is no longer on the list"
            val into = all.firstOrNull { it.id == intoId }
                ?: return@withContext "That karigar is no longer on the list"

            val now = System.currentTimeMillis()
            val plan = KarigarLinkPlan(renames = mapOf(from.name to into.name))
            for (row in dao.getAllDesignsOnce()) {
                val linked = applyKarigarLinks(row.design.karigars, plan)
                if (linked != row.design.karigars) {
                    dao.setDesignKarigars(row.design.id, linked, now)
                }
            }
            dao.upsertKarigar(
                into.copy(
                    activities = (into.activities + from.activities).distinct(),
                    updatedAt = now
                ).toEntity()
            )
            dao.deleteKarigar(from.id, now)
            null
        } catch (e: Exception) {
            e.printStackTrace()
            "Could not merge those two. Try again"
        }
    }

    override suspend fun addActivity(name: String): String? = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isEmpty()) return@withContext "An activity needs a name"
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"
        if (dao.activitiesOnce().any { it.name.equals(clean, ignoreCase = true) }) {
            return@withContext clean + " is already an activity"
        }
        dao.upsertActivity(ActivityEntity(clean, System.currentTimeMillis()))
        null
    }

    override suspend fun deleteActivity(name: String): Unit = withContext(Dispatchers.IO) {
        val dao = awaitDao() ?: return@withContext
        dao.deleteActivity(name, System.currentTimeMillis())
    }

    // #endregion

    override fun setDesignArchived(designId: String, archived: Boolean) {
        repositoryScope.launch {
            val dao = awaitDao() ?: return@launch
            val now = System.currentTimeMillis()
            dao.setArchived(designId, archivedAt = if (archived) now else 0L, changedAt = now)
            recordChange(dao, designId, listOf(if (archived) "Archived" else "Restored"), now)
            triggerLocalBackup()
        }
    }

    /** Appends one history entry, signed with whoever is signed in. No-op for no changes. */
    private suspend fun recordChange(dao: DesignDao, designId: String, lines: List<String>, at: Long) {
        if (lines.isEmpty()) return
        dao.insertDesignChanges(
            listOf(
                DesignChangeEntity(
                    id = java.util.UUID.randomUUID().toString(),
                    designId = designId,
                    at = at,
                    byName = signedInName(),
                    summary = lines.joinToString("\n")
                )
            )
        )
    }

    private fun signedInName(): String? {
        val user = FirebaseAuth.getInstance().currentUser
        return user?.displayName?.takeIf { it.isNotBlank() } ?: user?.email ?: user?.phoneNumber
    }

    override fun deleteDesign(designId: String) {
        repositoryScope.launch {
            val dao = awaitDao() ?: return@launch
            val now = System.currentTimeMillis()
            if (!dao.moveDesignToBin(designId, now)) return@launch
            recordChange(dao, designId, listOf("Moved to bin"), now)
            triggerLocalBackup()
        }
    }

    override suspend fun restoreDesign(designId: String): String? = withContext(Dispatchers.IO) {
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"
        val now = System.currentTimeMillis()
        dao.binEntryById(Bin.itemEntryId(designId))?.toDomain()?.let { entry -> purgeCheck(entry)?.let { return@withContext it } }
        if (!dao.restoreDesignFromBin(designId, now)) return@withContext "That design is no longer in the bin"
        recordChange(dao, designId, listOf("Restored from bin"), now)
        triggerLocalBackup()
        null
    }

    override suspend fun restoreBinEntry(entryId: String, overwrite: Boolean): String? = withContext(Dispatchers.IO) {
        val dao = awaitDao() ?: return@withContext "Still opening your catalogue - try again in a moment"
        val entry = dao.binEntryById(entryId)?.toDomain()?.takeIf { it.isBinned } ?: return@withContext BinRestore.GONE
        // These move stock: in a company the server does it, so two phones cannot both.
        if ((entry.type == BinType.ORDER || entry.type == BinType.SIZE) && currentUserKey() != null) {
            return@withContext BinRestoreOnline.restore(context, entry)
        }
        if (entry.type == BinType.PHOTO && photoIsMissing(entry)) {
            return@withContext "This photo was never uploaded. Restore it on the phone that took it."
        }
        purgeCheck(entry)?.let { return@withContext it }
        val refusal = try {
            dao.restoreFromBin(entryId, signedInName(), System.currentTimeMillis(), overwrite)
        } catch (e: IllegalArgumentException) {
            e.message ?: "Could not restore it"
        }
        if (refusal == null) {
            if (entry.type == BinType.HOUSE_SIZE && entry.itemId !in HouseSizes.sizes) {
                withContext(Dispatchers.Main) { HouseSizes.set(context, HouseSizes.sizes + entry.itemId) }
            }
            if (entry.type == BinType.PHOTO) dao.getDesignById(entry.parentId)?.let { uploadNewPhotos(it.toDomain()) }
            triggerLocalBackup()
        }
        refusal
    }

    private suspend fun purgeCheck(entry: BinEntry): String? = if (BinRestore.needsServer(entry)) BinRestoreOnline.stillThere(context, entry) else null

    override suspend fun removeRestoredPart(entry: BinEntry, typed: String?): Unit = withContext(Dispatchers.IO) {
        val dao = awaitDao() ?: return@withContext
        val now = System.currentTimeMillis()
        if (entry.type == BinType.HOUSE_SIZE) {
            withContext(Dispatchers.Main) { HouseSizes.set(context, HouseSizes.sizes - entry.itemId) }
            dao.binHouseSize(entry.itemId, now)
        } else {
            dao.removeRestoredPart(entry, typed, signedInName(), now)
        }
        triggerLocalBackup()
    }

    /** No key to fetch it by, and no file on this phone. */
    private fun photoIsMissing(entry: BinEntry): Boolean {
        val payload = Bin.payloadOf(entry)
        if (!Bin.text(payload, "ref").isNullOrBlank()) return false
        val path = Bin.text(payload, "localPath") ?: return true
        return FileUtils.resolveExistingImageFile(context, path) == null
    }

    override suspend fun binHouseSize(size: String) = withContext(Dispatchers.IO) {
        val dao = awaitDao() ?: return@withContext
        dao.binHouseSize(size, System.currentTimeMillis())
        triggerLocalBackup()
    }

    override fun addGlobalCustomField(field: String) {
        if (field.isBlank()) return
        val trimmed = field.trim()
        repositoryScope.launch {
            val dao = awaitDao() ?: return@launch
            dao.insertGlobalCustomFields(listOf(GlobalCustomFieldEntity(trimmed, System.currentTimeMillis())))
            dao.deleteDeletedCustomFieldTombstone(trimmed)
            triggerLocalBackup()
        }
    }

    override fun removeGlobalCustomField(field: String) {
        repositoryScope.launch {
            val dao = awaitDao() ?: return@launch
            dao.deleteGlobalCustomField(field)
            dao.insertDeletedCustomField(DeletedCustomFieldEntity(field, System.currentTimeMillis()))
            triggerLocalBackup()
        }
    }

    override suspend fun unifyAttributeValue(
        field: String,
        fromValues: Set<String>,
        toValue: String
    ): Int = withContext(Dispatchers.IO) {
        val dao = awaitDao() ?: return@withContext 0
        try {
            val count = dao.unifyAttributeValue(field, fromValues, toValue, System.currentTimeMillis())
            if (count > 0) triggerLocalBackup()
            count
        } catch (e: Exception) {
            e.printStackTrace()
            0
        }
    }

    override suspend fun hasGuestData(): Boolean = withContext(Dispatchers.IO) {
        // Only meaningful while signed in: in guest mode "bi_database.db" IS the active DB.
        if (currentUserKey() == null) return@withContext false
        // Never offered to a shop: whatever is in the guest workspace must not become its stock.
        if (com.sc.biap.data.company.CompanyRoot.isShop.value) return@withContext false
        val dbFile = context.getDatabasePath("bi_database.db")
        if (!dbFile.exists()) return@withContext false
        var guestDb: AppDatabase? = null
        try {
            guestDb = Room.databaseBuilder(context, AppDatabase::class.java, "bi_database.db")
                .addMigrations(*AppDatabase.ALL_MIGRATIONS)
                // Encrypted like every other database. Missing this would leave the guest
                // catalogue as the one plaintext file on the device - the exact hole the
                // rest of this change closes.
                .openHelperFactory(SupportOpenHelperFactory(DatabaseKey.getOrCreate(context)))
                .build()
            guestDb.designDao().getAllDesignsOnce().isNotEmpty()
        } catch (e: Exception) {
            e.printStackTrace()
            false
        } finally {
            guestDb?.close()
        }
    }

    override suspend fun mergeGuestData(): Boolean = mergeOfflineData(DiscardedData.GUEST)

    override fun discardedData(): List<DiscardedData.Item> = if (currentUserKey() == null) emptyList() else DiscardedData.list(databaseDir())

    override suspend fun restoreDiscardedData(file: String): Boolean = withContext(Dispatchers.IO) {
        if (DiscardedData.parse(file) == null || !mergeOfflineData(file)) return@withContext false
        // Kept, not deleted: it may hold orders and workshop records a merge does not copy.
        DiscardedData.move(databaseDir(), file, DiscardedData.restoredName(file))
    }

    override suspend fun undoDiscard(file: String): Boolean = withContext(Dispatchers.IO) {
        DiscardedData.parse(file) != null && DiscardedData.move(databaseDir(), file, DiscardedData.GUEST)
    }

    override suspend fun deleteDiscardedData(file: String): Boolean = withContext(Dispatchers.IO) {
        DiscardedData.delete(databaseDir(), file)
    }

    private fun databaseDir(): File = context.getDatabasePath(DiscardedData.GUEST).parentFile!!

    private suspend fun mergeOfflineData(name: String): Boolean = withContext(Dispatchers.IO) {
        if (currentUserKey() == null || com.sc.biap.data.company.CompanyRoot.isShop.value) return@withContext false
        val dbFile = context.getDatabasePath(name)
        if (!dbFile.exists()) return@withContext false
        dbLock.withLock {
            val activeDao = awaitDao() ?: return@withContext false
            var guestDb: AppDatabase? = null
            try {
                guestDb = Room.databaseBuilder(context, AppDatabase::class.java, name)
                    .addMigrations(*AppDatabase.ALL_MIGRATIONS)
                    // Encrypted like every other database. Missing this would leave the guest
                    // catalogue as the one plaintext file on the device - the exact hole the
                    // rest of this change closes.
                    .openHelperFactory(SupportOpenHelperFactory(DatabaseKey.getOrCreate(context)))
                    .build()
                val guestDao = guestDb.designDao()

                val designs = guestDao.getAllDesignsOnce()
                val globals = guestDao.getAllGlobalCustomFields()
                val deletedDesigns = guestDao.getAllDeletedDesignsOnce()
                val deletedCustomFields = guestDao.getAllDeletedCustomFieldsOnce()

                for (designWithInv in designs) {
                    val updatedDesign = designWithInv.design.copy(updatedAt = System.currentTimeMillis())
                    activeDao.insertDesignWithInventories(updatedDesign, designWithInv.inventories.map { it.copy(id = 0) })
                }
                activeDao.insertGlobalCustomFields(globals.map { it.copy(updatedAt = System.currentTimeMillis()) })
                // Preserve ORIGINAL tombstone timestamps (BUG-13): restamping to "now" would
                // out-vote legitimately newer edits from other devices in the next LWW merge.
                activeDao.insertDeletedDesigns(deletedDesigns)
                activeDao.insertDeletedCustomFields(deletedCustomFields)
                // What was binned as a guest stays binned, not quietly live again.
                activeDao.upsertBinEntries(guestDao.binEntriesOnce())

                guestDao.deleteAllDesigns()
                guestDao.deleteAllInventories()
                guestDao.deleteAllGlobalCustomFields()
                guestDao.deleteAllDeletedDesigns()
                guestDao.deleteAllDeletedCustomFields()
                guestDao.deleteAllBinEntries()
                triggerLocalBackup()
                true
            } catch (e: Exception) {
                e.printStackTrace()
                false
            } finally {
                guestDb?.close()
            }
        }
    }

    override suspend fun discardGuestData(): String? = withContext(Dispatchers.IO) {
        // Only valid while signed in: in guest mode "bi_database.db" IS the active database.
        if (currentUserKey() == null) return@withContext null
        if (!context.getDatabasePath(DiscardedData.GUEST).exists()) return@withContext null
        var guestDb: AppDatabase? = null
        dbLock.withLock {
            try {
                guestDb = Room.databaseBuilder(context, AppDatabase::class.java, DiscardedData.GUEST)
                    .addMigrations(*AppDatabase.ALL_MIGRATIONS)
                    .openHelperFactory(SupportOpenHelperFactory(DatabaseKey.getOrCreate(context)))
                    .build()
                val designs = guestDb!!.designDao().getAllDesignsOnce().size
                guestDb?.close()
                guestDb = null
                // Nothing is emptied: the whole file is set aside for 30 days.
                val file = DiscardedData.fileName(System.currentTimeMillis(), designs)
                file.takeIf { DiscardedData.move(databaseDir(), DiscardedData.GUEST, file) }
            } catch (e: Exception) {
                e.printStackTrace()
                null
            } finally {
                guestDb?.close()
            }
        }
    }
}
