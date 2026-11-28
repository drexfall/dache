package dev.dache.core.provider

import dev.dache.core.model.ProviderId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/**
 * What the active profile turned off: providers in [off] keep their accounts saved but out of sight, and each
 * provider's [hiddenPages] are neither shown nor fetched.
 */
data class ProviderChoices(
    val off: Set<ProviderId> = emptySet(),
    val hiddenPages: Map<ProviderId, Set<String>> = emptyMap(),
) {
    fun hiddenPages(id: ProviderId): Set<String> = hiddenPages[id].orEmpty()
}

/**
 * The providers the app can use right now, and the [choices] the active profile made about them. Installing,
 * updating or removing a plugin replaces them. A catalog made not [ready] waits for its first [replace], so
 * nothing refreshes before installed plugins are loaded.
 */
class ProviderCatalog(
    initial: Map<ProviderId, DevOpsProvider> = emptyMap(),
    ready: Boolean = true,
) {
    private val state = MutableStateFlow(initial)
    private val loaded = MutableStateFlow(ready)
    private val chosen = MutableStateFlow(ProviderChoices())

    val providers: StateFlow<Map<ProviderId, DevOpsProvider>> = state.asStateFlow()

    val choices: StateFlow<ProviderChoices> = chosen.asStateFlow()

    operator fun get(id: ProviderId): DevOpsProvider? = state.value[id]

    /** The installed provider's own id, which carries its name and links, or [id] when it isn't installed. */
    fun resolve(id: ProviderId): ProviderId = state.value[id]?.id ?: id

    fun replace(
        providers: Map<ProviderId, DevOpsProvider>,
        choices: ProviderChoices = ProviderChoices(),
    ) {
        chosen.value = choices
        state.value = providers
        loaded.value = true
    }

    suspend fun awaitReady() {
        loaded.first { it }
    }
}

/**
 * One profile's providers and [choices], to refresh it while another profile is shown: its own plugins, which may
 * differ from the active profile's.
 */
class ProfileProviders(
    val providers: Map<ProviderId, DevOpsProvider>,
    val choices: ProviderChoices = ProviderChoices(),
) {
    operator fun get(id: ProviderId): DevOpsProvider? = providers[id]
}
