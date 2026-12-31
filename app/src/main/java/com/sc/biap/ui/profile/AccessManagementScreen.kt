/**
 * @file AccessManagementScreen.kt
 * @description Assign access levels to colleagues, within what the actor is allowed to do.
 *
 * The screen only ever OFFERS what the server would accept. Every restriction shown here -
 * an Admin unable to promote another Admin, nobody able to change their own level - is also
 * enforced in firestore.rules. This is the courtesy layer; that file is the security.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. SCREEN
 * 3. LIST SECTIONS
 * 4. MEMBER AND INVITE SHEETS
 * 5. PIECES
 */
package com.sc.biap.ui.profile

// #region 1. Imports
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumExtendedFloatingActionButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sc.biap.data.AccessLevel
import com.sc.biap.data.InviteStore
import com.sc.biap.data.OrgMember
import com.sc.biap.security.AppLock
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthField
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.components.AtelierSheet
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.EmptyState
import com.sc.biap.ui.components.ErrorState
import com.sc.biap.ui.components.FabClearance
import com.sc.biap.ui.components.LoadingState
import com.sc.biap.ui.components.ScreenScaffold
import com.sc.biap.ui.components.SectionHeader
import com.sc.biap.ui.components.isShortWindow
import com.sc.biap.ui.components.itemMotion
import com.sc.biap.ui.components.showUndo
import com.sc.biap.util.dateTimeText
import com.sc.biap.util.isOnline
// #endregion

private val RowSpinnerSize = 20.dp
private val LockedIconSize = 18.dp
private val AvatarSize = 48.dp

/** Text larger than this leaves no room for the role beside a name. */
private const val ROLE_BELOW_FONT_SCALE = 1.15f

