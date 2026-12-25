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
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/** [name] travels with the line so a request still reads if the design is later unshared. */
data class RequestLine(val designId: String, val name: String, val size: String, val quantity: Int)

data class OrderRequest(val id: String, val status: String, val lines: List<RequestLine>, val note: String, val createdAt: Long) {
    val pieces: Int get() = lines.sumOf { it.quantity }
}

object Requests {
    private const val TAG = "Requests"
    private val db get() = FirebaseFirestore.getInstance()

    /** The shop's own requests, newest first. A failure is emitted, not thrown. */
    fun follow(supplier: String, shop: String): Flow<Result<List<OrderRequest>>> = callbackFlow {
        val listener = db.collection("companies/$supplier/requests").whereEqualTo("buyerCid", shop)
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
                )
            )
        }.await()
    }

    suspend fun withdraw(supplier: String, id: String): String? = attempt {
        db.runTransaction { tx ->
            tx.update(db.document("companies/$supplier/requests/$id"), mapOf("status" to "WITHDRAWN", "updatedAt" to FieldValue.serverTimestamp()))
        }.await()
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
        status = d.getString("status").orEmpty(),
        lines = (d.get("lines") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map {
            RequestLine(
                designId = it["designId"] as? String ?: "",
                name = it["name"] as? String ?: "",
                size = it["size"] as? String ?: "",
                quantity = (it["quantity"] as? Number)?.toInt() ?: 0
            )
        },
        note = d.getString("note").orEmpty(),
        createdAt = d.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L
    )
}
