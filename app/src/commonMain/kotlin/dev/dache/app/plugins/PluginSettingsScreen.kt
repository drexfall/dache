package dev.dache.app.plugins

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.dache.app.navigation.ProviderAvatar
import dev.dache.app.resources.Res
import dev.dache.app.resources.plugin_settings_hidden_accounts
import dev.dache.app.resources.plugin_settings_off_body
import dev.dache.app.resources.plugin_settings_on
import dev.dache.app.resources.plugin_settings_services
import dev.dache.app.resources.plugin_settings_services_body
import dev.dache.app.resources.plugins_title
import dev.dache.app.service.pageTitle
import dev.dache.app.ui.layout.PageScaffold
import dev.dache.core.model.ServicePage
import dev.dache.plugin.registry.Plugin
import dev.dache.plugin.runtime.providerId
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * One plugin's settings for the active profile: whether it's on, and which of its [pages] (services) it shows and
 * fetches. Turned off, the profile's [accountCount] accounts of it stay saved but hidden. Unselected services are
 * neither shown nor fetched. Null [plugin] (removed meanwhile) shows an empty page.
 */
@Composable
fun PluginSettingsScreen(
    plugin: Plugin?,
    pages: List<ServicePage>,
    on: Boolean,
    hiddenPages: Set<String>,
    accountCount: Int,
    onSetOn: (Boolean) -> Unit,
    onSetPageShown: (pageId: String, shown: Boolean) -> Unit,
    onOpenMenu: (() -> Unit)?,
    onRefresh: () -> Unit = {},
) {
    PageScaffold(
        title = plugin?.manifest?.name ?: stringResource(Res.string.plugins_title),
        isRefreshing = false,
        onRefresh = onRefresh,
        onOpenMenu = onOpenMenu,
    ) {
        val manifest = plugin?.manifest ?: return@PageScaffold
        Card {
            ListItem(
                modifier = Modifier.toggleable(value = on, role = Role.Switch, onValueChange = onSetOn),
                leadingContent = { ProviderAvatar(manifest.providerId()) },
                headlineContent = { Text(stringResource(Res.string.plugin_settings_on, manifest.name)) },
                supportingContent = {
                    Column {
                        Text(stringResource(Res.string.plugin_settings_off_body))
                        if (accountCount > 0) {
                            Text(
                                pluralStringResource(
                                    Res.plurals.plugin_settings_hidden_accounts,
                                    accountCount,
                                    accountCount,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                },
                trailingContent = { Switch(checked = on, onCheckedChange = null) },
            )
        }

        if (pages.isEmpty()) return@PageScaffold
        Text(
            stringResource(Res.string.plugin_settings_services),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(Res.string.plugin_settings_services_body), style = MaterialTheme.typography.bodyMedium)
        Card {
            Column {
                pages.forEach { page ->
                    val shown = page.id !in hiddenPages
                    ListItem(
                        modifier =
                            Modifier.toggleable(
                                value = shown,
                                enabled = on,
                                role = Role.Checkbox,
                                onValueChange = { onSetPageShown(page.id, it) },
                            ),
                        leadingContent = { Checkbox(checked = shown, onCheckedChange = null, enabled = on) },
                        headlineContent = { Text(pageTitle(page)) },
                    )
                }
            }
        }
    }
}
