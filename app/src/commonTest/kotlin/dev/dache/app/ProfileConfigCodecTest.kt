package dev.dache.app

import dev.dache.app.sharing.ProfileConfig
import dev.dache.app.sharing.ProfileConfigCodec
import dev.dache.app.sharing.SharedAccount
import dev.dache.app.sharing.SharedBoard
import dev.dache.core.alerts.AlertSettings
import dev.dache.core.boards.BoardBackground
import dev.dache.core.boards.Datapoint
import dev.dache.core.boards.Orientation
import dev.dache.core.boards.Placement
import dev.dache.core.boards.Widget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProfileConfigCodecTest {
    private val config =
        ProfileConfig(
            name = "Work",
            boards =
                listOf(
                    SharedBoard(
                        "Ops",
                        listOf(Widget("w1", Datapoint.DEPLOYS, opacity = 0.5f, frosted = true)),
                        layouts = mapOf(Orientation.PORTRAIT to mapOf("w1" to Placement(0, 2, 12, 4))),
                        background = BoardBackground(image = "img"),
                        backgroundImage = "AAEC",
                    ),
                ),
            accounts = listOf(SharedAccount("netlify", "acme", token = "fake-token-123")),
        )

    @Test
    fun aSetupSurvivesJsonAndQrText() {
        assertEquals(config, ProfileConfigCodec.fromJson(ProfileConfigCodec.toJson(config)).getOrThrow())
        val text = ProfileConfigCodec.toText(config)
        assertTrue(text.startsWith(ProfileConfigCodec.PREFIX))
        assertEquals(config, ProfileConfigCodec.fromText(text).getOrThrow())
    }

    @Test
    fun forAQrCodeImagesAndTokensCanBeLeftOut() {
        val small = config.withoutImages().withoutTokens()

        assertEquals(null, small.boards.single().backgroundImage)
        assertEquals(
            null,
            small.boards
                .single()
                .background
                ?.image,
        )
        assertEquals(
            true,
            small.boards
                .single()
                .widgets
                .single()
                .frosted,
            "widgets keep their frost",
        )
        assertEquals(null, small.accounts.single().token)
    }

    @Test
    fun aSetupSharedBeforeAlertCategoriesKeepsItsAlerts() {
        // Alerts as setups wrote them with a switch per kind.
        val text = """{"name":"Work","alerts":{"enabled":true,"intervalMinutes":60,"deploys":false}}"""

        val alerts = ProfileConfigCodec.fromJson(text).getOrThrow().alerts

        assertEquals(
            AlertSettings(enabled = true, intervalMinutes = 60, overrides = mapOf("*/deployFailed" to false)),
            alerts,
        )
    }

    @Test
    fun anythingElseIsRefused() {
        assertTrue(ProfileConfigCodec.fromText("https://example.com").isFailure)
        assertTrue(ProfileConfigCodec.fromText(ProfileConfigCodec.PREFIX + "not base64 !").isFailure)
        assertTrue(ProfileConfigCodec.fromJson("""{"format": 99, "name": "x"}""").isFailure, "a newer format")
    }

    @Test
    fun aSetupAskingForAPresetDictionaryIsRefusedNotHung() {
        // A zlib header with the preset-dictionary flag: inflating it gives nothing, forever, unless it's caught.
        assertTrue(ProfileConfigCodec.fromText(ProfileConfigCodec.PREFIX + "eLsAAAABAQIDBAUGBwg").isFailure)
    }

    @Test
    fun aSetupThatWouldExpandPastTheLimitIsRefused() {
        val huge = config.copy(name = "x".repeat(ProfileConfigCodec.MAX_SETUP_BYTES + 1))

        assertTrue(ProfileConfigCodec.fromText(ProfileConfigCodec.toText(huge)).isFailure)
    }
}
