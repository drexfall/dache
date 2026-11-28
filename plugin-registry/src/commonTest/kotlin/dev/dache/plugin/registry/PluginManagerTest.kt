package dev.dache.plugin.registry

import dev.dache.core.model.Capability
import dev.dache.core.model.ConnectedAccount
import dev.dache.core.model.ProviderSnapshot
import dev.dache.core.provider.DevOpsProvider
import dev.dache.core.provider.ProviderCatalog
import dev.dache.core.provider.ProviderChoices
import dev.dache.plugin.api.PluginManifest
import dev.dache.plugin.fixtures.FixturePlugins
import dev.dache.plugin.runtime.http.createPluginHttpClient
import dev.dache.plugin.runtime.providerId
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PluginManagerTest {
    private val base = "https://registry.example/index"
    private var files = mapOf<String, String>()

    // Stream bodies without a Content-Length, as a chunked response would arrive.
    private var withoutLength = false

    // As a user who picked providers on first launch has it: the registry's plugins, installed from it.
    private val store = InMemoryPluginStore(fixtureState())
    private val catalog = ProviderCatalog(ready = false)
    private val installedNetlifyVersion = FixturePlugins.manifests.single { it.id == "netlify" }.version

    private fun serve(
        index: String,
        signature: String,
    ) {
        files =
            mapOf(
                "$base/index.json" to index,
                "$base/index.json.sig" to signature,
                "$base/plugins/netlify/50.0.0.json" to RegistryFixtures.NETLIFY_50_0_0,
                "$base/plugins/netlify/60.0.0.json" to RegistryFixtures.NETLIFY_60_0_0,
                "$base/plugins/example/0.1.0.json" to RegistryFixtures.EXAMPLE_0_1_0,
            )
    }

    private val client =
        createPluginHttpClient(
            MockEngine { request ->
                files[request.url.toString()]?.let { body ->
                    if (withoutLength) respond(ByteReadChannel(body.encodeToByteArray())) else respond(body)
                } ?: respondError(HttpStatusCode.NotFound)
            },
        )

    private val activeProfile = MutableStateFlow("work")

    private fun TestScope.manager(): PluginManager =
        PluginManager(
            store = store,
            catalog = catalog,
            registry = RegistryClient(client, "$base/index.json", listOf(RegistryFixtures.PUBLIC_KEY)),
            providerFor = ::FakeProvider,
            activeProfileId = activeProfile,
        ).also {
            it.start(backgroundScope)
            runCurrent()
        }

    @Test
    fun installedPluginsFillTheCatalogOnceTheStoreIsRead() =
        runTest {
            val manager = manager()

            catalog.awaitReady()
            assertEquals(FixturePlugins.manifests.size, catalog.providers.value.size)
            assertTrue(manager.plugins.value.all { it.source == PluginSource.REGISTRY })
        }

    @Test
    fun aFirstLaunchHasNoPluginsUntilTheUserPicksTheirProviders() =
        runTest {
            store.state.value = PluginState()
            serve(RegistryFixtures.INDEX_10, RegistryFixtures.INDEX_10_SIG)
            val manager = manager()
            assertTrue(catalog.providers.value.isEmpty(), "the app ships no plugins")
            assertTrue(manager.needsProviderChoice.first())

            manager.installFromRegistry(listOf("netlify")).getOrThrow()
            runCurrent()

            assertEquals(listOf("netlify"), manager.plugins.value.map { it.id })
            assertEquals(
                PluginSource.REGISTRY,
                manager.plugins.value
                    .single()
                    .source,
            )
            assertFalse(manager.needsProviderChoice.first())
            activeProfile.value = "home"
            runCurrent()
            assertEquals(listOf("netlify"), manager.plugins.value.map { it.id }, "new profiles start with the pick")
        }

    @Test
    fun aPickTheRegistryCantFullyServeInstallsNothing() =
        runTest {
            store.state.value = PluginState()
            serve(RegistryFixtures.INDEX_10, RegistryFixtures.INDEX_10_SIG)
            val manager = manager()

            assertTrue(manager.installFromRegistry(listOf("netlify", "nowhere")).isFailure)
            runCurrent()

            assertTrue(manager.plugins.value.isEmpty())
            assertTrue(manager.needsProviderChoice.first(), "the picker stays")
        }

    @Test
    fun accountsFromWhenPluginsCameWithTheAppGetThemFromTheRegistry() =
        runTest {
            store.state.value = PluginState()
            serve(RegistryFixtures.INDEX_10, RegistryFixtures.INDEX_10_SIG)
            val manager = manager()

            manager.restoreProviders(mapOf("work" to setOf("netlify"))).getOrThrow()
            runCurrent()

            assertEquals(listOf("netlify"), manager.plugins.value.map { it.id })
            assertFalse(manager.needsProviderChoice.first(), "an upgrade never shows the picker")
        }

    @Test
    fun restoringNeedsNoRegistryWhenNothingIsMissing() =
        runTest {
            // Nothing served: any request would fail.
            val manager = manager()

            assertTrue(manager.restoreProviders(mapOf("work" to setOf("netlify"))).isSuccess)
        }

    @Test
    fun updatesKeepingHostsAndAuthInstallWithoutAsking() =
        runTest {
            serve(RegistryFixtures.INDEX_10, RegistryFixtures.INDEX_10_SIG)
            val manager = manager()

            val index = manager.checkRegistry().getOrThrow()
            val waiting = manager.autoUpdate(index)
            runCurrent()

            assertTrue(waiting.isEmpty())
            val netlify = manager.plugins.value.single { it.id == "netlify" }
            assertEquals("50.0.0", netlify.manifest.version)
            assertEquals(PluginSource.REGISTRY, netlify.source)
            assertEquals(
                listOf("example"),
                manager.plugins.value
                    .missingFrom(index)
                    .map { it.id },
            )
            assertEquals(10, store.state.first().lastSerial)
        }

    @Test
    fun anUpdateThatAddsAHostWaitsForApproval() =
        runTest {
            serve(RegistryFixtures.INDEX_20, RegistryFixtures.INDEX_20_SIG)
            val manager = manager()

            val waiting = manager.autoUpdate(manager.checkRegistry().getOrThrow())
            runCurrent()

            assertEquals("60.0.0", waiting.single().entry.version)
            assertTrue(waiting.single().needsApproval)
            assertEquals(
                installedNetlifyVersion,
                manager.plugins.value
                    .single { it.id == "netlify" }
                    .manifest.version,
            )

            val pending = manager.prepare(waiting.single().entry).getOrThrow()
            assertTrue(pending.needsConsent)
            manager.install(pending)
            runCurrent()
            assertEquals(
                "60.0.0",
                manager.plugins.value
                    .single { it.id == "netlify" }
                    .manifest.version,
            )
        }

    @Test
    fun anIndexSignedByAnotherKeyIsRefused() =
        runTest {
            serve(RegistryFixtures.INDEX_10, RegistryFixtures.INDEX_20_SIG)
            val manager = manager()

            val error = manager.checkRegistry().exceptionOrNull()

            assertIs<RegistryException>(error)
            assertIs<RegistryStatus.Failed>(manager.registryStatus.value)
        }

    @Test
    fun anOlderIndexThanOneAlreadySeenIsRefused() =
        runTest {
            store.update { it.copy(lastSerial = 10) }
            serve(RegistryFixtures.INDEX_5, RegistryFixtures.INDEX_5_SIG)

            assertTrue(manager().checkRegistry().isFailure)
        }

    @Test
    fun aManifestThatDoesntMatchItsDigestIsRefused() =
        runTest {
            serve(RegistryFixtures.INDEX_10, RegistryFixtures.INDEX_10_SIG)
            val manager = manager()
            val index = manager.checkRegistry().getOrThrow()
            files =
                files + ("$base/plugins/example/0.1.0.json" to RegistryFixtures.EXAMPLE_0_1_0.replace("0.1.0", "0.1.1"))

            val error = manager.prepare(index.plugins.single { it.id == "example" }).exceptionOrNull()

            assertTrue(error?.message.orEmpty().contains("checksum"), error.toString())
        }

    @Test
    fun sideloadingNeedsTheOptInAndStaysUnverified() =
        runTest {
            val manager = manager()

            assertTrue(manager.prepareSideload(RegistryFixtures.EXAMPLE_0_1_0).isFailure)
            manager.setAllowSideload(true)
            val pending = manager.prepareSideload(RegistryFixtures.EXAMPLE_0_1_0).getOrThrow()
            assertTrue(pending.needsConsent)
            manager.install(pending)
            runCurrent()

            val example = assertNotNull(manager.plugins.value.firstOrNull { it.id == "example" })
            assertFalse(example.verified)
            assertNotNull(catalog[example.manifest.providerId()])
        }

    @Test
    fun eachProfileKeepsItsOwnPlugins() =
        runTest {
            val manager = manager()
            manager.setAllowSideload(true)
            manager.install(manager.prepareSideload(RegistryFixtures.EXAMPLE_0_1_0).getOrThrow())
            runCurrent()
            val example = manager.plugins.value.single { it.id == "example" }

            activeProfile.value = "home"
            runCurrent()
            assertTrue(manager.plugins.value.none { it.id == "example" })
            assertNull(catalog[example.manifest.providerId()], "the other profile's providers leave the catalog")
            assertFalse(manager.allowSideload.first(), "the opt-in is per profile too")

            activeProfile.value = "work"
            runCurrent()
            assertNotNull(manager.plugins.value.firstOrNull { it.id == "example" })
        }

    @Test
    fun pluginsInstalledBeforeProfilesHadTheirOwnStayInEveryProfile() =
        runTest {
            val manager = manager()
            activeProfile.value = "home"
            manager.setAllowSideload(true)
            manager.install(manager.prepareSideload(RegistryFixtures.EXAMPLE_0_1_0).getOrThrow())
            runCurrent()
            // Moved back to where an install was kept before plugins were per profile.
            store.update { PluginState(installed = it.of("home").installed, allowSideload = true) }
            runCurrent()

            activeProfile.value = "work"
            runCurrent()
            assertNotNull(manager.plugins.value.firstOrNull { it.id == "example" })
            assertTrue(manager.allowSideload.first())
        }

    @Test
    fun anotherProfilesProvidersAreItsOwnAndLeaveTheCatalogAlone() =
        runTest {
            val manager = manager()
            manager.setAllowSideload(true)
            manager.install(manager.prepareSideload(RegistryFixtures.EXAMPLE_0_1_0).getOrThrow())
            manager.choices.setOn("netlify", false)
            runCurrent()
            val example =
                manager.plugins.value
                    .single { it.id == "example" }
                    .manifest
                    .providerId()
            val netlify =
                manager.plugins.value
                    .single { it.id == "netlify" }
                    .manifest
                    .providerId()
            val shown = catalog.providers.value

            // Work is active; home never installed the example plugin nor turned anything off.
            val home = manager.providersFor("home")

            assertNull(home[example], "home doesn't have work's plugin")
            assertEquals(emptySet(), home.choices.off)
            assertNotNull(home[netlify])
            assertEquals(shown, catalog.providers.value, "the catalog still holds the active profile's")
            val work = manager.providersFor("work")
            assertNotNull(work[example])
            assertEquals(setOf(netlify), work.choices.off)
        }

    @Test
    fun turnedOffPluginsAndHiddenPagesReachTheCatalogForTheirProfileOnly() =
        runTest {
            val manager = manager()
            val netlify =
                manager.plugins.value
                    .single { it.id == "netlify" }
                    .manifest
                    .providerId()

            manager.choices.setOn("netlify", false)
            manager.choices.setPageShown("netlify", "dns", false)
            runCurrent()
            assertEquals(setOf(netlify), catalog.choices.value.off)
            assertEquals(setOf("dns"), catalog.choices.value.hiddenPages(netlify))
            assertNotNull(catalog[netlify], "a plugin turned off stays installed")

            activeProfile.value = "home"
            runCurrent()
            assertEquals(ProviderChoices(), catalog.choices.value)

            activeProfile.value = "work"
            manager.choices.setOn("netlify", true)
            manager.choices.setPageShown("netlify", "dns", true)
            runCurrent()
            assertEquals(ProviderChoices(), catalog.choices.value)
        }

    @Test
    fun awaitingAppliedChoicesMeansTheCatalogHasThem() =
        runTest {
            val manager = manager()
            val netlify =
                manager.plugins.value
                    .single { it.id == "netlify" }
                    .manifest
                    .providerId()

            // No runCurrent: a refresh started straight after the change would see the old choices.
            manager.choices.setOn("netlify", false)
            manager.awaitApplied()

            assertEquals(setOf(netlify), catalog.choices.value.off)
        }

    @Test
    fun aDeletedProfilesPluginsAreForgotten() =
        runTest {
            val manager = manager()
            manager.choices.setOn("netlify", false)
            activeProfile.value = "home"
            runCurrent()
            manager.choices.setOn("github", false)

            manager.keepProfiles(setOf("home"))

            assertEquals(
                setOf("home"),
                store.state
                    .first()
                    .profiles.keys,
            )
        }

    @Test
    fun anInstallGoesToTheProfileItWasPreparedIn() =
        runTest {
            val manager = manager()
            manager.setAllowSideload(true)
            val pending = manager.prepareSideload(RegistryFixtures.EXAMPLE_0_1_0).getOrThrow()

            // The consent screen is still up when the user switches profiles.
            activeProfile.value = "home"
            runCurrent()
            manager.install(pending)
            runCurrent()

            assertTrue(manager.plugins.value.none { it.id == "example" })
            assertTrue(
                store.state
                    .first()
                    .of("work")
                    .installed
                    .any { "\"example\"" in it.json },
            )
        }

    @Test
    fun anInstallFailsWhenWhatItReplacesChangedMeanwhile() =
        runTest {
            val manager = manager()
            manager.setAllowSideload(true)
            val first = manager.prepareSideload(RegistryFixtures.EXAMPLE_0_1_0).getOrThrow()
            val second = manager.prepareSideload(RegistryFixtures.EXAMPLE_0_1_0).getOrThrow()
            manager.install(first)

            assertTrue(runCatching { manager.install(second) }.isFailure, "it was shown replacing nothing")
        }

    @Test
    fun aPluginForAccountsWhosePluginWasRemovedWarnsAboutTheirTokens() {
        val manifest = RegistryClient.load(RegistryFixtures.EXAMPLE_0_1_0, "test")
        val pending = PendingInstall(manifest, RegistryFixtures.EXAMPLE_0_1_0, "x", PluginSource.SIDELOADED, null)

        assertTrue(pending.changesAccessForSavedTokens)
    }

    @Test
    fun unrelatedWritesKeepEachPluginsProvider() =
        runTest {
            val manager = manager()
            val netlify =
                manager.plugins.value
                    .single { it.id == "netlify" }
                    .manifest
                    .providerId()
            val before = assertNotNull(catalog[netlify])

            store.update { it.copy(lastCheckedMillis = 1) }
            manager.setAllowSideload(true)
            runCurrent()

            assertSame(before, catalog[netlify], "its rate limiter and caches carry on")
        }

    @Test
    fun removingAPluginTakesItsProviderAway() =
        runTest {
            val manager = manager()
            val netlify =
                manager.plugins.value
                    .single { it.id == "netlify" }
                    .manifest
                    .providerId()

            manager.remove("netlify")
            runCurrent()

            assertTrue(manager.plugins.value.none { it.id == "netlify" }, "nothing built in takes its place")
            assertNull(catalog[netlify])
        }

    @Test
    fun anOversizedIndexIsRefusedBeforeItIsParsed() =
        runTest {
            serve("x".repeat(RegistryClient.MAX_MANIFEST_BYTES + 1), RegistryFixtures.INDEX_10_SIG)
            val manager = manager()

            val failure = manager.checkRegistry().exceptionOrNull()

            assertIs<RegistryException>(failure)
            assertEquals("That file is too large to be a plugin.", failure.message)
            assertIs<RegistryStatus.Failed>(manager.registryStatus.value)
        }

    @Test
    fun anOversizedIndexWithoutALengthIsRefusedToo() =
        runTest {
            serve("x".repeat(RegistryClient.MAX_MANIFEST_BYTES + 1), RegistryFixtures.INDEX_10_SIG)
            withoutLength = true
            val manager = manager()

            val failure = manager.checkRegistry().exceptionOrNull()

            assertIs<RegistryException>(failure)
            assertEquals("That file is too large to be a plugin.", failure.message)
        }

    @Test
    fun aStreamedIndexWithoutALengthStillVerifies() =
        runTest {
            serve(RegistryFixtures.INDEX_10, RegistryFixtures.INDEX_10_SIG)
            withoutLength = true

            assertTrue(manager().checkRegistry().isSuccess)
        }

    @Test
    fun versionsCompareNumerically() {
        assertTrue(isNewer("1.10.0", "1.9.9"))
        assertFalse(isNewer("1.0.0", "1.0.0"))
        assertFalse(isNewer("1.0.0-beta", "0.9.0"))
    }
}

private class FakeProvider(
    manifest: PluginManifest,
) : DevOpsProvider {
    override val id = manifest.providerId()
    override val capabilities = emptySet<Capability>()

    override suspend fun validateCredentials(
        token: String,
        settings: Map<String, String>,
    ) = error("not used")

    override suspend fun fetchSnapshot(account: ConnectedAccount): Result<ProviderSnapshot> = error("not used")
}

private class InMemoryPluginStore(
    initial: PluginState = PluginState(),
) : PluginStore {
    override val state = MutableStateFlow(initial)

    override suspend fun update(transform: (PluginState) -> PluginState) = state.update(transform)
}

/** Every fixture plugin installed from the registry, as after the first-launch pick. */
internal fun fixtureState(): PluginState =
    PluginState(
        installed =
            FixturePlugins.json.values.map {
                InstalledPlugin(it, PluginSource.REGISTRY, sha256Hex(it.encodeToByteArray()))
            },
        providersChosen = true,
    )
