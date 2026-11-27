package dev.dache.app.sharing

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A nearby link handed to the app from outside: scanned with the camera app, tapped, or shared to Dache. It waits
 * here, past the app lock, until the sharing page asks whether to receive it; any app or web page can send one, so
 * it's never received without asking.
 */
class IncomingLinks {
    private val current = MutableStateFlow<String?>(null)

    /** The link waiting to be confirmed, or null. */
    val pending: StateFlow<String?> = current.asStateFlow()

    /** Keeps the nearby link in [text], replacing any still waiting. Returns whether [text] had one. */
    fun offer(text: String): Boolean {
        val link = findNearbyLink(text) ?: return false
        current.value = link
        return true
    }

    fun clear() {
        current.value = null
    }
}
