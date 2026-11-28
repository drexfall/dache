package dev.dache.core.fakes

import dev.dache.core.account.AccountStore
import dev.dache.core.alerts.AlertSettings
import dev.dache.core.alerts.ProfileAlertState
import dev.dache.core.alerts.ProfileAlertStore
import dev.dache.core.model.ConnectedAccount
import dev.dache.core.security.TokenKey
import dev.dache.core.security.TokenVault
import dev.dache.core.security.VaultUnavailableException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class InMemoryAccountStore(
    initial: List<ConnectedAccount> = emptyList(),
) : AccountStore {
    private val state = MutableStateFlow(initial)
    override val accounts: StateFlow<List<ConnectedAccount>> = state

    override suspend fun update(transform: (List<ConnectedAccount>) -> List<ConnectedAccount>) {
        state.update(transform)
    }
}

class InMemoryTokenVault : TokenVault {
    val tokens = mutableMapOf<TokenKey, String>()

    /** Every key read, in order; a provider fetch reads its account's token. */
    val reads = mutableListOf<TokenKey>()

    /** Simulates a missing keyring: [put] throws. */
    var unavailable = false

    override suspend fun put(
        key: TokenKey,
        token: String,
    ) {
        if (unavailable) throw VaultUnavailableException("no keyring")
        tokens[key] = token
    }

    override suspend fun get(key: TokenKey): String? {
        reads += key
        return tokens[key]
    }

    override suspend fun delete(key: TokenKey) {
        tokens.remove(key)
    }
}

/** Keeps alert settings and check states in memory; a profile without settings of its own has [fallback]. */
class InMemoryProfileAlertStore(
    initial: Map<String, AlertSettings> = emptyMap(),
    var fallback: AlertSettings = AlertSettings(),
) : ProfileAlertStore {
    val settings = MutableStateFlow(initial)
    var states = emptyMap<String, ProfileAlertState>()

    /** What builds before per-profile states reported; cleared once states are written, as the stores do. */
    var legacy: Set<String>? = null

    override fun alertSettings(profileId: String): Flow<AlertSettings> = settings.map { it[profileId] ?: fallback }

    override fun alertSettings(profileIds: Collection<String>): Flow<Map<String, AlertSettings>> =
        settings.map { own -> profileIds.associateWith { own[it] ?: fallback } }

    override suspend fun setAlertSettings(
        profileId: String,
        settings: AlertSettings,
    ) = this.settings.update { it + (profileId to settings) }

    override suspend fun alertStates(): Map<String, ProfileAlertState> = states

    override suspend fun setAlertStates(states: Map<String, ProfileAlertState>) {
        this.states = states
        legacy = null
    }

    override suspend fun legacyReported(): Set<String>? = legacy

    override suspend fun keepProfiles(profileIds: Set<String>) =
        settings.update {
            it.filterKeys { id ->
                id in
                    profileIds
            }
        }
}
