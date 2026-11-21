package dev.dache.app.sharing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.InetAddress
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
    fun stoppingEndsTheOffer() =
        runBlocking {
            withTimeout(TIMEOUT) {
                val offer = offer()
                offer.stop()
                assertEquals(NearbyState.STOPPED, offer.state.value)
                assertTrue(receiveNearby(offer.link).isFailure)
            }
        }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
