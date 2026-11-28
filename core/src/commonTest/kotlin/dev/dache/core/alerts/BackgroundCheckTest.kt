package dev.dache.core.alerts

import dev.dache.core.account.AccountRepository
import dev.dache.core.dashboard.DashboardRepository
import dev.dache.core.fakes.InMemoryAccountStore
import dev.dache.core.fakes.InMemoryProfileAlertStore
import dev.dache.core.fakes.InMemoryTokenVault
import dev.dache.core.model.AccountInfo
import dev.dache.core.model.AlertCategory
import dev.dache.core.model.Capability
import dev.dache.core.model.ConnectedAccount
import dev.dache.core.model.Monitor
import dev.dache.core.model.MonitorStatus
import dev.dache.core.model.Profile
import dev.dache.core.model.ProviderError
import dev.dache.core.model.ProviderId
import dev.dache.core.model.ProviderSnapshot
import dev.dache.core.model.ResourceKind
import dev.dache.core.provider.DevOpsProvider
import dev.dache.core.provider.ProfileProviders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class BackgroundCheckTest {
    private val provider = MonitorsProvider()
    private val store = InMemoryProfileAlertStore(fallback = AlertSettings(enabled = true))
    private val accounts =
        AccountRepository(InMemoryAccountStore(), InMemoryTokenVault(), mapOf(provider.id to provider))
    private var now = Instant.parse("2026-11-15T10:00:00Z")
    private val clock =
        object : Clock {
            override fun now(): Instant = now
        }

    private fun check(
        scope: CoroutineScope,
        providersFor: (suspend (String) -> ProfileProviders)? = null,
    ): BackgroundCheck {
        val dashboard = DashboardRepository(accounts, scope, clock)
        return if (providersFor == null) {
            BackgroundCheck(dashboard, accounts, store, clock = clock)
        } else {
            BackgroundCheck(dashboard, accounts, store, providersFor, clock)
        }
    }

    /** Runs a check a full interval after the last, so every profile with checks on is due. */
    private suspend fun BackgroundCheck.next(): List<Alert> {
        now += 15.minutes
        return run()
    }

    private fun settings(vararg profiles: Pair<String, AlertSettings>) {
        store.fallback = AlertSettings()
        store.settings.value = profiles.toMap()
    }

    @Test
    fun theFirstCheckRecordsWhatIsAlreadyDownWithoutAlerting() =
        runTest {
            accounts.connect(provider.id, "token-123")
            provider.down = setOf("api")
            val check = check(backgroundScope)

            assertTrue(check.next().isEmpty())
            assertEquals(
                1,
                store.states
                    .getValue(Profile.DEFAULT_ID)
                    .reported.size,
            )
        }

    @Test
    fun aMonitorGoingDownAlertsOnceAndAgainAfterItRecovers() =
        runTest {
            accounts.connect(provider.id, "token-123")
            val check = check(backgroundScope)
            check.next()

            provider.down = setOf("api")
            assertEquals(listOf("Monitor down: api"), check.next().map { it.title })
            assertTrue(check.next().isEmpty())

            provider.down = emptySet()
            check.next()
            provider.down = setOf("api")
            assertEquals(1, check.next().size)
        }

    @Test
    fun aFailedRefreshForgetsNothing() =
        runTest {
            accounts.connect(provider.id, "token-123")
            val check = check(backgroundScope)
            provider.down = setOf("api")
            check.next()
            check.next()

            provider.failing = true
            assertTrue(check.next().isEmpty())
            provider.failing = false
            assertTrue(check.next().isEmpty(), "the monitor was down all along; it must not alert again")
        }

    @Test
    fun aCategorySwitchedOffDoesntAlert() =
        runTest {
            accounts.connect(provider.id, "token-123")
            settings(
                Profile.DEFAULT_ID to AlertSettings(enabled = true).with(MonitorsProvider.DOWN, provider.id, false),
            )
            val check = check(backgroundScope)
            check.next()

            provider.down = setOf("api")
            assertTrue(check.next().isEmpty())
        }

    @Test
    fun aCategoryOffByDefaultAlertsOnlyOnceSwitchedOn() =
        runTest {
            accounts.connect(provider.id, "token-123")
            val check = check(backgroundScope)
            check.next()

            provider.paused = setOf("web")
            assertTrue(check.next().isEmpty())

            settings(
                Profile.DEFAULT_ID to AlertSettings(enabled = true).with(MonitorsProvider.PAUSED, provider.id, true),
            )
            provider.paused = emptySet()
            check.next()
            provider.paused = setOf("web")
            assertEquals(listOf("Monitor paused: web"), check.next().map { it.title })
        }

    @Test
    fun aCategoryAPluginAddsRecordsBeforeItAlerts() =
        runTest {
            accounts.connect(provider.id, "token-123")
            provider.categories = listOf(MonitorsProvider.DOWN)
            val check = check(backgroundScope)
            check.next()

            provider.categories = listOf(MonitorsProvider.DOWN, MonitorsProvider.DOWN.copy(id = "monitorDownAgain"))
            provider.down = setOf("api")
            assertEquals(listOf("monitorDown"), check.next().map { it.category.id })
        }

    @Test
    fun everyProfileWithChecksOnAlertsInTheSameRun() =
        runTest {
            val personal = accounts.connect(provider.id, "token-123").getOrThrow()
            val work = accounts.createProfile("Work")!!
            accounts.connect(provider.id, "token-456").getOrThrow()
            settings(Profile.DEFAULT_ID to AlertSettings(enabled = true), work.id to AlertSettings(enabled = true))
            val check = check(backgroundScope)
            check.next()

            provider.down = setOf("api")
            val alerts = check.next()

            assertEquals(setOf(Profile.DEFAULT_ID, work.id), alerts.map { it.profile.id }.toSet())
            assertEquals(personal.id, alerts.single { it.profile.id == Profile.DEFAULT_ID }.ref.accountId)
        }

    @Test
    fun aProfileShownOrNotIsCheckedWithItsOwnPlugins() =
        runTest {
            accounts.connect(provider.id, "token-123").getOrThrow()
            // Work is made last, so it's the one shown; the default profile is checked in the background.
            val work = accounts.createProfile("Work")!!
            val personalOnly = MonitorsProvider().apply { down = setOf("db") }
            settings(Profile.DEFAULT_ID to AlertSettings(enabled = true))
            val check =
                check(backgroundScope) { id ->
                    if (id == Profile.DEFAULT_ID) {
                        ProfileProviders(mapOf(provider.id to personalOnly))
                    } else {
                        ProfileProviders(accounts.catalog.providers.value)
                    }
                }
            check.next()

            personalOnly.down = setOf("db", "api")

            assertEquals(listOf("Monitor down: api"), check.next().map { it.title })
            assertTrue(provider.fetched.isEmpty(), "the shown profile's plugin wasn't used for the other's accounts")
            assertNull(store.states[work.id], "work has no checks on")
        }

    @Test
    fun aProfileWithChecksOffIsNotRefreshedAndKeepsNoState() =
        runTest {
            val personal = accounts.connect(provider.id, "token-123").getOrThrow()
            val work = accounts.createProfile("Work")!!
            accounts.connect(provider.id, "token-456").getOrThrow()
            settings(work.id to AlertSettings(enabled = true))

            check(backgroundScope).next()

            assertFalse(personal.id in provider.fetched)
            assertNull(store.states[Profile.DEFAULT_ID])
            assertTrue(work.id in store.states)
        }

    @Test
    fun eachProfileIsCheckedOnItsOwnInterval() =
        runTest {
            accounts.connect(provider.id, "token-123")
            settings(Profile.DEFAULT_ID to AlertSettings(enabled = true, intervalMinutes = 60))
            val check = check(backgroundScope)
            check.next()
            provider.down = setOf("api")

            assertTrue(check.next().isEmpty(), "15 minutes in, an hourly profile isn't due")
            now += 45.minutes
            assertEquals(1, check.run().size, "an hour in, it is")
        }

    @Test
    fun upgradingFromOneReportedSetReplaysNothingAndStillAlertsWhatsNew() =
        runTest {
            val account = accounts.connect(provider.id, "token-123").getOrThrow()
            // As builds before alert categories and per-profile states wrote it.
            store.legacy = setOf("MONITOR_DOWN|${account.id}|uptimerobot|MONITOR|api|")
            provider.down = setOf("api")
            val check = check(backgroundScope)

            assertTrue(check.next().isEmpty(), "api was reported already")
            provider.down = setOf("api", "web")
            assertEquals(listOf("Monitor down: web"), check.next().map { it.title })
            assertNull(store.legacy, "the old set is let go once states are written")
        }
}

