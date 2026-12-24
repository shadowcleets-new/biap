/**
 * @file BinRestoreOnline.kt
 * @description The restores that need the server. What moves stock (a cancelled order or a
 * removed size): one server
 * transaction checks the entry is still binned and makes every change, so two phones can
 * never both take the pieces out, and nothing is queued while offline. This phone moves no
 * stock itself; the result arrives through the ordinary sync.
 */
package com.sc.biap.data.company

// #region Imports
import android.content.Context
import android.util.Log
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import com.sc.biap.data.Batch
import com.sc.biap.data.Bin
import com.sc.biap.data.BinEntry
import com.sc.biap.data.BinRestore
import com.sc.biap.data.BinType
import com.sc.biap.data.Order
import com.sc.biap.data.OrderLine
import com.sc.biap.data.StockedDesign
import com.sc.biap.data.allocateOldestFirst
import com.sc.biap.util.isOnline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
// #endregion

object BinRestoreOnline {
    private const val TAG = "BinRestore"
    private const val SEND_WAIT_MS = 15_000L

    private val db get() = FirebaseFirestore.getInstance()
    private val json = Json { ignoreUnknownKeys = true }

    private class Company(val uid: String, val prefix: String, val caps: Caps) {
        fun doc(path: String): DocumentReference = db.document(CompanyRoot.path(path, prefix))
    }

