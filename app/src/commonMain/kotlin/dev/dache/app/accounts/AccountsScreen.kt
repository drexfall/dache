package dev.dache.app.accounts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.dache.app.navigation.ProviderAvatar
import dev.dache.app.profiles.ProfileBadge
import dev.dache.app.profiles.profileName
import dev.dache.app.resources.Res
import dev.dache.app.resources.action_add_account
import dev.dache.app.resources.action_cancel
import dev.dache.app.resources.action_remove
import dev.dache.app.resources.profile_move_description
import dev.dache.app.resources.profile_no_accounts
import dev.dache.app.resources.remove_account_body
import dev.dache.app.resources.remove_account_description
import dev.dache.app.resources.remove_account_title
import dev.dache.app.ui.components.DacheIconButton
import dev.dache.app.ui.components.DacheTextButton
import dev.dache.app.ui.components.Paged
import dev.dache.core.model.ConnectedAccount
import dev.dache.core.model.Profiles
import org.jetbrains.compose.resources.stringResource

/**
 * The active profile's accounts, for Edit profile: each opens its settings and can be removed, or moved to
 * another profile when there is one. Adding goes through the shared add-account flow, into the active profile.
 */
@Composable
fun AccountsSection(
    accounts: List<ConnectedAccount>,
    onAddAccount: () -> Unit,
    onRemove: (ConnectedAccount) -> Unit,
    onOpenSettings: (ConnectedAccount) -> Unit,
    profiles: Profiles = Profiles(),
    onMove: (ConnectedAccount, profileId: String) -> Unit = { _, _ -> },
) {
    var pendingRemoval by remember { mutableStateOf<ConnectedAccount?>(null) }
    Card {
        Column {
            if (accounts.isEmpty()) {
                ListItem(
                    leadingContent = { Icon(Icons.Filled.AccountCircle, contentDescription = null) },
                    headlineContent = { Text(stringResource(Res.string.profile_no_accounts)) },
                )
            }
            Paged(accounts, key = "accounts") { account ->
                ListItem(
                    modifier = Modifier.clickable(role = Role.Button) { onOpenSettings(account) },
                    leadingContent = { ProviderAvatar(account.providerId, accountId = account.id) },
                    headlineContent = { Text(account.displayName) },
                    supportingContent = { Text(account.providerId.displayName) },
                    trailingContent = {
                        Row {
                            if (profiles.all.size > 1) MoveButton(account, profiles, onMove)
                            RemoveButton(account) { pendingRemoval = account }
                        }
                    },
                )
            }
            ListItem(
                modifier = Modifier.clickable(role = Role.Button, onClick = onAddAccount),
                leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                headlineContent = { Text(stringResource(Res.string.action_add_account)) },
            )
        }
    }

    pendingRemoval?.let { account ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text(stringResource(Res.string.remove_account_title, account.displayName)) },
            text = { Text(stringResource(Res.string.remove_account_body)) },
            confirmButton = {
                DacheTextButton(onClick = {
                    onRemove(account)
                    pendingRemoval = null
                }) { Text(stringResource(Res.string.action_remove)) }
            },
            dismissButton = {
                DacheTextButton(onClick = { pendingRemoval = null }) { Text(stringResource(Res.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun RemoveButton(
    account: ConnectedAccount,
    onClick: () -> Unit,
) {
    DacheIconButton(onClick = onClick) {
        Icon(
            Icons.Filled.Delete,
            contentDescription = stringResource(Res.string.remove_account_description, account.displayName),
        )
    }
}

/** Lists the other profiles to move [account] to. */
@Composable
private fun MoveButton(
    account: ConnectedAccount,
    profiles: Profiles,
    onMove: (ConnectedAccount, String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        DacheIconButton(onClick = { open = true }) {
            Icon(
                Icons.Filled.Person,
                contentDescription = stringResource(Res.string.profile_move_description, account.displayName),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            profiles.all.filter { it.id != account.profileId }.forEach { profile ->
                val name = profileName(profile)
                DropdownMenuItem(
                    text = { Text(name) },
                    leadingIcon = { ProfileBadge(name, size = 24.dp, picture = profile.uploadedPicture) },
                    onClick = {
                        open = false
                        onMove(account, profile.id)
                    },
                )
            }
        }
    }
}
