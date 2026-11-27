package dev.dache.app.sharing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class NearbySenderTest {
    private class FakeOffer(
        override val link: String,
    ) : NearbyOffer {
        override val state = MutableStateFlow(NearbyState.WAITING)

        override fun stop() {
            if (state.value == NearbyState.WAITING) state.value = NearbyState.STOPPED
        }
    }

    private val offers = mutableListOf<FakeOffer>()
    private val payloads = mutableListOf<Boolean>()

    private fun TestScope.sender(
        offer: (ByteArray, CoroutineScope) -> Result<NearbyOffer> = { _, _ ->
            Result.success(FakeOffer("link-${offers.size}").also { offers += it })
        },
    ): NearbySender =
        NearbySender(
            scope = CoroutineScope(backgroundScope.coroutineContext),
            payload = { tokens -> byteArrayOf().also { payloads += tokens } },
            offer = offer,
            time = testScheduler.timeSource,
            offerContext = EmptyCoroutineContext,
        )

    private val NearbySender.link get() = (state.value as NearbySending.Waiting).link

    @Test
    fun theCodeChangesEveryThirtySecondsAndTheOldOneStopsWorking() =
        runTest {
            val sender = sender()
            sender.start(includeTokens = false)
            runCurrent()
            assertEquals("link-0", sender.link)

            advanceTimeBy(29.seconds)
            assertEquals("link-0", sender.link)
            advanceTimeBy(2.seconds)
            assertEquals("link-1", sender.link)
            assertEquals(NearbyState.STOPPED, offers[0].state.value)
        }

    @Test
    fun sendingEndsAfterFiveMinutes() =
        runTest {
            val sender = sender()
            sender.start(includeTokens = false)
            advanceTimeBy(5.minutes - 1.seconds)
            assertIs<NearbySending.Waiting>(sender.state.value)

            advanceTimeBy(2.seconds)
            assertEquals(NearbySending.Expired, sender.state.value)
            assertEquals(10, offers.size, "a code for each half minute")
            assertTrue(offers.all { it.state.value == NearbyState.STOPPED })
        }

    @Test
    fun aSendEndsItWithoutAnotherCode() =
        runTest {
            val sender = sender()
            sender.start(includeTokens = false)
            runCurrent()
            offers.last().state.value = NearbyState.SENT
            runCurrent()
            assertEquals(NearbySending.Sent, sender.state.value)

            advanceTimeBy(1.minutes)
            assertEquals(1, offers.size)
        }

    @Test
    fun aTransferThatBeganOnAReplacedCodeStillCountsAsSent() =
        runTest {
            val sender = sender()
            sender.start(includeTokens = false)
            advanceTimeBy(31.seconds)
            // The device connected to the first code just before it was replaced; its transfer finishes now.
            offers[0].state.value = NearbyState.SENT
            runCurrent()

            assertEquals(NearbySending.Sent, sender.state.value)
            assertEquals(NearbyState.STOPPED, offers[1].state.value, "the newer code is withdrawn")
        }

    @Test
    fun switchingTokensMakesANewCodeAtOnce() =
        runTest {
            val sender = sender()
            sender.start(includeTokens = false)
            runCurrent()
            val before = sender.link

            sender.start(includeTokens = true)
            runCurrent()
            assertNotEquals(before, sender.link)
            assertEquals(listOf(false, true), payloads)
            assertEquals(NearbyState.STOPPED, offers[0].state.value)
        }

    @Test
    fun stoppingWithdrawsTheCode() =
        runTest {
            val sender = sender()
            sender.start(includeTokens = false)
            runCurrent()
            sender.stop()
            advanceTimeBy(1.minutes)

            assertEquals(NearbySending.Stopped, sender.state.value)
            assertEquals(1, offers.size)
            assertEquals(NearbyState.STOPPED, offers[0].state.value)
        }

    @Test
    fun noNetworkSaysWhy() =
        runTest {
            val sender = sender { _, _ -> Result.failure(IllegalStateException("No network")) }
            sender.start(includeTokens = false)
            runCurrent()
            assertEquals(NearbySending.Failed("No network"), sender.state.value)
        }
}
