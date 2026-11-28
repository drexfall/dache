package dev.dache.app.profiles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.dache.app.accounts.AccountsSection
import dev.dache.app.boards.BoardIconImage
import dev.dache.app.boards.MAX_ICON_FILE_BYTES
import dev.dache.app.boards.UploadIcon
import dev.dache.app.boards.iconFromUpload
import dev.dache.app.boards.rememberImageFilePicker
import dev.dache.app.resources.Res
import dev.dache.app.resources.action_cancel
import dev.dache.app.resources.board_delete
import dev.dache.app.resources.board_delete_body
import dev.dache.app.resources.board_delete_title
import dev.dache.app.resources.board_icon_not_image
import dev.dache.app.resources.board_icon_unreadable
import dev.dache.app.resources.nav_import_board
import dev.dache.app.resources.nav_new_board
import dev.dache.app.resources.nav_plugins
import dev.dache.app.resources.profile_board_widgets
import dev.dache.app.resources.profile_delete_board
import dev.dache.app.resources.profile_edit
import dev.dache.app.resources.profile_edit_board
import dev.dache.app.resources.profile_name_label
import dev.dache.app.resources.profile_picture_dialog
import dev.dache.app.resources.profile_picture_remove
import dev.dache.app.resources.profile_picture_upload
import dev.dache.app.resources.profile_plugins_body
import dev.dache.app.resources.profile_save
import dev.dache.app.resources.profile_section_accounts
import dev.dache.app.resources.profile_section_alerts
import dev.dache.app.resources.profile_section_boards
import dev.dache.app.resources.share_entry_body
import dev.dache.app.resources.share_title
import dev.dache.app.ui.components.DacheIconButton
import dev.dache.app.ui.components.DacheOutlinedButton
import dev.dache.app.ui.components.DacheTextButton
import dev.dache.app.ui.layout.PageScaffold
import dev.dache.core.boards.Board
import dev.dache.core.model.ConnectedAccount
import dev.dache.core.model.Profile
import dev.dache.core.model.Profiles
import dev.dache.core.model.ProviderIcon
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** What Edit profile does to the active profile's accounts. */
interface ProfileAccountActions {
    fun addAccount()

    fun removeAccount(account: ConnectedAccount)

    fun moveAccount(
        account: ConnectedAccount,
        profileId: String,
    )

    fun openAccountSettings(account: ConnectedAccount)
}

/** What Edit profile does to the active profile's boards. */
interface ProfileBoardActions {
    fun openBoard(board: Board)

    fun editBoard(board: Board)

    fun newBoard()

    /** Asks for a board file and adds it as a new board. */
    fun importBoard()

    fun deleteBoard(board: Board)
}

/** What Edit profile changes. Every one acts on the active profile. */
interface EditProfileActions :
    ProfileAccountActions,
    ProfileBoardActions {
    fun rename(name: String)

    /** Shows [picture] for the profile, or its initial again when null. */
    fun setPicture(picture: ProviderIcon?)

    fun openPlugins()

    fun openSharing()
}

/**
 * Everything that belongs to the active profile in one place: its picture and name, its accounts, its boards,
 * the alerts its background checks send ([alertsCard], where the platform runs them) and its plugins. The
 * profile's last board can't be deleted, so there is always a home page.
 */
