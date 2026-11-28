package dev.dache.app

import dev.dache.app.resources.Res
import dev.dache.app.resources.board_home_name
import dev.dache.app.resources.profile_default
import dev.dache.app.security.AppLockController
import dev.dache.app.sharing.ConfigSharing
import dev.dache.app.sharing.IncomingLinks
import dev.dache.core.account.AccountRepository
import dev.dache.core.account.AccountStore
import dev.dache.core.account.ProfileStore
import dev.dache.core.actions.ActionService
import dev.dache.core.actions.WriteLog
import dev.dache.core.alerts.ActiveProfileAlertStore
import dev.dache.core.alerts.AlertSchedule
import dev.dache.core.alerts.AlertSettings
import dev.dache.core.alerts.AlertStore
import dev.dache.core.alerts.BackgroundCheck
import dev.dache.core.alerts.ProfileAlertStore
import dev.dache.core.alerts.schedule
import dev.dache.core.boards.BackgroundStore
import dev.dache.core.boards.BoardRepository
import dev.dache.core.boards.BoardStore
import dev.dache.core.dashboard.DashboardRepository
import dev.dache.core.dashboard.HistoryStore
import dev.dache.core.dashboard.SnapshotStore
import dev.dache.core.icons.IconStore
import dev.dache.core.icons.ProviderIconRepository
import dev.dache.core.provider.ProviderCatalog
import dev.dache.core.security.IntegrityWarningSettings
import dev.dache.core.security.TokenVault
import dev.dache.core.settings.AppLockSettings
import dev.dache.core.settings.SettingsStore
import dev.dache.plugin.registry.PluginManager
import dev.dache.plugin.registry.PluginStore
import dev.dache.plugin.registry.RegistryClient
import dev.dache.plugin.runtime.RequestLogger
import dev.dache.plugin.runtime.http.createPluginHttpClient
import dev.dache.plugin.runtime.providerFor
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

/** Where the app keeps what it persists. Several are often one store implementing more than one of these. */
class AppStores(
    val accounts: AccountStore,
    /** Usually the same store as [accounts], so profiles and their accounts are kept together. */
    val profiles: ProfileStore,
    val settings: SettingsStore,
    /** Alert settings per profile; [AppContainer.alertStore] shows the active profile's. */
    val alerts: ProfileAlertStore,
    val writeLog: WriteLog,
    val plugins: PluginStore,
    /** The last refresh, shown until the first one of this process finishes. */
    val snapshots: SnapshotStore = SnapshotStore.None,
    /** What refreshes have shown over time, so charts reach back further than providers list. */
    val history: HistoryStore = HistoryStore.None,
    /** Fetched provider favicons, so they aren't fetched on every launch. */
    val icons: IconStore = IconStore.None,
    /** The boards users make. */
    val boards: BoardStore = BoardStore.InMemory(),
    /** Images uploaded as board backgrounds. */
    val backgrounds: BackgroundStore = BackgroundStore.InMemory(),
)

/**
 * Manual DI root, created once per process by the platform entry point. Pass [requestLogger] only in debug
 * builds; release builds keep the default and log nothing about requests. [httpClient] is the one every plugin
 * and the registry use; tests pass one with a mock engine.
 */
