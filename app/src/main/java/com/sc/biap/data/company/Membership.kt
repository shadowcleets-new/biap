/**
 * @file Membership.kt
 * @description Who the signed-in person is in the company: their role and whether they are
 * active. Also the two ways in - setting the company up, or accepting an invite.
 *
 * Every rule here is enforced by firestore.rules; this only keeps the app in step with it.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. TYPES
 * 3. MAIN EXPORT
 * 4. HELPERS
 */
package com.sc.biap.data.company

// #region 1. Imports
import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.sc.biap.data.AccessLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
// #endregion

// #region 2. Types
sealed interface MemberState {
    /** Not signed in, or not yet read. */
    data object Unknown : MemberState

    /** Signed in but not in the company. [companyExists] null when it could not be checked. */
    data class Outsider(val companyExists: Boolean?, val invite: Invite?) : MemberState
    data class Member(val uid: String, val role: AccessLevel, val status: String, val name: String) : MemberState {
        val isActive get() = status == STATUS_ACTIVE
        val caps get() = Caps(
            editCatalogue = role.canEditCatalogue,
            seePrices = role.canSeePrices,
            seeWorkshop = role.canSeeWorkshop,
            manageSettings = role.canManageAccess
        )
    }
}

/** An invite waiting for the signed-in person. A buyer invite founds their shop. */
data class Invite(
    val key: String,
    val role: AccessLevel,
    val replaces: String?,
    val invitedByName: String,
    val kind: String = "staff",
    val cid: String? = null,
    val buyerShopName: String? = null,
    val supplierName: String? = null
) {
    val isBuyer: Boolean get() = kind == "buyer"
}

const val STATUS_ACTIVE = "active"
// #endregion

// #region 3. Main export
object Membership {
    private const val TAG = "Membership"
    private val db get() = FirebaseFirestore.getInstance()

    private val _state = MutableStateFlow<MemberState>(MemberState.Unknown)
    val state: StateFlow<MemberState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var listener: ListenerRegistration? = null

    /** "uid@prefix" being followed: the same person at a new place is followed afresh. */
    private var listening: String? = null

    init {
        // The move switches every phone live: follow the membership at its new place.
        scope.launch { CompanyRoot.prefix.collect { follow(FirebaseAuth.getInstance().currentUser) } }
    }

    /** Follows the signed-in account's membership live: a suspension takes effect at once. */
    @Synchronized
    fun follow(user: FirebaseUser?) {
        val p = CompanyRoot.prefix.value
        val key = user?.let { "${it.uid}@$p" }
        if (key == listening) return
        // The same person at a new place (the company move): keep who they are on screen
        // while their record is read from there, so the app does not reset under them.
        val samePerson = user != null && listening?.substringBefore('@') == user.uid
        listener?.remove()
        listener = null
        listening = key
        if (!samePerson) _state.value = MemberState.Unknown
        if (user == null || p == null) return
        listener = db.document(CompanyRoot.path("members/${user.uid}", p)).addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { snap, error ->
            when {
                error != null -> Log.w(TAG, "membership unreadable: ${error.message}")

                // Our own write, not yet confirmed by the server: wait for the confirmation,
                // or everything that follows is asked of a server that has not seen it yet.
                snap != null && snap.metadata.hasPendingWrites() -> Unit

                snap != null && snap.exists() -> _state.value = MemberState.Member(
                    uid = user.uid,
                    role = AccessLevel.fromName(snap.getString("role")),
                    status = snap.getString("status") ?: "",
                    name = snap.getString("displayName").orEmpty()
                )

                // Not a member: look for an invite and whether there is a company at all.
                else -> refreshOutsider(user)
            }
        }
    }

    fun refreshOutsider(user: FirebaseUser? = FirebaseAuth.getInstance().currentUser) {
        user ?: return
        scope.launch {
            // The old company/main always exists once there is a company: it holds the pointer.
            val exists = runCatching { db.document(CompanyRoot.LEGACY_COMPANY).get().await().exists() }.getOrNull()
            val invite = runCatching { findInvite(user) }.getOrNull()
            if (listening?.startsWith("${user.uid}@") == true) _state.value = MemberState.Outsider(companyExists = exists, invite = invite)
        }
    }

    /**
     * Set the company up with the signed-in person as its first Owner. The server allows
     * this exactly once, ever. Returns null on success or a reason to show.
     */
    suspend fun claimCompany(context: android.content.Context, name: String): String? {
        val user = FirebaseAuth.getInstance().currentUser ?: return "You are not signed in."
        return try {
            val batch = db.batch()
            batch.set(
                db.document(CompanyRoot.path("members/${user.uid}")),
                identity(user) + mapOf(
                    "role" to AccessLevel.OWNER.name,
                    "status" to STATUS_ACTIVE,
                    "joinedVia" to "setup"
                )
            )
            batch.set(
                db.document(CompanyRoot.companyDoc()),
                mapOf(
                    "owners" to listOf(user.uid),
                    "claimedBy" to user.uid,
                    "claimedAt" to FieldValue.serverTimestamp(),
                    "name" to name.trim().ifBlank { "BIAP" }
                )
            )
            batch.commit().await()
            CompanySync.markClaimedHere(context, user.uid)
            Audit.log("Set up the company as Owner")
            null
        } catch (e: Exception) {
            Log.w(TAG, "claim failed: ${e.message}")
            "The company is already set up. Ask its Owner for an invite."
        }
    }

