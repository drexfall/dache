package dev.dache.app.sharing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/** How an offer to a nearby device stands. */
enum class NearbyState { WAITING, SENT, EXPIRED, STOPPED }

/**
 * A setup offered to one nearby device on the same network. [link] is what that device scans or pastes: where to
 * fetch it, and the key it's encrypted with, which never crosses the network. It's served once, then stops.
 */
interface NearbyOffer {
    val link: String
    val state: StateFlow<NearbyState>

    fun stop()
}

/** What a nearby link starts with. */
const val NEARBY_PREFIX = "DACHE-NEARBY1:"

/**
 * Serves [payload], encrypted, to the first device that brings this offer's link, for a few minutes at most.
 * Fails when this device has no address on a local network.
 */
expect fun offerNearby(
    payload: ByteArray,
    scope: CoroutineScope,
): Result<NearbyOffer>

/** Fetches what [link] offers and decrypts it; fails if it's gone, tampered with, or isn't a nearby link. */
expect suspend fun receiveNearby(link: String): Result<ByteArray>
