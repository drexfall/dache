package dev.dache.app.sharing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.CoroutineContext
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** How sending to a nearby device stands. */
sealed interface NearbySending {
    /** Making the first code. */
    data object Starting : NearbySending

    /** [link] is on offer until [nextCodeAt], when a fresh one replaces it; sending ends at [endsAt]. */
    data class Waiting(
        val link: String,
        val nextCodeAt: ComparableTimeMark,
        val endsAt: ComparableTimeMark,
    ) : NearbySending

    data object Sent : NearbySending

    /** No device came for it in time. */
    data object Expired : NearbySending

    /** Stopped by the user, or after too many wrong requests. */
    data object Stopped : NearbySending

    /** No code could be offered, such as with no local network; [reason] says why. */
    data class Failed(
        val reason: String?,
    ) : NearbySending
}

/**
 * Keeps the setup on offer to one nearby device for [lifetime], with a fresh code every [refresh]: a code seen
 * by someone else soon stops working, and the one on screen is always current. [payload] makes what's sent, with or
 * without tokens; [offer] puts it on the network.
 */
class NearbySender(
    private val scope: CoroutineScope,
    private val payload: suspend (includeTokens: Boolean) -> ByteArray,
    private val offer: (ByteArray, CoroutineScope) -> Result<NearbyOffer> = ::offerNearby,
    private val refresh: Duration = REFRESH,
    private val lifetime: Duration = LIFETIME,
    private val time: TimeSource.WithComparableMarks = TimeSource.Monotonic,
    /** Where [offer] runs; it opens a socket, so off the main thread. */
    private val offerContext: CoroutineContext = Dispatchers.Default,
) {
    private val current = MutableStateFlow<NearbySending>(NearbySending.Starting)
    val state: StateFlow<NearbySending> = current.asStateFlow()

    private var job: Job? = null
    private var offered: NearbyOffer? = null

    /** Starts sending afresh, ending any earlier offer; its codes stop working at once. */
    fun start(includeTokens: Boolean) {
        stopOffers()
        current.value = NearbySending.Starting
        job =
            scope.launch {
                val endsAt = time.markNow() + lifetime
                val bytes = payload(includeTokens)
                while (true) {
                    val made = withContext(offerContext) { offer(bytes, scope) }
                    val next =
                        made.getOrElse {
                            current.value = NearbySending.Failed(it.message)
                            return@launch
                        }
                    offered = next
                    val nextCodeAt = minOf(time.markNow() + refresh, endsAt)
                    current.value = NearbySending.Waiting(next.link, nextCodeAt, endsAt)
                    val ended =
                        withTimeoutOrNull(-nextCodeAt.elapsedNow()) {
                            next.state.first { it != NearbyState.WAITING }
                        }
                    when (ended) {
                        NearbyState.SENT -> return@launch finish(NearbySending.Sent)
                        null -> {
                            next.stop()
                            watchForLateSend(next)
                            if (endsAt.hasPassedNow()) return@launch finish(NearbySending.Expired)
                        }
                        else -> return@launch finish(NearbySending.Stopped)
                    }
                }
            }
    }

    /** Ends sending; the code on screen stops working. */
    fun stop() {
        stopOffers()
        if (current.value !is NearbySending.Sent) current.value = NearbySending.Stopped
    }

    private fun finish(state: NearbySending) {
        offered = null
        current.value = state
    }

    /**
     * A device that connected just before its code was replaced still gets the setup; when it does, sending is done
     * and the newer code is withdrawn.
     */
    private fun watchForLateSend(replaced: NearbyOffer) {
        val session = job
        scope.launch {
            withTimeoutOrNull(LATE_SEND) { replaced.state.first { it == NearbyState.SENT } } ?: return@launch
            if (job != session) return@launch
            stopOffers()
            current.value = NearbySending.Sent
        }
    }

    private fun stopOffers() {
        job?.cancel()
        job = null
        offered?.stop()
        offered = null
    }

    companion object {
        val REFRESH = 30.seconds
        val LIFETIME = 5.minutes

        /** Long enough for a transfer that began on a replaced code to finish. */
        private val LATE_SEND = 20.seconds
    }
}
