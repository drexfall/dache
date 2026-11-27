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

/**
 * What a nearby link starts with: a URI scheme, so a camera app that scans the code, or a tap on the link, can open
 * Dache with it.
 */
const val NEARBY_PREFIX = "dache-nearby:"

/** Whether [text] is a nearby link; scanners and keyboards may change the scheme's case. */
fun isNearbyLink(text: String): Boolean = text.trim().startsWith(NEARBY_PREFIX, ignoreCase = true)

/** The first nearby link in [text], such as a message it was shared in, or null. */
fun findNearbyLink(text: String): String? =
    NEARBY_LINK.find(text)?.value

// Address, id and key exactly, so punctuation after a link in a sentence isn't taken as part of it.
private val NEARBY_LINK =
    Regex("""${Regex.escape(NEARBY_PREFIX)}[0-9.]+:\d+/[A-Za-z0-9_-]+/[A-Za-z0-9_-]+""", RegexOption.IGNORE_CASE)

/** The address a nearby [link] fetches from, to show before receiving; null if it isn't one. */
fun nearbyHostOf(link: String): String? =
    link
        .trim()
        .takeIf(::isNearbyLink)
        ?.drop(NEARBY_PREFIX.length)
        ?.substringBefore('/')
        ?.substringBeforeLast(':')
        ?.takeIf { it.isNotEmpty() }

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