private class MonitorsProvider : DevOpsProvider {
    var down = emptySet<String>()
    var paused = emptySet<String>()
    var failing = false
    var categories = listOf(DOWN, PAUSED)

    /** The accounts fetched, in order. */
    val fetched = mutableListOf<String>()
    override val id = ProviderId.UPTIMEROBOT
    override val capabilities = setOf(Capability.MONITORS)
    override val alertCategories: List<AlertCategory> get() = categories

    override suspend fun validateCredentials(
        token: String,
        settings: Map<String, String>,
    ) = Result.success(AccountInfo("me"))

    override suspend fun fetchSnapshot(account: ConnectedAccount): Result<ProviderSnapshot> {
        fetched += account.id
        return if (failing) {
            Result.failure(ProviderError.Network())
        } else {
            Result.success(ProviderSnapshot(monitors = listOf("api", "web", "db").map { monitor(account, it) }))
        }
    }

    private fun monitor(
        account: ConnectedAccount,
        name: String,
    ) = Monitor(
        providerId = id,
        accountId = account.id,
        nativeId = name,
        webUrl = "https://example.com",
        name = name,
        url = "https://$name.example.com",
        status =
            when (name) {
                in down -> MonitorStatus.DOWN
                in paused -> MonitorStatus.PAUSED
                else -> MonitorStatus.UP
            },
        uptimePercent = null,
        responseTimeMs = null,
    )

    companion object {
        val DOWN = AlertCategory("monitorDown", "Monitor down", null, ResourceKind.MONITOR, null, setOf("DOWN"))
        val PAUSED =
            AlertCategory(
                "monitorPaused",
                "Monitor paused",
                null,
                ResourceKind.MONITOR,
                null,
                setOf("PAUSED"),
                enabledByDefault = false,
            )
    }
}
