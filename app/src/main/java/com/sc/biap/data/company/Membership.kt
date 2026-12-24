/**
 * @file Membership.kt
 * @description Who the signed-in person is in the company: their role and whether they are
 * active. Also the ways in - setting the company up, or accepting an invite to the company,
 * to a buyer shop, or to a shop's team - and out again: declining an invite, leaving a shop.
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
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.sc.biap.data.AccessLevel
import com.sc.biap.data.InviteStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
// #endregion

// #region 2. Types
sealed interface MemberState {
    /** Not signed in, or not yet read. */
    data object Unknown : MemberState

    /** Signed in but not in the company. [companyExists] null when it could not be checked. */
    data class Outsider(val companyExists: Boolean?, val invite: Invite?) : MemberState

    /** [invite] is only looked for once removed: another company may want this login. */
    data class Member(val uid: String, val role: AccessLevel, val status: String, val name: String, val invite: Invite? = null) : MemberState {
        val isActive get() = status == STATUS_ACTIVE
        val caps get() = capsFor(role, CompanyRoot.isShop.value)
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
    val supplierName: String? = null,
    /** The shop an employee is joining. */
    val companyName: String? = null,
    /** The shop inviter's own verified phone or email. */
    val invitedByContact: String? = null
) {
    val isBuyer: Boolean get() = kind == "buyer"

    /** An employee invite from a shop: it lives in shopInvites and joins companies/{cid}. */
    val isShopStaff: Boolean get() = !isBuyer && cid != null && cid != CompanyRoot.CID
}

/** What one snapshot of the signed-in person's member record says. */
internal enum class Read { WAIT, MEMBER, CANNOT_CHECK, LOOK_UP }

