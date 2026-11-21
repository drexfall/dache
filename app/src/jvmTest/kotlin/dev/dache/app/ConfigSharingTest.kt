package dev.dache.app

import dev.dache.app.sharing.ProfileConfigCodec
import dev.dache.app.sharing.SharedAccount
import dev.dache.app.sharing.uniqueName
import dev.dache.app.ui.testContainer
import dev.dache.core.alerts.AlertSettings
import dev.dache.core.boards.BoardBackground
import dev.dache.core.model.ConnectedAccount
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
                boards.update(
                    home.id,
                ) {
                    it.copy(
                        name = "Ops",
                        background = BoardBackground(preset = "ocean"),
                        widgets = it.widgets.map { widget -> widget.copy(opacity = 0.5f, frosted = true) },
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

    @Test
    fun aTakenNameGetsANumber() {
        assertEquals("Work", uniqueName("Work", setOf("Home")))
        assertEquals("Work 3", uniqueName("Work", setOf("Work", "Work 2")))
    }

    private companion object {
        const val TIMEOUT = 15_000L
    }
}
