/**
 * @file Requests.kt
 * @description Order requests from a buyer shop to its supplier
 *   (companies/<supplier>/requests). firestore.rules decide who may send, see and withdraw.
 */
package com.sc.biap.data.company

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.messaging.FirebaseMessaging
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/** [name] travels with the line so a request still reads if the design is later unshared. */
data class RequestLine(val designId: String, val name: String, val size: String, val quantity: Int)

/** [lines] is what was asked for, or what the supplier agreed to once decided. */
data class OrderRequest(val id: String, val shopName: String, val status: String, val lines: List<RequestLine>, val note: String, val createdAt: Long) {
    val pieces: Int get() = lines.sumOf { it.quantity }
}

object Requests {
    private const val TAG = "Requests"
    private val db get() = FirebaseFirestore.getInstance()

    private const val SENDER = "https://biap-notify.somebodyunknownms.workers.dev"
    private const val TIMEOUT_MS = 10_000

    /** One shop's requests, or with no [shop] every request; newest first. A failure is emitted, not thrown. */
    fun follow(supplier: String, shop: String? = null): Flow<Result<List<OrderRequest>>> = callbackFlow {
        val all = db.collection("companies/$supplier/requests")
        val listener = (if (shop == null) all else all.whereEqualTo("buyerCid", shop))
            .addSnapshotListener(MetadataChanges.EXCLUDE) { snapshot, error ->
                if (error != null) trySend(Result.failure(error))
                if (snapshot != null) trySend(Result.success(snapshot.documents.map(::requestOf).sortedByDescending { it.createdAt }))
            }
        awaitClose { listener.remove() }
    }

    /** Null on success, else a reason to show. A transaction, so it fails at once when offline. */
    suspend fun send(supplier: String, shop: String, lines: List<RequestLine>, note: String): String? = attempt {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: error("not signed in")
        val request = db.collection("companies/$supplier/requests").document()
        // So the supplier's answer can reach this phone; an order goes out without it too.
        val token = pushToken()
        db.runTransaction { tx ->
            // The rules require the name exactly as the supplier has it.
            val name = tx.get(db.document("companies/$supplier/buyers/$shop")).getString("name").orEmpty()
            tx.set(
                request,
                mapOf(
                    "buyerCid" to shop,
                    "buyerShopName" to name,
                    "createdBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "lines" to lines.map { mapOf("designId" to it.designId, "name" to it.name, "size" to it.size, "quantity" to it.quantity) },
                    "note" to note.trim(),
                    "status" to "SENT"
                ) + listOfNotNull(token?.let { "pushToken" to it })
            )
        }.await()
        notify(request.id)
    }

    suspend fun withdraw(supplier: String, id: String): String? = attempt {
        db.runTransaction { tx ->
            tx.update(db.document("companies/$supplier/requests/$id"), mapOf("status" to "WITHDRAWN", "updatedAt" to FieldValue.serverTimestamp()))
        }.await()
        notify(id)
    }

    /** Lets this person's phone hear of new requests. Safe to call at every visit. */
    suspend fun saveToken(supplier: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val token = pushToken() ?: return
        db.document("companies/$supplier/pushTokens/$uid").set(mapOf("token" to token))
    }

    private suspend fun pushToken(): String? = runCatching { FirebaseMessaging.getInstance().token.await() }.getOrNull()

    /**
     * Asks the sender (notify/) to buzz the other side. Best effort: the request itself is
     * already saved, and both apps list it whether or not a notification arrives.
     */
    suspend fun notify(requestId: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val token = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token ?: return@runCatching
                val connection = URL(SENDER).openConnection() as HttpURLConnection
                try {
                    connection.requestMethod = "POST"
                    connection.connectTimeout = TIMEOUT_MS
                    connection.readTimeout = TIMEOUT_MS
                    connection.doOutput = true
                    connection.setRequestProperty("Authorization", "Bearer $token")
                    connection.outputStream.use { it.write("""{"requestId":"$requestId"}""".toByteArray()) }
                    Log.i(TAG, "notify: ${connection.responseCode}")
                } finally {
                    connection.disconnect()
                }
            }.onFailure { Log.i(TAG, "notification not sent: ${it.message}") }
        }
    }

    private suspend fun attempt(block: suspend () -> Unit): String? = try {
        block()
        null
    } catch (e: Exception) {
        Log.w(TAG, "refused: ${e.message}")
        "That did not go through. Check the internet and try again."
    }

    private fun requestOf(d: DocumentSnapshot) = OrderRequest(
        id = d.id,
        shopName = d.get("buyerShopName") as? String ?: "",
        status = d.get("status") as? String ?: "",
        lines = cleanLines(d.get("confirmedLines") ?: d.get("lines")),
        note = d.get("note") as? String ?: "",
        createdAt = d.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L
    )

    const val MOST_PER_SIZE = 999

    /**
     * The lines of a record as they can be trusted. The rules cannot check them one by one, so
     * anything another app could have written is dropped here: a wrong type, a quantity outside
     * 1..[MOST_PER_SIZE], and a repeat of a design and size (added together, within the cap).
     */
    fun cleanLines(raw: Any?): List<RequestLine> = (raw as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        .mapNotNull {
            val designId = (it["designId"] as? String)?.takeIf { id -> id.isNotBlank() && '/' !in id } ?: return@mapNotNull null
            val size = it["size"] as? String ?: return@mapNotNull null
            val quantity = (it["quantity"] as? Number)?.toLong()?.takeIf { n -> n in 1L..MOST_PER_SIZE } ?: return@mapNotNull null
            RequestLine(designId, it["name"] as? String ?: "", size, quantity.toInt())
        }
        .groupBy { it.designId to it.size }
        .map { (_, same) -> same.first().copy(quantity = same.sumOf { it.quantity.toLong() }.coerceAtMost(MOST_PER_SIZE.toLong()).toInt()) }
}
