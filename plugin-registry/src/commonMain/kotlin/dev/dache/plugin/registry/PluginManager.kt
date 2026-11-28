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
import kotlin.concurrent.Volatile
import kotlin.time.Clock

/** A plugin the app can use: installed from the signed registry, or from a file. */
data class Plugin(
    val manifest: PluginManifest,
    val source: PluginSource,
) {
    val id: String get() = manifest.id
    val verified: Boolean get() = source != PluginSource.SIDELOADED
}

/**
 * A plugin downloaded and checked but not installed yet. [current] is what it would replace in profile [profileId]
 * (the active profile when null). It needs the user's consent unless it updates a verified plugin without changing
 * the hosts it calls or where the token goes.
 */
class PendingInstall(
    val manifest: PluginManifest,
    val json: String,
    val sha256: String,
    val source: PluginSource,
    val current: Plugin?,
    val profileId: String? = null,
) {
    val verified: Boolean get() = source != PluginSource.SIDELOADED

    val needsConsent: Boolean
        get() = current == null || !current.verified || !verified || changesAccess(current.manifest, manifest)

    /**
     * The tokens of accounts already connected under this plugin's id would go to the new hosts or in the new way:
     * it replaces a plugin and changes the hosts it calls or where the token goes, or nothing is installed under
     * that id, so whatever those accounts' tokens were sent to before (a removed plugin keeps its accounts) is
     * unknown.
     */
    val changesAccessForSavedTokens: Boolean
        get() = current?.let { changesAccess(it.manifest, manifest) } ?: true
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
 * Keeps [catalog] in step with the plugins the active profile installed in [store]. The app ships none: each comes
 * from the signed registry, which [registry] verifies, or from a file, which needs the opt-in. Installs, removals
 * and the opt-in apply to the profile [activeProfileId] names at the time. On first launch the user picks the
 * providers they use ([installFromRegistry]); after that, [restoreProviders] fetches any provider an account needs.
 */
@Suppress("TooManyFunctions")
class PluginManager(
    private val store: PluginStore,
    private val catalog: ProviderCatalog,
    private val registry: RegistryClient,
    private val providerFor: (PluginManifest) -> DevOpsProvider,
    private val clock: Clock = Clock.System,
    private val activeProfileId: Flow<String> = flowOf(Profile.DEFAULT_ID),
) {
    private val profileId = activeProfileId.distinctUntilChanged()

    /**
     * The active profile's plugins, following every switch. Writes that leave them as they are (the registry check
     * time, another profile's plugins) don't rebuild the catalog.
     */
    private val profilePlugins = combine(store.state, profileId) { state, id -> state.of(id) }.distinctUntilChanged()

    /**
     * Parsed plugins and their providers by what was stored, from the last apply. Unchanged plugins keep their
     * provider, and with it their rate limiter and refresh cache, and aren't parsed again. Keyed by the stored
     * JSON itself rather than its recorded digest, which nothing checks once it's stored.
     */
    @Volatile
    private var built: Map<InstalledPlugin, Built> = emptyMap()

    /** Which plugins the active profile has on, and which of their pages it shows and fetches. */
    val choices = PluginChoices(store, profileId)

    /** The profile plugins [catalog] was last given; null before the first apply. */
    private val applied = MutableStateFlow<ProfilePlugins?>(null)

    private val effective = MutableStateFlow(emptyList<Plugin>())
    private val status = MutableStateFlow<RegistryStatus>(RegistryStatus.Unchecked)

    /** Every plugin in use, by name. */
    val plugins: StateFlow<List<Plugin>> = effective.asStateFlow()

    val registryStatus: StateFlow<RegistryStatus> = status.asStateFlow()

    val allowSideload = profilePlugins.map { it.allowSideload }

    /**
     * Whether the user still has to pick the providers they use: nothing installed in any profile, and no pick
     * made before. The app has no plugins of its own, so until then it has nothing to show.
     */
    val needsProviderChoice: Flow<Boolean> =
        store.state.map { state ->
            !state.providersChosen && state.installed.isEmpty() && state.profiles.values.all { it.installed.isEmpty() }
        }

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
        val previous = built
        val next = HashMap<InstalledPlugin, Built>()
        profile.installed.forEach { stored ->
            val build =
                previous[stored] ?: stored.toPlugin()?.let { plugin -> Built(plugin, providerFor(plugin.manifest)) }
            if (build != null) next[stored] = build
        }
        built = next
        val plugins = pluginsOf(profile) { next[it]?.plugin }
        effective.value = plugins
        val providers = providersOf(plugins, profile) { plugin -> next.values.first { it.plugin === plugin }.provider }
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
        val known = built
        return providersOf(
            pluginsOf(profile) { known[it]?.plugin ?: it.toPlugin() },
            profile,
        ) { providerFor(it.manifest) }
    }

    /** The plugins [profile] installed, by name. */
    private fun pluginsOf(
        profile: ProfilePlugins,
        parse: (InstalledPlugin) -> Plugin?,
    ): List<Plugin> =
        profile.installed
            .mapNotNull(parse)
            .associateBy { it.id }
            .values
            .sortedBy { it.manifest.name.lowercase() }

    private fun providersOf(
        plugins: List<Plugin>,
        profile: ProfilePlugins,
        providerOf: (Plugin) -> DevOpsProvider,
    ): ProfileProviders {
        val providerIds = plugins.associate { it.id to it.manifest.providerId() }
        return ProfileProviders(
            plugins.associate { plugin -> plugin.manifest.providerId() to providerOf(plugin) },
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
        silent.forEach { update ->
            prepare(update.entry).onSuccess { if (!it.needsConsent) runCatching { install(it) } }
        }
        return waiting
    }

    /** Downloads and verifies [entry], ready for the consent screen. */
    suspend fun prepare(entry: IndexEntry): Result<PendingInstall> {
        val (target, current) = target(entry.id)
        return registry.manifest(entry).map { verified ->
            PendingInstall(verified.manifest, verified.json, verified.sha256, PluginSource.REGISTRY, current, target)
        }
    }

    /** Checks a manifest from outside the registry. Fails unless sideloading is switched on. */
    suspend fun prepareSideload(json: String): Result<PendingInstall> =
        runCatching {
            if (!profilePlugins.first().allowSideload) throw RegistryException(SIDELOAD_OFF)
            val manifest = RegistryClient.load(json, "This file")
            val digest = sha256Hex(json.encodeToByteArray())
            val (target, current) = target(manifest.id)
            PendingInstall(manifest, json, digest, PluginSource.SIDELOADED, current, target)
        }

    /** The active profile, and its plugin [id] as it is now. */
    private suspend fun target(id: String): Pair<String, Plugin?> {
        val target = profileId.first()
        val current =
            store.state
                .first()
                .of(target)
                .installed
                .mapNotNull { it.toPlugin() }
                .lastOrNull { it.id == id }
        return target to current
    }

    /**
     * Installs [pending] into the profile it was prepared for. Fails, installing nothing, when that profile's plugin
     * changed since (the consent screen showed what it replaces), or when it is sideloaded and the profile no longer
     * allows that.
     */
    suspend fun install(pending: PendingInstall) {
        val stored = InstalledPlugin(pending.json, pending.source, pending.sha256)
        store.updateProfile(pending.profileId ?: profileId.first()) { plugins ->
            if (pending.source == PluginSource.SIDELOADED && !plugins.allowSideload) {
                throw RegistryException(SIDELOAD_OFF)
            }
            val (replaced, kept) = plugins.installed.partition { it.toPlugin()?.id == pending.manifest.id }
            val now = replaced.lastOrNull()?.toPlugin()
            if (pending.profileId != null && now?.manifest != pending.current?.manifest) {
                throw RegistryException("${pending.manifest.name} changed while you were looking. Try again.")
            }
            plugins.copy(installed = kept + stored)
        }
    }

    /**
     * Downloads [ids] from the registry, checks each against the signed index, and installs them for every
     * profile, and as where new profiles start. Nothing is installed unless all of them verify. Marks the
     * providers as chosen, so the first-launch picker doesn't come back.
     */
    suspend fun installFromRegistry(ids: Collection<String>): Result<Unit> =
        runCatching {
            val index = checkRegistry().getOrThrow()
            val wanted = ids.toSet()
            val entries = index.plugins.filter { it.id in wanted }
            val missing = wanted - entries.map { it.id }.toSet()
            if (missing.isNotEmpty()) throw RegistryException("The registry has no ${missing.sorted().joinToString()}.")
            val downloaded = entries.map { entry -> registry.manifest(entry).getOrThrow().toInstalled() }
            store.update { state ->
                state.copy(
                    installed = state.installed.merging(downloaded),
                    profiles =
                        state.profiles.mapValues { (_, plugins) ->
                            plugins.copy(installed = plugins.installed.merging(downloaded))
                        },
                    providersChosen = true,
                )
            }
        }

    /**
     * Installs from the registry every plugin a profile's accounts use but the profile doesn't have, by profile id:
     * accounts connected while the app still shipped its own plugins have none installed. A profile without its own
     * plugins gets them where profiles start. Does nothing, and needs no network, when nothing is missing.
     */
    suspend fun restoreProviders(inUse: Map<String, Set<String>>): Result<Unit> =
        runCatching {
            val state = store.state.first()
            val missing =
                inUse
                    .mapValues { (profileId, ids) ->
                        val have =
                            state
                                .of(profileId)
                                .installed
                                .mapNotNull { it.toPlugin()?.id }
                                .toSet()
                        ids - have
                    }.filterValues { it.isNotEmpty() }
            if (missing.isEmpty()) {
                if (inUse.values.any { it.isNotEmpty() } && !state.providersChosen) {
                    store.update { it.copy(providersChosen = true) }
                }
                return@runCatching
            }
            val index = checkRegistry().getOrThrow()
            val wanted = missing.values.flatten().toSet()
            val downloaded =
                index.plugins
                    .filter { it.id in wanted }
                    .associate { entry -> entry.id to registry.manifest(entry).getOrThrow().toInstalled() }
            store.update { current ->
                missing.entries.fold(current.copy(providersChosen = true)) { next, (profileId, ids) ->
                    val add = ids.mapNotNull { downloaded[it] }
                    if (profileId in next.profiles) {
                        next.updating(profileId) { it.copy(installed = it.installed.merging(add)) }
                    } else {
                        next.copy(installed = next.installed.merging(add))
                    }
                }
            }
        }

    /** Removes an installed plugin; its accounts stay saved, waiting for it to be installed again. */
    suspend fun remove(id: String) {
        store.updateProfile(profileId.first()) { plugins ->
            plugins.copy(installed = plugins.installed.filterNot { it.toPlugin()?.id == id })
        }
    }

    suspend fun setAllowSideload(allow: Boolean) {
        store.updateProfile(profileId.first()) { it.copy(allowSideload = allow) }
    }

    private class Built(
        val plugin: Plugin,
        val provider: DevOpsProvider,
    )

    private companion object {
        const val CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L
        const val SIDELOAD_OFF = "Turn on installing from files first."
    }
}

private fun VerifiedManifest.toInstalled() = InstalledPlugin(json, PluginSource.REGISTRY, sha256)

/** These plugins with [added] in place of any with the same id. */
private fun List<InstalledPlugin>.merging(added: List<InstalledPlugin>): List<InstalledPlugin> {
    val ids = added.mapNotNull { it.toPlugin()?.id }.toSet()
    return filterNot { it.toPlugin()?.id in ids } + added
}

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
