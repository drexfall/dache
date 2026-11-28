package dev.dache.app.alerts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.Card
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.dache.app.navigation.ProviderAvatar
import dev.dache.app.profiles.profileName
import dev.dache.app.resources.Res
import dev.dache.app.resources.alerts_blocked
import dev.dache.app.resources.alerts_category_settings
import dev.dache.app.resources.alerts_checks_off
import dev.dache.app.resources.alerts_no_accounts_body
import dev.dache.app.resources.alerts_no_accounts_title
import dev.dache.app.resources.alerts_none_declared
import dev.dache.app.resources.alerts_notify_when
import dev.dache.app.resources.alerts_page_title
import dev.dache.app.resources.alerts_profile
import dev.dache.app.ui.components.DacheTextButton
import dev.dache.app.ui.components.EmptyState
import dev.dache.app.ui.layout.PageScaffold
import dev.dache.core.alerts.AlertSettings
import dev.dache.core.model.AlertCategory
import dev.dache.core.model.Profile
import dev.dache.core.model.ProviderId
import org.jetbrains.compose.resources.stringResource

/** A provider the profile has accounts with, and the alert categories its plugin declares. */
data class ProviderAlerts(
    val provider: ProviderId,
    val categories: List<AlertCategory>,
)

/**
 * Which of each provider's alert categories notify for [profile], the active one. Where the platform has its own
 * per-category settings ([channels]), a category the system blocks says so and links there. Whether checks run,
 * and how often, is set in Edit profile; with them off, the choices here wait for them.
 */
@Composable
fun AlertsScreen(
    profile: Profile,
    settings: AlertSettings,
    providers: List<ProviderAlerts>,
    channels: AlertChannels?,
    onChange: (AlertSettings) -> Unit,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onOpenMenu: (() -> Unit)?,
) {
    PageScaffold(
        title = stringResource(Res.string.alerts_page_title),
        subtitle = stringResource(Res.string.alerts_profile, profileName(profile)),
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        onOpenMenu = onOpenMenu,
    ) {
        if (providers.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.AccountCircle,
                title = stringResource(Res.string.alerts_no_accounts_title),
                body = stringResource(Res.string.alerts_no_accounts_body),
            )
            return@PageScaffold
        }
        if (!settings.enabled) {
            Text(stringResource(Res.string.alerts_checks_off), style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            stringResource(Res.string.alerts_notify_when),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 8.dp).semantics { heading() },
        )
        // The system's blocks change outside the app, so they're read again whenever the page comes back.
        var resumes by remember { mutableIntStateOf(0) }
        LifecycleResumeEffect(Unit) {
            resumes++
            onPauseOrDispose {}
        }
        providers.forEach { entry -> ProviderCard(entry, settings, profile.id, channels, resumes, onChange) }
    }
}

@Composable
private fun ProviderCard(
    entry: ProviderAlerts,
    settings: AlertSettings,
    profileId: String,
    channels: AlertChannels?,
    resumes: Int,
    onChange: (AlertSettings) -> Unit,
) {
    val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)
    Card {
        ListItem(
            colors = transparent,
            leadingContent = { ProviderAvatar(entry.provider) },
            headlineContent = { Text(entry.provider.displayName, style = MaterialTheme.typography.titleMedium) },
        )
        if (entry.categories.isEmpty()) {
            Text(
                stringResource(Res.string.alerts_none_declared, entry.provider.displayName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            )
        }
        entry.categories.forEach { category ->
            val on = settings.allows(category, entry.provider)
            val key = category.key(entry.provider)
            val blocked =
                remember(resumes, on, settings.enabled) {
                    on && settings.enabled && channels?.isBlocked(profileId, key) == true
                }
            ListItem(
                modifier =
                    Modifier.toggleable(value = on, role = Role.Switch) {
                        onChange(settings.with(category, entry.provider, it))
                    },
                colors = transparent,
                headlineContent = { Text(category.label) },
                supportingContent = {
                    Column {
                        category.description?.let { Text(it) }
                        if (blocked) {
                            Text(stringResource(Res.string.alerts_blocked), color = MaterialTheme.colorScheme.error)
                            DacheTextButton(onClick = { channels?.openSettings(profileId, key) }) {
                                Text(stringResource(Res.string.alerts_category_settings, category.label))
                            }
                        }
                    }
                },
                trailingContent = { Switch(checked = on, onCheckedChange = null) },
            )
        }
    }
}
