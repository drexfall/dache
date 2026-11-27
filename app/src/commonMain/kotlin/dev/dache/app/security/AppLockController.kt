package dev.dache.app.security

import dev.dache.core.settings.AppLockSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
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
    scope: CoroutineScope,
    private val clock: Clock = Clock.System,
) {
    private val settings: StateFlow<AppLockSettings?> = settings.stateIn(scope, SharingStarted.Eagerly, null)
    private val unlocked = MutableStateFlow(false)
    private var backgroundedAt: Instant? = null
    private var authenticating = false
    private var authenticatedAt: Instant? = null
    private var errandAt: Instant? = null
    private var onErrandNow = false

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
     * shorter than [ERRAND_LIMIT] doesn't count. It applies only to leaving within [ERRAND_START] of this call.
     */
    fun onErrand() {
        errandAt = clock.now()
    }

    fun onBackground() {
        if (authenticating) return
        val now = clock.now()
        backgroundedAt = now
        onErrandNow = errandAt?.let { now - it <= ERRAND_START } == true
        errandAt = null
    }

    fun onForeground() {
        val since = backgroundedAt ?: return
        backgroundedAt = null
        val away = clock.now() - since
        val errand = onErrandNow
        onErrandNow = false
        if (errand && away < ERRAND_LIMIT) return
        val timeout = settings.value?.timeout ?: return
        if (away >= timeout.after) unlocked.value = false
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
        if (passed) {
            unlocked.value = true
            authenticatedAt = clock.now()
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
    }

    /** Opens without asking, for a device that no longer has a screen lock to ask for. */
    fun unlockWithoutPrompt() {
        unlocked.value = true
    }
}
