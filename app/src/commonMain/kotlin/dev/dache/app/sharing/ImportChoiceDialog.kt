package dev.dache.app.sharing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.dache.app.profiles.profileName
import dev.dache.app.resources.Res
import dev.dache.app.resources.import_cancel
import dev.dache.app.resources.import_combine
import dev.dache.app.resources.import_combine_body
import dev.dache.app.resources.import_confirm
import dev.dache.app.resources.import_into_existing
import dev.dache.app.resources.import_new_profile
import dev.dache.app.resources.import_new_profile_body
import dev.dache.app.resources.import_received_title
import dev.dache.app.resources.import_replace
import dev.dache.app.resources.import_replace_body
import dev.dache.app.resources.import_replace_confirm
import dev.dache.app.ui.components.DacheTextButton
import dev.dache.core.model.Profile
import org.jetbrains.compose.resources.stringResource

/**
 * A setup that arrived and waits for the user to say where it goes. [name] is what it was called on the other
 * device; [newName] what a new profile for it would be called here, numbered when that name is taken.
 */
data class ReceivedSetup(
    val name: String,
    val newName: String,
    val profiles: List<Profile>,
)

/**
 * Where a received setup goes: a new profile, named as on the other device, or one of [ReceivedSetup.profiles],
 * combined with what it has or replacing it.
 */
@Composable
fun ImportChoiceDialog(
    received: ReceivedSetup,
    onImport: (ImportTarget) -> Unit,
    onCancel: () -> Unit,
) {
    // null is a new profile.
    var into by remember(received) { mutableStateOf<Profile?>(null) }
    var mode by remember(received) { mutableStateOf(MergeMode.COMBINE) }
    val replacing = into != null && mode == MergeMode.REPLACE
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(Res.string.import_received_title, received.name)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Choice(
                    title = stringResource(Res.string.import_new_profile, received.newName),
                    body = stringResource(Res.string.import_new_profile_body),
                    selected = into == null,
                    onSelect = { into = null },
                )
                if (received.profiles.isNotEmpty()) {
                    Text(
                        stringResource(Res.string.import_into_existing),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    received.profiles.forEach { profile ->
                        Choice(
                            title = profileName(profile),
                            selected = into?.id == profile.id,
                            onSelect = { into = profile },
                        )
                    }
                }
                if (into != null) {
                    Column(Modifier.selectableGroup()) {
                        Choice(
                            title = stringResource(Res.string.import_combine),
                            body = stringResource(Res.string.import_combine_body),
                            selected = mode == MergeMode.COMBINE,
                            onSelect = { mode = MergeMode.COMBINE },
                        )
                        Choice(
                            title = stringResource(Res.string.import_replace),
                            body = stringResource(Res.string.import_replace_body),
                            selected = mode == MergeMode.REPLACE,
                            onSelect = { mode = MergeMode.REPLACE },
                        )
                    }
                }
            }
        },
        confirmButton = {
            DacheTextButton(
                onClick = {
                    onImport(into?.let { ImportTarget.Existing(it.id, mode) } ?: ImportTarget.NewProfile)
                },
            ) {
                Text(
                    stringResource(if (replacing) Res.string.import_replace_confirm else Res.string.import_confirm),
                    color = if (replacing) MaterialTheme.colorScheme.error else Color.Unspecified,
                )
            }
        },
        dismissButton = { DacheTextButton(onClick = onCancel) { Text(stringResource(Res.string.import_cancel)) } },
    )
}

@Composable
private fun Choice(
    title: String,
    selected: Boolean,
    onSelect: () -> Unit,
    body: String? = null,
) {
    ListItem(
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        headlineContent = { Text(title) },
        supportingContent = body?.let { { Text(it) } },
    )
}
