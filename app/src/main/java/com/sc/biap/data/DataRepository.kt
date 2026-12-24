/**
 * @file DataRepository.kt
 * @description The data layer's contract: everything screens can read or change, and the sync status they observe.
 */
package com.sc.biap.data
import com.sc.biap.util.AuthManager
import kotlinx.coroutines.flow.StateFlow

sealed interface SyncStatus {
    object Idle : SyncStatus
    object Syncing : SyncStatus
    data class Success(val message: String) : SyncStatus
    data class Error(val message: String) : SyncStatus

    /**
     * Sync stopped because the passphrase that unlocks the sync key is missing or wrong.
     * [isNewPassphrase] is true when this Drive has no key yet, so the UI asks the owner to
     * choose one rather than to recall one they never set.
     */
    data class PassphraseRequired(val isNewPassphrase: Boolean) : SyncStatus
}

/** How applying a typed design to an existing one went. */
sealed interface ReuseResult {
    data class Done(val notice: String) : ReuseResult
    data class Failed(val message: String) : ReuseResult
}

interface DataRepository {
    /** Queue a design photo for background upload. Returns the storage key it will land on. */
    fun enqueueImageUpload(designId: String, localPath: String): String

    /** Queue a JobWork photo or voice note for background upload. Returns the storage key it will land on. */
    fun enqueueJobMediaUpload(jobId: String, localPath: String, isVoice: Boolean): String

    /**
     * Move ONE photograph's pointer after its bytes are confirmed uploaded.
     *
     * [localPath] identifies which of the design's photographs; the key alone cannot, since
     * a design may hold several and the cover is stored apart from the rest.
     */
    suspend fun applyUploadedImage(
        designId: String,
        localPath: String,
        key: String,
        uploadedBy: String?
    ): Boolean

    /** Point a JobWork row's photoRef or voiceRef at its confirmed Drive key. */
    suspend fun applyUploadedJobMedia(
        jobId: String,
        isVoice: Boolean,
        key: String
    ): Boolean

    /** Every storage key this design points at, so retention can spare all of them. */
    suspend fun referencedImageKeys(designId: String): Set<String>
    val biData: StateFlow<BusinessIntelligenceData>

    /**
     * True once the active identity's Room database has opened and emitted its first snapshot.
     * Resets to false whenever the active identity changes until the new database emits.
     */
    val isDatabaseReady: StateFlow<Boolean>

    fun addOrUpdateDesign(design: Design)

    /** Apply the typed [draft] to the design [id] that it duplicates. Never creates one. */
    suspend fun reuseDesign(id: String, draft: Design, mode: ReuseMode): ReuseResult

    /** Hide a design from the working catalogue, or bring it back. */
    fun setDesignArchived(designId: String, archived: Boolean)

    /** Destroy a design permanently. Offered only for designs already archived. */

    /** Moves it to the bin: stock, batches, photos and history are kept. */
    fun deleteDesign(designId: String)

    /**
     * Brings a removed order, karigar, activity, photo, size or attribute back from the bin.
     * Null on success, else a reason. In a company an order or a size needs the internet.
     */
    suspend fun restoreBinEntry(entryId: String, overwrite: Boolean = false): String?

    /** Notes a size taken off the Sizes list, so it can be restored. */
    suspend fun binHouseSize(size: String)

    /** Brings it back from the bin, not shared with buyers. Null on success, else a reason. */
    suspend fun restoreDesign(designId: String): String?

    /**
     * Record pieces going out, and take them out of stock in the same transaction.
     *
     * Returns null on success, or a reason to show. Suspends rather than firing and
     * forgetting because the caller has to know whether it worked: the stock may have moved
     * under it since the screen was drawn, and the answer decides whether the screen closes.
     */
    suspend fun placeOrder(lines: List<OrderLine>): String?

    /**
     * Change what is on an existing order, moving only the difference in and out of stock.
     *
     * Returns null on success, or a reason to show. Lines already on the order keep the price
     * they went out at; only a size that was never on it takes today's.
     */
    suspend fun editOrder(orderId: String, lines: List<OrderLine>): String?

    /** One order by id, for the edit screen to fill itself in from. */
    suspend fun orderById(orderId: String): Order?

    /**
     * Cancel an order, returning its pieces to stock. Returns null on success, else a reason.
     *
     * Suspends and reports rather than firing and forgetting, because the edit screen closes
     * itself on the strength of the answer - popping back on a cancellation that never
     * happened would leave the order sitting there having apparently been removed.
     */
    suspend fun cancelOrder(orderId: String): String?

    // --- Batches ---

    /** The number to put in the field when adding a batch. The owner may type over it. */
    suspend fun suggestBatchNumber(designId: String, size: String): Int

    /** Adds a batch and puts its pieces into stock. Null on success, a message on failure. */
    suspend fun addBatch(
        designId: String,
        size: String,
        number: Int,
        quantity: Int,
        price: Long,
        note: String = ""
    ): String?

    /** Quick -1 / +1 on one size. Null on success, otherwise why not. */
    suspend fun nudgeStock(designId: String, size: String, delta: Int): String? = "Not available"

    /** Empties one size: stock to 0, every batch remainder to 0, everything else kept. */
    suspend fun resetSizeStock(designId: String, size: String): String?

