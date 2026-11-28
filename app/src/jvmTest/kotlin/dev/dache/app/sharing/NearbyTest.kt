package dev.dache.app.sharing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.InetAddress
import java.net.Socket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NearbyTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val payload = "DACHE1:setup".encodeToByteArray()

    private fun offer() = offerNearbyOn(InetAddress.getLoopbackAddress(), payload, scope)

    @AfterTest
    fun tearDown() = scope.cancel()

    @Test
    fun theSetupArrivesOnceThenTheOfferEnds() =
        runBlocking {
            withTimeout(TIMEOUT) {
                val offer = offer()
                assertTrue(offer.link.startsWith(NEARBY_PREFIX))

                assertContentEquals(payload, receiveNearby(offer.link).getOrThrow())
                assertEquals(NearbyState.SENT, offer.state.first { it != NearbyState.WAITING })
                assertTrue(receiveNearby(offer.link).isFailure, "a second device gets nothing")
            }
        }

    @Test
    fun aSecondOfferStillWorksWhenTheNearbyPortIsTaken() =
        runBlocking {
            withTimeout(TIMEOUT) {
                val first = offer()
                val second = offer()
                assertTrue(first.link != second.link)

                assertContentEquals(payload, receiveNearby(second.link).getOrThrow())
                assertContentEquals(payload, receiveNearby(first.link).getOrThrow())
            }
        }

    @Test
    fun aLinkWithAnotherIdOrKeyGetsNothingUsable() =
        runBlocking {
            withTimeout(TIMEOUT) {
                val offer = offer()
                val (address, id, key) = offer.link.removePrefix(NEARBY_PREFIX).split('/')
                val otherId = "AAAAAAAAAAAAAAAAAAAAAA"
                val otherKey = "A".repeat(key.length)

                assertTrue(receiveNearby("$NEARBY_PREFIX$address/$otherId/$key").isFailure, "a wrong id is refused")
                assertTrue(receiveNearby("$NEARBY_PREFIX$address/$id/$otherKey").isFailure, "a wrong key can't open it")
                assertEquals(
                    NearbyState.SENT,
                    offer.state.first {
                        it != NearbyState.WAITING
                    },
                    "it went to the wrong key, so it is spent",
                )
            }
        }

    @Test
    fun aConnectionThatSaysNothingDoesntHoldUpTheRealDevice() =
        runBlocking {
            withTimeout(TIMEOUT) {
                val offer = offer()
                val (address) = offer.link.removePrefix(NEARBY_PREFIX).split('/')
                val (host, port) = address.split(':')
                // Connected and silent, as someone on the network might be; and more than could be refused.
                val idle = (1..MAX_IDLE).map { Socket(host, port.toInt()) }

                try {
                    assertContentEquals(payload, receiveNearby(offer.link).getOrThrow())
                    assertEquals(NearbyState.SENT, offer.state.first { it != NearbyState.WAITING })
                } finally {
                    idle.forEach { it.close() }
                }
            }
        }

    @Test
    fun stoppingEndsTheOffer() =
        runBlocking {
            withTimeout(TIMEOUT) {
                val offer = offer()
                offer.stop()
                assertEquals(NearbyState.STOPPED, offer.state.value)
                assertTrue(receiveNearby(offer.link).isFailure)
            }
        }

    @Test
    fun aLinkWithItsSchemeInCapitalsStillWorks() =
        runBlocking {
            withTimeout(TIMEOUT) {
                val offer = offer()
                val shouted = NEARBY_PREFIX.uppercase() + offer.link.removePrefix(NEARBY_PREFIX)
                assertContentEquals(payload, receiveNearby(shouted).getOrThrow())
            }
        }

    @Test
    fun aLinkOffTheLocalNetworkIsRefusedWithoutConnecting() =
        runBlocking {
            val rest = "/AAAAAAAAAAAAAAAAAAAAAA/" + "A".repeat(43)
            for (host in listOf("8.8.8.8:47913", "example.com:47913", "[::1]:47913")) {
                val failure = receiveNearby("$NEARBY_PREFIX$host$rest").exceptionOrNull()
                assertTrue(failure is IllegalArgumentException, "$host: $failure")
            }
        }

    @Test
    fun aLinkIsFoundInTheTextItWasSharedIn() {
        val link = "${NEARBY_PREFIX}192.168.29.53:47913/AbC_-12/xYz-_9"
        assertEquals(link, findNearbyLink("Open this: $link."))
        assertEquals(null, findNearbyLink("Open this: https://example.com"))
        assertEquals("192.168.29.53", nearbyHostOf(link))
    }

    @Test
    fun onlyALinkWaitsToBeConfirmed() {
        val links = IncomingLinks()
        assertTrue(!links.offer("just some text"))
        assertEquals(null, links.pending.value)

        val link = "${NEARBY_PREFIX}192.168.29.53:47913/id/key"
        assertTrue(links.offer("sent you $link"))
        assertEquals(link, links.pending.value)
        links.clear()
        assertEquals(null, links.pending.value)
    }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}

private const val MAX_IDLE = 5
