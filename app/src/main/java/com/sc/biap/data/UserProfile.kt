/**
 * @file UserProfile.kt
 * @description Who a person is, and what they are allowed to do.
 *
 * THESE TWO THINGS ARE STORED IN DIFFERENT PLACES, ON PURPOSE:
 *
 *   Personal details - name, age, designation, photo - are the user's own data. They ride
 *   with the catalogue in the same Google Drive appDataFolder, so they restore on reinstall
 *   through machinery that already works.
 *
 *   [AccessLevel] does NOT. A role kept in the user's own private folder would be a role the
 *   user can edit, and "assigned by an admin" would be decoration - anyone could promote
 *   themselves by editing their own file. It lives in Firestore under users/{uid}, where a
 *   security rule can permit the owner to read it while only an admin may write it.
 *
 *   That split is the whole reason a role is trustworthy. It is deliberately the ONLY thing
 *   kept outside Drive, so the second source stays as small as possible.
 */
package com.sc.biap.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Serializable
@Immutable
data class UserProfile(
    val firstName: String = "",
    val lastName: String = "",
    /** Blank when not given. Stored as text so an unanswered age is not a misleading 0. */
    val age: String = "",
    val designation: String = "",
    /**
     * Either a DriveImageStore key for a photo the user chose, or an https URL taken from
     * their Google account. Both are loadable directly; which one it is does not matter to
     * anything downstream.
     */
    val photoRef: String? = null,
    val updatedAt: Long = 0L
) {
    val fullName: String get() = listOf(firstName, lastName).filter { it.isNotBlank() }.joinToString(" ")

    val isEmpty: Boolean
        get() = firstName.isBlank() && lastName.isBlank() &&
            age.isBlank() && designation.isBlank() && photoRef.isNullOrBlank()
}

/**
 * What a person may do. Assigned by an admin, never chosen by the person themselves.
 *
 * Ordered from most to least privileged so comparisons stay readable, and stored by name
 * rather than ordinal - inserting a level later must not silently re-grade everybody.
 */

/**
 * The organisation, most privileged first.
 *
 * [tier] carries the hierarchy rather than the declaration order, because Manager and
 * Accountant are PEERS - both sit exactly one level below Admin, neither above the other.
 * Listing one before the other is a display choice, and using ordinal as rank would quietly
 * turn that choice into a demotion.
 */
enum class AccessLevel(val label: String, val description: String, val tier: Int) {
    OWNER("Owner", "Everything. Appoints Owners and Admins", tier = 0),
    ADMIN("Admin", "Everything, and manages everyone below Admin", tier = 1),
    MANAGER("Manager", "Designs, stock, orders, prices and the workshop", tier = 2),
    ACCOUNTANT("Accountant", "Looks at designs and stock; sees and edits prices", tier = 2),
    STAFF("Staff", "Designs, stock and orders. No prices, no workshop", tier = 3),

    // Also the fail-closed answer when a role cannot be read: it grants the least possible,
    // so an outage can never hand out edit rights.
    VIEWER("Viewer", "Looks at designs and stock. No prices, no workshop", tier = 99);

    /** [description] for the place it is read in: a buyer shop has no workshop to mention. */
    fun describe(shop: Boolean): String = when {
        !shop -> description
        this == MANAGER -> "Designs, stock, orders and prices"
        this == STAFF -> "Designs, stock and orders. No prices"
        this == VIEWER -> "Looks at designs and stock. No prices"
        else -> description
    }

    /** May manage people at all. Mirrors managesPeople() in firestore.rules. */
    val canManageAccess: Boolean get() = this == OWNER || this == ADMIN

    // What each role may do. Mirrors firestore.rules, which is what actually enforces it:
    // these only stop the app offering what the server would refuse.
    val canEditCatalogue: Boolean get() = this in setOf(OWNER, ADMIN, MANAGER, STAFF)
    val canSeePrices: Boolean get() = this in setOf(OWNER, ADMIN, MANAGER, ACCOUNTANT)
    val canSeeWorkshop: Boolean get() = this in setOf(OWNER, ADMIN, MANAGER)

    /** WhatsApp card, catalogue PDF, QR labels. */
    val canShare: Boolean get() = this in setOf(OWNER, ADMIN, MANAGER)

    /**
     * Whether this level may move [target] to [newLevel]. Mirrors canAssign() in
     * firestore.rules: an Owner sets anything; an Admin works only below Admin.
     */
    fun canAssign(target: AccessLevel, newLevel: AccessLevel): Boolean = when (this) {
        OWNER -> true
        ADMIN -> !target.canManageAccess && !newLevel.canManageAccess
        else -> false
    }

    /** [canAssign], less what only a shop refuses: it has one Owner, its founder. */
    fun canOffer(target: AccessLevel, newLevel: AccessLevel, shop: Boolean): Boolean = canAssign(target, newLevel) && !(shop && newLevel == OWNER && target != OWNER)

    companion object {
        /** Until a role is read: the least possible. */
        val DEFAULT = VIEWER

        fun fromName(raw: String?): AccessLevel = when (raw?.trim()?.uppercase()) {
            "SUPER_ADMIN" -> OWNER
            "SUPPORT_STAFF" -> STAFF
            else -> entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: DEFAULT
        }
    }
}

/**
 * A person in the organisation as an access-manager sees them.
 *
 * Carries only what is needed to tell one colleague from another when assigning a role.
 * Their age, designation and photo stay in their own Drive folder and are none of an
 * admin's business.
 */
data class OrgMember(
    val uid: String,
    val displayName: String,
    val contact: String,
    val level: AccessLevel,
    val isSelf: Boolean,
    /** active, suspended or removed. */
    val status: String = "active"
)