    /** The same for every size of a design. */
    suspend fun resetDesignStock(designId: String): String?

    // --- Business Hub ---

    suspend fun addKarigar(name: String): String?
    suspend fun renameKarigar(id: String, name: String): String?
    suspend fun deleteKarigar(id: String)

    /** Sets the whole activity list for a karigar - what a drop onto an activity writes. */
    suspend fun setKarigarActivities(id: String, activities: List<String>)

    /**
     * Fold one karigar into another, everywhere: the same person under two spellings.
     * Null on success, a message on failure.
     */
    suspend fun mergeKarigar(fromId: String, intoId: String): String?

    /** Hand finished pieces to a karigar for further work. Needs them to be in stock. */
    suspend fun sendOutForJobWork(
        designId: String,
        size: String,
        karigar: String,
        activity: String,
        quantity: Int,
        note: String
    ): String?

    /**
     * Commission pieces that do not exist yet.
     *
     * Takes nothing off the shelf, so it works on a size that is empty - which is the size
     * most likely to need making.
     */
    suspend fun startProduction(
        designId: String,
        karigar: String,
        activity: String,
        quantities: Map<String, Int>,
        batchNumber: Int,
        note: String
    ): String?

    /** Ask a karigar for one sample of a design that does not exist yet. */
    suspend fun startSample(
        designName: String,
        karigar: String,
        activity: String,
        note: String,
        photoPath: String?,
        voicePath: String?
    ): String?

    /** Send a few defective pieces back to be put right. Takes them off the shelf. */
    suspend fun startAlteration(
        designId: String,
        size: String,
        karigar: String,
        quantity: Int,
        note: String,
        photoPath: String?,
        voicePath: String?
    ): String?

    /** Record pieces coming back from a karigar. */
    suspend fun receiveJobWork(jobId: String, quantity: Int): String?

    /** Finish a job, whatever is or is not back. */
    suspend fun closeJobWork(jobId: String): String?

    /** Judge a sample. Approving it creates the design in the catalogue. */
    suspend fun decideSample(jobId: String, approved: Boolean): String?

    suspend fun addActivity(name: String): String?
    suspend fun deleteActivity(name: String)
    fun addGlobalCustomField(field: String)
    fun removeGlobalCustomField(field: String)

    /**
     * Normalize drifted spellings of one attribute value across all designs in one transaction.
     * Returns the number of designs updated.
     */
    suspend fun unifyAttributeValue(field: String, fromValues: Set<String>, toValue: String): Int

    // Google Auth & Drive Sync
    val authManager: AuthManager
    val isSyncing: StateFlow<Boolean>

    /** Epoch millis of the last completed sync, or 0 if none since launch. */
    val lastSyncAt: StateFlow<Long>
    val syncStatus: StateFlow<SyncStatus>
    fun syncWithGoogleDrive()

    /**
     * A background sync with no messages: started when the app opens and when it is left.
     * Does nothing unless Drive is connected and the passphrase is set (it never prompts).
     */
    fun autoSync() {}

    /** Store the passphrase that wraps the sync key, then retry the sync. */
    fun setSyncPassphrase(passphrase: CharArray)
    fun hasSyncPassphrase(): Boolean

    /**
     * Re-wrap the SAME sync key under a new passphrase. The backup stays readable.
     *
     * Returns null on success, or a reason to show.
     */
    suspend fun changeSyncPassphrase(current: CharArray, new: CharArray): String?

    /**
     * Abandon the unreadable backup and publish a fresh one from this device.
     *
     * For a passphrase nobody can supply any more. Both Drive files are OVERWRITTEN in
     * place, so a Drive folder never accumulates orphaned backups however many times this
     * is used.
     */
    suspend fun resetSyncPassphrase(new: CharArray): String?

    /** Designs held locally. Reset refuses when this is zero - see [resetSyncPassphrase]. */
    fun localDesignCount(): Int

    /** The whole catalogue sealed under [passphrase], for a backup file. Null if not open yet. */
    suspend fun exportBackupFile(passphrase: CharArray): String? = null

    /**
     * Merges a backup file into this phone, the same way a Drive sync merges (newest wins,
     * nothing on the phone is wiped). Null on success, otherwise what went wrong, in words.
     */
    suspend fun restoreBackupFile(contents: String, passphrase: CharArray): String? = "Not available"
    fun signOut(onComplete: () -> Unit)
    fun resetSyncStatus()

    // Guest merge operations

    /** The signed-in person's own details, kept with the catalogue and synced with it. */
    val profile: StateFlow<UserProfile>
    suspend fun saveProfile(profile: UserProfile)

    suspend fun hasGuestData(): Boolean
    suspend fun mergeGuestData(): Boolean

    /** Sets the offline data aside in the bin. Its file name, or null if that failed. */
    suspend fun discardGuestData(): String?
    fun discardedData(): List<DiscardedData.Item>
    suspend fun restoreDiscardedData(file: String): Boolean
    suspend fun undoDiscard(file: String): Boolean
    suspend fun deleteDiscardedData(file: String): Boolean

    /** Undo of a restored photo, attribute value or house size. [typed] is the value it replaced. */
    suspend fun removeRestoredPart(entry: BinEntry, typed: String?)
}
