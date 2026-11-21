package dev.dache.app.ui

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dache.app.sharing.NEARBY_PREFIX
import dev.dache.app.sharing.NearbyCard
import dev.dache.app.sharing.NearbyState
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class NearbyCardTest {
    @get:Rule
    val rule = createComposeRule()

    private val calls = mutableListOf<String>()

    private fun show(
        link: String?,
        state: NearbyState?,
    ) {
        rule.setContent {
            TestHost {
                NearbyCard(
                    link = link,
                    state = state,
                    includeTokens = false,
                    onIncludeTokens = { calls += "tokens=$it" },
                    onStart = { calls += "start" },
                    onStop = { calls += "stop" },
                    onCopyLink = { calls += "copy" },
                )
            }
        }
    }

    @Test
    fun beforeAnOfferTokensCanBeChosenAndSendingStarted() {
        show(link = null, state = null)
        rule.onNodeWithText("Include tokens").performClick()
        rule.onNodeWithText("Start sending").performClick()
        assertEquals(listOf("tokens=true", "start"), calls)
    }

    @Test
    fun aWaitingOfferShowsItsCodeAndCanBeStoppedButNotChanged() {
        show(link = "${NEARBY_PREFIX}192.168.1.5:4000/id/key", state = NearbyState.WAITING)
        rule.onNodeWithContentDescription("QR code to receive this profile on a nearby device").assertExists()
        rule.onNodeWithText("Include tokens").assertIsNotEnabled()
        rule.onNodeWithText("Copy link").performClick()
        rule.onNodeWithText("Stop").performClick()
        assertEquals(listOf("copy", "stop"), calls)
    }

    @Test
    fun aFinishedOfferSaysHowItEnded() {
        show(link = "${NEARBY_PREFIX}x", state = NearbyState.SENT)
        rule.onNodeWithText("Sent.").assertExists()
        rule.onNodeWithText("Start sending").assertExists()
    }
}
