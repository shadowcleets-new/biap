/**
 * @file CompanyGate.kt
 * @description What a signed-in person sees before the catalogue: set the company up, join
 * through an invite, wait for one, or be told their access is paused. Only an active member
 * gets through to the app.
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
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.firebase.auth.FirebaseAuth
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.company.MemberState
import com.sc.biap.data.company.Membership
import kotlinx.coroutines.launch
// #endregion

// #region 2. Main export
@Composable
fun CompanyGate(content: @Composable () -> Unit) {
    val state by Membership.state.collectAsStateWithLifecycle()
    when (val s = state) {
        is MemberState.Member -> if (s.isActive) {
            val isShop by com.sc.biap.data.company.CompanyRoot.isShop.collectAsStateWithLifecycle()
            androidx.compose.runtime.CompositionLocalProvider(com.sc.biap.ui.LocalRole provides s.role) {
                // A buyer shop sees its supplier's catalogue, never the workshop app.
                if (isShop) com.sc.biap.ui.buyer.BuyerHomeScreen() else content()
            }
        } else {
            AccessPaused(s.status)
        }

        is MemberState.Outsider -> when {
            s.companyExists == false -> SetUpCompany()
            s.invite != null -> JoinInvite(s.invite)
            s.companyExists == true -> AskForInvite()
            else -> CannotCheck()
        }

        MemberState.Unknown -> Checking()
    }
}
// #endregion

// #region 3. Screens
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Checking() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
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
            loadingLabel = "Setting up...",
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
        Spacer(Modifier.height(28.dp))
        AuthTitle(
            title = "Set up your company",
            supporting = "You are the first person here, so you become its Owner. Everyone else joins by your invitation."
        )
        Spacer(Modifier.height(28.dp))
        AuthField(state = name, label = "Business name")
        Spacer(Modifier.height(16.dp))
        AuthInfoCard(
            title = "Your catalogue comes with you",
            body = "Every design, order, batch, karigar and photo on this phone becomes the company's, shared with the people you invite.",
            highlighted = true
        )
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            AuthErrorLine(error)
        }
    }
}

@Composable
private fun JoinInvite(invite: com.sc.biap.data.company.Invite) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    AuthScaffold(actions = {
        AuthPrimaryAction(
            label = if (invite.isBuyer) "Join as ${invite.buyerShopName}" else "Join as ${invite.role.label}",
            loadingLabel = "Joining...",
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
        SignOutLink()
    }) {
        Spacer(Modifier.height(28.dp))
        AuthTitle(
            title = "You're invited",
            supporting = if (invite.isBuyer) {
                "${invite.invitedByName.ifBlank { "Your supplier" }} has invited ${invite.buyerShopName} to see " +
                    (invite.supplierName?.takeIf { it.isNotBlank() }?.let { "$it's" } ?: "their") + " catalogue."
            } else {
                (if (invite.invitedByName.isNotBlank()) "${invite.invitedByName} invited you" else "You've been invited") +
                    " to join as ${invite.role.label}."
            }
        )
        Spacer(Modifier.height(20.dp))
        if (invite.isBuyer) {
            AuthInfoCard(
                title = invite.buyerShopName.orEmpty(),
                body = "You will see the designs they choose for you: photos, names and sizes. Prices are agreed with them by call."
            )
        } else {
            AuthInfoCard(title = invite.role.label, body = invite.role.description)
        }
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            AuthErrorLine(error)
        }
    }
}

@Composable
private fun AskForInvite() {
    val who = FirebaseAuth.getInstance().currentUser.let { it?.phoneNumber ?: it?.email }.orEmpty()
    AuthScaffold(actions = {
        AuthPrimaryAction(
            label = "Check again",
            loadingLabel = "Checking...",
            isLoading = false,
            enabled = true,
            onClick = { Membership.refreshOutsider() }
        )
        SignOutLink()
    }) {
        Spacer(Modifier.height(28.dp))
        AuthTitle(
            title = "Ask for an invite",
            supporting = "BIAP is invitation only. Ask your Owner or Admin to invite " +
                (if (who.isNotBlank()) who else "this account") + ", then tap Check again."
        )
    }
}

@Composable
private fun AccessPaused(status: String) {
    AuthScaffold(actions = { SignOutLink() }) {
        Spacer(Modifier.height(28.dp))
        AuthTitle(
            title = if (status == "suspended") "Your access is paused" else "You no longer have access",
            supporting = if (status == "suspended") {
                "Your Owner or Admin has paused your access. Ask them if you think this is a mistake."
            } else {
                "This account has been removed from the company."
            }
        )
    }
}

@Composable
private fun CannotCheck() {
    AuthScaffold(actions = {
        AuthPrimaryAction(
            label = "Try again",
            loadingLabel = "Checking...",
            isLoading = false,
            enabled = true,
            onClick = { Membership.refreshOutsider() }
        )
        SignOutLink()
    }) {
        Spacer(Modifier.height(28.dp))
        AuthTitle(title = "Couldn't reach BIAP", supporting = "Check your internet connection and try again.")
    }
}

@Composable
private fun SignOutLink() {
    val context = LocalContext.current
    TextButton(
        onClick = { DefaultDataRepository.getInstance(context).signOut {} },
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
