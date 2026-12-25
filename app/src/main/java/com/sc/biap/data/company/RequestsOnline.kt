/**
 * @file RequestsOnline.kt
 * @description The supplier's decision on an order request. Accept is one server transaction,
 *   like restoring a cancelled order (BinRestoreOnline): it checks the request is still open and
 *   the stock is there, then takes the pieces, writes the order and marks the request. Two phones
 *   can never both take the stock, and nothing is queued while offline. The order's id is the
 *   request's id.
 */
package com.sc.biap.data.company

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.sc.biap.data.Batch
import com.sc.biap.data.Bin
import com.sc.biap.data.BinRestore
import com.sc.biap.data.BinType
import com.sc.biap.data.BusinessIntelligenceData
import com.sc.biap.data.OrderLine
import com.sc.biap.data.StockedDesign
import com.sc.biap.data.allocateOldestFirst
import com.sc.biap.util.isOnline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

object RequestsOnline {
    private const val TAG = "Requests"
    private const val SEND_WAIT_MS = 15_000L
    private const val DECIDED = "This request was withdrawn or already decided"

    private val db get() = FirebaseFirestore.getInstance()
    private val scope = CoroutineScope(Dispatchers.IO)

    /** Null on success, else why not. [lines] may ask for less than the request did. */
    suspend fun accept(context: Context, id: String, lines: List<RequestLine>): String? = // Its own scope: the sheet that asked closes as soon as the request changes.
        scope.async { acceptNow(context, id, lines) }.await()

