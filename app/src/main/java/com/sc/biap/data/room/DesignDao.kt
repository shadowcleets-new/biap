/**
 * @file DesignDao.kt
 * @description Every database read and transactional write: designs, stock, batches, orders, karigars, work, history.
 *
 * [TABLE OF CONTENTS]
 * The bin
 * Batches - the ledger beside the stock column
 * Design history
 * Business Hub - karigars and the activities they do
 * Job work (v10): goods out with karigars
 */
package com.sc.biap.data.room

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import com.sc.biap.data.Bin
import com.sc.biap.data.BinEntry
import com.sc.biap.data.BinRestore
import com.sc.biap.data.BinType
import com.sc.biap.data.BusinessIntelligenceData
import com.sc.biap.data.Design
import com.sc.biap.data.DesignHistory
import com.sc.biap.data.DesignPhoto
import com.sc.biap.data.Karigar
import com.sc.biap.data.Order
import com.sc.biap.data.OrderLine
import com.sc.biap.data.SizeInventory
import com.sc.biap.data.StockedDesign
import com.sc.biap.data.allocateOldestFirst
import com.sc.biap.data.nextBatchNumber
import com.sc.biap.data.returnNewestFirst
import com.sc.biap.data.stockDeltas
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

@Dao
interface DesignDao {
    @Transaction
    @Query("SELECT * FROM designs")
    fun getAllDesignsFlow(): Flow<List<DesignWithInventories>>

    @Transaction
    @Query("SELECT * FROM designs WHERE id = :id")
    suspend fun getDesignById(id: String): DesignWithInventories?