class AppContainer(
    vault: TokenVault,
    stores: AppStores,
    val scope: CoroutineScope,
    requestLogger: RequestLogger = RequestLogger.None,
    private val httpClient: HttpClient = createPluginHttpClient(),
) {
    val settingsStore: SettingsStore = stores.settings
    val alertStore: AlertStore = ActiveProfileAlertStore(stores.alerts, stores.profiles.profiles)
    private val profileAlerts: ProfileAlertStore = stores.alerts
    val writeLog: WriteLog = stores.writeLog
    private val accountStore = stores.accounts
    private val pluginStore = stores.plugins

    val registryClient = RegistryClient(httpClient)

    // Empty until the installed plugins are loaded: the app ships none of its own.
    private val catalog = ProviderCatalog(ready = false)

    val plugins =
        PluginManager(
            store = pluginStore,
            catalog = catalog,
            registry = registryClient,
            providerFor = { providerFor(it, vault, httpClient, requestLogger) },
            activeProfileId = stores.profiles.profiles.map { it.active.id },
        ).apply { start(scope) }

    val accountRepository = AccountRepository(accountStore, vault, catalog, profileStore = stores.profiles)
    val dashboardRepository =
        DashboardRepository(accountRepository, scope, store = stores.snapshots, historyStore = stores.history)

    /** Every provider's and account's icon; favicons are fetched in the background. */
    val providerIcons =
        ProviderIconRepository(catalog, accountRepository.accounts, scope, stores.icons).apply { start() }

    val boardRepository =
        BoardRepository(
            stores.boards,
            accountRepository.profiles,
            scope,
            defaultName = { getString(Res.string.board_home_name) },
            backgrounds = stores.backgrounds,
        )

    /** Board background images, read by the pages that draw them. */
    val backgroundImages: BackgroundStore = stores.backgrounds

    /** Exports the active profile's setup and imports others, as new profiles or into existing ones. */
    val configSharing =
        ConfigSharing(
            accountRepository,
            vault,
            boardRepository,
            stores.backgrounds,
            plugins,
            alertStore,
            defaultName = { getString(Res.string.profile_default) },
        )

    /** Nearby links opened from outside the app, waiting for the sharing page to confirm them. */
    val incomingLinks = IncomingLinks()

    /** Checks every profile that has background checks on, each with its own plugins. */
    val backgroundCheck =
        BackgroundCheck(dashboardRepository, accountRepository, profileAlerts, providersFor = plugins::providersFor)

    /** How often the platform has to run background checks, for every profile that has them on. */
    val alertSchedule: Flow<AlertSchedule> = profileAlerts.schedule(accountRepository.profiles)

    /** Each profile's alert settings, as the pages listing several profiles show them. */
    fun alertSettings(profileIds: Collection<String>): Flow<Map<String, AlertSettings>> =
        profileAlerts.alertSettings(profileIds)

    val actionService = ActionService(accountRepository, dashboardRepository, writeLog)

    /** Process-wide, so the lock outlives the activity and covers every way back into the app. */
    val appLock = AppLockController(settingsStore.appLock, scope)

    fun setConfirmExternalLinks(confirm: Boolean) {
        scope.launch { settingsStore.setConfirmExternalLinks(confirm) }
    }

    fun setAppLock(settings: AppLockSettings) {
        scope.launch { settingsStore.setAppLock(settings) }
    }

    fun setAlertSettings(settings: AlertSettings) {
        scope.launch { alertStore.setAlertSettings(settings) }
    }

    fun setIntegrityWarning(settings: IntegrityWarningSettings) {
        scope.launch { settingsStore.setIntegrityWarning(settings) }
    }

    /** Checks the registry at most once a day and installs updates that keep each plugin's hosts and auth. */
    fun updatePluginsInBackground() {
        scope.launch {
            restoreProviders()
            if (plugins.isCheckDue()) plugins.checkRegistry().onSuccess { plugins.autoUpdate(it) }
        }
    }

    /**
     * Whether the first-launch provider picker has to come first: no plugin is installed, none was picked before,
     * and no account needs one. The app ships no plugins of its own.
     */
    val needsProviderChoice: Flow<Boolean> =
        combine(plugins.needsProviderChoice, accountRepository.accounts) { needed, accounts ->
            needed &&
                accounts.isEmpty()
        }

    /**
     * Installs from the registry the plugin of every account that has none, such as accounts connected while the
     * app shipped its own plugins. Run by the app only, never the headless check, which mustn't write the plugin
     * store. Fails quietly offline; the next start tries again.
     */
    suspend fun restoreProviders() {
        val inUse =
            accountRepository.accounts
                .first()
                .groupBy { it.profileId }
                .mapValues { (_, accounts) -> accounts.map { it.providerId.id }.toSet() }
        plugins.restoreProviders(inUse)
    }

    /** Fire-and-forget refresh for entry points outside the UI tree, e.g. a keyboard shortcut. */
    fun refreshInBackground() {
        scope.launch { dashboardRepository.refresh() }
    }

    /**
     * Deletes profile [id] with its accounts, and forgets the plugins and alert settings it kept. Returns whether it
     * was deleted: the last profile can't be.
     */
    suspend fun deleteProfile(id: String): Boolean {
        if (!accountRepository.deleteProfile(id)) return false
        val left =
            accountRepository.profiles
                .first()
                .all
                .map { it.id }
                .toSet()
        plugins.keepProfiles(left)
        profileAlerts.keepProfiles(left)
        return true
    }
}