// #region 2. Screen

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AccessManagementScreen(
    onBack: () -> Unit,
    onMoveCompany: () -> Unit = {},
    onBuyers: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: AccessManagementViewModel = viewModel { AccessManagementViewModel() }
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val companyPrefix by com.sc.biap.data.company.CompanyRoot.prefix.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    // People and invites are held by id, so an open sheet or question survives turning the phone.
    var showInviteDialog by rememberSaveable { mutableStateOf(false) }
    var reinviting by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(state.error, state.lastChange) {
        val message = state.error ?: state.lastChange
        if (message != null) {
            val undo = state.undoRole.takeIf { state.error == null }
            if (undo == null) {
                snackbarHostState.showSnackbar(message)
            } else {
                snackbarHostState.showUndo(message) { viewModel.assign(undo.first, undo.second) }
            }
            viewModel.clearMessages()
        }
    }

    // True only between opening the messaging app and coming back, so the app-lock bracket
    // below is released exactly once. Releasing on every resume would decrement a counter
    // this screen never incremented, and could cancel a bracket some other flow was relying
    // on - the counter exists precisely so overlapping flows do not clear each other.
    var awaitingSmsReturn by remember { mutableStateOf(false) }

    // Hand the finished invite to the messaging app. The app composes; the human sends.
    LaunchedEffect(state.smsToSend) {
        val sms = state.smsToSend ?: return@LaunchedEffect
        // Created: only now may the invite sheet close.
        showInviteDialog = false
        reinviting = null
        val intent = if (sms.isEmail) {
            // A Google account has no SMS: share the invite (WhatsApp, email ...) instead.
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, sms.body)
                },
                "Send the invite"
            )
        } else {
            Intent(Intent.ACTION_SENDTO, "smsto:${sms.phone}".toUri()).apply { putExtra("sms_body", sms.body) }
        }
        // Leaving for the SMS app looks exactly like leaving BIAP, and without this the
        // fingerprint prompt greets you on the way back.
        AppLock.beginTrustedFlow()
        val opened = runCatching { context.startActivity(intent) }.isSuccess
        if (opened) {
            awaitingSmsReturn = true
        } else {
            AppLock.endTrustedFlow()
            // No messaging app at all. The invite is already stored and still valid, so say
            // what happened rather than letting it look like nothing did.
            snackbarHostState.showSnackbar(
                "Invite saved, but no messaging app opened. Send them the number yourself."
            )
        }
        viewModel.smsHandedOff()
    }

    // Returning from the messaging app closes the bracket opened above.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && awaitingSmsReturn) {
                AppLock.endTrustedFlow()
                awaitingSmsReturn = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            // Leaving the screen mid-flow must not strand the lock permanently open.
            if (awaitingSmsReturn) AppLock.endTrustedFlow()
        }
    }

    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var pausing by rememberSaveable { mutableStateOf<String?>(null) }
    var withdrawing by rememberSaveable { mutableStateOf<String?>(null) }
    var demoting by rememberSaveable { mutableStateOf<Pair<String, AccessLevel>?>(null) }
    fun person(uid: String?) = state.members.firstOrNull { it.uid == uid }

    if (showInviteDialog) {
        InviteSheet(
            levels = viewModel.invitableLevels(),
            isSending = state.isInviting,
            error = state.inviteError,
            onDismiss = {
                showInviteDialog = false
                viewModel.clearInviteError()
            },
            onInvite = { contact, level -> viewModel.invite(contact, level) }
        )
    }

    // Account recovery: the same person, on a new number or Google account, keeping their role.
    person(reinviting)?.let { member ->
        InviteSheet(
            levels = listOf(member.level),
            isSending = state.isInviting,
            error = state.inviteError,
            title = "Re-invite ${member.displayName}",
            note = "For a lost phone, a new number or a forgotten Google account. They come back " +
                "as the same person, with the same role, and their old sign-in stops working.",
            onDismiss = {
                reinviting = null
                viewModel.clearInviteError()
            },
            onInvite = { contact, level -> viewModel.invite(contact, level, replaces = member.uid) }
        )
    }

    // Held by id and looked up each time, so the sheet never shows a stale copy of someone.
    var openUid by rememberSaveable { mutableStateOf<String?>(null) }
    val shop = com.sc.biap.ui.isShop()
    person(openUid)?.let { member ->
        MemberSheet(
            member = member,
            assignable = if (member.status == "active") viewModel.assignableLevels(member) else emptyList(),
            onDismiss = { openUid = null },
            onAssign = {
                openUid = null
                if (member.level.loses(it, shop).isNotEmpty()) demoting = member.uid to it else viewModel.assign(member, it)
            },
            onStatus = {
                openUid = null
                if (it == "suspended") pausing = member.uid else viewModel.setStatus(member, it)
            },
            onReinvite = {
                openUid = null
                reinviting = member.uid
            },
            onRemove = {
                openUid = null
                removing = member.uid
            }
        )
    }

    person(removing)?.let { member ->
        AlertDialog(
            onDismissRequest = { removing = null },
            icon = { Icon(Icons.Default.PersonRemove, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Remove ${member.displayName}?") },
            text = {
                Text(
                    if (com.sc.biap.ui.isShop()) {
                        "They lose access to the shop at once. Their past changes stay in the records under their name. You can give them access again later."
                    } else {
                        "They lose access to the company at once. Their past changes stay in the records under their name. You can invite them again later."
                    }
                )
            },
            confirmButton = {
                Button(
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    onClick = {
                        removing = null
                        viewModel.setStatus(member, "removed")
                    }
                ) { Text("Remove") }
            },
            dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = { removing = null }) { Text("Cancel") } }
        )
    }

    person(pausing)?.let { member ->
        DangerDialog(
            title = "Pause ${member.displayName}'s access?",
            body = "They cannot use the app until you give access again",
            verb = "Pause access",
            onDismiss = { pausing = null },
            onConfirm = {
                pausing = null
                viewModel.setStatus(member, "suspended")
            }
        )
    }

    demoting?.let { (uid, level) ->
        val member = person(uid) ?: return@let
        DangerDialog(
            title = "Change ${member.displayName} to ${level.label}?",
            body = member.level.lossText(level, com.sc.biap.ui.isShop()),
            verb = "Change role",
            onDismiss = { demoting = null },
            onConfirm = {
                demoting = null
                viewModel.assign(member, level)
            }
        )
    }

    state.invites.firstOrNull { it.key == withdrawing }?.let { invite ->
        DangerDialog(
            title = "Withdraw this invite?",
            body = "${invite.contact} can no longer join with it. You can invite them again",
            verb = "Withdraw",
            onDismiss = { withdrawing = null },
            onConfirm = {
                withdrawing = null
                viewModel.revokeInvite(invite)
            }
        )
    }

    val listState = rememberLazyListState()
    val atTop by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }
    val short = isShortWindow()

    ScreenScaffold(
        title = "Team access",
        onBack = onBack,
        modifier = modifier,
        subtitle = state.members.count { it.status == "active" }
            .takeIf { !state.isLoading && state.myLevel.canManageAccess }
            ?.let { if (it == 1) "1 person with access" else "$it people with access" },
        floatingActionButton = {
            if (state.myLevel.canManageAccess) {
                MediumExtendedFloatingActionButton(
                    onClick = { showInviteDialog = true },
                    expanded = atTop && !short,
                    icon = {
                        if (state.isInviting) {
                            LoadingIndicator(Modifier.size(RowSpinnerSize))
                        } else {
                            Icon(Icons.Default.PersonAdd, contentDescription = "Invite")
                        }
                    },
                    text = { Text("Invite") }
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            when {
                state.isLoading -> LoadingState()

                // Reached without permission - possible if a level changed while the screen
                // was open. Says so plainly rather than showing an empty list.
                !state.myLevel.canManageAccess -> EmptyState(
                    Icons.Default.Lock,
                    "Only Owners and Admins can manage access",
                    "Ask an Owner or Admin to change access levels"
                )

                else -> LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = AtelierSpacing.Base,
                        end = AtelierSpacing.Base,
                        top = AtelierSpacing.Compact,
                        bottom = FabClearance
                    ),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
                ) {
                    shortcuts(
                        // Stage 1 of buyers-and-companies: shown to an Owner until the move is done.
                        onMoveCompany = onMoveCompany.takeIf { state.myLevel == AccessLevel.OWNER && companyPrefix == "" },
                        onBuyers = onBuyers.takeIf { companyPrefix == com.sc.biap.data.company.CompanyRoot.MOVED_TO + "/" }
                    )

                    item(key = "role") {
                        // Said quietly: the team below is what the screen is opened for.
                        Text(
                            "You are ${state.myLevel.label}. " + if (com.sc.biap.ui.isShop()) {
                                "You can invite your employees, choose what each one may do, and pause or remove them."
                            } else if (state.myLevel == AccessLevel.OWNER) {
                                "You can change anyone's role, including Owners and Admins."
                            } else {
                                "You can manage everyone below Admin. Only an Owner can appoint or change an Owner or Admin."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = AtelierSpacing.Compact)
                        )
                    }

                    if (state.members.isEmpty()) {
                        item(key = "empty") {
                            ErrorState("No colleagues could be read", viewModel::refresh, Modifier.fillMaxWidth(), scrollable = false)
                        }
                    }
                    members("Team", state.members.filter { it.status == "active" }, state, viewModel) { openUid = it.uid }
                    members("Paused or removed", state.members.filter { it.status != "active" }, state, viewModel) { openUid = it.uid }

                    if (state.invites.isNotEmpty()) {
                        header("Invited, not yet joined")
                        itemsIndexed(state.invites, key = { _, it -> "invite:${it.key}" }) { i, invite ->
                            InviteRow(invite, i, state.invites.size, itemMotion()) { withdrawing = invite.key }
                        }
                    }

                    // Nobody can edit or delete these - not even an Owner.
                    if (state.activity.isNotEmpty()) {
                        header("Activity")
                        itemsIndexed(state.activity) { i, entry ->
                            SegmentedListItem(
                                modifier = itemMotion(),
                                shapes = ListItemDefaults.segmentedShapes(i, state.activity.size),
                                colors = rowColors(),
                                supportingContent = {
                                    Text(dateTimeText(context, entry.at) + " · " + entry.byName)
                                }
                            ) { Text(entry.what, style = MaterialTheme.typography.titleMediumEmphasized) }
                        }
                    }
                }
            }
        }
    }
}
// #endregion

