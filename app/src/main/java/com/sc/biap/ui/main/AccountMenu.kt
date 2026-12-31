/**
 * @file AccountMenu.kt
 * @description The account menu: the Material 3 Expressive vertical menu in two groups.
 *
 * Who you are is the first group's label, not an item. Sign out sits alone in its own
 * errorContainer group, set apart from the destinations by Material's group gap. Shapes,
 * spacing, type and motion are all the component's own.
 */
package com.sc.biap.ui.main

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.firebase.auth.FirebaseAuth
import com.sc.biap.data.company.MemberState
import com.sc.biap.data.company.Membership
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.components.MenuPopup

@Composable
fun AccountMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    accountLabel: String,
    isSyncing: Boolean,
    canManageAccess: Boolean,
    onSync: () -> Unit,
    onProfile: () -> Unit,
    onBusinessHub: () -> Unit,
    onTeamAccess: () -> Unit,
    onSettings: () -> Unit,
    onSignOut: () -> Unit,
    onCataloguePdf: () -> Unit = {},
    canSeeWorkshop: Boolean = true,
    canShare: Boolean = true
) {
    val scheme = MaterialTheme.colorScheme
    val member by Membership.state.collectAsStateWithLifecycle()
    val role = (member as? MemberState.Member)?.role?.label
    // Firebase gives an empty phone number, not a missing one, to an account without a phone, so
    // a blank name has to be passed over like an absent one.
    val signedInAs = remember(expanded, accountLabel, role) {
        val user = FirebaseAuth.getInstance().currentUser
        listOf(accountLabel, user?.displayName, user?.phoneNumber, user?.email, role).firstOrNull { !it.isNullOrBlank() } ?: "Your BIAP account"
    }

    // Built as a list so the index and count fed to MenuDefaults.itemShape() stay right when
    // an item is left out by a permission.
    val destinations = buildList {
        add(
            MenuEntry(
                icon = Icons.Default.Sync,
                label = if (isSyncing) "Syncing…" else "Sync now",
                enabled = !isSyncing,
                // The spinner takes the icon's place, so the row keeps its width.
                busy = isSyncing,
                onClick = onSync
            )
        )
        add(MenuEntry(Icons.Default.Person, "Profile", onClick = onProfile))
        if (canSeeWorkshop) add(MenuEntry(Icons.Default.Handyman, "Workshop", onClick = onBusinessHub))
        if (canShare) add(MenuEntry(Icons.Default.PictureAsPdf, "Catalogue PDF", onClick = onCataloguePdf))
        if (canManageAccess) add(MenuEntry(Icons.Default.Groups, "Team access", onClick = onTeamAccess))
        add(MenuEntry(Icons.Default.Settings, "Settings", onClick = onSettings))
    }

    MenuPopup(expanded = expanded, onDismiss = onDismiss) {
        DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, 2)) {
            MenuDefaults.DropdownMenuGroupLabel(modifier = Modifier.padding(vertical = AtelierSpacing.Compact)) {
                Column {
                    Text(
                        text = "Signed in as",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant
                    )
                    Text(
                        text = signedInAs,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            destinations.forEachIndexed { index, entry -> MenuAction(entry, index, destinations.size) }
        }

        Spacer(Modifier.height(MenuDefaults.GroupSpacing))

        DropdownMenuGroup(shapes = MenuDefaults.groupShape(1, 2), containerColor = scheme.errorContainer) {
            MenuAction(
                entry = MenuEntry(Icons.AutoMirrored.Filled.Logout, "Sign out", onClick = onSignOut),
                index = 0,
                count = 1,
                content = scheme.onErrorContainer
            )
        }
    }
}

/** One row's worth of content, so its position stays the caller's business. */
private data class MenuEntry(
    val icon: ImageVector,
    val label: String,
    val enabled: Boolean = true,
    val busy: Boolean = false,
    val onClick: () -> Unit
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MenuAction(entry: MenuEntry, index: Int, count: Int, content: Color = Color.Unspecified) {
    DropdownMenuItem(
        text = { Text(entry.label) },
        shape = MenuDefaults.itemShape(index, count).shape,
        leadingIcon = {
            val iconSize = Modifier.size(MenuDefaults.LeadingIconSize)
            if (entry.busy) {
                LoadingIndicator(modifier = iconSize, color = LocalContentColor.current)
            } else {
                Icon(entry.icon, contentDescription = null, modifier = iconSize)
            }
        },
        enabled = entry.enabled,
        colors = MenuDefaults.itemColors(textColor = content, leadingIconColor = content),
        onClick = entry.onClick
    )
}
