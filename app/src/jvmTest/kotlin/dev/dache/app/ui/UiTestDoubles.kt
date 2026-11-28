package dev.dache.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import dev.dache.app.AppContainer
import dev.dache.app.AppStores
import dev.dache.app.InMemoryAccountStore
import dev.dache.app.InMemorySettingsStore
import dev.dache.app.InMemoryTokenVault
import dev.dache.app.ui.components.LinkOpener
import dev.dache.app.ui.components.LocalLinkOpener
import dev.dache.app.ui.layout.FormFactor
import dev.dache.app.ui.layout.LocalFormFactor
import dev.dache.app.ui.theme.DacheTheme
import dev.dache.core.account.InMemoryProfileStore
import dev.dache.core.actions.WriteLog
import dev.dache.core.actions.WriteLogEntry
import dev.dache.core.alerts.AlertSettings
import dev.dache.core.alerts.ProfileAlertState
import dev.dache.core.alerts.ProfileAlertStore
import dev.dache.core.model.ConnectedAccount
import dev.dache.core.security.TokenKey
import dev.dache.plugin.fixtures.FixturePlugins
import dev.dache.plugin.registry.InstalledPlugin
import dev.dache.plugin.registry.PluginSource
import dev.dache.plugin.registry.PluginState
import dev.dache.plugin.registry.PluginStore
import dev.dache.plugin.runtime.http.createPluginHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking

/** Theme, a link opener that opens nothing and the desktop layout, which every screen under test expects. */
@Composable
fun TestHost(
    formFactor: FormFactor = FormFactor.EXPANDED,
    content: @Composable () -> Unit,
) {
    val owner =
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
    DacheTheme(dark = false) {
        CompositionLocalProvider(
            LocalLinkOpener provides LinkOpener {},
            LocalFormFactor provides formFactor,
            LocalViewModelStoreOwner provides owner,
        ) {
            Box(Modifier.requiredSize(1024.dp, 768.dp)) { content() }
        }
    }
}

class InMemoryAlertStore : ProfileAlertStore {
    private val settings = MutableStateFlow(mapOf<String, AlertSettings>())
    private var states = emptyMap<String, ProfileAlertState>()

    override fun alertSettings(profileId: String): Flow<AlertSettings> =
        settings.map { it[profileId] ?: AlertSettings() }

    override fun alertSettings(profileIds: Collection<String>): Flow<Map<String, AlertSettings>> =
        settings.map { own -> profileIds.associateWith { own[it] ?: AlertSettings() } }

    override suspend fun setAlertSettings(
        profileId: String,
        settings: AlertSettings,
    ) {
        this.settings.update { it + (profileId to settings) }
    }

    override suspend fun alertStates(): Map<String, ProfileAlertState> = states

    override suspend fun setAlertStates(states: Map<String, ProfileAlertState>) {
        this.states = states
    }
}

class InMemoryWriteLog : WriteLog {
    private val log = MutableStateFlow<List<WriteLogEntry>>(emptyList())
    override val entries: Flow<List<WriteLogEntry>> = log

    override suspend fun append(entry: WriteLogEntry) = log.update { listOf(entry) + it }
}

class InMemoryPluginStore(
    initial: PluginState = PluginState(),
) : PluginStore {
    override val state = MutableStateFlow(initial)

    override suspend fun update(transform: (PluginState) -> PluginState) = state.update(transform)
}

/** Every request fails with 404: the fixture plugins are real, so no account can refresh and no registry answers. */
fun offlineClient(): HttpClient = createPluginHttpClient(MockEngine { respondError(HttpStatusCode.NotFound) })

/**
 * A whole app graph in memory with the fixture plugins installed, as after the first-launch pick, and no network.
 * [accounts] are connected already, with a token in the vault; the registry check isn't due, so nothing is fetched
 * on start but the accounts themselves.
 */
fun testContainer(
    accounts: List<ConnectedAccount> = emptyList(),
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
): AppContainer {
    val vault = InMemoryTokenVault()
    val accountStore = InMemoryAccountStore()
    runBlocking {
        accountStore.update { accounts }
        accounts.forEach { vault.put(TokenKey(it.providerId.id, it.id), "token-${it.id}") }
    }
    val settings = InMemorySettingsStore()
    return AppContainer(
        vault = vault,
        stores =
            AppStores(
                accounts = accountStore,
                profiles = InMemoryProfileStore(),
                settings = settings,
                alerts = InMemoryAlertStore(),
                writeLog = InMemoryWriteLog(),
                plugins = InMemoryPluginStore(fixturePlugins().copy(lastCheckedMillis = System.currentTimeMillis())),
            ),
        scope = scope,
        httpClient = offlineClient(),
    )
}

/** Every fixture plugin installed from the registry, as a user who picked them on first launch has them. */
fun fixturePlugins(): PluginState =
    PluginState(
        installed = FixturePlugins.json.values.map { InstalledPlugin(it, PluginSource.REGISTRY, "fixture") },
        providersChosen = true,
    )
