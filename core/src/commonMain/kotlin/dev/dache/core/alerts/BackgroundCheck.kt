package dev.dache.core.alerts

import dev.dache.core.account.AccountRepository
import dev.dache.core.dashboard.AccountResult
import dev.dache.core.dashboard.DashboardRepository
import dev.dache.core.model.Profile
import dev.dache.core.provider.ProfileProviders
import kotlinx.coroutines.flow.first
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * One background check: refresh every profile that has checks on and is due, each with its own plugins
 * ([providersFor]), then report problems that weren't there last time in the categories that profile has on.
 * Several profiles can alert in one run. A profile's first check only records what is already wrong, so turning
 * checks on doesn't replay old failures; so does a category the profile hasn't seen before, such as one a plugin
 * update adds. A problem that clears is forgotten and alerts again if it comes back; an account that fails to
 * refresh keeps its problems, since nothing is known about them.
 */
class BackgroundCheck(
    private val dashboard: DashboardRepository,
    private val accounts: AccountRepository,
    private val store: ProfileAlertStore,
    private val providersFor: suspend (profileId: String) -> ProfileProviders = {
        ProfileProviders(accounts.catalog.providers.value, accounts.catalog.choices.value)
    },
    private val clock: Clock = Clock.System,
) {
    suspend fun run(): List<Alert> {
        val profiles = accounts.profiles.first().all
        val settings = store.alertSettings(profiles.map { it.id }).first()
        val before = store.alertStates()
        val legacy = store.legacyReported()
        val now = clock.now()
        val after = mutableMapOf<String, ProfileAlertState>()
        val alerts = mutableListOf<Alert>()
        // A profile with checks off keeps no state, so turning them back on records before it alerts.
        for (profile in profiles) {
            val config = settings[profile.id]?.takeIf { it.enabled } ?: continue
            val state = before[profile.id] ?: legacy?.let { legacyStateOf(profile, it) }
            val last = state?.checkedAt
            if (state != null && last != null && now - last < config.interval - EARLY) {
                after[profile.id] = state
            } else {
                val (next, found) = check(profile, config, state, now)
                after[profile.id] = next
                alerts += found
            }
        }
        store.setAlertStates(after)
        return alerts
    }

    /** [profile]'s first state from what was reported before states were kept per profile. */
    private suspend fun legacyStateOf(
        profile: Profile,
        reported: Set<String>,
    ): ProfileAlertState {
        val own = accounts.accounts.first().filter { it.profileId == profile.id }
        return legacyState(reported, own.map { it.id }.toSet(), own.map { it.providerId }.toSet())
    }

    private suspend fun check(
        profile: Profile,
        config: AlertSettings,
        state: ProfileAlertState?,
        now: Instant,
    ): Pair<ProfileAlertState, List<Alert>> {
        val providers = providersFor(profile.id)
        val results = dashboard.refreshProfile(profile.id, providers)
        val categories = { result: AccountResult ->
            providers[result.account.providerId]?.alertCategories.orEmpty()
        }
        val failing = results.filter { it.error != null }.map { it.account.id }.toSet()
        val current =
            results.flatMap { result ->
                result.snapshot?.let { currentProblems(result.account.providerId, it, categories(result)) }.orEmpty()
            }
        val known = results.flatMap { result -> categories(result).map { it.key(result.account.providerId) } }.toSet()
        val unknown = state?.reported.orEmpty().filter { accountOf(it) in failing }
        val next = ProfileAlertState(current.map { it.key }.toSet() + unknown, now, state?.categories.orEmpty() + known)
        if (state == null) return next to emptyList()
        val alerts =
            current
                .filter { it.key !in state.reported && it.categoryKey in state.categories }
                .filter { config.allows(it.category, it.provider) }
                .map { it.copy(profile = profile) }
        return next to alerts
    }

    private companion object {
        /** Platforms wake a little early or late; a check this close to due counts as due. */
        val EARLY = 5.minutes
    }
}
