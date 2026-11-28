package dev.dache.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.dache.app.alerts.AlertChannels
import dev.dache.app.alerts.AlertsScreen
import dev.dache.app.alerts.BackgroundChecksPlatform
import dev.dache.app.alerts.ProviderAlerts
import dev.dache.app.navigation.Destination
import dev.dache.app.plugins.PluginSettingsScreen
import dev.dache.app.plugins.PluginsScreen
import dev.dache.app.plugins.PluginsViewModel
import dev.dache.app.sharing.SharedAccount
import dev.dache.core.alerts.AlertSettings
import dev.dache.core.model.Profiles
import dev.dache.plugin.registry.Plugin
import dev.dache.plugin.runtime.providerId
import kotlinx.coroutines.launch

/**
 * The pages a profile's tools open from Edit profile: the plugin list, one plugin's settings, sharing, and which
 * alerts notify, where the platform runs background checks ([alerts]). [open] goes to other pages; [onConnect]
 * opens the add-account form for an imported account.
 */
@Composable
internal fun ProfileToolPages(
    container: AppContainer,
    target: Destination,
    onOpenMenu: (() -> Unit)?,
    open: (Destination) -> Unit,
    onConnect: (SharedAccount) -> Unit,
    confirmWithLock: (suspend () -> Boolean)? = null,
    alerts: BackgroundChecksPlatform? = null,
) {
    when (target) {
        Destination.Alerts -> AlertsPage(container, alerts?.channels, onOpenMenu)
        is Destination.PluginSettings -> PluginSettingsPage(container, target.pluginId, onOpenMenu)
        Destination.ShareProfile -> SharingPage(container, onOpenMenu, open, onConnect, confirmWithLock)
        else -> PluginsPage(container, onOpenMenu, onOpenPlugin = { open(Destination.PluginSettings(it.id)) })
    }
}

@Composable
private fun PluginsPage(
    container: AppContainer,
    onOpenMenu: (() -> Unit)?,
    onOpenPlugin: (Plugin) -> Unit,
) {
    val pluginsViewModel =
        viewModel {
            PluginsViewModel(container.plugins, container.registryClient, container.accountRepository.accounts)
        }
    val pluginsState by pluginsViewModel.state.collectAsStateWithLifecycle()
    PluginsScreen(pluginsViewModel, pluginsState, onOpenMenu, onOpenPlugin)
}

/**
 * Plugin [pluginId]'s settings for the active profile. Every change refreshes, so what was turned on is fetched
 * and what was turned off leaves the pages at once.
 */
@Composable
private fun PluginSettingsPage(
    container: AppContainer,
    pluginId: String,
    onOpenMenu: (() -> Unit)?,
) {
    val choices = container.plugins.choices
    val plugins by container.plugins.plugins.collectAsStateWithLifecycle()
    val off by choices.off.collectAsStateWithLifecycle(emptySet())
    val hidden by choices.hiddenPages.collectAsStateWithLifecycle(emptyMap())
    val accounts by container.accountRepository.accounts.collectAsStateWithLifecycle(emptyList())
    val profiles by container.accountRepository.profiles.collectAsStateWithLifecycle(Profiles())
    val plugin = plugins.firstOrNull { it.id == pluginId }
    val providerId = plugin?.manifest?.providerId()
    val pages = providerId?.let { container.accountRepository.catalog[it]?.pages }.orEmpty()
    PluginSettingsScreen(
        plugin = plugin,
        pages = pages,
        on = pluginId !in off,
        hiddenPages = hidden[pluginId].orEmpty(),
        accountCount = accounts.count { it.profileId == profiles.active.id && it.providerId == providerId },
        onSetOn = { on ->
            container.scope.launch {
                choices.setOn(pluginId, on)
                container.plugins.awaitApplied()
                container.refreshInBackground()
            }
        },
        onSetPageShown = { page, shown ->
            container.scope.launch {
                choices.setPageShown(pluginId, page, shown)
                container.plugins.awaitApplied()
                container.refreshInBackground()
            }
        },
        onRefresh = container::refreshInBackground,
        onOpenMenu = onOpenMenu,
    )
}

/** Which of the active profile's alerts notify, for the providers it has accounts with. */
@Composable
private fun AlertsPage(
    container: AppContainer,
    channels: AlertChannels?,
    onOpenMenu: (() -> Unit)?,
) {
    val profiles by container.accountRepository.profiles.collectAsStateWithLifecycle(Profiles())
    val settings by container.alertStore.alertSettings.collectAsStateWithLifecycle(AlertSettings())
    val state by container.dashboardRepository.state.collectAsStateWithLifecycle()
    val providers by container.accountRepository.catalog.providers
        .collectAsStateWithLifecycle()
    val entries =
        state.accounts
            .map { it.providerId }
            .distinct()
            .sortedBy { it.displayName.lowercase() }
            .map { ProviderAlerts(it, providers[it]?.alertCategories.orEmpty()) }
    AlertsScreen(
        profile = profiles.active,
        settings = settings,
        providers = entries,
        channels = channels,
        onChange = container::setAlertSettings,
        isRefreshing = state.isRefreshing,
        onRefresh = container::refreshInBackground,
        onOpenMenu = onOpenMenu,
    )
}