    private suspend fun acceptNow(context: Context, id: String, lines: List<RequestLine>): String? = online(context) { uid, prefix, caps ->
        fun doc(path: String) = db.document(CompanyRoot.path(path, prefix))
        val wanted = lines.filter { it.quantity > 0 }
        // A transaction cannot search, so the batches are listed first and read again inside it.
        val batches = db.collection(CompanyRoot.path("batches", prefix))
        val ledger = wanted.map { it.designId }.distinct().flatMap { design ->
            batches.whereEqualTo("designId", design).get(Source.SERVER).await().documents.map { it.reference }
        }
        db.runTransaction { tx ->
            val requestRef = doc("requests/$id")
            val request = tx.get(requestRef)
            if (request.getString("status") != "SENT") return@runTransaction DECIDED
            val buyer = request.getString("buyerCid").orEmpty()
            val ids = wanted.map { it.designId }.distinct()
            val designs = ids.associateWith { design ->
                val d = tx.get(doc("designs/$design"))
                val entry = tx.get(doc("catalogue/${Bin.itemEntryId(design)}"))
                if (!d.contains("name") || entry.number("purgedAt") > 0L) {
                    null
                } else {
                    StockedDesign(d.getString("name").orEmpty(), entry.number("binnedAt") > 0L, stock(d))
                }
            }
            val orderLines = wanted.map { OrderLine(it.designId, it.size, it.quantity, 0L) }
            BinRestore.orderRefusal(orderLines, designs)?.let { return@runTransaction it }
            for (design in ids) {
                val shared = (tx.get(doc("shopCatalogue/$design")).get("visibleTo") as? List<*>)?.contains(buyer) == true
                if (!shared) return@runTransaction "${designs[design]?.name} is no longer shared with this shop"
            }
            val prices = if (caps.seePrices) ids.associateWith { tx.get(doc("designPrices/$it")).get("prices") as? Map<*, *> } else emptyMap()
            val rows = ledger.map { tx.get(it) }.filter { it.exists() }
            val now = System.currentTimeMillis()

            for ((design, mine) in wanted.groupBy { it.designId }) {
                val fields = mutableListOf<Any>()
                for ((size, ofSize) in mine.groupBy { it.size }) {
                    val pieces = ofSize.sumOf { it.quantity }
                    fields += FieldPath.of("stock", size)
                    fields += FieldValue.increment(-pieces.toLong())
                    val held = rows.filter { it.getString("designId") == design && it.getString("size") == size }
                    for (move in allocateOldestFirst(held.map(::batch), pieces)) {
                        tx.update(
                            held.first { it.id == move.batchId }.reference,
                            "remaining",
                            FieldValue.increment(-move.quantity.toLong()),
                            "updatedAt",
                            now,
                            CompanyDocs.WRITER,
                            uid
                        )
                    }
                }
                tx.update(doc("designs/$design"), FieldPath.of("updatedAt"), now, *(fields + listOf(FieldPath.of(CompanyDocs.WRITER), uid)).toTypedArray())
            }
            tx.set(
                doc("orders/$id"),
                mapOf(
                    "id" to id,
                    "createdAt" to now,
                    "updatedAt" to now,
                    "lines" to wanted.map { mapOf("designId" to it.designId, "size" to it.size, "quantity" to it.quantity) },
                    CompanyDocs.WRITER to uid
                )
            )
            val unit = wanted.map { (prices[it.designId]?.get(it.size) as? Number)?.toLong() ?: 0L }
            // As sync does: a record of nothing but zeros is one it never expects to find.
            if (caps.seePrices && unit.any { it > 0L }) {
                tx.set(doc("orderPrices/$id"), mapOf("unitPrices" to unit, "updatedAt" to now, CompanyDocs.WRITER to uid))
            }
            tx.update(
                requestRef,
                mapOf(
                    "status" to "ACCEPTED",
                    "confirmedLines" to wanted.map { mapOf("designId" to it.designId, "name" to designs[it.designId]?.name.orEmpty(), "size" to it.size, "quantity" to it.quantity) },
                    "decidedBy" to uid,
                    "decidedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            ""
        }.await().ifEmpty { null }.also { if (it == null) Requests.notify(id) }
    }

    /** Null on success, else why not. */
    suspend fun decline(context: Context, id: String): String? = scope.async { declineNow(context, id) }.await()

    private suspend fun declineNow(context: Context, id: String): String? = online(context) { uid, prefix, _ ->
        db.runTransaction { tx ->
            val ref = db.document(CompanyRoot.path("requests/$id", prefix))
            if (tx.get(ref).getString("status") != "SENT") return@runTransaction DECIDED
            tx.update(
                ref,
                mapOf("status" to "DECLINED", "decidedBy" to uid, "decidedAt" to FieldValue.serverTimestamp(), "updatedAt" to FieldValue.serverTimestamp())
            )
            ""
        }.await().ifEmpty { null }.also { if (it == null) Requests.notify(id) }
    }

    /**
     * A decided request follows its order: cancelled, restored or edited since. This phone only
     * notices that something may differ; a transaction then reads both records from the server,
     * so a phone that is behind cannot write old news back, and a second phone finds nothing to
     * do. Fails quietly offline and is tried again at the next change.
     */
    suspend fun keepInStep(requests: List<OrderRequest>, data: BusinessIntelligenceData) {
        val prefix = CompanyRoot.prefix.value ?: return
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val names = (data.designs + data.binned).associate { it.id to it.name }
        for (request in requests) {
            val order = data.orders.firstOrNull { it.id == request.id }
            val binned = data.bin.any { it.type == BinType.ORDER && it.isBinned && it.itemId == request.id }
            val differs = when (request.status) {
                "ACCEPTED" -> if (order == null) binned else counts(order.lines.map { Triple(it.designId, it.size, it.quantity) }) != counts(request)
                "CANCELLED" -> order != null
                else -> false
            }
            if (!differs) continue
            val changed = runCatching {
                db.runTransaction { tx ->
                    val ref = db.document(CompanyRoot.path("requests/${request.id}", prefix))
                    val status = tx.get(ref).getString("status")
                    val saved = tx.get(db.document(CompanyRoot.path("orders/${request.id}", prefix)))
                    if (!saved.exists() || (status != "ACCEPTED" && status != "CANCELLED")) return@runTransaction false
                    val now = if (saved.number("deletedAt") > 0L) "CANCELLED" else "ACCEPTED"
                    val lines = Requests.cleanLines(saved.get("lines"))
                    val before = Requests.cleanLines(tx.get(ref).get("confirmedLines"))
                    val sameLines = counts(lines.map { Triple(it.designId, it.size, it.quantity) }) ==
                        counts(before.map { Triple(it.designId, it.size, it.quantity) })
                    if (status == now && (now == "CANCELLED" || sameLines)) return@runTransaction false
                    val changes = mutableMapOf<String, Any>("status" to now, "decidedBy" to uid, "updatedAt" to FieldValue.serverTimestamp())
                    if (now == "ACCEPTED") {
                        changes["confirmedLines"] = lines.map {
                            mapOf("designId" to it.designId, "name" to names[it.designId].orEmpty(), "size" to it.size, "quantity" to it.quantity)
                        }
                    }
                    tx.update(ref, changes)
                    status != now
                }.await()
            }.getOrElse {
                Log.i(TAG, "${request.id} not brought into step: ${it.message}")
                false
            }
            if (changed) Requests.notify(request.id)
        }
    }

    private fun counts(lines: List<Triple<String, String, Int>>): Map<Pair<String, String>, Int> = lines.groupBy { it.first to it.second }.mapValues { (_, same) -> same.sumOf { it.third } }

    private fun counts(request: OrderRequest) = counts(request.lines.map { Triple(it.designId, it.size, it.quantity) })

    private suspend fun online(context: Context, block: suspend (uid: String, prefix: String, caps: Caps) -> String?): String? {
        if (!isOnline(context)) return "You are offline. Connect to the internet to decide this."
        val member = Membership.state.value as? MemberState.Member
        val prefix = CompanyRoot.prefix.value
        if (member == null || prefix == null || !member.isActive || !member.caps.editCatalogue) return "Your role cannot decide this"
        return try {
            // What this phone still has to send goes first, so the check sees it.
            CompanySync.syncNow()
            withTimeoutOrNull(SEND_WAIT_MS) {
                db.waitForPendingWrites().await()
                true
            } ?: return "This phone is still sending changes. Try again in a moment."
            val refusal = block(member.uid, prefix, member.caps)
            CompanySync.kick()
            refusal
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "not decided: ${e.message}")
            "That did not go through. Check the connection and try again."
        }
    }

    private fun DocumentSnapshot.number(field: String): Long = (get(field) as? Number)?.toLong() ?: 0L

    /** The stock of the sizes the design has now. */
    private fun stock(design: DocumentSnapshot): Map<String, Int> {
        val counts = (design.get("stock") as? Map<*, *>).orEmpty()
        return (design.get("sizes") as? List<*>).orEmpty().associate { it.toString() to ((counts[it] as? Number)?.toInt() ?: 0) }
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
}