const val STATUS_ACTIVE = "active"
const val STATUS_REMOVED = "removed"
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

    /**
     * Moves on whenever the record is read or followed afresh: a "not a member" lookup
     * started before that is out of date and must not replace what is on screen.
     */
    @Volatile private var reading = 0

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
        reading++
        if (!samePerson) _state.value = MemberState.Unknown
        if (user == null || p == null) return
        listener = db.document(CompanyRoot.path("members/${user.uid}", p)).addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { snap, error ->
            // The same lock as follow(): a listener already replaced must not write.
            synchronized(this@Membership) {
                if (key != listening) return@addSnapshotListener
                if (error != null) Log.w(TAG, "membership unreadable: ${error.message}")
                if (error != null || snap == null) return@addSnapshotListener
                when (readOf(snap.exists(), snap.metadata.isFromCache, snap.metadata.hasPendingWrites())) {
                    // Our own write, not yet confirmed by the server: wait for the confirmation,
                    // or everything that follows is asked of a server that has not seen it yet.
                    Read.WAIT -> Unit

                    Read.MEMBER -> {
                        val member = MemberState.Member(
                            uid = user.uid,
                            role = AccessLevel.fromName(snap.getString("role")),
                            status = snap.getString("status") ?: "",
                            name = snap.getString("displayName").orEmpty()
                        )
                        reading++
                        _state.value = member
                        if (member.status == STATUS_REMOVED) lookForNewCompany(user)
                    }

                    // The phone has no copy and the server has not answered: say so, and never
                    // replace anything already known.
                    Read.CANNOT_CHECK -> _state.update { if (it == MemberState.Unknown) MemberState.Outsider(null, null) else it }

                    // Not a member: look for an invite and whether there is a company at all.
                    Read.LOOK_UP -> refreshOutsider(user)
                }
            }
        }
    }

    /** Try again: drops every listener and reads afresh, as a failed listener never returns. */
    @Synchronized
    fun retry() {
        val user = FirebaseAuth.getInstance().currentUser
        listener?.remove()
        listener = null
        listening = null
        CompanyRoot.follow(user?.uid)
        follow(user)
        // The collector in init skips a prefix that returns to its old value before it
        // looks, which would leave no listener. Waiting for the answer here covers that.
        scope.launch {
            CompanyRoot.prefix.first { it != null }
            follow(FirebaseAuth.getInstance().currentUser)
        }
    }

    fun refreshOutsider(user: FirebaseUser? = FirebaseAuth.getInstance().currentUser): Job? {
        user ?: return null
        val startedAt = reading
        return scope.launch {
            // The old company/main always exists once there is a company: it holds the pointer.
            val exists = runCatching { db.document(CompanyRoot.LEGACY_COMPANY).get().await().exists() }.getOrNull()
            val invite = runCatching { findInvite(user) }.getOrNull()
            synchronized(this@Membership) {
                if (listening?.startsWith("${user.uid}@") == true) {
                    _state.value = afterLookup(_state.value, MemberState.Outsider(exists, invite), startedAt, reading)
                }
            }
        }
    }

    /** For someone removed: is another company's invite waiting for this login? */
    fun lookForNewCompany(user: FirebaseUser? = FirebaseAuth.getInstance().currentUser): Job? {
        user ?: return null
        return scope.launch {
            val invite = runCatching { findInvite(user, removedFrom = CompanyRoot.idFor()) }.getOrNull()
            _state.update {
                if (it is MemberState.Member && it.uid == user.uid && it.status == STATUS_REMOVED) it.copy(invite = invite) else it
            }
        }
    }

    /** Turn an invite down: it is deleted, and the next one waiting (if any) is shown. */
    suspend fun declineInvite(invite: Invite): String? = try {
        val cid = invite.cid
        val path = if (invite.isShopStaff && cid != null) "shopInvites/${InviteStore.shopInviteId(cid, invite.key)}" else "invites/${invite.key}"
        db.document(path).delete().await()
        if (_state.value is MemberState.Member) lookForNewCompany() else refreshOutsider()
        null
    } catch (e: Exception) {
        Log.w(TAG, "decline failed: ${e.message}")
        "Couldn't decline that invite. Check your connection and try again."
    }

    /**
     * Leave the shop this login belongs to. Its Owner cannot. The login is then free to accept
     * another invite, and the shop's supplier photos are closed to it.
     */
    suspend fun leaveShop(): String? {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return "You are not signed in"
        return try {
            Audit.log("Left the shop")
            db.batch()
                .update(
                    db.document(CompanyRoot.path("members/$uid")),
                    mapOf("status" to STATUS_REMOVED, "changedBy" to uid, "changedAt" to FieldValue.serverTimestamp())
                )
                .update(db.document("users/$uid"), "blocked", true)
                .commit().await()
            null
        } catch (e: Exception) {
            Log.w(TAG, "leave failed: ${e.message}")
            "Couldn't leave the shop. Check your connection and try again."
        }
    }

    /**
     * Set the company up with the signed-in person as its first Owner. The server allows
     * this exactly once, ever. Returns null on success or a reason to show.
     */
    suspend fun claimCompany(context: android.content.Context, name: String): String? {
        val user = FirebaseAuth.getInstance().currentUser ?: return "You are not signed in"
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
        val user = FirebaseAuth.getInstance().currentUser ?: return "You are not signed in"
        return try {
            val shop = invite.cid?.takeIf { invite.isShopStaff }
            // Moving on from a shop that removed this login: CompanyRoot still points there.
            val leavingShop = CompanyRoot.isShop.value
            val prefix = when {
                shop != null -> CompanyRoot.prefixFor(null, shop)
                leavingShop -> CompanyRoot.prefixFor(CompanyRoot.MOVED_TO)
                else -> CompanyRoot.prefix.value.orEmpty()
            }
            val batch = db.batch()
            batch.set(
                db.document(CompanyRoot.path("members/${user.uid}", prefix)),
                identity(user) + buildMap {
                    put("role", invite.role.name)
                    put("status", STATUS_ACTIVE)
                    put("inviteKey", invite.key)
                    put("joinedVia", invite.key.substringBefore(':'))
                    invite.replaces?.let { put("replaces", it) }
                }
            )
            if (shop != null) {
                // Points CompanyRoot at the shop; the server requires it in this batch.
                batch.set(db.document("users/${user.uid}"), mapOf("company" to shop))
                batch.delete(db.document("shopInvites/${InviteStore.shopInviteId(shop, invite.key)}"))
            } else {
                batch.delete(db.document("invites/${invite.key}"))
                // The manufacturer keeps no users record.
                if (leavingShop) batch.delete(db.document("users/${user.uid}"))
            }
            if (invite.replaces != null) {
                batch.update(
                    db.document(CompanyRoot.path("members/${invite.replaces}", prefix)),
                    mapOf("status" to "replaced", "replacedBy" to user.uid)
                )
            }
            if (invite.role == AccessLevel.OWNER) {
                val owners = (db.document(CompanyRoot.companyDoc(prefix)).get().await().get("owners") as? List<*>)
                    .orEmpty().filterIsInstance<String>()
                batch.update(
                    db.document(CompanyRoot.companyDoc(prefix)),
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
        val user = FirebaseAuth.getInstance().currentUser ?: return "You are not signed in"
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

    /** [removedFrom] is the company this login was removed from: it cannot re-create that record. */
    private suspend fun findInvite(user: FirebaseUser, removedFrom: String? = null): Invite? {
        val keys = buildList {
            user.phoneNumber?.takeIf { it.isNotBlank() }?.let { add("phone:$it") }
            user.email?.takeIf { it.isNotBlank() }?.let { add("email:${it.lowercase()}") }
        }
        // The manufacturer's invites first, then the shops'.
        for (key in keys) {
            val snap = runCatching { db.document("invites/$key").get().await() }.getOrNull() ?: continue
            if (!snap.exists() || snap.expired()) continue
            if (removedFrom == CompanyRoot.CID && (snap.getString("kind") ?: "staff") == "staff") continue
            return inviteFrom(snap, key)
        }
        for (key in keys) {
            val query = db.collection("shopInvites").whereEqualTo("key", key)
            val snap = runCatching { query.get().await() }.getOrNull()?.documents
                ?.firstOrNull { !it.expired() && it.getString("cid") != removedFrom } ?: continue
            return inviteFrom(snap, key)
        }
        return null
    }

    private fun DocumentSnapshot.expired(): Boolean = getTimestamp("expiresAt")?.let { it < Timestamp.now() } == true

    private fun inviteFrom(snap: DocumentSnapshot, key: String) = Invite(
        key = key,
        role = AccessLevel.fromName(snap.getString("role")),
        replaces = snap.getString("replaces"),
        invitedByName = snap.getString("invitedByName").orEmpty(),
        kind = snap.getString("kind") ?: "staff",
        cid = snap.getString("cid"),
        buyerShopName = snap.getString("buyerShopName"),
        supplierName = snap.getString("supplierName"),
        companyName = snap.getString("companyName"),
        invitedByContact = snap.getString("invitedByContact")
    )
}
// #endregion

// #region 4. Helpers

/** An absence only the phone's cache reports is not proof that the person is not a member. */
internal fun readOf(exists: Boolean, fromCache: Boolean, pending: Boolean): Read = when {
    pending -> Read.WAIT
    exists -> Read.MEMBER
    fromCache -> Read.CANNOT_CHECK
    else -> Read.LOOK_UP
}

/** A lookup's answer counts only if the record was not read or followed afresh meanwhile. */
internal fun afterLookup(current: MemberState, found: MemberState.Outsider, startedAt: Int, now: Int): MemberState = if (startedAt == now) found else current

internal fun identity(user: FirebaseUser): Map<String, Any> = mapOf(
    "displayName" to (
        user.displayName?.takeIf { it.isNotBlank() }
            ?: user.email?.substringBefore('@')?.takeIf { it.isNotBlank() }
            ?: user.phoneNumber ?: "Unnamed"
        ),
    "contact" to (user.email?.takeIf { it.isNotBlank() } ?: user.phoneNumber.orEmpty())
)
// #endregion
