package com.sc.biap.data.company

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await

/**
 * The company's activity log: who changed access, and when. firestore.rules lets anyone
 * active add an entry under their own name only, lets Owner and Admin read it, and lets
 * nobody - not even an Owner - edit or delete one. Catalogue changes are recorded per design
 * in its history, with the person's name.
 */
object Audit {
    data class Entry(val at: Long, val byName: String, val what: String)

    /** Best effort: an action never fails because its log entry could not be written. */
    suspend fun log(what: String) {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        try {
            FirebaseFirestore.getInstance().collection(CompanyRoot.path("audit")).add(
                mapOf(
                    "by" to user.uid,
                    "byName" to (identity(user)["displayName"] ?: ""),
                    "at" to FieldValue.serverTimestamp(),
                    "what" to what
                )
            ).await()
        } catch (e: Exception) {
            Log.w("Audit", "could not log \"$what\": ${e.message}")
        }
    }

    /** The newest entries, for Owner and Admin. */
    suspend fun recent(limit: Long = 100): List<Entry> = try {
        FirebaseFirestore.getInstance().collection(CompanyRoot.path("audit"))
            .orderBy("at", Query.Direction.DESCENDING).limit(limit).get().await()
            .documents.map {
                Entry(
                    at = it.getTimestamp("at")?.toDate()?.time ?: 0L,
                    byName = it.getString("byName").orEmpty(),
                    what = it.getString("what").orEmpty()
                )
            }
    } catch (e: Exception) {
        Log.w("Audit", "could not read the log: ${e.message}")
        emptyList()
    }
}
