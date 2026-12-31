/**
 * @file AccessManagementViewModel.kt
 * @description Lists the organisation and assigns levels, within what the actor may do.
 */
package com.sc.biap.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sc.biap.data.AccessLevel
import com.sc.biap.data.AccessLevelStore
import com.sc.biap.data.InviteStore
import com.sc.biap.data.OrgMember
import com.sc.biap.data.company.CompanyRoot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AccessManagementUiState(
    val myLevel: AccessLevel = AccessLevel.DEFAULT,
    val members: List<OrgMember> = emptyList(),
    val invites: List<InviteStore.Invite> = emptyList(),
    /** Who changed access, newest first. Owner and Admin only. */
    val activity: List<com.sc.biap.data.company.Audit.Entry> = emptyList(),
    val isLoading: Boolean = true,
    /** uid currently being written, so only that row shows a spinner. */
    val pendingUid: String? = null,
    val isInviting: Boolean = false,
    /**
     * Set once an invite is stored and the SMS is ready to hand to the messaging app.
     *
     * Carried in state rather than sent from here because the ViewModel has no Activity, and
     * because the message must never leave without the human pressing send.
     */
    val smsToSend: PendingSms? = null,
    val error: String? = null,
    /** Why the last invite was not created; the invite sheet stays open to show it. */
    val inviteError: String? = null,
    val lastChange: String? = null,
    /** With [lastChange]: the person as they are now, and the role Undo gives back. Only when access was added. */
    val undoRole: Pair<OrgMember, AccessLevel>? = null
)

/** An invite ready to send: by SMS to a number, or shared (WhatsApp, email) for a Google account. */
data class PendingSms(val phone: String, val body: String, val isEmail: Boolean = false)

class AccessManagementViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(AccessManagementUiState())
    val uiState: StateFlow<AccessManagementUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            val level = AccessLevelStore.current()
            val members = if (level.level.canManageAccess) AccessLevelStore.members() else emptyList()
            val invites = if (level.level.canManageAccess) InviteStore.pending().filter { it.kind == "staff" } else emptyList()
            val activity = if (level.level.canManageAccess) com.sc.biap.data.company.Audit.recent() else emptyList()
            _uiState.update {
                it.copy(
                    myLevel = level.level,
                    members = members,
                    invites = invites,
                    activity = activity,
                    isLoading = false,
                    // An empty list for a genuine manager means the read was refused or the
                    // rules are not published yet - worth saying, rather than showing an
                    // empty screen that looks like an organisation of one.
                    error = if (level.level.canManageAccess && members.isEmpty()) {
                        "No colleagues could be read. Check your connection and try again"
                    } else {
                        null
                    }
                )
            }
        }
    }

    /** Levels this actor may move [member] to. Empty means the row is not theirs to touch. */
    fun assignableLevels(member: OrgMember): List<AccessLevel> {
        val actor = _uiState.value.myLevel
        if (member.isSelf) return emptyList()
        return AccessLevel.entries.filter { actor.canOffer(member.level, it, CompanyRoot.isShop.value) }
    }

    fun assign(member: OrgMember, newLevel: AccessLevel) {
        if (newLevel == member.level) return
        viewModelScope.launch {
            _uiState.update { it.copy(pendingUid = member.uid, error = null, lastChange = null, undoRole = null) }
            val error = AccessLevelStore.assignRole(_uiState.value.myLevel, member, newLevel)
            if (error != null) {
                _uiState.update { it.copy(pendingUid = null, error = error) }
                return@launch
            }
            // Re-read rather than patching in place: the server is the authority on what
            // actually landed, and a local edit that quietly diverged from it would be
            // worse than a moment's delay.
            val members = AccessLevelStore.members()
            val activity = com.sc.biap.data.company.Audit.recent()
            // Taking access away was asked about first; adding it was one tap, so that gets the Undo.
            val added = member.level.loses(newLevel, CompanyRoot.isShop.value).isEmpty()
            _uiState.update {
                it.copy(
                    members = members,
                    activity = activity,
                    pendingUid = null,
                    lastChange = "${member.displayName} is now ${newLevel.withArticle()}",
                    undoRole = if (added) member.copy(level = newLevel) to member.level else null
                )
            }
        }
    }

    /** Levels this actor may invite someone in at: the same ones they could then give that person. */
    fun invitableLevels(): List<AccessLevel> {
        val actor = _uiState.value.myLevel
        return AccessLevel.entries.filter {
            actor.canOffer(AccessLevel.VIEWER, it, CompanyRoot.isShop.value)
        }
    }

    /**
     * Store an invite for a phone number or a Google account email, then hand the message to
     * the screen to send. The record is written FIRST, so a message can never promise access
     * that was not granted. [replaces] makes it a re-invite: the same person, new login.
     */
    fun invite(raw: String, level: AccessLevel, replaces: String? = null) {
        val key = InviteStore.keyFor(raw)
        if (key == null) {
            _uiState.update { it.copy(inviteError = "Enter a phone number or a Google account email") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isInviting = true, inviteError = null, lastChange = null, undoRole = null) }
            val error = InviteStore.invite(_uiState.value.myLevel, key, level, replaces)
            if (error != null) {
                _uiState.update { it.copy(isInviting = false, inviteError = error) }
                return@launch
            }
            val invites = InviteStore.pending().filter { it.kind == "staff" }
            val stored = invites.firstOrNull { it.key == key } ?: InviteStore.Invite(key, level, "", replaces)
            _uiState.update {
                it.copy(
                    invites = invites,
                    isInviting = false,
                    smsToSend = PendingSms(stored.contact, InviteStore.messageFor(stored), stored.isEmail),
                    lastChange = "Invited ${stored.contact} as ${level.label}"
                )
            }
        }
    }

    fun clearInviteError() {
        _uiState.update { it.copy(inviteError = null) }
    }

    /** Suspend, remove or reactivate someone. */
    fun setStatus(member: OrgMember, status: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(pendingUid = member.uid, error = null, lastChange = null, undoRole = null) }
            val error = AccessLevelStore.setStatus(_uiState.value.myLevel, member, status)
            val members = if (error == null) AccessLevelStore.members() else _uiState.value.members
            _uiState.update {
                it.copy(
                    members = members,
                    pendingUid = null,
                    error = error,
                    lastChange = if (error == null) {
                        "${member.displayName} " + when (status) {
                            "suspended" -> "is paused"
                            "removed" -> "has been removed"
                            else -> "has access again"
                        }
                    } else {
                        null
                    }
                )
            }
        }
    }

    /** May this actor change [member] at all (status, re-invite)? */
    fun canManage(member: OrgMember): Boolean = !member.isSelf && _uiState.value.myLevel.canAssign(member.level, member.level)

    fun revokeInvite(invite: InviteStore.Invite) {
        viewModelScope.launch {
            val error = InviteStore.revoke(invite.key)
            if (error != null) {
                _uiState.update { it.copy(error = error) }
                return@launch
            }
            _uiState.update {
                it.copy(
                    invites = it.invites.filterNot { existing -> existing.key == invite.key },
                    lastChange = "Invite for ${invite.contact} withdrawn",
                    undoRole = null
                )
            }
        }
    }

    /** Called once the messaging app has been opened, so it is not opened again on recompose. */
    fun smsHandedOff() {
        _uiState.update { it.copy(smsToSend = null) }
    }

    /** Called once a change's message has been shown - the moment to bring the log up to date. */
    fun clearMessages() {
        val changed = _uiState.value.lastChange != null
        _uiState.update { it.copy(error = null, lastChange = null, undoRole = null) }
        if (changed && _uiState.value.myLevel.canManageAccess) {
            viewModelScope.launch {
                val activity = com.sc.biap.data.company.Audit.recent()
                _uiState.update { it.copy(activity = activity) }
            }
        }
    }
}