    // Upsert, never REPLACE: REPLACE deletes the old row first, and that takes the design's
    // batches with it (ON DELETE CASCADE).
    @Upsert
    suspend fun insertDesign(design: DesignEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInventories(inventories: List<SizeInventoryEntity>)

    @Query("DELETE FROM size_inventories WHERE designId = :designId")
    suspend fun deleteInventoriesForDesign(designId: String)

    @Transaction
    suspend fun insertDesignWithInventories(design: DesignEntity, inventories: List<SizeInventoryEntity>) {
        insertDesign(design)
        deleteInventoriesForDesign(design.id)
        insertInventories(inventories)
    }

    /**
     * Rewrite one design from its row as it is now, with its history, in one transaction.
     * Returns it before and after, or null when it is gone or [change] declines.
     */
    @Transaction
    suspend fun changeDesign(id: String, byName: String?, change: (Design) -> Design?): Pair<Design, Design>? {
        val before = liveDesignById(id)?.toDomain() ?: return null
        val after = change(before) ?: return null
        binRemovedParts(before, after, after.updatedAt)
        insertDesignWithInventories(after.toEntity(), after.sizeInventories.map { it.toEntity(id) })
        val lines = DesignHistory.describe(before, after)
        if (lines.isNotEmpty()) {
            val entry = DesignChangeEntity(java.util.UUID.randomUUID().toString(), id, after.updatedAt, byName, lines.joinToString("\n"))
            insertDesignChanges(listOf(entry))
        }
        return before to after
    }

    /**
     * Move ONLY the image pointer.
     *
     * Deliberately not a read-modify-write of the whole row: an upload completing in the
     * background must not carry a stale copy of the name/price/karigars back over whatever
     * the user has edited in the meantime.
     */
    @Query("UPDATE designs SET imageRef = :key, imageUpdatedAt = :updatedAt, imageUpdatedBy = :updatedBy WHERE id = :id")
    suspend fun updateImagePointer(id: String, key: String, updatedAt: Long, updatedBy: String?)

    @Query("SELECT imageRef FROM designs WHERE id = :id")
    suspend fun getImageRef(id: String): String?

    /**
     * Move the extra photos, and nothing else. The counterpart to [updateImagePointer].
     *
     * Same reasoning: an upload finishing in the background must not carry a stale copy of
     * the name, price or karigars back over whatever has been edited since.
     */
    @Query("UPDATE designs SET extraImages = :photos, extraImagesUpdatedAt = :updatedAt WHERE id = :id")
    suspend fun updateExtraImages(id: String, photos: List<DesignPhoto>, updatedAt: Long)

    /**
     * The raw extra-photo columns, one JSON string per design.
     *
     * Returns strings rather than `List<List<DesignPhoto>>` because Room cannot apply a type
     * converter to the element type of a multi-row result. Decode with
     * [Converters.toDesignPhotos], which already handles a corrupt column.
     */
    @Query("SELECT extraImages FROM designs")
    suspend fun getAllExtraImagesRaw(): List<String>

    /**
     * Archive or restore. Pass 0 as [archivedAt] to restore.
     *
     * [changedAt] is written to archiveUpdatedAt so sync can resolve the flag on its own
     * clock, independently of edits to the rest of the record. Deliberately does NOT touch
     * updatedAt: archiving is not an edit to the design's contents, and bumping it would let
     * an archive action win a merge against a genuine price change made elsewhere.
     */
    @Query("UPDATE designs SET archivedAt = :archivedAt, archiveUpdatedAt = :changedAt WHERE id = :id")
    suspend fun setArchived(id: String, archivedAt: Long, changedAt: Long)

    @Query("DELETE FROM designs WHERE id = :id")
    suspend fun deleteDesign(id: String)

    @Transaction
    suspend fun deleteDesignAndInventories(id: String) {
        deleteInventoriesForDesign(id)
        deleteDesign(id)
    }

    // #region The bin

    @Query("SELECT * FROM bin_entries")
    fun binEntriesFlow(): Flow<List<BinEntryEntity>>

    @Query("SELECT * FROM bin_entries")
    suspend fun binEntriesOnce(): List<BinEntryEntity>

    @Query("SELECT * FROM bin_entries WHERE id = :id")
    suspend fun binEntryById(id: String): BinEntryEntity?

    @Upsert
    suspend fun upsertBinEntries(entries: List<BinEntryEntity>)

    @Query("DELETE FROM bin_entries")
    suspend fun deleteAllBinEntries()

    @Query("SELECT COUNT(*) FROM bin_entries WHERE type = 'design' AND itemId = :designId AND binnedAt > 0 AND purgedAt = 0")
    suspend fun binnedCount(designId: String): Int

    suspend fun isBinned(designId: String): Boolean = binnedCount(designId) > 0

    /** The design, unless it is gone or in the bin. */
    suspend fun liveDesignById(id: String): DesignWithInventories? = if (isBinned(id)) null else getDesignById(id)

    private suspend fun binEntry(id: String, type: String, itemId: String, payload: String, now: Long, parentId: String = "") {
        upsertBinEntries(listOf(Bin.moveIn(binEntryById(id)?.toDomain(), id, type, itemId, now, parentId, payload).toEntity()))
    }

    /** The row, its stock, batches and history all stay; only the entry says it is binned. */
    @Transaction
    suspend fun moveDesignToBin(designId: String, now: Long): Boolean {
        if (liveDesignById(designId) == null) return false
        binEntry(Bin.itemEntryId(designId), BinType.DESIGN, designId, "", now)
        return true
    }

    @Transaction
    suspend fun restoreDesignFromBin(designId: String, now: Long): Boolean {
        val entry = binEntryById(Bin.itemEntryId(designId))?.toDomain() ?: return false
        if (!entry.isBinned || getDesignById(designId) == null) return false
        upsertBinEntries(listOf(Bin.restore(entry, now).toEntity()))
        deleteDeletedDesignTombstone(designId)
        // Later than any delete still waiting to be sent, so older apps bring it back too.
        touchDesign(designId, now)
        return true
    }

    /**
     * Bring a removed item back, on this phone. Null on success, else why not, with nothing
     * changed. Designs have [restoreDesignFromBin]; in a company, orders and sizes move stock
     * and go through the server instead.
     *
     * [overwrite] lets a removed attribute value replace one typed since.
     */
    @Transaction
    suspend fun restoreFromBin(entryId: String, byName: String?, now: Long, overwrite: Boolean = false): String? {
        val entry = binEntryById(entryId)?.toDomain()?.takeIf { it.isBinned } ?: return BinRestore.GONE
        val refusal = when (entry.type) {
            BinType.ORDER -> restoreOrder(entry, now)

            BinType.KARIGAR -> restoreKarigar(entry, now)

            BinType.ACTIVITY -> restoreActivity(entry, now)

            BinType.PHOTO, BinType.SIZE, BinType.ATTRIBUTE -> restorePart(entry, byName, now, overwrite)

            // Its place is the settings list; only the entry is here.
            BinType.HOUSE_SIZE -> null

            else -> "Update the app to restore this"
        }
        // Read again: restoring an activity notes on its entry who is still waiting for it.
        if (refusal == null) upsertBinEntries(listOf(Bin.restore(binEntryById(entryId)?.toDomain() ?: entry, now).toEntity()))
        return refusal
    }

    private suspend fun restoreOrder(entry: BinEntry, now: Long): String? {
        val order = runCatching { Json.decodeFromString(Order.serializer(), entry.payload) }.getOrNull()
            ?: return "The details of this order are not on this phone"
        val designs = order.lines.map { it.designId }.distinct().associateWith { id ->
            getDesignById(id)?.let { row -> StockedDesign(row.design.name, isBinned(id), row.inventories.associate { it.size to it.stock }) }
        }
        BinRestore.orderRefusal(order.lines, designs)?.let { return it }
        placeOrder(order.copy(updatedAt = now).toEntity())
        return null
    }

    private suspend fun restoreKarigar(entry: BinEntry, now: Long): String? {
        val karigar = runCatching { Json.decodeFromString(Karigar.serializer(), entry.payload) }.getOrNull()
            ?: return "The details of this karigar are not on this phone"
        if (karigarsOnce().any { it.id != karigar.id && it.toDomain().key == karigar.key }) return "${karigar.name} is already on the list"
        val listed = activitiesOnce().map { it.name }.toSet()
        val activities = karigar.activities.filter { it in listed }.toMutableList()
        // Removed while they were on it: the activity's own entry has to remember them.
        for (name in karigar.activities.filterNot { it in listed }) {
            val removed = binEntryById(Bin.activityEntryId(name))?.toDomain()?.takeIf { it.isBinned } ?: continue
            val payload = Bin.payloadOf(removed)
            val ids = (Bin.ids(payload, "karigarIds") + karigar.id).distinct()
            upsertActivityEntry(removed, Bin.activityPayload(removed.itemId, ids, Bin.ids(payload, "waiting")), now)
        }
        // And what was restored while they were still in the bin.
        for (restored in binEntriesOnce().map { it.toDomain() }) {
            if (restored.type != BinType.ACTIVITY || restored.isBinned || restored.itemId !in listed) continue
            val payload = Bin.payloadOf(restored)
            val waiting = Bin.ids(payload, "waiting")
            if (karigar.id !in waiting) continue
            if (restored.itemId !in activities) activities += restored.itemId
            upsertActivityEntry(restored, Bin.activityPayload(restored.itemId, Bin.ids(payload, "karigarIds"), waiting - karigar.id), now)
        }
        upsertKarigar(karigar.copy(activities = activities, updatedAt = now).toEntity())
        clearDeletedKarigar(karigar.id)
        return null
    }

    private suspend fun upsertActivityEntry(entry: BinEntry, payload: JsonObject, now: Long) {
        upsertBinEntries(listOf(entry.copy(payload = payload.toString(), updatedAt = now).toEntity()))
    }

    /** If the same name was added again since, its old karigars go on that one. */
    private suspend fun restoreActivity(entry: BinEntry, now: Long): String? {
        val again = activitiesOnce().firstOrNull { it.name.equals(entry.itemId, ignoreCase = true) }
        val name = again?.name ?: entry.itemId
        if (again == null) {
            upsertActivity(ActivityEntity(name, now))
            clearDeletedActivity(name)
        }
        val payload = Bin.payloadOf(entry)
        val did = Bin.ids(payload, "karigarIds")
        val listed = karigarsOnce()
        listed.filter { it.id in did && name !in it.activities }
            .forEach { upsertKarigar(it.copy(activities = it.activities + name, updatedAt = now)) }
        val waiting = (Bin.ids(payload, "waiting") + did).distinct() - listed.map { it.id }.toSet()
        upsertActivityEntry(entry, Bin.activityPayload(entry.itemId, did, waiting), now)
        return null
    }

    /**
     * Undo of a restored photo, attribute value or house size entry: it goes back in the bin.
     * [typed] is the value the restore replaced, which goes back on the design.
     */
    @Transaction
    suspend fun removeRestoredPart(entry: BinEntry, typed: String?, byName: String?, now: Long) {
        val payload = Bin.payloadOf(entry)
        when (entry.type) {
            BinType.PHOTO -> changeDesign(entry.parentId, byName) { design ->
                val kept = design.photos.filterNot {
                    Bin.photoKey(it) == entry.itemId || (it.localPath != null && it.localPath == Bin.text(payload, "localPath"))
                }
                design.withPhotos(kept, now).copy(updatedAt = now)
            }

            BinType.ATTRIBUTE -> {
                changeDesign(entry.parentId, byName) {
                    val fields = if (typed == null) it.customFields - entry.itemId else it.customFields + (entry.itemId to typed)
                    it.copy(customFields = fields, updatedAt = now)
                } ?: return
                // Putting the typed value back removes nothing, so the entry is reopened here.
                if (typed != null) binEntry(entry.id, entry.type, entry.itemId, entry.payload, now, entry.parentId)
            }
        }
    }

    private suspend fun restorePart(entry: BinEntry, byName: String?, now: Long, overwrite: Boolean): String? {
        val id = entry.parentId
        if (isBinned(id)) return BinRestore.DESIGN_FIRST
        val design = getDesignById(id)?.toDomain() ?: return BinRestore.DESIGN_GONE
        val payload = Bin.payloadOf(entry)
        when (entry.type) {
            BinType.PHOTO -> {
                BinRestore.photoRefusal(design, entry)?.let { return it }
                changeDesign(id, byName) { BinRestore.withPhoto(it, entry, now) }
            }

            BinType.SIZE -> {
                if (design.sizeInventories.any { it.size == entry.itemId }) return BinRestore.sizeAddedAgain(entry.itemId)
                val size = SizeInventory(entry.itemId, Bin.number(payload, "stock").toInt(), Bin.number(payload, "price"))
                changeDesign(id, byName) { it.copy(sizeInventories = it.sizeInventories + size, updatedAt = now) }
            }

            else -> {
                val field = entry.itemId
                val value = Bin.text(payload, "value") ?: return BinRestore.GONE
                val current = design.customFields[field].orEmpty()
                if (current.isNotBlank() && current != value && !overwrite) return "$field already has a value"
                changeDesign(id, byName) { it.copy(customFields = it.customFields + (field to value), updatedAt = now) }
            }
        }
        return null
    }

    /** A size taken off the Sizes list. The list itself is a setting, changed by the caller. */
    @Transaction
    suspend fun binHouseSize(size: String, now: Long) {
        binEntry(Bin.houseSizeEntryId(size), BinType.HOUSE_SIZE, size, "", now)
    }

    /** Photos, sizes and attribute values that a save takes off a design. */
    suspend fun binRemovedParts(before: Design, after: Design, now: Long) {
        val existing = binEntriesOnce().map { it.toDomain() }.associateBy { it.id }
        upsertBinEntries(Bin.removedParts(before, after, now, existing).map(BinEntry::toEntity))
    }

    // #endregion

    // --- Orders ---
    //
    // Placing and cancelling both move stock, so both are @Transaction: the order record and
    // the stock it accounts for either land together or not at all. A crash between the two
    // would otherwise leave pieces missing from the catalogue with nothing to say where they
    // went, or an order for pieces that were never taken out.

    @Query("SELECT * FROM orders ORDER BY createdAt DESC")
    fun getAllOrdersFlow(): Flow<List<OrderEntity>>

    @Query("SELECT * FROM orders")
    suspend fun getAllOrdersOnce(): List<OrderEntity>

    @Query("SELECT * FROM orders WHERE id = :id")
    suspend fun getOrderById(id: String): OrderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrder(order: OrderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrders(orders: List<OrderEntity>)

    @Query("DELETE FROM orders WHERE id = :id")
    suspend fun deleteOrder(id: String)

    @Query("DELETE FROM orders")
    suspend fun deleteAllOrders()

    @Query("SELECT * FROM deleted_orders")
    fun getAllDeletedOrdersFlow(): Flow<List<DeletedOrderEntity>>

    @Query("SELECT * FROM deleted_orders")
    suspend fun getAllDeletedOrdersOnce(): List<DeletedOrderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedOrder(deleted: DeletedOrderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedOrders(deletedList: List<DeletedOrderEntity>)

    @Query("DELETE FROM deleted_orders")
    suspend fun deleteAllDeletedOrders()

    @Query("DELETE FROM deleted_orders WHERE orderId = :orderId")
    suspend fun deleteDeletedOrderTombstone(orderId: String)

    /**
     * Take stock out. Returns the number of rows changed, so 0 means "not enough left".
     *
     * `stock >= :qty` in the WHERE clause rather than a read, a check in Kotlin and a write:
     * the check and the deduction are then a single statement the database evaluates, and two
     * orders for the last piece cannot both pass the check before either writes.
     */
    @Query(
        "UPDATE size_inventories SET stock = stock - :qty " +
            "WHERE designId = :designId AND size = :size AND stock >= :qty"
    )
    suspend fun decrementStock(designId: String, size: String, qty: Int): Int

    /** Put stock back when an order is cancelled. No ceiling: the pieces are returning. */
    @Query(
        "UPDATE size_inventories SET stock = stock + :qty WHERE designId = :designId AND size = :size"
    )
    suspend fun incrementStock(designId: String, size: String, qty: Int): Int

    /**
     * Bump a design's updatedAt after its stock moved.
     *
     * Not cosmetic. Sync resolves designs by last-write-wins on updatedAt, so a deduction
     * that left the timestamp alone would lose to any older copy in the backup and quietly
     * restore the stock it just took out.
     */
    @Query("UPDATE designs SET updatedAt = :now WHERE id = :id")
    suspend fun touchDesign(id: String, now: Long)

    /**
     * Rewrite only a design's karigar names.
     *
     * Deliberately one column rather than re-inserting the whole row: linking names to the
     * Hub runs over every design at once, and a full upsert would carry whatever this
     * device happens to hold for the photo pointer, the archive flag and the rest into a
     * write whose only purpose is a spelling.
     */
    @Query("UPDATE designs SET karigars = :karigars, updatedAt = :now WHERE id = :id")
    suspend fun setDesignKarigars(id: String, karigars: List<String>, now: Long)

    /**
     * Rewrite only a design's customFields column.
     *
     * Deliberately one column rather than re-inserting the whole row, for the same reason
     * [setDesignKarigars] is: tidying drifted attribute spellings across the catalogue must
     * not clobber an in-flight photo pointer or archive update.
     */
    @Query("UPDATE designs SET customFields = :customFields, updatedAt = :now WHERE id = :id")
    suspend fun setDesignCustomFields(id: String, customFields: Map<String, String>, now: Long)

    @Transaction
    suspend fun unifyAttributeValue(
        field: String,
        fromValues: Set<String>,
        toValue: String,
        now: Long
    ): Int {
        val target = toValue.trim()
        if (field.isBlank() || target.isEmpty() || fromValues.isEmpty()) return 0
        val candidates = fromValues.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (candidates.isEmpty()) return 0
        var updated = 0
        for (row in getAllDesignsOnce()) {
            if (row.design.archivedAt > 0L || isBinned(row.design.id)) continue
            val raw = row.design.customFields[field] ?: continue
            if (raw.trim() in candidates && raw != target) {
                val nextFields = row.design.customFields.toMutableMap().apply {
                    put(field, target)
                }
                setDesignCustomFields(row.design.id, nextFields, now)
                updated++
            }
        }
        return updated
    }

    // #region Batches - the ledger beside the stock column

    @Query("SELECT * FROM batches WHERE designId = :designId AND size = :size ORDER BY number")
    suspend fun batchesFor(designId: String, size: String): List<BatchEntity>

    // #region Design history
    @Query("SELECT * FROM design_history ORDER BY at DESC")
    fun designHistoryFlow(): Flow<List<DesignChangeEntity>>

    @Query("SELECT * FROM design_history")
    suspend fun designHistoryOnce(): List<DesignChangeEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDesignChanges(rows: List<DesignChangeEntity>)

    @Query("DELETE FROM design_history")
    suspend fun deleteAllDesignChanges()
    // #endregion

    @Query("SELECT * FROM batches ORDER BY designId, size, number")
    suspend fun allBatchesOnce(): List<BatchEntity>

    @Query("SELECT * FROM batches ORDER BY designId, size, number")
    fun allBatchesFlow(): Flow<List<BatchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBatch(batch: BatchEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBatches(batches: List<BatchEntity>)

    @Query("UPDATE batches SET remaining = remaining - :qty, updatedAt = :now WHERE id = :id")
    suspend fun takeFromBatch(id: String, qty: Int, now: Long)

    @Query("UPDATE batches SET remaining = remaining + :qty, updatedAt = :now WHERE id = :id")
    suspend fun returnToBatch(id: String, qty: Int, now: Long)

    @Query("UPDATE batches SET remaining = 0, updatedAt = :now WHERE designId = :designId AND size = :size")
    suspend fun emptyBatchesForSize(designId: String, size: String, now: Long)

    @Query("UPDATE batches SET remaining = 0, updatedAt = :now WHERE designId = :designId")
    suspend fun emptyBatchesForDesign(designId: String, now: Long)

    @Query("UPDATE size_inventories SET stock = 0 WHERE designId = :designId AND size = :size")
    suspend fun zeroStockForSize(designId: String, size: String)

    @Query("UPDATE size_inventories SET stock = 0 WHERE designId = :designId")
    suspend fun zeroStockForDesign(designId: String)

    @Query("UPDATE size_inventories SET stock = stock + :qty WHERE designId = :designId AND size = :size")
    suspend fun addStock(designId: String, size: String, qty: Int)

    /**
     * Move pieces out of the ledger to match a deduction already made on the stock column.
     *
     * Separate from [decrementStock] rather than folded into it, because the two are not
     * always both needed: a design that predates batches has stock and no ledger, and must
     * keep selling. An empty ledger therefore means "unbatched" and is left alone rather
     * than being treated as "nothing left" - which would refuse every order on every design
     * that existed before the batch feature.
     */
    @Transaction
    suspend fun takeFromLedger(designId: String, size: String, qty: Int, now: Long) {
        val ledger = batchesFor(designId, size)
        if (ledger.isEmpty()) return
        val moves = allocateOldestFirst(ledger.map { it.toDomain() }, qty)
        for (move in moves) takeFromBatch(move.batchId, move.quantity, now)
    }

    /**
     * One piece out of, or back into, a size - the catalogue's quick -1 / +1. Kept in step
     * with the batch ledger the way orders are (out oldest-first, back newest-first), and
     * stamps the design so a sync cannot bring the old count back. False if it would go
     * below zero.
     */
    @Transaction
    suspend fun nudgeStock(designId: String, size: String, delta: Int, now: Long): Boolean {
        if (isBinned(designId)) return false
        if (delta < 0) {
            if (decrementStock(designId, size, -delta) == 0) return false
            takeFromLedger(designId, size, -delta, now)
        } else if (delta > 0) {
            addStock(designId, size, delta)
            returnToLedger(designId, size, delta, now)
        }
        touchDesign(designId, now)
        return true
    }

    /** The mirror of [takeFromLedger], for a cancellation or a reduced order. */
    @Transaction
    suspend fun returnToLedger(designId: String, size: String, qty: Int, now: Long) {
        val ledger = batchesFor(designId, size)
        if (ledger.isEmpty()) return
        val moves = returnNewestFirst(ledger.map { it.toDomain() }, qty)
        for (move in moves) returnToBatch(move.batchId, move.quantity, now)
    }

    /**
     * Add a batch and put its pieces into stock, in one transaction.
     *
     * The number is the caller's: [nextBatchNumber] suggests one, and the owner may type
     * over it. Both halves move together so the ledger cannot describe pieces the stock
     * column does not have.
     */
    @Transaction
    suspend fun addBatch(batch: BatchEntity) {
        insertBatch(batch)
        addStock(batch.designId, batch.size, batch.remaining)
        touchDesign(batch.designId, batch.updatedAt)
    }

    /** Suggests the next number for a size, so the UI and the DAO agree on one rule. */
    suspend fun suggestBatchNumber(designId: String, size: String): Int = nextBatchNumber(batchesFor(designId, size).map { it.toDomain() })

    /**
     * Reset one size to zero, keeping everything else about it.
     *
     * The price stays on the size, the karigars and details stay on the design, and every
     * batch keeps its row and its quantity - only `remaining` goes to 0. What was made is
     * history; what is left is a number.
     */
    @Transaction
    suspend fun resetSizeStock(designId: String, size: String, now: Long) {
        zeroStockForSize(designId, size)
        emptyBatchesForSize(designId, size, now)
        touchDesign(designId, now)
    }

    /** The same, for every size of a design at once. */
    @Transaction
    suspend fun resetDesignStock(designId: String, now: Long) {
        zeroStockForDesign(designId)
        emptyBatchesForDesign(designId, now)
        touchDesign(designId, now)
    }

    // #endregion

    /**
     * Record an order and take its pieces out of stock.
     *
     * Throws if any line asks for more than is left, which rolls the whole transaction back -
     * a partly-filled order is not a thing this app should be able to produce.
     */
    @Transaction
    suspend fun placeOrder(order: OrderEntity) {
        for (line in order.lines) {
            require(!isBinned(line.designId)) { "A design in this order is in the bin" }
            val changed = decrementStock(line.designId, line.size, line.quantity)
            require(changed == 1) {
                "Not enough stock left for size ${com.sc.biap.util.SizeUtils.label(line.size)}"
            }
            takeFromLedger(line.designId, line.size, line.quantity, order.createdAt)
            touchDesign(line.designId, order.createdAt)
        }
        insertOrder(order)
        deleteDeletedOrderTombstone(order.id)
    }

    /**
     * Change what is on an order, moving only the DIFFERENCE in and out of stock.
     *
     * NOT cancel-then-replace. That would return every piece and take them all out again,
     * and a failure between the two halves would leave the stock quietly restored with the
     * order still listed - pieces that read as available on the shelf but are already packed.
     * Here the two directions happen inside one transaction, so either the whole edit lands
     * or nothing moves at all.
     *
     * Quantities are summed per design-and-size before comparing, so an order that somehow
     * carries the same size on two lines is still counted once.
     *
     * Throws if any size is asked for more than is left, which rolls the whole edit back.
     * `createdAt` is deliberately carried over: editing an order does not make it a new one.
     */
    @Transaction
    suspend fun editOrder(orderId: String, newLines: List<OrderLine>, now: Long) {
        val existing = getOrderById(orderId)
            ?: throw IllegalArgumentException("That order no longer exists")

        for ((key, delta) in stockDeltas(existing.lines, newLines)) {
            val (designId, size) = key
            if (delta > 0) {
                require(!isBinned(designId)) { "A design in this order is in the bin. Its quantity can only go down" }
                val changed = decrementStock(designId, size, delta)
                require(changed == 1) { "Not enough stock left for size ${com.sc.biap.util.SizeUtils.label(size)}" }
                takeFromLedger(designId, size, delta, now)
            } else {
                incrementStock(designId, size, -delta)
                returnToLedger(designId, size, -delta, now)
            }
            touchDesign(designId, now)
        }

        insertOrder(existing.copy(lines = newLines, updatedAt = now))
        deleteDeletedOrderTombstone(orderId)
    }

    /** Cancel an order: the pieces go back into stock and a tombstone stops it returning. */
    @Transaction
    suspend fun cancelOrder(id: String, deletedAt: Long) {
        val order = getOrderById(id) ?: return
        for (line in order.lines) {
            incrementStock(line.designId, line.size, line.quantity)
            returnToLedger(line.designId, line.size, line.quantity, deletedAt)
            touchDesign(line.designId, deletedAt)
        }
        deleteOrder(id)
        insertDeletedOrder(DeletedOrderEntity(id, deletedAt))
        binEntry(Bin.itemEntryId(id), BinType.ORDER, id, Json.encodeToString(Order.serializer(), order.toDomain()), deletedAt)
    }

    // #region Business Hub - karigars and the activities they do

    @Query("SELECT * FROM karigars ORDER BY name COLLATE NOCASE")
    fun karigarsFlow(): Flow<List<KarigarEntity>>

    @Query("SELECT * FROM karigars ORDER BY name COLLATE NOCASE")
    suspend fun karigarsOnce(): List<KarigarEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertKarigar(karigar: KarigarEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertKarigars(karigars: List<KarigarEntity>)

    @Query("DELETE FROM karigars WHERE id = :id")
    suspend fun deleteKarigarRow(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedKarigar(row: DeletedKarigarEntity)

    @Query("SELECT * FROM deleted_karigars")
    suspend fun deletedKarigarsOnce(): List<DeletedKarigarEntity>

    @Query("DELETE FROM deleted_karigars WHERE karigarId = :id")
    suspend fun clearDeletedKarigar(id: String)

    /** Removing a karigar leaves a tombstone, or the next sync brings them straight back. */
    @Transaction
    suspend fun deleteKarigar(id: String, now: Long) {
        karigarsOnce().firstOrNull { it.id == id }?.let {
            binEntry(Bin.itemEntryId(id), BinType.KARIGAR, id, Json.encodeToString(Karigar.serializer(), it.toDomain()), now)
        }
        deleteKarigarRow(id)
        insertDeletedKarigar(DeletedKarigarEntity(id, now))
    }

    @Query("SELECT * FROM activities ORDER BY name COLLATE NOCASE")
    fun activitiesFlow(): Flow<List<ActivityEntity>>

    @Query("SELECT * FROM activities")
    suspend fun activitiesOnce(): List<ActivityEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertActivity(activity: ActivityEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertActivities(activities: List<ActivityEntity>)

    @Query("DELETE FROM activities WHERE name = :name")
    suspend fun deleteActivityRow(name: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedActivity(row: DeletedActivityEntity)

    @Query("SELECT * FROM deleted_activities")
    suspend fun deletedActivitiesOnce(): List<DeletedActivityEntity>

    @Query("DELETE FROM deleted_activities WHERE name = :name")
    suspend fun clearDeletedActivity(name: String)

    @Transaction
    suspend fun deleteActivity(name: String, now: Long) {
        // Taken off everyone who was doing it. Left behind, they keep an assignment to
        // something that no longer exists and the auto-assignment keeps firing on it.
        val doing = karigarsOnce().filter { name in it.activities }
        doing.forEach { upsertKarigar(it.copy(activities = it.activities - name, updatedAt = now)) }
        val id = Bin.activityEntryId(name)
        val owed = Bin.activityOwed(binEntryById(id)?.toDomain())
        binEntry(id, BinType.ACTIVITY, name, Bin.activityPayload(name, (doing.map { it.id } + owed).distinct()).toString(), now)
        deleteActivityRow(name)
        insertDeletedActivity(DeletedActivityEntity(name, now))
    }

    // #endregion

    // Global custom fields
    // --- Profile (exactly one row; see UserProfileEntity) ---

    @Query("SELECT * FROM user_profile WHERE id = :id")
    fun getProfileFlow(id: Int = UserProfileEntity.SINGLETON_ID): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profile WHERE id = :id")
    suspend fun getProfileOnce(id: Int = UserProfileEntity.SINGLETON_ID): UserProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: UserProfileEntity)

    @Query("SELECT * FROM global_custom_fields")
    fun getAllGlobalCustomFieldsFlow(): Flow<List<GlobalCustomFieldEntity>>

    @Query("SELECT * FROM global_custom_fields")
    suspend fun getAllGlobalCustomFields(): List<GlobalCustomFieldEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGlobalCustomFields(fields: List<GlobalCustomFieldEntity>)

    @Query("DELETE FROM global_custom_fields WHERE field = :field")
    suspend fun deleteGlobalCustomField(field: String)

    // Deleted designs (tombstones)
    @Query("SELECT * FROM deleted_designs")
    fun getAllDeletedDesignsFlow(): Flow<List<DeletedDesignEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedDesign(deleted: DeletedDesignEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedDesigns(deletedList: List<DeletedDesignEntity>)

    // Deleted custom fields (tombstones)
    @Query("SELECT * FROM deleted_custom_fields")
    fun getAllDeletedCustomFieldsFlow(): Flow<List<DeletedCustomFieldEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedCustomField(deleted: DeletedCustomFieldEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedCustomFields(deletedList: List<DeletedCustomFieldEntity>)

    @Query("DELETE FROM deleted_custom_fields WHERE field = :field")
    suspend fun deleteDeletedCustomFieldTombstone(field: String)

    @Query("DELETE FROM designs")
    suspend fun deleteAllDesigns()

    @Query("DELETE FROM size_inventories")
    suspend fun deleteAllInventories()

    @Query("DELETE FROM batches")
    suspend fun deleteAllBatches()

    @Query("DELETE FROM karigars")
    suspend fun deleteAllKarigars()

    @Query("DELETE FROM deleted_karigars")
    suspend fun deleteAllDeletedKarigars()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedKarigars(deleted: List<DeletedKarigarEntity>)

    @Query("DELETE FROM activities")
    suspend fun deleteAllActivities()

    @Query("DELETE FROM deleted_activities")
    suspend fun deleteAllDeletedActivities()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedActivities(deleted: List<DeletedActivityEntity>)

    @Query("DELETE FROM job_work")
    suspend fun deleteAllJobWork()

    @Query("DELETE FROM deleted_job_work")
    suspend fun deleteAllDeletedJobWork()

    @Query("DELETE FROM global_custom_fields")
    suspend fun deleteAllGlobalCustomFields()

    @Query("DELETE FROM deleted_designs")
    suspend fun deleteAllDeletedDesigns()

    @Query("DELETE FROM deleted_custom_fields")
    suspend fun deleteAllDeletedCustomFields()

    @Transaction
    suspend fun importData(data: BusinessIntelligenceData) {
        deleteAllBatches()
        deleteAllInventories()
        deleteAllDesigns()
        deleteAllGlobalCustomFields()
        deleteAllDeletedDesigns()
        deleteAllDeletedCustomFields()
        deleteAllOrders()
        deleteAllDeletedOrders()
        deleteAllKarigars()
        deleteAllDeletedKarigars()
        deleteAllActivities()
        deleteAllDeletedActivities()
        deleteAllJobWork()
        deleteAllDeletedJobWork()
        deleteAllDesignChanges()
        deleteAllBinEntries()
        upsertBinEntries(data.bin.map { it.toEntity() })

        // Orders arrive already merged, and the stock they account for arrived with the
        // designs. Deliberately NOT routed through placeOrder: that would deduct the same
        // pieces a second time, on every device, on every sync.
        insertOrders(data.orders.map { it.toEntity() })
        insertDeletedOrders(data.deletedOrders.map { DeletedOrderEntity(it.key, it.value) })

        // Insert designs and their inventories BEFORE batches: deleteAllDesigns() cascades to
        // batches via foreign key, so designs must exist before batches are re-inserted.
        val designs = data.designs + data.binned
        for (design in designs) {
            insertDesign(design.toEntity())
            insertInventories(design.sizeInventories.map { it.toEntity(design.id) })
        }

        val designIds = designs.asSequence().map { it.id }.toSet()
        insertBatches(data.batches.filter { it.designId in designIds }.map { it.toEntity() })
        insertDesignChanges(data.designHistory.filter { it.designId in designIds }.map { it.toEntity() })

        upsertKarigars(data.karigars.map { it.toEntity() })
        insertDeletedKarigars(data.deletedKarigars.map { DeletedKarigarEntity(it.key, it.value) })
        upsertActivities(data.activities.map { ActivityEntity(it.key, it.value) })
        insertDeletedActivities(data.deletedActivities.map { DeletedActivityEntity(it.key, it.value) })
        insertJobWorks(data.jobWork.map { it.toEntity() })
        insertDeletedJobWorks(data.deletedJobWork.map { DeletedJobWorkEntity(it.key, it.value) })

        // The profile is upserted, never cleared first: a payload from an older build
        // carries null here, and that must leave the existing details alone rather than
        // wiping them.
        data.profile?.let { upsertProfile(it.toEntity()) }

        // Insert globals
        val globalEntities = data.globalCustomFields.map { field ->
            val timestamp = data.globalCustomFieldsMetadata[field] ?: System.currentTimeMillis()
            GlobalCustomFieldEntity(field, timestamp)
        }
        insertGlobalCustomFields(globalEntities)

        // Insert tombstones
        val deletedEntities = data.deletedDesigns.entries.map { entry ->
            DeletedDesignEntity(entry.key, entry.value)
        }
        insertDeletedDesigns(deletedEntities)

        // Insert deleted custom fields tombstones
        val deletedFieldEntities = data.deletedCustomFields.entries.map { entry ->
            DeletedCustomFieldEntity(entry.key, entry.value)
        }
        insertDeletedCustomFields(deletedFieldEntities)
    }

    @Query("DELETE FROM deleted_designs WHERE designId = :designId")
    suspend fun deleteDeletedDesignTombstone(designId: String)

    @Query("SELECT imagePath FROM designs WHERE imagePath IS NOT NULL")
    suspend fun getAllImagePaths(): List<String>

    @Transaction
    @Query("SELECT * FROM designs")
    suspend fun getAllDesignsOnce(): List<DesignWithInventories>

    @Query("SELECT * FROM deleted_designs")
    suspend fun getAllDeletedDesignsOnce(): List<DeletedDesignEntity>

    @Query("SELECT * FROM deleted_custom_fields")
    suspend fun getAllDeletedCustomFieldsOnce(): List<DeletedCustomFieldEntity>
    // #region Job work (v10): goods out with karigars

    @Query("SELECT * FROM job_work ORDER BY sentAt DESC")
    fun allJobWorkFlow(): Flow<List<JobWorkEntity>>

    @Query("SELECT * FROM job_work ORDER BY sentAt DESC")
    suspend fun allJobWorkOnce(): List<JobWorkEntity>

    @Query("SELECT * FROM job_work WHERE id = :id")
    suspend fun jobWorkById(id: String): JobWorkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJobWork(job: JobWorkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJobWorks(jobs: List<JobWorkEntity>)

    @Query("DELETE FROM job_work WHERE id = :id")
    suspend fun deleteJobWork(id: String)

    /**
     * Move only the JobWork photo/voice pointer without bumping `updatedAt`.
     *
     * SyncMerger coalesces `photoRef`/`voiceRef` across copies, so leaving `updatedAt` untouched
     * prevents a delayed background upload from overwriting newer status edits or resurrecting
     * a deleted job.
     */
    @Query("UPDATE job_work SET photoRef = :key WHERE id = :id")
    suspend fun updateJobPhotoRef(id: String, key: String)

    @Query("UPDATE job_work SET voiceRef = :key WHERE id = :id")
    suspend fun updateJobVoiceRef(id: String, key: String)

    @Query("SELECT photoPath FROM job_work WHERE photoPath IS NOT NULL")
    suspend fun getAllJobWorkImagePaths(): List<String>

    @Query("SELECT * FROM deleted_job_work")
    fun deletedJobWorkFlow(): Flow<List<DeletedJobWorkEntity>>

    @Query("SELECT * FROM deleted_job_work")
    suspend fun deletedJobWorkOnce(): List<DeletedJobWorkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedJobWork(deleted: DeletedJobWorkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedJobWorks(deleted: List<DeletedJobWorkEntity>)

    /**
     * Write the work, and move the shelf only if this kind of work actually moves it.
     *
     * Commissioning new pieces takes nothing: they do not exist yet, so there is nothing to
     * hand over. Only an alteration or outwork gives real pieces away.
     *
     * BOTH HALVES OF THE SHELF MOVE. The stock column and the batch ledger are separate - a
     * design from before batches has stock and no ledger - so reducing one without the other
     * leaves the two disagreeing about the same pieces. The first version of this moved only
     * the ledger, which meant sending pieces out never reduced stock at all.
     */
    @Transaction
    suspend fun sendOutWork(job: JobWorkEntity, now: Long, takeFromStock: Boolean) {
        require(!takeFromStock || !isBinned(job.designId)) { "That design is in the bin" }
        insertJobWork(job)
        if (takeFromStock && job.size.isNotBlank() && job.designId.isNotBlank()) {
            decrementStock(job.designId, job.size, job.sentQuantity)
            takeFromLedger(job.designId, job.size, job.sentQuantity, now)
            touchDesign(job.designId, now)
        }
    }

    /**
     * Pieces coming back to a shelf they left.
     *
     * For an alteration or outwork only. The pieces are returning to the batch they came
     * from, so the ledger takes them back rather than gaining a new entry.
     */
    @Transaction
    suspend fun receiveReturnedWork(job: JobWorkEntity, quantity: Int, now: Long) {
        insertJobWork(job)
        if (job.size.isNotBlank() && job.designId.isNotBlank()) {
            incrementStock(job.designId, job.size, quantity)
            returnToLedger(job.designId, job.size, quantity, now)
            touchDesign(job.designId, now)
        }
    }

    /**
     * Pieces arriving from production, which have never been on the shelf before.
     *
     * These are NEW, so they become a batch of their own rather than returning to one. Doing
     * it the other way would inflate an old batch past the quantity it was made at, and the
     * batch history would stop describing anything that happened.
     */
    @Transaction
    suspend fun receiveProducedWork(job: JobWorkEntity, batch: BatchEntity, quantity: Int) {
        insertJobWork(job)
        addBatch(batch)
    }

    /** The price a size is sold at, so a produced batch records what it was worth. */
    @Query("SELECT price FROM size_inventories WHERE designId = :designId AND size = :size")
    suspend fun priceFor(designId: String, size: String): Long?

    /** Only the work still open, for deciding a lot's next batch number. */
    @Query("SELECT * FROM job_work WHERE lotId = :lotId")
    suspend fun jobWorkForLot(lotId: String): List<JobWorkEntity>
    // #endregion
}
