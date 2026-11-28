package dev.dache.plugin.registry

import dev.dache.core.model.Profile
import dev.dache.core.provider.DevOpsProvider
import dev.dache.core.provider.ProfileProviders
import dev.dache.core.provider.ProviderCatalog
import dev.dache.core.provider.ProviderChoices
import dev.dache.plugin.api.AuthSpec
import dev.dache.plugin.api.IndexEntry
import dev.dache.plugin.api.PluginManifest
import dev.dache.plugin.api.RegistryIndex
import dev.dache.plugin.runtime.providerId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Clock

/** A plugin the app can use: bundled, or installed over a bundled one or on its own. */
data class Plugin(
    val manifest: PluginManifest,
    val source: PluginSource,
) {
    val id: String get() = manifest.id
    val verified: Boolean get() = source != PluginSource.SIDELOADED
}

/**
 * A plugin downloaded and checked but not installed yet. [current] is what it would replace. It needs the user's
 * consent unless it updates a verified plugin without changing the hosts it calls or where the token goes.
 */
class PendingInstall(
    val manifest: PluginManifest,
    val json: String,
    val sha256: String,
    val source: PluginSource,
    val current: Plugin?,
) {
    val verified: Boolean get() = source != PluginSource.SIDELOADED

    val needsConsent: Boolean
        get() = current == null || !current.verified || !verified || changesAccess(current.manifest, manifest)

    /**
     * It replaces a plugin and changes the hosts it calls or where the token goes, so the tokens of accounts
     * already connected to that plugin would go to the new hosts or in the new way.
     */
    val changesAccessForSavedTokens: Boolean
        get() = current != null && changesAccess(current.manifest, manifest)
}

/** A newer version of an installed plugin in the registry. */
data class Update(
    val entry: IndexEntry,
    val current: Plugin,
) {
    /** Hosts or auth change, or it replaces a sideloaded plugin, so the user approves it again. */
    val needsApproval: Boolean
        get() = !current.verified || current.manifest.hosts != entry.hosts || current.manifest.auth != entry.auth
}

sealed interface RegistryStatus {
    data object Unchecked : RegistryStatus

    data object Checking : RegistryStatus

    data class Ready(
        val index: RegistryIndex,
    ) : RegistryStatus

    data class Failed(
        val error: Throwable,
    ) : RegistryStatus
}

/**
 * Keeps [catalog] in step with the bundled plugins and those the active profile installed in [store]: an installed
 * plugin replaces the bundled one with its id. Installs, removals and the sideload opt-in apply to the profile
 * [activeProfileId] names at the time. Installs from the registry are verified by [registry]; sideloads need the
 * opt-in.
 */
