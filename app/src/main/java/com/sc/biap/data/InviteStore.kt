/**
 * @file InviteStore.kt
 * @description Invitations to join the company, by phone number or Google account email.
 *
 * Filed under "phone:+91..." or "email:name@gmail.com". The person joins by signing in with
 * exactly that number (verified by SMS) or that Google account (verified by Google); the
 * server matches the key against what Google itself verified, so nobody can use an invite
 * meant for someone else. Invites last 7 days and are used up on joining.
 *
 * A RE-INVITE ([replaces]) brings an existing person back on a new number or account - the
 * account-recovery path - at their current role, retiring the old login as they join.
 *
 * A buyer shop invites its own employees the same way, but into shopInvites, which the
 * manufacturer cannot see. Each is filed under the shop AND the key, so one shop's invite never
 * holds back another's. A shop has no re-invite.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. MAIN EXPORT
 * 3. HELPERS
 */
package com.sc.biap.data

// #region 1. Imports
import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.sc.biap.data.company.CompanyRoot
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
// #endregion

// #region 2. Main export
object InviteStore {

    private const val TAG = "InviteStore"
    private const val DAYS_VALID = 7

    /**
     * Where an invited person gets the app: the newest GitHub release's BIAP.apk. Publishing a
     * new release (same file name, same signing key, higher versionCode) moves this link on.
     */
    const val DOWNLOAD_LINK = "https://github.com/shadowcleets-new/biap/releases/latest/download/BIAP.apk"
    private val db get() = FirebaseFirestore.getInstance()
    private val invites get() = db.collection("invites")
    private val shopInvites get() = db.collection("shopInvites")

    data class Invite(
        /** "phone:+91..." or "email:..." - also the record's id. */
        val key: String,
        val level: AccessLevel,
        val invitedByName: String,
        /** The member a re-invite brings back, or null for someone new. */
        val replaces: String? = null,
        /** "staff" or "buyer" (a shop invited to see chosen designs). */
        val kind: String = "staff",
        val buyerShopName: String? = null,
        /** The shop an employee is invited to, or null for the manufacturer. */
        val companyName: String? = null
    ) {
        /** The number or email, as shown to people. */
        val contact: String get() = key.substringAfter(':')
        val isEmail: Boolean get() = key.startsWith("email:")
    }

    /** A shop invite's record id, as firestore.rules expects it. */
    fun shopInviteId(cid: String, key: String): String = "${cid}_$key"

    /** "98765 43210" -> "+919876543210". Null when it is not a phone number. */
    fun normalise(raw: String, defaultDialCode: String = "+91"): String? {
        val trimmed = raw.trim()
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return null
        val e164 = if (trimmed.startsWith("+")) "+$digits" else "$defaultDialCode${digits.trimStart('0')}"
        return e164.takeIf { it.matches(Regex("^\\+\\d{7,15}$")) }
    }