    /** Join through the invite addressed to this account's own verified phone or email. */
    suspend fun acceptInvite(invite: Invite): String? {
        val user = FirebaseAuth.getInstance().currentUser ?: return "You are not signed in."
        return try {
            val batch = db.batch()
            batch.set(
                db.document(CompanyRoot.path("members/${user.uid}")),
                identity(user) + buildMap {
                    put("role", invite.role.name)
                    put("status", STATUS_ACTIVE)
                    put("inviteKey", invite.key)
                    put("joinedVia", invite.key.substringBefore(':'))
                    invite.replaces?.let { put("replaces", it) }
                }
            )
            batch.delete(db.document("invites/${invite.key}"))
            if (invite.replaces != null) {
                batch.update(
                    db.document(CompanyRoot.path("members/${invite.replaces}")),
                    mapOf("status" to "replaced", "replacedBy" to user.uid)
                )
            }
            if (invite.role == AccessLevel.OWNER) {
                val owners = (db.document(CompanyRoot.companyDoc()).get().await().get("owners") as? List<*>)
                    .orEmpty().filterIsInstance<String>()
                batch.update(
                    db.document(CompanyRoot.companyDoc()),
                    "owners",
                    owners.filterNot { it == invite.replaces } + user.uid
                )
            }
            batch.commit().await()
            Audit.log("Joined as ${invite.role.label}" + if (invite.replaces != null) " (re-invited on a new sign-in)" else "")
            null
        } catch (e: Exception) {
            Log.w(TAG, "accept failed: ${e.message}")
            "That invite could not be used. It may have expired - ask for a new one."
        }
    }

    /**
     * Accept a buyer invite: found this person's shop and link it to the supplier, in one
     * batch that firestore.rules checks against the invite. users/{uid} then points
     * CompanyRoot at the shop, and the app opens the buyer's view.
     */
    suspend fun acceptBuyerInvite(invite: Invite): String? {
        val user = FirebaseAuth.getInstance().currentUser ?: return "You are not signed in."
        val supplier = invite.cid
        val shopName = invite.buyerShopName
        if (supplier == null || shopName.isNullOrBlank()) return "That invite is incomplete. Ask for a new one."
        return try {
            val shop = db.collection("companies").document().id
            val now = FieldValue.serverTimestamp()
            db.batch().apply {
                set(
                    db.document("companies/$shop"),
                    mapOf("name" to shopName, "kind" to "TRADER", "createdBy" to user.uid, "createdAt" to now, "owners" to listOf(user.uid), "inviteKey" to invite.key)
                )
                set(
                    db.document("companies/$shop/members/${user.uid}"),
                    identity(user) + mapOf("role" to AccessLevel.OWNER.name, "status" to STATUS_ACTIVE, "joinedVia" to "buyer-invite")
                )
                set(
                    db.document("companies/$supplier/buyers/$shop"),
                    mapOf("name" to shopName, "status" to "active", "inviteKey" to invite.key, "joinedBy" to user.uid, "joinedAt" to now)
                )
                set(db.document("companies/$shop/suppliers/$supplier"), mapOf("name" to invite.supplierName.orEmpty(), "since" to now))
                set(db.document("users/${user.uid}"), mapOf("company" to shop))
                delete(db.document("invites/${invite.key}"))
            }.commit().await()
            null
        } catch (e: Exception) {
            Log.w(TAG, "buyer accept failed: ${e.message}")
            "That invite could not be used. It may have expired - ask for a new one."
        }
    }

    private suspend fun findInvite(user: FirebaseUser): Invite? {
        val keys = buildList {
            user.phoneNumber?.takeIf { it.isNotBlank() }?.let { add("phone:$it") }
            user.email?.takeIf { it.isNotBlank() }?.let { add("email:${it.lowercase()}") }
        }
        for (key in keys) {
            val snap = runCatching { db.document("invites/$key").get().await() }.getOrNull() ?: continue
            if (!snap.exists()) continue
            val expires = snap.getTimestamp("expiresAt")
            if (expires != null && expires < Timestamp.now()) continue
            return Invite(
                key = key,
                role = AccessLevel.fromName(snap.getString("role")),
                replaces = snap.getString("replaces"),
                invitedByName = snap.getString("invitedByName").orEmpty(),
                kind = snap.getString("kind") ?: "staff",
                cid = snap.getString("cid"),
                buyerShopName = snap.getString("buyerShopName"),
                supplierName = snap.getString("supplierName")
            )
        }
        return null
    }
}
// #endregion

// #region 4. Helpers
internal fun identity(user: FirebaseUser): Map<String, Any> = mapOf(
    "displayName" to (
        user.displayName?.takeIf { it.isNotBlank() }
            ?: user.email?.substringBefore('@')?.takeIf { it.isNotBlank() }
            ?: user.phoneNumber ?: "Unnamed"
        ),
    "contact" to (user.email?.takeIf { it.isNotBlank() } ?: user.phoneNumber.orEmpty())
)
// #endregion
