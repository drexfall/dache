package dev.dache.app.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dache.app.sharing.NEARBY_PREFIX
import dev.dache.app.sharing.NearbyCard
import dev.dache.app.sharing.NearbySending
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

class NearbyCardTest {
    @get:Rule
    val rule = createComposeRule()

    private val calls = mutableListOf<String>()

    private fun show(sending: NearbySending) {
        rule.setContent {
            TestHost {
                NearbyCard(
                    sending = sending,
                    includeTokens = false,
                    onIncludeTokens = { calls += "tokens=$it" },
                    onRestart = { calls += "restart" },
                    onStop = { calls += "stop" },
                    onCopyLink = { calls += "copy" },
                )
            }
        }
    }

    private fun waiting(
        nextCodeIn: Duration,
        endsIn: Duration,
    ): NearbySending.Waiting {
        val now = TimeSource.Monotonic.markNow()
        return NearbySending.Waiting("${NEARBY_PREFIX}192.168.1.5:47913/id/key", now + nextCodeIn, now + endsIn)
    }

    @Test
    fun theCodeShowsWithoutStartingAndTokensCanStillBeSwitched() {
        show(waiting(nextCodeIn = 30.seconds, endsIn = 4.minutes + 30.seconds))
        rule.onNodeWithContentDescription("QR code to receive this profile on a nearby device").assertExists()
        rule.onNodeWithText("New code in", substring = true).assertExists()
        rule.onNodeWithText("stops in 4:", substring = true).assertExists()

        rule.onNodeWithText("Include tokens").performClick()
        rule.onNodeWithText("Copy link").performClick()
        rule.onNodeWithText("Stop").performClick()
        assertEquals(listOf("tokens=true", "copy", "stop"), calls)
    }

    @Test
    fun theLastCodeSaysOnlyWhenSendingStops() {
        show(waiting(nextCodeIn = 20.seconds, endsIn = 20.seconds))
        rule.onNodeWithText("Stops in 0:", substring = true).assertExists()
        rule.onNodeWithText("New code in", substring = true).assertDoesNotExist()
    }

    @Test
    fun anEndedOfferSaysHowAndOffersANewCode() {
        show(NearbySending.Expired)
        rule.onNodeWithText("No device came for it in 5 minutes.").assertExists()
        rule.onNodeWithContentDescription("QR code to receive this profile on a nearby device").assertDoesNotExist()
        rule.onNodeWithText("Show a new code").performClick()
        assertEquals(listOf("restart"), calls)
    }

    @Test
    fun noNetworkSaysWhy() {
        show(NearbySending.Failed("Connect to the same Wi-Fi or network as the other device first."))
        rule.onNodeWithText("Connect to the same Wi-Fi or network as the other device first.").assertExists()
    }
}
