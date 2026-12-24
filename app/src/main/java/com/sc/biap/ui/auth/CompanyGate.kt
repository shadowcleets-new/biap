/**
 * @file CompanyGate.kt
 * @description What a signed-in person sees before the catalogue: set the company up, join or
 * decline an invite, wait for one, or be told their access is paused or ended. Only an active
 * member gets through to the app.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. MAIN EXPORT
 * 3. SCREENS
 */
package com.sc.biap.ui.auth

// #region 1. Imports
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.firebase.auth.FirebaseAuth
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.company.MemberState
import com.sc.biap.data.company.Membership
import com.sc.biap.data.company.STATUS_REMOVED
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.FirstContent
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.LeaveShopDialog
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
// #endregion

private const val SPINNER_DELAY_MS = 200L

/** How long the membership may stay unread before the person is offered a way out. */
private const val CHECK_LIMIT_MS = 5_000L

// #region 2. Main export
@Composable
fun CompanyGate(content: @Composable () -> Unit) {
    val state by Membership.state.collectAsStateWithLifecycle()
    // An active member's first content is the catalogue, which says so itself.
    val current = state
    if (current != MemberState.Unknown && !(current is MemberState.Member && current.isActive)) FirstContent.Ready()
    // Came through an invite link: look again while still outside, and forget it once in.
    val context = LocalContext.current
    val opened by com.sc.biap.data.InviteLink.opened.collectAsStateWithLifecycle()
    val active = current is MemberState.Member && current.isActive
    // Seen outside since the link: then getting in means they joined, which needs no word.
    var wasOutside by rememberSaveable { mutableStateOf(false) }
    var alreadyIn by rememberSaveable { mutableStateOf(false) }
    val outside = current is MemberState.Outsider || (current is MemberState.Member && !current.isActive)
    if (outside) SideEffect { wasOutside = true }
    LaunchedEffect(opened, active) {
        if (opened == 0L) return@LaunchedEffect
        when {
            active && wasOutside -> com.sc.biap.data.InviteLink.done(context)
            active -> alreadyIn = true
            current is MemberState.Member -> Membership.lookForNewCompany()
            current is MemberState.Outsider -> Membership.refreshOutsider()
        }
    }
    if (alreadyIn) {
        val dismiss = {
            alreadyIn = false
            com.sc.biap.data.InviteLink.done(context)
        }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("You're already signed in") },
            text = {
                val who = FirebaseAuth.getInstance().currentUser.let { it?.phoneNumber?.ifBlank { null } ?: it?.email }.orEmpty()
                Text(
                    "This phone is signed in" + (if (who.isBlank()) "" else " as $who") + ". If the invite was sent to " +
                        "another number or Google account, sign out from the account menu and open the link again."
                )
            },
            confirmButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = dismiss) { Text("OK") } }
        )
    }
    when (val s = state) {
        is MemberState.Member -> if (s.isActive) {
            val isShop by com.sc.biap.data.company.CompanyRoot.isShop.collectAsStateWithLifecycle()
            androidx.compose.runtime.CompositionLocalProvider(
                com.sc.biap.ui.LocalRole provides s.role,
                com.sc.biap.ui.LocalIsShop provides isShop
            ) {
                content()
            }
        } else if (s.status == STATUS_REMOVED && s.invite != null) {
            JoinInvite(s.invite)
        } else {
            AccessPaused(s.status)
        }

        is MemberState.Outsider -> when {
            s.companyExists == false -> SetUpCompany()
            s.invite != null -> JoinInvite(s.invite)
            s.companyExists == true -> AskForInvite()
            else -> CannotCheck(onRetry = Membership::retry)
        }

        MemberState.Unknown -> Checking()
    }
}
// #endregion