@Suppress("TooManyFunctions")
class PluginManager(
    private val store: PluginStore,
    private val catalog: ProviderCatalog,
    private val registry: RegistryClient,
    private val bundled: List<PluginManifest>,
    private val providerFor: (PluginManifest) -> DevOpsProvider,
    private val clock: Clock = Clock.System,
    private val activeProfileId: Flow<String> = flowOf(Profile.DEFAULT_ID),
) {
    private val profileId = activeProfileId.distinctUntilChanged()

    /** The active profile's plugins, following every switch. */
    private val profilePlugins = combine(store.state, profileId) { state, id -> state.of(id) }

    /** Which plugins the active profile has on, and which of their pages it shows and fetches. */
    val choices = PluginChoices(store, profileId)

    /** The profile plugins [catalog] was last given; null before the first apply. */
    private val applied = MutableStateFlow<ProfilePlugins?>(null)

    private val effective = MutableStateFlow(bundled.map { Plugin(it, PluginSource.BUNDLED) })
    private val status = MutableStateFlow<RegistryStatus>(RegistryStatus.Unchecked)

    /** Every plugin in use, by name. */
    val plugins: StateFlow<List<Plugin>> = effective.asStateFlow()

    val registryStatus: StateFlow<RegistryStatus> = status.asStateFlow()

    val allowSideload = profilePlugins.map { it.allowSideload }

    /** Applies the stored plugins now and whenever they change. Until the first apply, [catalog] isn't ready. */
    fun start(scope: CoroutineScope) {
        scope.launch { profilePlugins.collect(::apply) }
    }

    /**
     * Returns once [catalog] has the active profile's plugins and choices as stored now. A change is saved before
     * the catalog hears of it, so a refresh right after one waits here, or it would fetch with the old choices.
     */
    suspend fun awaitApplied() {
        combine(profilePlugins, applied) { stored, given -> stored == given }.first { it }
    }

    /** Forgets the plugins of every profile not in [profileIds], such as one that was deleted. */
    suspend fun keepProfiles(profileIds: Set<String>) {
        store.update { state ->
            state.profiles
                .filterKeys { it in profileIds }
                .takeIf { it.size != state.profiles.size }
                ?.let { state.copy(profiles = it) }
                ?: state
        }
    }

    private fun apply(profile: ProfilePlugins) {
        val plugins = pluginsOf(profile)
        effective.value = plugins
        val providers = providersOf(plugins, profile)
        catalog.replace(providers.providers, providers.choices)
        applied.value = profile
    }

    /**
     * Profile [profileId]'s providers and choices, as its own plugins make them, to check it in the background while
     * another is shown. The active profile's are the catalog's own.
     */
    suspend fun providersFor(profileId: String): ProfileProviders {
        if (profileId == this.profileId.first()) {
            awaitApplied()
            return ProfileProviders(catalog.providers.value, catalog.choices.value)
        }
        val profile = store.state.first().of(profileId)
        return providersOf(pluginsOf(profile), profile)
    }

    /** The bundled plugins, with those [profile] installed in place of any with the same id, by name. */
    private fun pluginsOf(profile: ProfilePlugins): List<Plugin> {
        val installed = profile.installed.mapNotNull { stored -> stored.toPlugin() }
        val byId = bundled.associate { it.id to Plugin(it, PluginSource.BUNDLED) } + installed.associateBy { it.id }
        return byId.values.sortedBy { it.manifest.name.lowercase() }
    }

    private fun providersOf(
        plugins: List<Plugin>,
        profile: ProfilePlugins,
    ): ProfileProviders {
        val providerIds = plugins.associate { it.id to it.manifest.providerId() }
        return ProfileProviders(
            plugins.associate { plugin -> plugin.manifest.providerId() to providerFor(plugin.manifest) },
            ProviderChoices(
                off = profile.off.mapNotNull { providerIds[it] }.toSet(),
                hiddenPages =
                    profile.hiddenPages
                        .mapNotNull { (id, pages) ->
                            providerIds[id]?.let { it to pages }
                        }.toMap(),
            ),
        )
    }

    /** Fetches the signed index. A failure leaves installed plugins as they are. */
    suspend fun checkRegistry(): Result<RegistryIndex> {
        status.value = RegistryStatus.Checking
        val seen = store.state.first().lastSerial
        return registry
            .index(minSerial = seen)
            .onSuccess { index ->
                store.update {
                    it.copy(
                        lastSerial = maxOf(it.lastSerial, index.serial),
                        lastCheckedMillis = clock.now().toEpochMilliseconds(),
                    )
                }
                status.value = RegistryStatus.Ready(index)
            }.onFailure { status.value = RegistryStatus.Failed(it) }
    }

    /** Whether a day has passed since the last successful check. */
    suspend fun isCheckDue(): Boolean =
        clock.now().toEpochMilliseconds() - store.state.first().lastCheckedMillis >= CHECK_INTERVAL_MS

    /** Installs every update that keeps the plugin's hosts and auth; returns those still waiting for approval. */
    suspend fun autoUpdate(index: RegistryIndex): List<Update> {
        val (waiting, silent) = plugins.value.updatesIn(index).partition { it.needsApproval }
        silent.forEach { update -> prepare(update.entry).onSuccess { if (!it.needsConsent) install(it) } }
        return waiting
    }

    /** Downloads and verifies [entry], ready for the consent screen. */
    suspend fun prepare(entry: IndexEntry): Result<PendingInstall> =
        registry.manifest(entry).map { verified ->
            PendingInstall(
                verified.manifest,
                verified.json,
                verified.sha256,
                PluginSource.REGISTRY,
                plugins.value.byId(entry.id),
            )
        }

    /** Checks a manifest from outside the registry. Fails unless sideloading is switched on. */
    suspend fun prepareSideload(json: String): Result<PendingInstall> =
        runCatching {
            if (!profilePlugins.first().allowSideload) throw RegistryException("Turn on installing from files first.")
            val manifest = RegistryClient.load(json, "This file")
            val digest = sha256Hex(json.encodeToByteArray())
            PendingInstall(manifest, json, digest, PluginSource.SIDELOADED, plugins.value.byId(manifest.id))
        }

    suspend fun install(pending: PendingInstall) {
        val stored = InstalledPlugin(pending.json, pending.source, pending.sha256)
        store.updateProfile(profileId.first()) { plugins ->
            plugins.copy(installed = plugins.installed.filterNot { it.toPlugin()?.id == pending.manifest.id } + stored)
        }
    }

    /** Removes an installed plugin; a bundled one with the same id takes its place again. */
    suspend fun remove(id: String) {
        store.updateProfile(profileId.first()) { plugins ->
            plugins.copy(installed = plugins.installed.filterNot { it.toPlugin()?.id == id })
        }
    }

    suspend fun setAllowSideload(allow: Boolean) {
        store.updateProfile(profileId.first()) { it.copy(allowSideload = allow) }
    }

    /** Ids that removing an installed plugin falls back to, rather than taking the provider away. */
    val bundledIds: Set<String> = bundled.map { it.id }.toSet()

    private companion object {
        const val CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L
    }
}

