package dev.dache.app.alerts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.dache.app.resources.Res
import dev.dache.app.resources.action_open_notification_settings
import dev.dache.app.resources.alerts_body
import dev.dache.app.resources.alerts_choose
import dev.dache.app.resources.alerts_choose_body
import dev.dache.app.resources.alerts_denied
import dev.dache.app.resources.alerts_every
import dev.dache.app.resources.alerts_interval_hours
import dev.dache.app.resources.alerts_interval_minutes
import dev.dache.app.resources.alerts_other_profiles
import dev.dache.app.resources.alerts_title
import dev.dache.app.ui.components.DacheOutlinedButton
import dev.dache.core.alerts.AlertSettings
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Whether the app may post notifications, and how to ask. */
interface NotificationAccess {
    fun isGranted(): Boolean

    /** Asks if needed; true once notifications are allowed. */
    suspend fun request(): Boolean

    /** The system page where the user turns dache's notifications back on. */
    fun openSettings()
}

/**
 * The system's own setting for each alert category, where the platform has one: Android lists every profile's
 * categories as notification categories, which the user can block or make quieter there.
 */
interface AlertChannels {
    /** Whether the system keeps [categoryKey]'s alerts for [profileId] from showing. */
    fun isBlocked(
        profileId: String,
        categoryKey: String,
    ): Boolean

    /** Opens the system's settings for [categoryKey]'s alerts for [profileId]. */
    fun openSettings(
        profileId: String,
        categoryKey: String,
    )
}

/**
 * How a platform runs background checks: [access] to notify, [channels] where the system has per-category
 * settings, and an optional [footer] about scheduling.
 */
class BackgroundChecksPlatform(
    val access: NotificationAccess,
    val channels: AlertChannels? = null,
    val footer: (@Composable () -> Unit)? = null,
)

/**
 * Turns the profile's background checks on and off and sets how often they run; [onChooseAlerts] opens the page
 * that picks which alerts notify. Turning them on asks for permission to notify first. [otherProfiles] names the
 * other profiles with checks on, which keep running alongside. [footer] is for platform details, such as how the
 * checks are scheduled.
 */
@Composable
fun BackgroundChecksCard(
    settings: AlertSettings,
    access: NotificationAccess,
    onChange: (AlertSettings) -> Unit,
    footer: (@Composable () -> Unit)? = null,
    otherProfiles: List<String> = emptyList(),
    onChooseAlerts: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var denied by remember { mutableStateOf(false) }
    val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)
    Card {
        ListItem(
            modifier =
                Modifier.toggleable(value = settings.enabled, role = Role.Switch) { on ->
                    if (!on) {
                        onChange(settings.copy(enabled = false))
                    } else {
                        scope.launch {
                            denied = !access.request()
                            if (!denied) onChange(settings.copy(enabled = true))
                        }
                    }
                },
            colors = transparent,
            leadingContent = { Icon(Icons.Filled.Notifications, contentDescription = null) },
            headlineContent = { Text(stringResource(Res.string.alerts_title)) },
            supportingContent = { Text(stringResource(Res.string.alerts_body)) },
            trailingContent = { Switch(checked = settings.enabled, onCheckedChange = null) },
        )
        if (denied) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    stringResource(Res.string.alerts_denied),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                DacheOutlinedButton(onClick = access::openSettings) {
                    Text(stringResource(Res.string.action_open_notification_settings))
                }
            }
        }
        if (settings.enabled) {
            HorizontalDivider()
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.alerts_every), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AlertSettings.INTERVALS.forEach { minutes ->
                        FilterChip(
                            selected = settings.intervalMinutes == minutes,
                            onClick = { onChange(settings.copy(intervalMinutes = minutes)) },
                            label = { Text(intervalLabel(minutes)) },
                        )
                    }
                }
                footer?.invoke()
            }
            onChooseAlerts?.let { choose ->
                HorizontalDivider()
                ListItem(
                    modifier = Modifier.clickable(role = Role.Button, onClick = choose),
                    colors = transparent,
                    headlineContent = { Text(stringResource(Res.string.alerts_choose)) },
                    supportingContent = { Text(stringResource(Res.string.alerts_choose_body)) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                )
            }
        }
        if (otherProfiles.isNotEmpty()) {
            Text(
                stringResource(Res.string.alerts_other_profiles, otherProfiles.joinToString()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            )
        }
    }
}

@Composable
internal fun intervalLabel(minutes: Int): String =
    if (minutes % MINUTES_PER_HOUR == 0) {
        stringResource(Res.string.alerts_interval_hours, minutes / MINUTES_PER_HOUR)
    } else {
        stringResource(Res.string.alerts_interval_minutes, minutes)
    }

private const val MINUTES_PER_HOUR = 60
