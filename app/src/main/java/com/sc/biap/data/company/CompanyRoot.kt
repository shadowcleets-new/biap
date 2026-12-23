/**
 * @file CompanyRoot.kt
 * @description Where the company's records live in Firestore: the original top-level
 *   layout, or companies/main/... once the Owner has moved it (stage 1 of
 *   buyers-and-companies). Every Firestore path in the app is relative ("designs/x",
 *   "members/uid") and goes through [path]. The old company/main document always exists
 *   and is readable by anyone signed in, so it carries the pointer: movedTo.
 */
package com.sc.biap.data.company

// #region Imports
import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
// #endregion

object CompanyRoot {
    // ponytail: one supplier company ("main") until traders become suppliers in stage 6.
    const val CID = "main"
    const val LEGACY_COMPANY = "company/main"
    const val MOVED_TO = "companies/$CID"

    private val _prefix = MutableStateFlow<String?>(null)

    /** "" before the move, "companies/main/" after, null while not yet known or signed out. */
    val prefix: StateFlow<String?> = _prefix.asStateFlow()

    private val _isShop = MutableStateFlow(false)

    /** True when the signed-in person belongs to a buyer shop rather than the main company. */
    val isShop: StateFlow<Boolean> = _isShop.asStateFlow()

    private var listeners = listOf<ListenerRegistration>()
    private var movedTo: String? = null
    private var shop: String? = null
    private var movedKnown = false
    private var shopKnown = false
    private var followed: String? = null

    /**
     * Follows, live, where this person's company lives: users/{uid}.company names a buyer
     * shop (stage 3); otherwise company/main.movedTo says whether the main company has moved.
     */
    @Synchronized
    fun follow(uid: String?) {
        listeners.forEach { it.remove() }
        listeners = emptyList()
        movedTo = null
        shop = null
        movedKnown = false
        shopKnown = false
        followed = uid
        // Unknown until both answer: the last account's company is never this one's.
        _prefix.value = null
        if (uid == null) {
            _isShop.value = false
            return
        }
        val db = FirebaseFirestore.getInstance()
        listeners = listOf(
            db.document(LEGACY_COMPANY).addSnapshotListener { snap, error ->
                if (error != null) {
                    Log.w("CompanyRoot", "company/main unreadable: ${error.message}")
                    return@addSnapshotListener
                }
                movedTo = snap?.getString("movedTo")
                movedKnown = true
                publish()
            },
            db.document("users/$uid").addSnapshotListener { snap, error ->
                if (error != null) {
                    Log.w("CompanyRoot", "users/$uid unreadable: ${error.message}")
                    return@addSnapshotListener
                }
                shop = snap?.getString("company")
                shopKnown = true
                publish()
            }
        )
    }

    // Only once both have answered: a buyer must never be shown the main company first.
    private fun publish() {
        if (!movedKnown || !shopKnown) return
        _isShop.value = !shop.isNullOrBlank()
        _prefix.value = prefixFor(movedTo, shop)
    }

    /** The prefix, only once it is known for [uid] and nobody else. */
    @Synchronized
    fun prefixOf(uid: String): String? = _prefix.value.takeIf { followed == uid }

    fun prefixFor(movedTo: String?, shop: String? = null): String = when {
        !shop.isNullOrBlank() -> "companies/$shop/"
        movedTo.isNullOrBlank() -> ""
        else -> "$movedTo/"
    }

    fun path(relative: String, prefix: String = _prefix.value.orEmpty()): String = prefix + relative

    fun relative(full: String, prefix: String = _prefix.value.orEmpty()): String = full.removePrefix(prefix)

    /** The company's id: "main", or the shop's. */
    fun idFor(prefix: String = _prefix.value.orEmpty()): String = companyDoc(prefix).substringAfterLast('/')

    /** The company document: company/main before the move, companies/main after. */
    fun companyDoc(prefix: String = _prefix.value.orEmpty()): String = if (prefix.isEmpty()) LEGACY_COMPANY else prefix.removeSuffix("/")
}