private fun List<Plugin>.byId(id: String): Plugin? = firstOrNull { it.id == id }

private suspend fun PluginStore.updateProfile(
    profileId: String,
    transform: (ProfilePlugins) -> ProfilePlugins,
) = update { it.updating(profileId, transform) }

/** Newer versions of these plugins in [index]. */
fun List<Plugin>.updatesIn(index: RegistryIndex): List<Update> {
    val current = associateBy { it.id }
    return index.plugins.mapNotNull { entry ->
        current[entry.id]?.takeIf { isNewer(entry.version, it.manifest.version) }?.let { Update(entry, it) }
    }
}

/** Registry plugins that aren't among these. */
fun List<Plugin>.missingFrom(index: RegistryIndex): List<IndexEntry> {
    val ids = map { it.id }.toSet()
    return index.plugins.filter { it.id !in ids }
}

/** A stored manifest this build can no longer read (e.g. after a downgrade) is skipped, not fatal. */
private fun InstalledPlugin.toPlugin(): Plugin? =
    runCatching { Plugin(RegistryClient.load(json, "plugin"), source) }.getOrNull()

/** Hosts it may call or where the token goes differ: what the consent screen exists for. */
fun changesAccess(
    before: PluginManifest,
    after: PluginManifest,
): Boolean = before.hosts.toSet() != after.hosts.toSet() || before.auth != after.auth

/** MAJOR.MINOR.PATCH comparison; anything unparseable never counts as newer. */
fun isNewer(
    candidate: String,
    current: String,
): Boolean {
    val a = candidate.split('.').map { it.toIntOrNull() }
    val b = current.split('.').map { it.toIntOrNull() }
    if (null in a || null in b) return false
    return a.zip(b).firstOrNull { (x, y) -> x != y }?.let { (x, y) -> x!! > y!! } ?: (a.size > b.size)
}

/** For [AuthSpec] values on screen: `bearer`, `header X-Key`, `query key`. */
fun AuthSpec.describe(): String =
    when (this) {
        AuthSpec.Bearer -> "Authorization: Bearer"
        is AuthSpec.Header -> "header $name"
        is AuthSpec.Query -> "query parameter $name"
    }
