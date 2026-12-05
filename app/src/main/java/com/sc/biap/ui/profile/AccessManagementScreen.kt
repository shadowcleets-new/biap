/**
 * @file AccessManagementScreen.kt
 * @description Assign access levels to colleagues, within what the actor is allowed to do.
 *
 * The screen only ever OFFERS what the server would accept. Every restriction shown here -
 * an Admin unable to promote another Admin, nobody able to change their own level - is also
 * enforced in firestore.rules. This is the courtesy layer; that file is the security.
 */
package com.sc.biap.ui.profile

import android.content.Intent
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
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
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.bodyMediumStrong
import com.sc.biap.theme.labelLargeStrong
import com.sc.biap.theme.titleLargeStrong

private val RowSpinnerSize = 20.dp
private val LockedIconSize = 18.dp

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
    var showInviteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.error, state.lastChange) {
        val message = state.error ?: state.lastChange
        if (message != null) {
            snackbarHostState.showSnackbar(message)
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

    var reinviting by remember { mutableStateOf<OrgMember?>(null) }
    var removing by remember { mutableStateOf<OrgMember?>(null) }

    if (showInviteDialog) {
        InviteDialog(
            levels = viewModel.invitableLevels(),
            isSending = state.isInviting,
            onDismiss = { showInviteDialog = false },
            onInvite = { contact, level ->
                showInviteDialog = false
                viewModel.invite(contact, level)
            }
        )
    }

    // Account recovery: the same person, on a new number or Google account, keeping their role.
    reinviting?.let { member ->
        InviteDialog(
            levels = listOf(member.level),
            isSending = state.isInviting,
            title = "Re-invite ${member.displayName}",
            note = "For a lost phone, a new number or a forgotten Google account. They come back " +
                "as the same person, with the same role, and their old sign-in stops working.",
            onDismiss = { reinviting = null },
            onInvite = { contact, level ->
                reinviting = null
                viewModel.invite(contact, level, replaces = member.uid)
            }
        )
    }

    removing?.let { member ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${member.displayName}?") },
            text = { Text("They lose access to the company at once. Their past changes stay in the records under their name. You can invite them again later.") },
            confirmButton = {
                TextButton(shapes = ButtonDefaults.shapes(), onClick = {
                    removing = null
                    viewModel.setStatus(member, "removed")
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = { removing = null }) { Text("Cancel") } }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Team Access", style = MaterialTheme.typography.titleLargeStrong) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            if (state.myLevel.canManageAccess) {
                ExtendedFloatingActionButton(
                    onClick = { showInviteDialog = true },
                    icon = { Icon(Icons.Default.PersonAdd, contentDescription = null) },
                    text = { Text("Invite") }
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        modifier = modifier
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            when {
                state.isLoading -> LoadingIndicator(Modifier.align(Alignment.Center))

                // Reached without permission - possible if a level changed while the screen
                // was open. Says so plainly rather than showing an empty list.
                !state.myLevel.canManageAccess -> NotPermitted(Modifier.align(Alignment.Center))

                else -> LazyColumn(
                    contentPadding = PaddingValues(AtelierSpacing.Base),
                    verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
                ) {
                    // Stage 1 of buyers-and-companies: shown to an Owner until the move is done.
                    if (state.myLevel == AccessLevel.OWNER && companyPrefix == "") {
                        item {
                            Card(
                                onClick = onMoveCompany,
                                shape = AtelierShapes.CornerLarge,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(AtelierSpacing.Base)) {
                                    Text("Company move", style = MaterialTheme.typography.bodyMediumStrong)
                                    Text(
                                        "One step before buyer logins: move your records to their new place.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (companyPrefix == com.sc.biap.data.company.CompanyRoot.MOVED_TO + "/") {
                        item {
                            Card(
                                onClick = onBuyers,
                                shape = AtelierShapes.CornerLarge,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(AtelierSpacing.Base)) {
                                    Text("Buyers", style = MaterialTheme.typography.bodyMediumStrong)
                                    Text(
                                        "Invite shops and choose which designs each one sees.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            "You are ${state.myLevel.label}. " + when (state.myLevel) {
                                AccessLevel.OWNER ->
                                    "You can set anyone's level, including Owners and Admins."

                                else ->
                                    "You can manage everyone below Admin. Only an Owner can " +
                                        "appoint or change an Owner or Admin."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = AtelierSpacing.Compact)
                        )
                    }

                    items(state.members, key = { it.uid }) { member ->
                        MemberRow(
                            member = member,
                            assignable = if (member.status == "active") viewModel.assignableLevels(member) else emptyList(),
                            isPending = state.pendingUid == member.uid,
                            onAssign = { viewModel.assign(member, it) },
                            manageable = viewModel.canManage(member),
                            onSuspend = { viewModel.setStatus(member, "suspended") },
                            onReactivate = { viewModel.setStatus(member, "active") },
                            onRemove = { removing = member },
                            onReinvite = { reinviting = member }
                        )
                    }

                    if (state.invites.isNotEmpty()) {
                        item {
                            Text(
                                "Invited, not yet joined",
                                style = MaterialTheme.typography.labelLargeStrong,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = AtelierSpacing.Base)
                            )
                        }
                        items(state.invites, key = { "invite:${it.key}" }) { invite ->
                            InviteRow(invite = invite, onRevoke = { viewModel.revokeInvite(invite) })
                        }
                    }

                    // Nobody can edit or delete these - not even an Owner.
                    if (state.activity.isNotEmpty()) {
                        item {
                            Text(
                                "Activity",
                                style = MaterialTheme.typography.labelLargeStrong,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = AtelierSpacing.Base)
                            )
                        }
                        items(state.activity.size) { i ->
                            val entry = state.activity[i]
                            Column(Modifier.fillMaxWidth().padding(vertical = AtelierSpacing.Micro)) {
                                Text(entry.what, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    java.text.SimpleDateFormat("d MMM, h:mm a", androidx.compose.ui.platform.LocalConfiguration.current.locales[0])
                                        .format(java.util.Date(entry.at)) + " · " + entry.byName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MemberRow(
    member: OrgMember,
    assignable: List<AccessLevel>,
    isPending: Boolean,
    onAssign: (AccessLevel) -> Unit,
    manageable: Boolean,
    onSuspend: () -> Unit,
    onReactivate: () -> Unit,
    onRemove: () -> Unit,
    onReinvite: () -> Unit
) {
    var actions by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val locked = assignable.isEmpty()

    Card(
        shape = AtelierShapes.CornerLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AtelierSpacing.Base),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    member.displayName + if (member.isSelf) " (you)" else "",
                    style = MaterialTheme.typography.bodyMediumStrong
                )
                if (member.contact.isNotBlank()) {
                    Text(
                        member.contact,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (member.status != "active") {
                    Text(
                        if (member.status == "suspended") "Paused" else "Removed",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            when {
                isPending -> LoadingIndicator(Modifier.size(RowSpinnerSize))

                locked -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro)
                ) {
                    Icon(
                        Icons.Default.Lock,
                        // Explains WHY it is locked; "you cannot edit this" without a reason
                        // reads as a bug rather than a rule.
                        contentDescription = if (member.isSelf) {
                            "Nobody can change their own access level"
                        } else if (member.status != "active") {
                            "Give access again before changing the level"
                        } else {
                            "Only an Owner can change this level"
                        },
                        modifier = Modifier.size(LockedIconSize),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        member.level.label,
                        style = MaterialTheme.typography.labelLargeStrong,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                else -> Box {
                    TextButton(shapes = ButtonDefaults.shapes(), onClick = { expanded = true }) {
                        Text(member.level.label, style = MaterialTheme.typography.labelLargeStrong)
                        Icon(Icons.Default.ArrowDropDown, contentDescription = "Change access level")
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        assignable.forEach { level ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(
                                            level.label,
                                            style = if (level == member.level) {
                                                MaterialTheme.typography.labelLargeStrong
                                            } else {
                                                MaterialTheme.typography.bodyMedium
                                            }
                                        )
                                        Text(
                                            level.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                onClick = {
                                    expanded = false
                                    onAssign(level)
                                }
                            )
                        }
                    }
                }
            }

            if (manageable && !isPending) {
                Box {
                    IconButton(onClick = { actions = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More for ${member.displayName}")
                    }
                    DropdownMenu(expanded = actions, onDismissRequest = { actions = false }) {
                        if (member.status == "active") {
                            DropdownMenuItem(text = { Text("Pause access") }, onClick = {
                                actions = false
                                onSuspend()
                            })
                        } else {
                            DropdownMenuItem(text = { Text("Give access again") }, onClick = {
                                actions = false
                                onReactivate()
                            })
                        }
                        DropdownMenuItem(text = { Text("Re-invite (new number or account)") }, onClick = {
                            actions = false
                            onReinvite()
                        })
                        if (member.status != "removed") {
                            DropdownMenuItem(text = { Text("Remove from company") }, onClick = {
                                actions = false
                                onRemove()
                            })
                        }
                    }
                }
            }
        }
    }
}

/**
 * One outstanding invite.
 *
 * Shown alongside the members so a manager can see the whole organisation - joined and
 * pending - in one place, rather than wondering whether an invite was ever sent.
 */
@Composable
private fun InviteRow(invite: InviteStore.Invite, onRevoke: () -> Unit) {
    Card(
        shape = AtelierShapes.CornerLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AtelierSpacing.Base),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
        ) {
            Column(Modifier.weight(1f)) {
                Text(invite.contact, style = MaterialTheme.typography.bodyMediumStrong)
                Text(
                    (if (invite.replaces != null) "Re-invite · " else "") + "Will join as ${invite.level.label}" +
                        if (invite.isEmail) " · Google account" else " · phone",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(shapes = ButtonDefaults.shapes(), onClick = onRevoke) {
                Text("Withdraw")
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
@Composable
private fun InviteDialog(
    levels: List<AccessLevel>,
    isSending: Boolean,
    onDismiss: () -> Unit,
    onInvite: (String, AccessLevel) -> Unit,
    title: String = "Invite someone",
    note: String = "They sign in with exactly this number (SMS code) or this Google account. " +
        "The invite lasts 7 days; your messaging app opens with it ready to send."
) {
    var phone by remember { mutableStateOf("") }
    var level by remember { mutableStateOf(levels.lastOrNull() ?: AccessLevel.STAFF) }
    var expanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone number or Google email") },
                    placeholder = { Text("98765 43210 or name@gmail.com") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth()
                )

                Box {
                    TextButton(
                        shapes = ButtonDefaults.shapes(),
                        onClick = { expanded = true }
                    ) {
                        Text("Joins as ${level.label}")
                        Icon(Icons.Default.ArrowDropDown, contentDescription = "Choose level")
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        levels.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(option.label)
                                        Text(
                                            option.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                onClick = {
                                    level = option
                                    expanded = false
                                }
                            )
                        }
                    }
                }

                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                shapes = ButtonDefaults.shapes(),
                enabled = !isSending,
                onClick = { onInvite(phone, level) }
            ) {
                Text("Create invite")
            }
        },
        dismissButton = {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun NotPermitted(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(AtelierSpacing.Large),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
    ) {
        Icon(
            Icons.Default.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text("Only Owners and Admins can manage access", style = MaterialTheme.typography.bodyMediumStrong)
        Text(
            "Ask an Owner or Admin to change access levels.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
