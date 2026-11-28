package dev.dache.app.security

import dev.dache.core.settings.AppLockSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

enum class LockState { LOADING, LOCKED, UNLOCKED }

/**
 * Decides when the app shows its lock screen. With the lock on, the app starts locked and locks again when it
 * comes back after at least the chosen timeout in the background. Leaving for the system's own unlock screen
 * doesn't count as going to the background, and neither does a short [onErrand] the app sent the user on.
 */
class AppLockController(
    settings: Flow<AppLockSettings>,
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.System,
) {
    private val settings: StateFlow<AppLockSettings?> = settings.stateIn(scope, SharingStarted.Eagerly, null)
    private val unlocked = MutableStateFlow(false)
    private var backgroundedAt: Instant? = null
    private var authenticating = false

    // When the app left while a prompt was up, kept in case the prompt fails.
    private var leftDuringPromptAt: Instant? = null
    private var authenticatedAt: Instant? = null
    private var errandAt: Instant? = null
    private var onErrandNow = false

    /** Back from an errand that took longer than the timeout, until the other app's answer arrives. */
    private var awaitingAnswer = false
    private var answeredAt: Instant? = null

    val state: StateFlow<LockState> =
        combine(this.settings, unlocked) { current, isUnlocked ->
            when {
                current == null -> LockState.LOADING
                current.enabled && !isUnlocked -> LockState.LOCKED
                else -> LockState.UNLOCKED
            }
        }.stateIn(scope, SharingStarted.Eagerly, LockState.LOADING)

    /**
     * Call just before the app opens another app's screen to come back with an answer, such as a code scanner or a
     * file picker. Locking on the way back would close the page waiting for that answer, so it's lost; a trip
     * shorter than [ERRAND_LIMIT] doesn't count. It applies only to leaving within [ERRAND_START] of this call, and
     * only if the other app does answer, by [onErrandAnswered], within [ANSWER_WAIT] of coming back: coming back
     * some other way, from the launcher say, locks as usual.
     */
    fun onErrand() {
        errandAt = clock.now()
    }

    fun onBackground() {
        val now = clock.now()
        if (authenticating) {
            // The prompt's own screen is another app's, so leaving for it doesn't count; but if the prompt then
            // fails (the user went home and it was cancelled), the time away counts from here.
            leftDuringPromptAt = leftDuringPromptAt ?: now
            return
        }
        backgroundedAt = now
        onErrandNow = errandAt?.let { now - it <= ERRAND_START } == true
        errandAt = null
    }

    /** The other app answered the errand, a pick or a cancel, so coming back was for it. */
    fun onErrandAnswered() {
        awaitingAnswer = false
        answeredAt = clock.now()
    }

    fun onForeground() {
        val since = backgroundedAt ?: return
        backgroundedAt = null
        val away = clock.now() - since
        val errand = onErrandNow && away < ERRAND_LIMIT
        onErrandNow = false
        val timeout = settings.value?.timeout
        val timedOut = timeout != null && away >= timeout.after
        when {
            !timedOut -> Unit
            errand -> lockUnlessAnswered()
            else -> unlocked.value = false
        }
    }

    /** Locks after [ANSWER_WAIT] unless the errand's answer arrives first, as it does just after coming back. */
    private fun lockUnlessAnswered() {
        // The answer may land just before the app is told it's back, rather than just after.
        if (answeredAt?.let { clock.now() - it <= ANSWER_WAIT } == true) return
        awaitingAnswer = true
        scope.launch {
            delay(ANSWER_WAIT)
            if (awaitingAnswer) {
                awaitingAnswer = false
                unlocked.value = false
            }
        }
    }

    /** Runs [authenticate], the platform prompt, and unlocks when it passes. Returns whether it did. */
    suspend fun authenticate(authenticate: suspend () -> Boolean): Boolean {
        authenticating = true
        val passed =
            try {
                authenticate()
            } finally {
                authenticating = false
            }
        val leftAt = leftDuringPromptAt
        leftDuringPromptAt = null
        if (passed) {
            unlocked.value = true
            authenticatedAt = clock.now()
        } else if (leftAt != null) {
            // Still away, or back already: either way the next return applies the timeout from when it left, and
            // a later departure starts the count again.
            backgroundedAt = leftAt
            onErrandNow = false
        }
        return passed
    }

    /**
     * Asks for the device lock before something destructive, unless it was passed within [window], so confirming
     * right after unlocking doesn't ask twice.
     */
    suspend fun confirm(
        authenticate: suspend () -> Boolean,
        window: Duration = CONFIRM_WINDOW,
    ): Boolean {
        val recent = authenticatedAt?.let { clock.now() - it <= window } == true
        return recent || authenticate(authenticate)
    }

    companion object {
        private val CONFIRM_WINDOW = 30.seconds

        /** How long an [onErrand] trip may last before it counts as leaving. */
        val ERRAND_LIMIT = 2.minutes

        /** How soon after [onErrand] the app must leave for it to count as that errand. */
        private val ERRAND_START = 5.seconds

        /** How long after coming back from an errand its answer may take to arrive. */
        val ANSWER_WAIT = 1.seconds
    }

    /** Opens without asking, for a device that no longer has a screen lock to ask for. */
    fun unlockWithoutPrompt() {
        unlocked.value = true
    }
}