    /** Null on success, else why not. */
    suspend fun restore(context: Context, entry: BinEntry): String? {
        if (!isOnline(context)) return "You are offline. Connect to the internet to restore this."
        val member = Membership.state.value as? MemberState.Member
        val prefix = CompanyRoot.prefix.value
        if (member == null || prefix == null || !member.isActive || !member.caps.editCatalogue) return "Your role cannot restore this"
        val company = Company(member.uid, prefix, member.caps)
        return try {
            // What this phone still has to send goes first, so the check sees it.
            CompanySync.syncNow()
            // The task's own result is null, so a value is returned to tell done from timed out.
            withTimeoutOrNull(SEND_WAIT_MS) {
                db.waitForPendingWrites().await()
                true
            } ?: return "This phone is still sending changes. Try again in a moment."
            val refusal = if (entry.type == BinType.ORDER) order(company, entry) else size(company, entry)
            CompanySync.kick()
            refusal
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "${entry.id} not restored: ${e.message}")
            "Could not restore it. Check the connection and try again."
        }
    }

    /**
     * Null when the server says [entry] has not been deleted for good, so this phone may
     * restore it itself. Else why not.
     */
    suspend fun stillThere(context: Context, entry: BinEntry): String? {
        val prefix = CompanyRoot.prefix.value ?: return null
        if (!isOnline(context)) return "You are offline. Connect to the internet to restore this."
        val failed = "Could not restore it. Check the connection and try again."
        return try {
            val ref = db.document(CompanyRoot.path(BinDocs.path(entry), prefix))
            val doc = withTimeoutOrNull(SEND_WAIT_MS) { ref.get(Source.SERVER).await() } ?: return failed
            if (doc.number("purgedAt") > 0L) BinRestore.GONE else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "${entry.id} not checked: ${e.message}")
            failed
        }
    }

    // #region Cancelled order

    private suspend fun order(c: Company, entry: BinEntry): String? {
        // A transaction cannot search, so the batches of these sizes are listed first and
        // each is read again inside it.
        val named = runCatching { json.decodeFromString(Order.serializer(), entry.payload).lines }.getOrDefault(emptyList())
        val batches = db.collection(CompanyRoot.path("batches", c.prefix))
        val ledger = named.map { it.designId }.distinct().flatMap { id ->
            batches.whereEqualTo("designId", id).get(Source.SERVER).await().documents.map { it.reference }
        }
        val refusal = db.runTransaction { tx ->
            val binned = tx.get(c.doc(BinDocs.path(entry)))
            if (!binned.isBinned()) return@runTransaction BinRestore.GONE
            val orderRef = c.doc("orders/${entry.itemId}")
            val lines = lines(tx.get(orderRef))
                ?: return@runTransaction "This order has not finished syncing. Try again in a moment."
            val designs = lines.map { it.designId }.distinct().associateWith { id ->
                val doc = tx.get(c.doc("designs/$id"))
                val designEntry = tx.get(c.doc("catalogue/${Bin.itemEntryId(id)}"))
                if (!doc.contains("name") || designEntry.number("purgedAt") > 0L) null else StockedDesign(doc.getString("name").orEmpty(), designEntry.isBinned(), stock(doc))
            }
            BinRestore.orderRefusal(lines, designs)?.let { return@runTransaction it }
            val rows = ledger.map { tx.get(it) }.filter { it.exists() }
            val now = System.currentTimeMillis()

            for ((designId, mine) in lines.groupBy { it.designId }) {
                val fields = mutableListOf<Pair<FieldPath, Any>>()
                for ((size, ofSize) in mine.groupBy { it.size }) {
                    val pieces = ofSize.sumOf { it.quantity }
                    fields += FieldPath.of("stock", size) to FieldValue.increment(-pieces.toLong())
                    val held = rows.filter { it.getString("designId") == designId && it.getString("size") == size }
                    for (move in allocateOldestFirst(held.map(::batch), pieces)) {
                        tx.update(
                            held.first { it.id == move.batchId }.reference,
                            "remaining",
                            FieldValue.increment(-move.quantity.toLong()),
                            "updatedAt",
                            now,
                            CompanyDocs.WRITER,
                            c.uid
                        )
                    }
                }
                val rest = fields.flatMap { listOf<Any>(it.first, it.second) }
                tx.update(
                    c.doc("designs/$designId"),
                    FieldPath.of("updatedAt"),
                    now,
                    *(rest + listOf(FieldPath.of(CompanyDocs.WRITER), c.uid)).toTypedArray()
                )
            }
            tx.update(orderRef, "deletedAt", FieldValue.delete(), "updatedAt", now, CompanyDocs.WRITER, c.uid)
            markRestored(tx, c, entry, now)
            ""
        }.await()
        return refusal.ifEmpty { null }
    }

    private fun lines(order: DocumentSnapshot): List<OrderLine>? = (order.get("lines") as? List<*>)?.mapNotNull { line ->
        val map = line as? Map<*, *> ?: return@mapNotNull null
        OrderLine(
            designId = map["designId"] as? String ?: return@mapNotNull null,
            size = map["size"] as? String ?: return@mapNotNull null,
            quantity = (map["quantity"] as? Number)?.toInt() ?: return@mapNotNull null,
            // Amounts live in orderPrices and are not needed to move stock.
            unitPrice = 0L
        )
    }

    private fun batch(row: DocumentSnapshot) = Batch(
        id = row.id,
        designId = row.getString("designId").orEmpty(),
        size = row.getString("size").orEmpty(),
        number = row.number("number").toInt(),
        quantity = row.number("quantity").toInt(),
        remaining = row.number("remaining").toInt(),
        price = 0L,
        createdAt = row.number("createdAt"),
        updatedAt = row.number("updatedAt")
    )
    // #endregion

    // #region Removed size

    private suspend fun size(c: Company, entry: BinEntry): String? {
        val refusal = db.runTransaction { tx ->
            val binned = tx.get(c.doc(BinDocs.path(entry)))
            if (!binned.isBinned()) return@runTransaction BinRestore.GONE
            val designRef = c.doc("designs/${entry.parentId}")
            val design = tx.get(designRef)
            val designEntry = tx.get(c.doc("catalogue/${Bin.itemEntryId(entry.parentId)}"))
            if (designEntry.isBinned()) return@runTransaction BinRestore.DESIGN_FIRST
            if (!design.contains("name") || designEntry.number("purgedAt") > 0L) return@runTransaction BinRestore.DESIGN_GONE
            val size = entry.itemId
            if ((design.get("sizes") as? List<*>)?.contains(size) == true) return@runTransaction BinRestore.sizeAddedAgain(size)
            val price = if (c.caps.seePrices) {
                tx.get(c.doc("designPrices/${entry.id}")).number("price").takeIf { it > 0L }
                    ?: Bin.number(Bin.payloadOf(entry), "price")
            } else {
                0L
            }
            val now = System.currentTimeMillis()

            // The company's own count if it still has one, sales since included. An older app
            // deletes it, and then the count saved with the entry goes back.
            val count = counts(design)[size]
                ?: ((binned.get("payload") as? Map<*, *>)?.get("stock") as? Number)?.toInt()
                ?: 0
            tx.update(
                designRef,
                FieldPath.of("sizes"),
                FieldValue.arrayUnion(size),
                FieldPath.of("stock", size),
                count.toLong(),
                FieldPath.of("updatedAt"),
                now,
                FieldPath.of(CompanyDocs.WRITER),
                c.uid
            )
            if (price > 0L) {
                tx.set(
                    c.doc("designPrices/${entry.parentId}"),
                    mapOf("prices" to mapOf(size to price), "updatedAt" to now, CompanyDocs.WRITER to c.uid),
                    SetOptions.merge()
                )
            }
            markRestored(tx, c, entry, now)
            ""
        }.await()
        return refusal.ifEmpty { null }
    }
    // #endregion

    // #region Helpers

    private fun markRestored(tx: Transaction, c: Company, entry: BinEntry, now: Long) {
        tx.update(c.doc(BinDocs.path(entry)), "binnedAt", 0L, "restoredAt", now, "updatedAt", now, CompanyDocs.WRITER, c.uid)
    }

    private fun DocumentSnapshot.number(field: String): Long = (get(field) as? Number)?.toLong() ?: 0L

    private fun DocumentSnapshot.isBinned() = number("binnedAt") > 0L && number("purgedAt") == 0L

    /** Every count in the record, a removed size's included. */
    private fun counts(design: DocumentSnapshot): Map<String, Int> = (design.get("stock") as? Map<*, *>).orEmpty()
        .entries.associate { it.key.toString() to ((it.value as? Number)?.toInt() ?: 0) }

    /** The stock of the sizes the design has now. */
    private fun stock(design: DocumentSnapshot): Map<String, Int> {
        val counts = counts(design)
        return (design.get("sizes") as? List<*>).orEmpty().map { it.toString() }.associateWith { counts[it] ?: 0 }
    }
    // #endregion
}
