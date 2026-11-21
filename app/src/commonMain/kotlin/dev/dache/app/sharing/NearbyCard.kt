package dev.dache.app.sharing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Card
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.dache.app.resources.Res
import dev.dache.app.resources.nearby_body
import dev.dache.app.resources.nearby_copy_link
import dev.dache.app.resources.nearby_expired
import dev.dache.app.resources.nearby_qr_description
import dev.dache.app.resources.nearby_sent
import dev.dache.app.resources.nearby_start
import dev.dache.app.resources.nearby_stop
import dev.dache.app.resources.nearby_stopped
import dev.dache.app.resources.nearby_title
import dev.dache.app.resources.nearby_tokens
import dev.dache.app.resources.nearby_tokens_body
import dev.dache.app.resources.nearby_waiting
import org.jetbrains.compose.resources.stringResource

/**
 * Sending the setup to one nearby device. Tokens go only if [includeTokens] is on, and only this way. While an
 * offer [link] is [state] WAITING, its QR code shows; otherwise how the last one ended, and a way to start again.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NearbyCard(
    link: String?,
    state: NearbyState?,
    includeTokens: Boolean,
    onIncludeTokens: (Boolean) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onCopyLink: () -> Unit,
) {
    val waiting = link != null && state == NearbyState.WAITING
    Card {
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.nearby_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(Res.string.nearby_body), style = MaterialTheme.typography.bodyMedium)
            ListItem(
                modifier =
                    Modifier.toggleable(
                        value = includeTokens,
                        enabled = !waiting,
                        role = Role.Switch,
                        onValueChange = onIncludeTokens,
                    ),
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text(stringResource(Res.string.nearby_tokens)) },
                supportingContent = { Text(stringResource(Res.string.nearby_tokens_body)) },
                trailingContent = { Switch(checked = includeTokens, onCheckedChange = null, enabled = !waiting) },
            )
            if (waiting) {
                val code = remember(link) { qrCodeOf(link) }
                code?.let { QrImage(it, stringResource(Res.string.nearby_qr_description)) }
                Text(stringResource(Res.string.nearby_waiting), style = MaterialTheme.typography.bodySmall)
            } else {
                when (state) {
                    NearbyState.SENT -> Res.string.nearby_sent
                    NearbyState.EXPIRED -> Res.string.nearby_expired
                    NearbyState.STOPPED -> Res.string.nearby_stopped
                    else -> null
                }?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (waiting) {
                    OutlinedButton(onClick = onCopyLink) { Text(stringResource(Res.string.nearby_copy_link)) }
                    OutlinedButton(onClick = onStop) { Text(stringResource(Res.string.nearby_stop)) }
                } else {
                    OutlinedButton(onClick = onStart) { Text(stringResource(Res.string.nearby_start)) }
                }
            }
        }
    }
}