    /** A Google account email, lower-cased. Null when it is not an email. */
    fun normaliseEmail(raw: String): String? = raw.trim().lowercase().takeIf { it.matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) }

    /** Turns whatever was typed into an invite key, or null if it is neither. */
    fun keyFor(raw: String): String? = if (raw.contains('@')) {
        normaliseEmail(raw)?.let { "email:$it" }
    } else {
        normalise(raw)?.let { "phone:$it" }
    }

    /** The text to send. Short - it is often read on a lock screen. */
    fun messageFor(invite: Invite, organisation: String = invite.companyName?.let { "$it on BIAP" } ?: "BIAP"): String = "${invite.invitedByName} has invited you to $organisation as ${invite.level.label}. " +
        "Download the app: $DOWNLOAD_LINK\n" +
        "(allow the install when your phone asks), then sign in " +
        (if (invite.isEmail) "with Google using ${invite.contact}" else "with this phone number") +
        " within $DAYS_VALID days to accept."

    /** Store an invite. Null on success, else a reason to show. */
    suspend fun invite(actorLevel: AccessLevel, key: String, level: AccessLevel, replaces: String? = null): String? = withContext(Dispatchers.IO) {
        val user = FirebaseAuth.getInstance().currentUser ?: return@withContext "You are not signed in"
        if (!actorLevel.canAssign(AccessLevel.VIEWER, level)) {
            return@withContext "Your access level does not allow inviting someone as ${level.label}"
        }
        val shop = CompanyRoot.isShop.value
        if (shop && (replaces != null || level == AccessLevel.OWNER)) return@withContext "A shop cannot send that invite"
        try {
            // The server checks the shop's name against its own record, so read it from there.
            val company = if (shop) {
                mapOf(
                    "cid" to CompanyRoot.idFor(),
                    "key" to key,
                    // Shown to the invited person; the server checks it is really this sender's.
                    "invitedByContact" to (user.phoneNumber?.takeIf { it.isNotBlank() } ?: user.email.orEmpty().lowercase()),
                    "companyName" to db.document(CompanyRoot.companyDoc()).get(Source.SERVER).await().getString("name").orEmpty()
                )
            } else {
                emptyMap()
            }
            val record = if (shop) shopInvites.document(shopInviteId(CompanyRoot.idFor(), key)) else invites.document(key)
            record.set(
                company + buildMap<String, Any> {
                    put("role", level.name)
                    put("invitedBy", user.uid)
                    put("invitedByName", nameOf(user))
                    put("invitedAt", FieldValue.serverTimestamp())
                    put("expiresAt", Timestamp(Date(System.currentTimeMillis() + DAYS_VALID * 86_400_000L)))
                    replaces?.let { put("replaces", it) }
                }
            ).await()
            com.sc.biap.data.company.Audit.log(
                (if (replaces != null) "Re-invited " else "Invited ") + key.substringAfter(':') + " as ${level.label}"
            )
            null
        } catch (e: Exception) {
            Log.w(TAG, "could not create invite: ${e.message}")
            "The invite was not created. Check your connection and try again"
        }
    }

    /** A buyer shop's invite text. */
    fun buyerMessageFor(invite: Invite, supplier: String): String = "${invite.invitedByName} has invited ${invite.buyerShopName} " +
        "to see $supplier's catalogue on BIAP. Download the app: $DOWNLOAD_LINK\n" +
        "(allow the install when your phone asks), then sign in " +
        (if (invite.isEmail) "with Google using ${invite.contact}" else "with this phone number") +
        " within $DAYS_VALID days to accept."

    /** Invite a buyer shop to see the designs chosen for it. Null on success, else a reason. */
    suspend fun inviteBuyer(key: String, shopName: String, supplierName: String): String? = withContext(Dispatchers.IO) {
        val user = FirebaseAuth.getInstance().currentUser ?: return@withContext "You are not signed in"
        if (shopName.isBlank()) return@withContext "Type the shop's name"
        try {
            invites.document(key).set(
                mapOf(
                    "kind" to "buyer",
                    "cid" to com.sc.biap.data.company.CompanyRoot.CID,
                    "buyerShopName" to shopName.trim(),
                    "supplierName" to supplierName,
                    "role" to AccessLevel.OWNER.name,
                    "invitedBy" to user.uid,
                    "invitedByName" to nameOf(user),
                    "invitedAt" to FieldValue.serverTimestamp(),
                    "expiresAt" to Timestamp(Date(System.currentTimeMillis() + DAYS_VALID * 86_400_000L))
                )
            ).await()
            com.sc.biap.data.company.Audit.log("Invited the shop ${shopName.trim()} (${key.substringAfter(':')}) as a buyer")
            null
        } catch (e: Exception) {
            Log.w(TAG, "could not create buyer invite: ${e.message}")
            "The invite was not created. Check your connection and try again"
        }
    }

    /** Invites not yet used and not expired. */
    suspend fun pending(): List<Invite> = withContext(Dispatchers.IO) {
        try {
            val now = Timestamp.now()
            // A shop may list only its own: the server refuses a query without the filter.
            val query = if (CompanyRoot.isShop.value) shopInvites.whereEqualTo("cid", CompanyRoot.idFor()) else invites
            query.get().await().documents
                .filter { (it.getTimestamp("expiresAt") ?: now) >= now }
                .map {
                    Invite(
                        key = it.getString("key") ?: it.id,
                        level = AccessLevel.fromName(it.getString("role")),
                        invitedByName = it.getString("invitedByName").orEmpty(),
                        replaces = it.getString("replaces"),
                        kind = it.getString("kind") ?: "staff",
                        buyerShopName = it.getString("buyerShopName"),
                        companyName = it.getString("companyName")
                    )
                }.sortedBy { it.contact }
        } catch (e: Exception) {
            Log.w(TAG, "could not list invites: ${e.message}")
            emptyList()
        }
    }

    suspend fun revoke(key: String): String? = withContext(Dispatchers.IO) {
        try {
            val record = if (CompanyRoot.isShop.value) shopInvites.document(shopInviteId(CompanyRoot.idFor(), key)) else invites.document(key)
            record.delete().await()
            com.sc.biap.data.company.Audit.log("Withdrew the invite for ${key.substringAfter(':')}")
            null
        } catch (e: Exception) {
            Log.w(TAG, "could not withdraw invite: ${e.message}")
            "Could not withdraw that invite. Check your connection and try again"
        }
    }

    // #endregion

    // #region 3. Helpers
    private fun nameOf(user: com.google.firebase.auth.FirebaseUser): String = user.displayName?.takeIf { it.isNotBlank() }
        ?: user.email?.substringBefore('@')?.takeIf { it.isNotBlank() }
        ?: user.phoneNumber
        ?: "An administrator"
    // #endregion
}