/** What moving to [new] takes away, in words that follow "They can no longer". A shop has no workshop. */
internal fun AccessLevel.loses(new: AccessLevel, shop: Boolean): List<String> = listOfNotNull(
    "invite or manage people".takeIf { canManageAccess && !new.canManageAccess },
    "appoint Owners and Admins".takeIf { this == AccessLevel.OWNER && new != AccessLevel.OWNER },
    "change designs, stock or orders".takeIf { canEditCatalogue && !new.canEditCatalogue },
    "see prices".takeIf { canSeePrices && !new.canSeePrices },
    "use the workshop".takeIf { !shop && canSeeWorkshop && !new.canSeeWorkshop },
    "share catalogues or print labels".takeIf { canShare && !new.canShare }
)

/** "a Manager", "an Owner"; Staff takes no article. */
internal fun AccessLevel.withArticle(): String = when {
    this == AccessLevel.STAFF -> label
    label.first() in "AEIOU" -> "an $label"
    else -> "a $label"
}

/** The whole consequence, e.g. "They can no longer see prices or use the workshop." */
internal fun AccessLevel.lossText(new: AccessLevel, shop: Boolean): String {
    val lost = loses(new, shop)
    val list = if (lost.size < 2) lost.joinToString("") else lost.dropLast(1).joinToString(", ") + " or " + lost.last()
    return "They can no longer $list. You can change their role again later."
}

