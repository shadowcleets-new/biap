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
    // ponytail: one company until stage 3 brings buyer shops and userCompanies.
    const val CID = "main"
    const val LEGACY_COMPANY = "company/main"
    const val MOVED_TO = "companies/$CID"

    private val _prefix = MutableStateFlow<String?>(null)

    /** "" before the move, "companies/main/" after, null while not yet known or signed out. */
    val prefix: StateFlow<String?> = _prefix.asStateFlow()

    private var listener: ListenerRegistration? = null

    /** Follows company/main.movedTo live, so every phone switches the moment the move finishes. */
    @Synchronized
    fun follow(signedIn: Boolean) {
        listener?.remove()
        listener = null
        if (!signedIn) {
            _prefix.value = null
            return
        }
        listener = FirebaseFirestore.getInstance().document(LEGACY_COMPANY).addSnapshotListener { snap, error ->
            if (error != null) {
                Log.w("CompanyRoot", "company/main unreadable: ${error.message}")
                return@addSnapshotListener
            }
            // A company that does not exist yet is the old layout: "Set up" creates it there.
            _prefix.value = prefixFor(snap?.getString("movedTo"))
        }
    }

    fun prefixFor(movedTo: String?): String = if (movedTo.isNullOrBlank()) "" else "$movedTo/"

    fun path(relative: String, prefix: String = _prefix.value.orEmpty()): String = prefix + relative

    fun relative(full: String, prefix: String = _prefix.value.orEmpty()): String = full.removePrefix(prefix)

    /** The company document: company/main before the move, companies/main after. */
    fun companyDoc(prefix: String = _prefix.value.orEmpty()): String =
        if (prefix.isEmpty()) LEGACY_COMPANY else prefix.removeSuffix("/")
}
