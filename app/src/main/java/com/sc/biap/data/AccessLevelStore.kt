/**
 * @file AccessLevelStore.kt
 * @description The company's people: who they are, their role, and whether they are active.
 *
 * firestore.rules is the enforcement; these checks only let the screen disable what the
 * server would refuse. Every write here names exactly the fields the rules allow on that path.
 *
 * Owner changes move company/main.owners in the same batch, because the server refuses any
 * change that would leave the company without an Owner, or the list out of step. In a buyer
 * shop, pausing, removing and restoring also set users/{uid}.blocked, which is what closes the
 * supplier's photos to that person.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. MAIN EXPORT
 * 3. HELPERS
 */
package com.sc.biap.data

// #region 1. Imports
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.sc.biap.data.company.CompanyRoot
import com.sc.biap.data.company.MemberState
import com.sc.biap.data.company.Membership
import com.sc.biap.data.company.STATUS_ACTIVE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
// #endregion

// #region 2. Main export
object AccessLevelStore {

    private const val TAG = "AccessLevelStore"
    private val db get() = FirebaseFirestore.getInstance()

    data class Result(val level: AccessLevel, val isAuthoritative: Boolean)

    /** The signed-in person's own role, as the company records it. */
    suspend fun current(): Result {
        val m = Membership.state.value
        return if (m is MemberState.Member && m.isActive) {
            Result(m.role, isAuthoritative = true)
        } else {
            Result(AccessLevel.DEFAULT, isAuthoritative = m !is MemberState.Unknown)
        }
    }

    /** Keeps this person's name and contact current on their own record (the only fields they may change). */
    suspend fun publishIdentity(): Unit = withContext(Dispatchers.IO) {
        val user = FirebaseAuth.getInstance().currentUser ?: return@withContext
        val m = Membership.state.value
        if (m !is MemberState.Member || !m.isActive) return@withContext
        try {
            db.document(CompanyRoot.path("members/${user.uid}")).update(com.sc.biap.data.company.identity(user)).await()
        } catch (e: Exception) {
            Log.w(TAG, "could not publish identity: ${e.message}")
        }
    }

    /** Everyone in the company. Only Owner and Admin may read this; others get an empty list. */
    suspend fun members(): List<OrgMember> = withContext(Dispatchers.IO) {
        val myUid = FirebaseAuth.getInstance().currentUser?.uid
        try {
            db.collection(CompanyRoot.path("members")).get().await().documents
                // A retired account (replaced by a re-invite) is the same person's old login.
                .filter { it.getString("status") != "replaced" }
                .map { d ->
                    OrgMember(
                        uid = d.id,
                        displayName = d.getString("displayName").orEmpty().ifBlank { "Unnamed" },
                        contact = d.getString("contact").orEmpty(),
                        level = AccessLevel.fromName(d.getString("role")),
                        isSelf = d.id == myUid,
                        status = d.getString("status") ?: STATUS_ACTIVE
                    )
                }
                .sortedWith(compareBy({ it.status != STATUS_ACTIVE }, { it.level.tier }, { it.displayName.lowercase() }))
        } catch (e: Exception) {
            Log.w(TAG, "could not list members: ${e.message}")
            emptyList()
        }
    }

    /** Move [member] to [newLevel], keeping their status. Null on success, else a reason. */
    suspend fun assignRole(actorLevel: AccessLevel, member: OrgMember, newLevel: AccessLevel): String? {
        if (member.isSelf) return "You cannot change your own access level"
        if (!actorLevel.canAssign(member.level, newLevel)) return "Your access level does not allow that change"
        return change(member, newLevel, member.status)
    }

    /** Suspend, remove or reactivate [member]. Null on success, else a reason. */
    suspend fun setStatus(actorLevel: AccessLevel, member: OrgMember, status: String): String? {
        if (member.isSelf) return "You cannot change your own access"
        if (!actorLevel.canAssign(member.level, member.level)) return "Your access level does not allow that change"
        return change(member, member.level, status)
    }

    private suspend fun change(member: OrgMember, role: AccessLevel, status: String): String? = withContext(Dispatchers.IO) {
        val actor = FirebaseAuth.getInstance().currentUser?.uid ?: return@withContext "You are not signed in"
        try {
            val batch = db.batch()
            batch.update(
                db.document(CompanyRoot.path("members/${member.uid}")),
                mapOf(
                    "role" to role.name,
                    "status" to status,
                    "changedBy" to actor,
                    "changedAt" to FieldValue.serverTimestamp()
                )
            )
            // The Owners list follows: an active Owner is on it, anyone else is not.
            val owners = (db.document(CompanyRoot.companyDoc()).get().await().get("owners") as? List<*>)
                .orEmpty().filterIsInstance<String>()
            val shouldBe = role == AccessLevel.OWNER && status == STATUS_ACTIVE
            val updated = if (shouldBe) (owners + member.uid).distinct() else owners - member.uid
            if (updated.isEmpty()) return@withContext "The company must keep at least one Owner"
            if (updated != owners) batch.update(db.document(CompanyRoot.companyDoc()), "owners", updated)
            if (CompanyRoot.isShop.value && status != member.status) {
                batch.update(db.document("users/${member.uid}"), "blocked", status != STATUS_ACTIVE)
            }
            batch.commit().await()
            if (status != STATUS_ACTIVE || !role.canShare) {
                // Stops their order alerts. Apart from the change itself, which must not depend on it.
                db.document(CompanyRoot.path("pushTokens/${member.uid}")).delete()
            }
            com.sc.biap.data.company.Audit.log(
                when {
                    status != member.status -> when (status) {
                        "suspended" -> "Paused ${member.displayName}"
                        "removed" -> "Removed ${member.displayName}"
                        else -> "Gave ${member.displayName} access again"
                    }

                    else -> "Changed ${member.displayName} from ${member.level.label} to ${role.label}"
                }
            )
            null
        } catch (e: Exception) {
            Log.w(TAG, "could not change ${member.uid}: ${e.message}")
            "The change was not saved. Check your connection and try again"
        }
    }
}
// #endregion
