package dev.dache.app.sharing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.dache.app.resources.Res
import dev.dache.app.resources.nearby_body
import dev.dache.app.resources.nearby_copy_link
import dev.dache.app.resources.nearby_countdown
import dev.dache.app.resources.nearby_ending
import dev.dache.app.resources.nearby_expired
import dev.dache.app.resources.nearby_failed
import dev.dache.app.resources.nearby_qr_description
import dev.dache.app.resources.nearby_receive
import dev.dache.app.resources.nearby_receive_body
import dev.dache.app.resources.nearby_receive_cancel
import dev.dache.app.resources.nearby_receive_title
import dev.dache.app.resources.nearby_restart
import dev.dache.app.resources.nearby_sent
import dev.dache.app.resources.nearby_stop
import dev.dache.app.resources.nearby_stopped
import dev.dache.app.resources.nearby_title
import dev.dache.app.resources.nearby_tokens
import dev.dache.app.resources.nearby_tokens_body
import dev.dache.app.resources.nearby_tokens_confirm_body
import dev.dache.app.resources.nearby_tokens_confirm_title
import dev.dache.app.resources.share_preparing
import dev.dache.app.ui.components.DacheOutlinedButton
import dev.dache.app.ui.components.DacheTextButton
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration.Companion.seconds

/**
 * Sending the setup to one nearby device. Its code shows as soon as [sending] has one, and changes every 30
 * seconds until sending ends. Tokens go only if [includeTokens] is on, and only this way; switching it makes a new
 * code. Once sending ends, it says how, with a way to start again.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NearbyCard(
    sending: NearbySending,
    includeTokens: Boolean,
    onIncludeTokens: (Boolean) -> Unit,
    onRestart: () -> Unit,
    onStop: () -> Unit,
    onCopyLink: () -> Unit,
) {
    Card {
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.nearby_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(Res.string.nearby_body), style = MaterialTheme.typography.bodyMedium)
            ListItem(
                modifier =
                    Modifier.toggleable(
                        value = includeTokens,
                        role = Role.Switch,
                        onValueChange = onIncludeTokens,
                    ),
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text(stringResource(Res.string.nearby_tokens)) },
                supportingContent = { Text(stringResource(Res.string.nearby_tokens_body)) },
                trailingContent = { Switch(checked = includeTokens, onCheckedChange = null) },
            )
            when (sending) {
                NearbySending.Starting -> Text(stringResource(Res.string.share_preparing))
                is NearbySending.Waiting -> {
                    val code = remember(sending.link) { qrCodeOf(sending.link) }
                    code?.let { QrImage(it, stringResource(Res.string.nearby_qr_description)) }
                    Countdown(sending)
                }
                else ->
                    Text(
                        when (sending) {
                            NearbySending.Sent -> stringResource(Res.string.nearby_sent)
                            NearbySending.Expired -> stringResource(Res.string.nearby_expired)
                            is NearbySending.Failed -> sending.reason ?: stringResource(Res.string.nearby_failed)
                            else -> stringResource(Res.string.nearby_stopped)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (sending) {
                    NearbySending.Starting -> Unit
                    is NearbySending.Waiting -> {
                        DacheOutlinedButton(onClick = onCopyLink) { Text(stringResource(Res.string.nearby_copy_link)) }
                        DacheOutlinedButton(onClick = onStop) { Text(stringResource(Res.string.nearby_stop)) }
                    }
                    else -> DacheOutlinedButton(onClick = onRestart) { Text(stringResource(Res.string.nearby_restart)) }
                }
            }
        }
    }
}

/** How long until [waiting]'s code changes and sending ends, ticking each second. */
@Composable
private fun Countdown(waiting: NearbySending.Waiting) {
    var nextCode by remember(waiting) { mutableStateOf(secondsUntil(waiting.nextCodeAt)) }
    var ends by remember(waiting) { mutableStateOf(secondsUntil(waiting.endsAt)) }
    LaunchedEffect(waiting) {
        while (true) {
            delay(1.seconds)
            nextCode = secondsUntil(waiting.nextCodeAt)
            ends = secondsUntil(waiting.endsAt)
        }
    }
    val text =
        if (nextCode < ends) {
            stringResource(Res.string.nearby_countdown, nextCode, clock(ends))
        } else {
            stringResource(Res.string.nearby_ending, clock(ends))
        }
    Text(text, style = MaterialTheme.typography.bodySmall)
}

private fun secondsUntil(mark: ComparableTimeMark): Int = (-mark.elapsedNow()).inWholeSeconds.toInt().coerceAtLeast(0)

/** [seconds] as m:ss. */
private fun clock(seconds: Int): String =
    "${seconds / SECONDS_PER_MINUTE}:${(seconds % SECONDS_PER_MINUTE).toString().padStart(2, '0')}"

private const val SECONDS_PER_MINUTE = 60

/** Asks before receiving a nearby link that came from outside the app, naming the device it would fetch from. */
@Composable
fun IncomingLinkDialog(
    host: String,
    onReceive: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(Res.string.nearby_receive_title)) },
        text = { Text(stringResource(Res.string.nearby_receive_body, host)) },
        confirmButton = { DacheTextButton(onClick = onReceive) { Text(stringResource(Res.string.nearby_receive)) } },
        dismissButton = {
            DacheTextButton(
                onClick = onCancel,
            ) { Text(stringResource(Res.string.nearby_receive_cancel)) }
        },
    )
}

/**
 * Asks before tokens go into the nearby code, on a device without a screen lock to ask for instead. Whoever scans
 * the code gets every token in the profile.
 */
@Composable
fun IncludeTokensDialog(
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(Res.string.nearby_tokens_confirm_title)) },
        text = { Text(stringResource(Res.string.nearby_tokens_confirm_body)) },
        confirmButton = { DacheTextButton(onClick = onConfirm) { Text(stringResource(Res.string.nearby_tokens)) } },
        dismissButton = {
            DacheTextButton(
                onClick = onCancel,
            ) { Text(stringResource(Res.string.nearby_receive_cancel)) }
        },
    )
}