// #region 3. List sections
private fun LazyListScope.header(title: String) {
    item(key = "header:$title") { SectionHeader(title) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun LazyListScope.shortcuts(onMoveCompany: (() -> Unit)?, onBuyers: (() -> Unit)?) {
    val rows = listOfNotNull(
        onMoveCompany?.let { Shortcut("Company move", "One step before buyer logins: move your records to their new place", Icons.Default.SyncAlt, it) },
        onBuyers?.let { Shortcut("Buyers", "Invite shops and choose which designs each one sees", Icons.Default.Storefront, it) }
    )
    itemsIndexed(rows, key = { _, it -> it.title }) { i, row ->
        SegmentedListItem(
            onClick = row.open,
            shapes = ListItemDefaults.segmentedShapes(i, rows.size),
            colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            leadingContent = { Badge(MaterialShapes.Cookie12Sided.toShape(), MaterialTheme.colorScheme.secondaryContainer) { Icon(row.icon, contentDescription = null) } },
            trailingContent = { Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null) },
            supportingContent = { Text(row.about) }
        ) { Text(row.title, style = MaterialTheme.typography.titleMediumEmphasized) }
    }
}

private class Shortcut(val title: String, val about: String, val icon: ImageVector, val open: () -> Unit)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun LazyListScope.members(
    title: String,
    people: List<OrgMember>,
    state: AccessManagementUiState,
    viewModel: AccessManagementViewModel,
    onOpen: (OrgMember) -> Unit
) {
    if (people.isEmpty()) return
    header(title)
    itemsIndexed(people, key = { _, it -> it.uid }) { i, member ->
        val pending = state.pendingUid == member.uid
        val shapes = ListItemDefaults.segmentedShapes(i, people.size)
        val active = member.status == "active"
        val avatar: @Composable () -> Unit = {
            Badge(
                MaterialShapes.Sunny.toShape(),
                if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest
            ) { Text(member.displayName.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMediumEmphasized) }
        }
        val role: @Composable () -> Unit = {
            RoleTag(member, pending, locked = active && !member.isSelf && viewModel.assignableLevels(member).isEmpty())
        }
        // With large text the role goes under the address, which would otherwise break in the middle.
        val below = LocalDensity.current.fontScale > ROLE_BELOW_FONT_SCALE
        val overline: (@Composable () -> Unit)? = if (active) {
            null
        } else {
            { Text(if (member.status == "suspended") "Paused" else "Removed", color = MaterialTheme.colorScheme.error) }
        }
        val contact: (@Composable () -> Unit)? = if (member.contact.isBlank() && !below) {
            null
        } else {
            {
                Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro)) {
                    if (member.contact.isNotBlank()) Text(member.contact)
                    if (below) role()
                }
            }
        }
        val name: @Composable () -> Unit = {
            Text(member.displayName + if (member.isSelf) " (you)" else "", style = MaterialTheme.typography.titleMediumEmphasized)
        }
        if (viewModel.canManage(member) && !pending) {
            SegmentedListItem(
                modifier = itemMotion(),
                onClick = { onOpen(member) },
                shapes = shapes,
                colors = rowColors(),
                leadingContent = avatar,
                trailingContent = if (below) null else role,
                overlineContent = overline,
                supportingContent = contact
            ) { name() }
        } else {
            SegmentedListItem(
                modifier = itemMotion(),
                shapes = shapes,
                colors = rowColors(),
                leadingContent = avatar,
                trailingContent = if (below) null else role,
                overlineContent = overline,
                supportingContent = contact
            ) { name() }
        }
    }
}