// #region 3. Screens
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Checking() {
    var spinning by remember { mutableStateOf(false) }
    var slow by remember { mutableStateOf(false) }
    if (slow) {
        // The listeners stay attached, so a late answer still opens the app.
        CannotCheck(onRetry = {
            slow = false
            spinning = false
            Membership.retry()
        })
    } else {
        LaunchedEffect(Unit) {
            delay(SPINNER_DELAY_MS)
            spinning = true
            delay(CHECK_LIMIT_MS - SPINNER_DELAY_MS)
            slow = true
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { if (spinning) LoadingIndicator() }
    }
}

@Composable
private fun SetUpCompany() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val name = rememberTextFieldState()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    AuthScaffold(actions = {
        AuthPrimaryAction(
            label = "Set up and become Owner",
            loadingLabel = "Setting up…",
            isLoading = busy,
            enabled = name.text.isNotBlank(),
            onClick = {
                busy = true
                scope.launch {
                    error = Membership.claimCompany(context, name.text.toString()).orEmpty()
                    busy = false
                }
            }
        )
    }) {
        Spacer(Modifier.height(AtelierSpacing.Large))
        AuthTitle(
            title = "Set up your company",
            supporting = "You are the first person here, so you become its Owner. Everyone else joins by your invitation."
        )
        Spacer(Modifier.height(AtelierSpacing.Large))
        AuthField(state = name, label = "Business name", keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
        Spacer(Modifier.height(AtelierSpacing.Base))
        AuthInfoCard(
            title = "Your catalogue comes with you",
            body = "Every design, order, batch, karigar and photo on this phone becomes the company's, shared with the people you invite",
            highlighted = true
        )
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(AtelierSpacing.Cozy))
            AuthErrorLine(error)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun JoinInvite(invite: com.sc.biap.data.company.Invite) {
    val scope = rememberCoroutineScope()
    // Keyed: declining one invite may show the next on this same screen.
    var busy by remember(invite) { mutableStateOf(false) }
    var error by remember(invite) { mutableStateOf("") }
    var declining by remember(invite) { mutableStateOf(false) }
    if (declining) {
        DangerDialog(
            title = "Decline invite?",
            body = "It is deleted. To join later, ask them to invite you again.",
            verb = "Decline",
            onDismiss = { declining = false },
            onConfirm = {
                declining = false
                scope.launch { error = Membership.declineInvite(invite).orEmpty() }
            }
        )
    }
    AuthScaffold(actions = {
        AuthPrimaryAction(
            label = if (invite.isBuyer) "Join as ${invite.buyerShopName}" else "Join as ${invite.role.label}",
            loadingLabel = "Joining…",
            isLoading = busy,
            enabled = true,
            onClick = {
                busy = true
                scope.launch {
                    error = (if (invite.isBuyer) Membership.acceptBuyerInvite(invite) else Membership.acceptInvite(invite)).orEmpty()
                    busy = false
                }
            }
        )
        TextButton(shapes = ButtonDefaults.shapes(), onClick = { declining = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("Decline")
        }
        SignOutLink()
    }) {
        Spacer(Modifier.height(AtelierSpacing.Large))
        AuthTitle(
            title = "You're invited",
            supporting = if (invite.isBuyer) {
                "${invite.invitedByName.ifBlank { "Your supplier" }} has invited ${invite.buyerShopName} to see " +
                    (invite.supplierName?.takeIf { it.isNotBlank() }?.let { "$it's" } ?: "their") + " catalogue"
            } else {
                (if (invite.invitedByName.isNotBlank()) "${invite.invitedByName} invited you" else "You've been invited") +
                    " to join ${invite.companyName?.let { "$it " }.orEmpty()}as ${invite.role.label}"
            }
        )
        Spacer(Modifier.height(AtelierSpacing.Large))
        if (invite.isBuyer) {
            AuthInfoCard(
                title = invite.buyerShopName.orEmpty(),
                body = "You will see the designs they choose for you: photos, names and sizes. Prices are agreed with them by call."
            )
        } else {
            if (invite.isShopStaff) {
                AuthInfoCard(
                    title = "This is a buyer's shop, not a manufacturer",
                    body = "${invite.companyName.orEmpty()} keeps its own catalogue. The invite was sent from " +
                        "${invite.invitedByContact.orEmpty()}. Join only if you know who that is.",
                    highlighted = true
                )
                Spacer(Modifier.height(AtelierSpacing.Cozy))
            }
            AuthInfoCard(title = invite.role.label, body = invite.role.describe(invite.isShopStaff))
        }
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(AtelierSpacing.Cozy))
            AuthErrorLine(error)
        }
    }
}

@Composable
private fun AskForInvite() {
    val who = FirebaseAuth.getInstance().currentUser.let { it?.phoneNumber ?: it?.email }.orEmpty()
    val (checking, check) = rememberCheck { Membership.refreshOutsider() }
    val opened by com.sc.biap.data.InviteLink.opened.collectAsStateWithLifecycle()
    val invited = opened != 0L
    AuthScaffold(actions = {
        AuthPrimaryAction(
            label = "Check again",
            loadingLabel = "Checking…",
            isLoading = checking,
            enabled = true,
            onClick = check
        )
        SignOutLink()
    }) {
        Spacer(Modifier.height(AtelierSpacing.Large))
        val account = who.ifBlank { "this account" }
        AuthTitle(
            // "Found yet", not "there is none": a weak connection looks the same from here.
            title = if (invited) "No invite found yet" else "Ask for an invite",
            supporting = if (invited) {
                "Nothing found for $account. Check your connection and tap Check again. If the message went " +
                    "to another number or Google account, sign out and use that one. Invites last 7 days."
            } else {
                "BIAP is invitation only. Ask your Owner or Admin to invite $account, then tap Check again."
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AccessPaused(status: String) {
    val isShop by com.sc.biap.data.company.CompanyRoot.isShop.collectAsStateWithLifecycle()
    var leaving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    if (leaving) LeaveShopDialog(onDismiss = { leaving = false }, onFailed = { error = it })
    val (checking, check) = rememberCheck { Membership.lookForNewCompany() }
    AuthScaffold(actions = {
        if (status == STATUS_REMOVED) {
            AuthPrimaryAction(
                label = "Check for an invite",
                loadingLabel = "Checking…",
                isLoading = checking,
                enabled = true,
                onClick = check
            )
        } else if (isShop) {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = { leaving = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Leave this shop")
            }
        }
        SignOutLink()
    }) {
        Spacer(Modifier.height(AtelierSpacing.Large))
        AuthTitle(
            title = if (status == "suspended") "Your access is paused" else "You no longer have access",
            supporting = if (status == "suspended") {
                "Your Owner or Admin has paused your access. Ask them if you think this is a mistake."
            } else {
                "This account has been removed from the ${if (isShop) "shop" else "company"}"
            }
        )
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(AtelierSpacing.Cozy))
            AuthErrorLine(error)
        }
    }
}

@Composable
private fun CannotCheck(onRetry: () -> Unit) {
    AuthScaffold(actions = {
        AuthPrimaryAction(
            label = "Try again",
            loadingLabel = "Checking…",
            isLoading = false,
            enabled = true,
            onClick = onRetry
        )
        SignOutLink()
    }) {
        Spacer(Modifier.height(AtelierSpacing.Large))
        AuthTitle(title = "Couldn't reach BIAP", supporting = "Check your internet connection and try again")
    }
}

/** Busy while [start]'s check runs, so a tap is seen even when the answer is the same. */
@Composable
private fun rememberCheck(start: () -> Job?): Pair<Boolean, () -> Unit> {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    return busy to {
        busy = true
        scope.launch {
            start()?.join()
            busy = false
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SignOutLink() {
    val context = LocalContext.current
    var confirming by remember { mutableStateOf(false) }
    if (confirming) {
        DangerDialog(
            title = "Sign out?",
            body = "You need to sign in again to use BIAP on this phone",
            verb = "Sign out",
            onDismiss = { confirming = false },
            onConfirm = {
                confirming = false
                DefaultDataRepository.getInstance(context).signOut {}
            }
        )
    }
    TextButton(
        shapes = ButtonDefaults.shapes(),
        onClick = { confirming = true },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            "Sign out",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
    }
}
// #endregion