@Composable
fun EditProfileScreen(
    profiles: Profiles,
    accounts: List<ConnectedAccount>,
    boards: List<Board>,
    actions: EditProfileActions,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onOpenMenu: (() -> Unit)?,
    alertsCard: (@Composable () -> Unit)? = null,
) {
    PageScaffold(
        title = stringResource(Res.string.profile_edit),
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        onOpenMenu = onOpenMenu,
    ) {
        PictureField(profiles.active, actions::setPicture)
        NameField(profileName(profiles.active), actions::rename)

        SectionHeading(stringResource(Res.string.profile_section_accounts))
        AccountsSection(
            accounts = accounts,
            onAddAccount = actions::addAccount,
            onRemove = actions::removeAccount,
            onOpenSettings = actions::openAccountSettings,
            profiles = profiles,
            onMove = actions::moveAccount,
        )

        SectionHeading(stringResource(Res.string.profile_section_boards))
        BoardsSection(boards, actions)

        if (alertsCard != null) {
            SectionHeading(stringResource(Res.string.profile_section_alerts))
            alertsCard()
        }

        SectionHeading(stringResource(Res.string.nav_plugins))
        Card {
            ListItem(
                modifier = Modifier.clickable(role = Role.Button, onClick = actions::openPlugins),
                leadingContent = { Icon(Icons.Filled.Build, contentDescription = null) },
                headlineContent = { Text(stringResource(Res.string.nav_plugins)) },
                supportingContent = { Text(stringResource(Res.string.profile_plugins_body)) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
            )
        }
        Card {
            ListItem(
                modifier = Modifier.clickable(role = Role.Button, onClick = actions::openSharing),
                leadingContent = { Icon(Icons.Filled.Share, contentDescription = null) },
                headlineContent = { Text(stringResource(Res.string.share_title)) },
                supportingContent = { Text(stringResource(Res.string.share_entry_body)) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
            )
        }
    }
}

/** The profile's name, saved when the user says so; the unnamed default profile shows its translated name. */
@Composable
private fun NameField(
    current: String,
    onRename: (String) -> Unit,
) {
    var name by remember(current) { mutableStateOf(current) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(Res.string.profile_name_label)) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        DacheTextButton(onClick = { onRename(name.trim()) }, enabled = name.isNotBlank() && name.trim() != current) {
            Text(stringResource(Res.string.profile_save))
        }
    }
}

/**
 * The profile's picture beside buttons to upload another or go back to the initial. Uploads are scaled down like
 * board icons; a file that isn't a usable image says why instead.
 */
@Composable
private fun PictureField(
    profile: Profile,
    onPicture: (ProviderIcon?) -> Unit,
) {
    var error by remember { mutableStateOf<StringResource?>(null) }
    val pick =
        rememberImageFilePicker(MAX_ICON_FILE_BYTES, stringResource(Res.string.profile_picture_dialog)) { bytes ->
            val picture = bytes?.let(::iconFromUpload)
            error =
                when {
                    bytes == null -> Res.string.board_icon_unreadable
                    picture == null -> Res.string.board_icon_not_image
                    else -> null
                }
            if (picture != null) onPicture(picture)
        }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        ProfileBadge(profileName(profile), size = 64.dp, picture = profile.uploadedPicture)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DacheOutlinedButton(onClick = pick) { Text(stringResource(Res.string.profile_picture_upload)) }
                if (profile.picture != null) {
                    DacheTextButton(onClick = { onPicture(null) }) {
                        Text(stringResource(Res.string.profile_picture_remove))
                    }
                }
            }
            error?.let {
                Text(
                    stringResource(it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
    )
}

/** Each board opens on a click; it can be edited, or deleted while it isn't the last one. */
@Composable
private fun BoardsSection(
    boards: List<Board>,
    actions: EditProfileActions,
) {
    var pendingDelete by remember { mutableStateOf<Board?>(null) }
    Card {
        Column(Modifier.fillMaxWidth()) {
            boards.forEach { board ->
                ListItem(
                    modifier = Modifier.clickable(role = Role.Button) { actions.openBoard(board) },
                    leadingContent = { BoardIconImage(board.icon) },
                    headlineContent = { Text(board.name) },
                    supportingContent = {
                        Text(
                            pluralStringResource(
                                Res.plurals.profile_board_widgets,
                                board.widgets.size,
                                board.widgets.size,
                            ),
                        )
                    },
                    trailingContent = {
                        Row {
                            DacheIconButton(onClick = { actions.editBoard(board) }) {
                                Icon(
                                    Icons.Filled.Edit,
                                    contentDescription = stringResource(Res.string.profile_edit_board, board.name),
                                )
                            }
                            DacheIconButton(onClick = { pendingDelete = board }, enabled = boards.size > 1) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = stringResource(Res.string.profile_delete_board, board.name),
                                )
                            }
                        }
                    },
                )
            }
            ListItem(
                modifier = Modifier.clickable(role = Role.Button, onClick = actions::newBoard),
                leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                headlineContent = { Text(stringResource(Res.string.nav_new_board)) },
            )
            ListItem(
                modifier = Modifier.clickable(role = Role.Button, onClick = actions::importBoard),
                leadingContent = { Icon(UploadIcon, contentDescription = null) },
                headlineContent = { Text(stringResource(Res.string.nav_import_board)) },
            )
        }
    }

    pendingDelete?.let { board ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(Res.string.board_delete_title, board.name)) },
            text = { Text(stringResource(Res.string.board_delete_body)) },
            confirmButton = {
                DacheTextButton(onClick = {
                    pendingDelete = null
                    actions.deleteBoard(board)
                }) { Text(stringResource(Res.string.board_delete)) }
            },
            dismissButton = {
                DacheTextButton(onClick = { pendingDelete = null }) { Text(stringResource(Res.string.action_cancel)) }
            },
        )
    }
}