/**
 * One outstanding invite.
 *
 * Shown alongside the members so a manager can see the whole organisation - joined and
 * pending - in one place, rather than wondering whether an invite was ever sent.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InviteRow(invite: InviteStore.Invite, index: Int, count: Int, modifier: Modifier = Modifier, onRevoke: () -> Unit) {
    SegmentedListItem(
        modifier = modifier,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = rowColors(),
        leadingContent = {
            Badge(MaterialShapes.Flower.toShape(), MaterialTheme.colorScheme.tertiaryContainer) {
                Icon(if (invite.isEmail) Icons.Default.AlternateEmail else Icons.Default.Phone, contentDescription = null)
            }
        },
        trailingContent = { TextButton(shapes = ButtonDefaults.shapes(), onClick = onRevoke) { Text("Withdraw") } },
        supportingContent = {
            Text(
                (if (invite.replaces != null) "Re-invite · " else "") + "Will join as ${invite.level.label}" +
                    if (invite.isEmail) " · Google account" else " · phone"
            )
        }
    ) { Text(invite.contact, style = MaterialTheme.typography.titleMediumEmphasized) }
}
// #endregion

// #region 4. Member and invite sheets

/** Everything that can be done to one person: their role, and their access. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MemberSheet(
    member: OrgMember,
    assignable: List<AccessLevel>,
    onDismiss: () -> Unit,
    onAssign: (AccessLevel) -> Unit,
    onStatus: (String) -> Unit,
    onReinvite: () -> Unit,
    onRemove: () -> Unit
) {
    AtelierSheet(onDismiss) {
        Text(member.displayName, style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.semantics { heading() })
        if (member.contact.isNotBlank()) Text(member.contact, color = MaterialTheme.colorScheme.onSurfaceVariant)

        SectionHeader("Role")
        if (assignable.isEmpty()) {
            Text("Give access again before changing the role", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LevelList(assignable, member.level, onAssign)
        }

        SectionHeader("Access")
        val shop = com.sc.biap.ui.isShop()
        val removeLabel = if (shop) "Remove from shop" else "Remove from company"
        val actions = listOfNotNull(
            if (member.status == "active") "Pause access" to { onStatus("suspended") } else "Give access again" to { onStatus("active") },
            // A shop has no re-invite: one login stays with one person.
            if (shop) null else "Re-invite (new number or account)" to onReinvite,
            if (member.status != "removed") removeLabel to onRemove else null
        )
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            actions.forEachIndexed { i, (label, act) ->
                val removal = label == removeLabel
                SegmentedListItem(
                    onClick = act,
                    shapes = ListItemDefaults.segmentedShapes(i, actions.size),
                    colors = ListItemDefaults.segmentedColors(
                        containerColor = if (removal) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                ) { Text(label, style = MaterialTheme.typography.titleMediumEmphasized) }
            }
        }
    }
}

/**
 * Compose an invite: a number, and the level they arrive at.
 *
 * The level list is only what this actor could assign directly, so an invite cannot be used
 * to hand out something they had no authority to give.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InviteSheet(
    levels: List<AccessLevel>,
    isSending: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onInvite: (String, AccessLevel) -> Unit,
    title: String = "Invite someone",
    note: String = "They sign in with exactly this number (SMS code) or this Google account. " +
        "The invite lasts 7 days; your messaging app opens with it ready to send."
) {
    val contact = rememberTextFieldState()
    var level by rememberSaveable { mutableStateOf(levels.firstOrNull { it == AccessLevel.STAFF } ?: levels.lastOrNull() ?: AccessLevel.STAFF) }
    val context = LocalContext.current
    var offline by remember { mutableStateOf(false) }
    val problem = if (offline) "You are offline. Connect to the internet to create an invite" else error
    AtelierSheet(onDismiss, openFully = true, busy = isSending, dirty = contact.text.isNotEmpty()) {
        Text(title, style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.semantics { heading() })
        AuthField(
            contact,
            "Phone number or Google email",
            required = true,
            isError = problem != null,
            errorText = problem,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
            supportingText = "For example 98765 43210 or name@gmail.com",
            container = MaterialTheme.colorScheme.surfaceContainerHighest
        )
        SectionHeader("Joins as")
        LevelList(levels, level) { level = it }
        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AuthErrorLine(problem.orEmpty())
        AuthPrimaryAction(
            label = "Create invite",
            loadingLabel = "Creating…",
            isLoading = isSending,
            enabled = true,
            onClick = {
                offline = !isOnline(context)
                if (!offline) onInvite(contact.text.toString(), level)
            }
        )
        TextButton(shapes = ButtonDefaults.shapes(), enabled = !isSending, onClick = onDismiss, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Cancel")
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LevelList(levels: List<AccessLevel>, chosen: AccessLevel, onChoose: (AccessLevel) -> Unit) {
    val shop = com.sc.biap.ui.isShop()
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        levels.forEachIndexed { i, option ->
            SegmentedListItem(
                selected = option == chosen,
                onClick = { onChoose(option) },
                shapes = ListItemDefaults.segmentedShapes(i, levels.size),
                colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                supportingContent = { Text(option.describe(shop)) },
                // Told by more than the row's colour.
                trailingContent = { RadioButton(selected = option == chosen, onClick = null) }
            ) { Text(option.label, style = MaterialTheme.typography.titleMediumEmphasized) }
        }
    }
}
// #endregion

// #region 5. Pieces
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun rowColors() = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)

@Composable
private fun Badge(shape: Shape, color: Color, content: @Composable () -> Unit) {
    Box(Modifier.size(AvatarSize).clip(shape).background(color), contentAlignment = Alignment.Center) { content() }
}

/** The person's role; a lock where only an Owner can change it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RoleTag(member: OrgMember, pending: Boolean, locked: Boolean) {
    if (pending) {
        LoadingIndicator(Modifier.size(RowSpinnerSize))
        return
    }
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = AtelierSpacing.Compact, vertical = AtelierSpacing.Micro),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro)
    ) {
        if (locked) {
            Icon(
                Icons.Default.Lock,
                // Explains WHY it is locked; "you cannot edit this" without a reason
                // reads as a bug rather than a rule. The line above the team says it too.
                contentDescription = "Only an Owner can change this role",
                modifier = Modifier.size(LockedIconSize),
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
        Text(member.level.label, style = MaterialTheme.typography.labelLargeEmphasized, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}
// #endregion
