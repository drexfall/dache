package dev.dache.app

import dev.dache.app.sharing.ImportTarget
import dev.dache.app.sharing.MergeMode
import dev.dache.app.sharing.ProfileConfig
import dev.dache.app.sharing.ProfileConfigCodec
import dev.dache.app.sharing.SharedAccount
import dev.dache.app.sharing.SharedBoard
import dev.dache.app.sharing.SharedPlugins
import dev.dache.app.sharing.uniqueName
import dev.dache.app.ui.testContainer
import dev.dache.core.alerts.AlertSettings
import dev.dache.core.boards.BoardBackground
import dev.dache.core.boards.BoardGrid
import dev.dache.core.boards.Orientation
import dev.dache.core.boards.Placement
import dev.dache.core.model.ConnectedAccount
import dev.dache.core.model.Profile
import dev.dache.core.model.ProviderId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ConfigSharingTest {
    @Test
    fun aSharedSetupBecomesANewProfileWithTheSameBoardsAndChoices() =
        runBlocking {
            withTimeout(TIMEOUT) {
                val container = testContainer(listOf(ConnectedAccount("acc-1", ProviderId.NETLIFY, "acme")))
                val boards = container.boardRepository
                val home = boards.boards.first { it != null }!!.first()
                val moved = home.widgets.first().id
                val spot = Placement(column = 6, row = 20, span = 6, height = 4)
                boards.update(
                    home.id,
                ) {
                    it.copy(
                        name = "Ops",
                        background = BoardBackground(preset = "ocean"),
                        widgets = it.widgets.map { widget -> widget.copy(opacity = 0.5f, frosted = true) },
                        layouts =
                            mapOf(
                                Orientation.LANDSCAPE to BoardGrid.put(it.layout(Orientation.LANDSCAPE), moved, spot),
                            ),
                    )
                }
                container.plugins.choices.setPageShown("netlify", "dns", false)
                container.alertStore.setAlertSettings(AlertSettings(enabled = true, intervalMinutes = 60))
                val original =
                    container.accountRepository.profiles
                        .first()
                        .active

                // Through the QR text, as another device would get it.
                val text = ProfileConfigCodec.toText(container.configSharing.export(includeTokens = false))
                val result = container.configSharing.import(ProfileConfigCodec.fromText(text).getOrThrow())

                val active =
                    container.accountRepository.profiles
                        .first()
                        .active
                assertNotEquals(original.id, active.id, "an import makes a new profile")
                assertEquals(result.profile.id, active.id)
                val imported = boards.boards.first { list -> list?.any { it.name == "Ops" } == true }!!
                assertEquals(listOf("Ops"), imported.map { it.name }, "the default board made it was replaced")
                assertEquals(BoardBackground(preset = "ocean"), imported.single().background)
                assertTrue(
                    imported.single().widgets.all { it.frosted && it.opacity == 0.5f },
                    "widgets keep their frost",
                )
                assertEquals(home.widgets.map { it.datapoint }, imported.single().widgets.map { it.datapoint })
                assertEquals(spot, imported.single().layout(Orientation.LANDSCAPE)[moved], "widgets stay where put")
                assertEquals(
                    mapOf("netlify" to setOf("dns")),
                    container.plugins.choices.hiddenPages
                        .first(),
                )
                assertEquals(
                    AlertSettings(enabled = true, intervalMinutes = 60),
                    container.alertStore.alertSettings.first(),
                )
                assertEquals(listOf(SharedAccount("netlify", "acme")), result.needsToken)
            }
        }

    /** A setup as another device would send it: two boards, one account this device has and one it doesn't. */
    private val setup =
        ProfileConfig(
            name = "Work",
            boards = listOf(SharedBoard("Ops"), SharedBoard("Infra")),
            accounts = listOf(SharedAccount("netlify", "acme"), SharedAccount("netlify", "beta")),
            plugins = SharedPlugins(off = setOf("coolify")),
            alerts = AlertSettings(enabled = true, intervalMinutes = 60),
        )

    private val here =
        listOf(
            ConnectedAccount("acc-1", ProviderId.NETLIFY, "acme"),
            ConnectedAccount("acc-2", ProviderId.NETLIFY, "old"),
        )

    @Test
    fun theDefaultProfileIsSharedUnderTheNameItShowsAs() =
        runBlocking {
            withTimeout(TIMEOUT) {
                val container = testContainer()
                assertEquals("Default", container.configSharing.export(includeTokens = false).name)
            }
        }

    @Test
    fun combiningKeepsWhatAProfileHasAndAddsTheRest() =
        runBlocking {
            withTimeout(TIMEOUT) {
                val container = testContainer(here)
                val boards = container.boardRepository
                val home = boards.boards.first { it != null }!!.single()
                boards.rename(home.id, "Ops")

                val result =
                    container.configSharing.import(
                        setup,
                        ImportTarget.Existing(Profile.DEFAULT_ID, MergeMode.COMBINE),
                    )

                assertEquals(Profile.DEFAULT_ID, result.profile.id, "no profile was made")
                val names = boards.boards.first { list -> list?.size == 2 }!!.map { it.name }
                assertEquals(listOf("Ops", "Infra"), names, "a board it has by name isn't added twice")
                // beta came without a token, so it waits in needsToken instead of connecting.
                assertEquals(
                    listOf("acme", "old"),
                    container.accountRepository.accounts
                        .first()
                        .map { it.displayName },
                )
                assertEquals(listOf(SharedAccount("netlify", "beta")), result.needsToken, "acme kept its token")
                assertEquals(
                    emptySet(),
                    container.plugins.choices.off
                        .first(),
                    "plugin choices stay",
                )
                assertEquals(AlertSettings(), container.alertStore.alertSettings.first(), "alerts stay")
            }
        }

    @Test
    fun replacingMakesAProfileTheSetupButKeepsTokensItAlreadyHas() =
        runBlocking {
            withTimeout(TIMEOUT) {
                val container = testContainer(here)
                val boards = container.boardRepository
                val home = boards.boards.first { it != null }!!.single()

                val result =
                    container.configSharing.import(
                        setup,
                        ImportTarget.Existing(Profile.DEFAULT_ID, MergeMode.REPLACE),
                    )

                val names = boards.boards.first { list -> list?.none { it.id == home.id } == true }!!.map { it.name }
                assertEquals(listOf("Ops", "Infra"), names)
                // acme is the same account it was, token and all; old is gone; beta waits for its token.
                assertEquals(
                    listOf("acc-1"),
                    container.accountRepository.accounts
                        .first()
                        .map { it.id },
                )
                assertEquals(listOf(SharedAccount("netlify", "beta")), result.needsToken)
                assertEquals(
                    setOf("coolify"),
                    container.plugins.choices.off
                        .first(),
                )
                assertEquals(setup.alerts, container.alertStore.alertSettings.first())
                assertEquals(
                    1,
                    container.accountRepository.profiles
                        .first()
                        .all.size,
                    "no profile was made",
                )
            }
        }

    @Test
    fun replacingTellsAccountsOfTheSameNameApartByTheirSettings() =
        runBlocking {
            withTimeout(TIMEOUT) {
                val eu = mapOf("team" to "eu")
                val us = mapOf("team" to "us")
                val container =
                    testContainer(
                        listOf(
                            ConnectedAccount("acc-eu", ProviderId.NETLIFY, "acme", settings = eu),
                            ConnectedAccount("acc-us", ProviderId.NETLIFY, "acme", settings = us),
                        ),
                    )

                container.configSharing.import(
                    setup.copy(accounts = listOf(SharedAccount("netlify", "acme", settings = us))),
                    ImportTarget.Existing(Profile.DEFAULT_ID, MergeMode.REPLACE),
                )

                assertEquals(
                    listOf("acc-us"),
                    container.accountRepository.accounts
                        .first()
                        .map { it.id },
                    "the one the setup has stays; its namesake goes",
                )
            }
        }

    @Test
    fun aNewProfileTakesTheNameFromTheOtherDevice() =
        runBlocking {
            withTimeout(TIMEOUT) {
                val container = testContainer()
                assertEquals(
                    "Work",
                    container.configSharing
                        .import(setup)
                        .profile.name,
                )
                assertEquals(
                    "Work 2",
                    container.configSharing
                        .import(setup)
                        .profile.name,
                )
                assertEquals(
                    "Default 2",
                    container.configSharing
                        .import(setup.copy(name = ""))
                        .profile.name,
                )
            }
        }

    @Test
    fun anImportNeverBringsAPinnedCertificate() =
        runBlocking {
            withTimeout(TIMEOUT) {
                val container = testContainer()
                val pinned =
                    SharedAccount(
                        "coolify",
                        "lab",
                        settings = mapOf("server" to "https://lab.example", "certificate" to "AA:BB"),
                    )

                val result = container.configSharing.import(setup.copy(accounts = listOf(pinned)))

                assertEquals(mapOf("server" to "https://lab.example"), result.needsToken.single().settings)
            }
        }

    @Test
    fun aTakenNameGetsANumber() {
        assertEquals("Work", uniqueName("Work", setOf("Home")))
        assertEquals("Work 3", uniqueName("Work", setOf("Work", "Work 2")))
    }

    private companion object {
        const val TIMEOUT = 15_000L
    }
}
