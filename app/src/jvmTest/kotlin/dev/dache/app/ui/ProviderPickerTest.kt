package dev.dache.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dache.app.AppContainer
import dev.dache.app.AppStores
import dev.dache.app.InMemoryAccountStore
import dev.dache.app.InMemorySettingsStore
import dev.dache.app.InMemoryTokenVault
import dev.dache.app.plugins.ProviderPick
import dev.dache.app.plugins.ProviderPickerScreen
import dev.dache.core.account.InMemoryProfileStore
import dev.dache.core.model.ConnectedAccount
import dev.dache.core.model.ProviderId
import dev.dache.plugin.api.AuthSpec
import dev.dache.plugin.api.IndexEntry
import dev.dache.plugin.registry.PluginState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProviderPickerTest {
    @get:Rule
    val rule = createComposeRule()

    private fun entry(
        id: String,
        name: String,
    ) = IndexEntry(
        id,
        name,
        "1.0.0",
        "dache",
        "plugins/$id/1.0.0.json",
        "00",
        listOf("api.$id.com"),
        AuthSpec.Bearer,
        listOf("SITES"),
    )

    private val entries = listOf(entry("netlify", "Netlify"), entry("github", "GitHub"))

    @Test
    fun picksProvidersAndContinuesWithThem() {
        var state by mutableStateOf<ProviderPick>(ProviderPick.Choosing(entries))
        var continued = 0
        rule.setContent {
            TestHost {
                ProviderPickerScreen(
                    state,
                    onToggle = { id ->
                        val choosing = state as ProviderPick.Choosing
                        state = choosing.copy(selected = choosing.selected + id)
                    },
                    onContinue = { continued++ },
                    onRetry = {},
                )
            }
        }

        rule.onNodeWithText("Continue with 0").assertIsNotEnabled()
        rule.onNodeWithText("Netlify").performClick()
        rule.onNodeWithText("Continue with 1").assertIsEnabled().performClick()

        assertEquals(1, continued)
    }

    @Test
    fun anUnreachableRegistryOffersARetry() {
        var retried = 0
        rule.setContent {
            TestHost {
                ProviderPickerScreen(ProviderPick.Unreachable("offline"), {}, {}, onRetry = { retried++ })
            }
        }

        rule.onNodeWithText("Can’t reach the plugin registry").assertExists()
        rule.onNodeWithText("Retry").performClick()

        assertEquals(1, retried)
    }

    @Test
    fun aFailedInstallSaysSoAndLetsTheUserTryAgain() {
        rule.setContent {
            TestHost {
                ProviderPickerScreen(ProviderPick.Choosing(entries, setOf("netlify"), failed = true), {}, {}, {})
            }
        }

        rule.onNodeWithText("couldn’t be downloaded", substring = true).assertExists()
        rule.onNodeWithText("Continue with 1").assertIsEnabled()
    }

    @Test
    fun onlyAFreshInstallAsksForProviders() =
        runBlocking {
            assertTrue(container(PluginState()).needsProviderChoice.first(), "nothing installed, nothing picked")
            assertFalse(container(fixturePlugins()).needsProviderChoice.first(), "plugins are installed")
            val upgraded = container(PluginState(), listOf(ConnectedAccount("a", ProviderId.NETLIFY, "acme")))
            assertFalse(
                upgraded.needsProviderChoice.first(),
                "accounts from before need their plugins back, not a pick",
            )
        }

    private fun container(
        plugins: PluginState,
        accounts: List<ConnectedAccount> = emptyList(),
    ): AppContainer {
        val store = InMemoryAccountStore()
        runBlocking { store.update { accounts } }
        return AppContainer(
            vault = InMemoryTokenVault(),
            stores =
                AppStores(
                    accounts = store,
                    profiles = InMemoryProfileStore(),
                    settings = InMemorySettingsStore(),
                    alerts = InMemoryAlertStore(),
                    writeLog = InMemoryWriteLog(),
                    plugins = InMemoryPluginStore(plugins),
                ),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            httpClient = offlineClient(),
        )
    }
}
