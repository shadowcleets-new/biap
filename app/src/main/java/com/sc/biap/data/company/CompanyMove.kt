/**
 * @file CompanyMove.kt
 * @description The one-time move of the company from the top-level layout to
 *   companies/main (stage 1 of buyers-and-companies). The Owner runs it:
 *   1. freeze: company/main.moving = true (the rules then refuse every change to the old layout)
 *   2. copy:   every collection, record for record, then count both sides
 *   3. finish: company/main.movedTo = "companies/main" - every phone switches live
 *   The old layout is never written to: it stays as the backup. stop() thaws it.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. TYPES
 * 3. THE MOVE
 * 4. HELPERS
 */
package com.sc.biap.data.company

// #region 1. Imports
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
// #endregion

object CompanyMove {
    // #region 2. Types
    data class Count(val collection: String, val old: Int, val new: Int) {
        val ok get() = old == new
    }

    val COLLECTIONS = listOf(
        "members", "designs", "designPrices", "designWorkshop", "batches", "batchCosts",
        "orders", "orderPrices", "catalogue", "settings", "karigars", "jobWork", "workshop",
        "history", "audit"
    )

    /** Firestore allows 500 writes per batch. */
    private const val BATCH = 400
    private val KINDS = listOf(HistoryKind.STOCK, HistoryKind.PRICE, HistoryKind.WORKSHOP)
    private val db get() = FirebaseFirestore.getInstance()
    // #endregion

    // #region 3. The move

    /** True when the old layout is frozen by a move that has not finished. */
    suspend fun inProgress(): Boolean = withContext(Dispatchers.IO) {
        db.document(CompanyRoot.LEGACY_COMPANY).get(Source.SERVER).await().getBoolean("moving") == true
    }

    /** Freezes the old layout and copies everything. Safe to run again. [progress] gets (done, total). */
    suspend fun copy(progress: (Int, Int) -> Unit): List<Count> = withContext(Dispatchers.IO) {
        val legacy = db.document(CompanyRoot.LEGACY_COMPANY)
        legacy.update("moving", true).await()
        val company = legacy.get(Source.SERVER).await().data.orEmpty() - setOf("moving", "movedTo", "movedAt")
        db.document(CompanyRoot.MOVED_TO).set(company).await()
        COLLECTIONS.forEachIndexed { i, c ->
            progress(i, COLLECTIONS.size)
            val docs = source(c, "").get(Source.SERVER).await().documents
            for (part in docs.chunked(BATCH)) {
                val batch = db.batch()
                part.forEach { batch.set(db.document("${CompanyRoot.MOVED_TO}/$c/${it.id}"), it.data.orEmpty()) }
                batch.commit().await()
            }
        }
        progress(COLLECTIONS.size, COLLECTIONS.size)
        check()
    }

    /** Records per collection, old layout against new. */
    suspend fun check(): List<Count> = withContext(Dispatchers.IO) {
        COLLECTIONS.map { c -> Count(c, count(source(c, "")), count(source(c, "${CompanyRoot.MOVED_TO}/"))) }
    }

    /** Points every phone at companies/main. Call only when [allMatch] on a fresh [check]. */
    suspend fun finish(): Unit = withContext(Dispatchers.IO) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: error("not signed in")
        val batch = db.batch()
        batch.update(
            db.document(CompanyRoot.LEGACY_COMPANY),
            mapOf("moving" to false, "movedTo" to CompanyRoot.MOVED_TO, "movedAt" to FieldValue.serverTimestamp())
        )
        batch.update(db.document(CompanyRoot.MOVED_TO), "movedAt", FieldValue.serverTimestamp())
        batch.set(
            db.collection("${CompanyRoot.MOVED_TO}/audit").document(),
            mapOf("by" to uid, "byName" to "", "at" to FieldValue.serverTimestamp(), "what" to "Moved the company to the new layout")
        )
        batch.commit().await()
    }

    /** Gives up on the move: the old layout works again, the partial copy is left unused. */
    suspend fun stop(): Unit = withContext(Dispatchers.IO) {
        db.document(CompanyRoot.LEGACY_COMPANY).update("moving", false).await()
    }

    fun allMatch(counts: List<Count>) = counts.isNotEmpty() && counts.all { it.ok }
    // #endregion

    // #region 4. Helpers

    // A list query must ask only for the history kinds the rules let it see.
    private fun source(c: String, prefix: String): Query = db.collection(prefix + c).let { if (c == "history") it.whereIn("kind", KINDS) else it }

    private suspend fun count(q: Query) = q.count().get(AggregateSource.SERVER).await().count.toInt()
    // #endregion
}
