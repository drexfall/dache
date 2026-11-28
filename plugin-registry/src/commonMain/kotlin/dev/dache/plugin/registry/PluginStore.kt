package dev.dache.plugin.registry

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.Path.Companion.toPath

/** Where a plugin came from. Only registry plugins, whose index was signed, count as verified. */
@Serializable
enum class PluginSource { REGISTRY, SIDELOADED }

/** An installed manifest, kept as the exact text that was verified. */
@Serializable
data class InstalledPlugin(
    val json: String,
    val source: PluginSource,
    val sha256: String,
)

/**
 * One profile's plugins: those installed, its opt-in for plugins from files, the plugins it turned [off] by id, and
 * each plugin's [hiddenPages] by plugin id.
 */
@Serializable
data class ProfilePlugins(
    val installed: List<InstalledPlugin> = emptyList(),
    val allowSideload: Boolean = false,
    val off: Set<String> = emptySet(),
    val hiddenPages: Map<String, Set<String>> = emptyMap(),
)

/**
 * Everything the plugin manager persists. [lastSerial] is the newest registry index accepted, so an older one
 * can't be replayed; it and the last check are shared, since there is one registry. [profiles] holds each
 * profile's plugins. [installed] and [allowSideload] are where a profile without its own entry starts: plugins
 * from before they were per profile, and those picked on first launch. [providersChosen] is set once the user has
 * picked their providers, or once accounts' providers were restored, so the first-launch picker shows only once.
 */
@Serializable
data class PluginState(
    val installed: List<InstalledPlugin> = emptyList(),
    val lastSerial: Long = 0,
    val lastCheckedMillis: Long = 0,
    val allowSideload: Boolean = false,
    val profiles: Map<String, ProfilePlugins> = emptyMap(),
    val providersChosen: Boolean = false,
) {
    fun of(profileId: String): ProfilePlugins = profiles[profileId] ?: ProfilePlugins(installed, allowSideload)

    fun updating(
        profileId: String,
        transform: (ProfilePlugins) -> ProfilePlugins,
    ): PluginState = copy(profiles = profiles + (profileId to transform(of(profileId))))
}

interface PluginStore {
    val state: Flow<PluginState>

    suspend fun update(transform: (PluginState) -> PluginState)
}

class DataStorePluginStore(
    private val dataStore: DataStore<Preferences>,
) : PluginStore {
    override val state: Flow<PluginState> = dataStore.data.map { decode(it[KEY]) }

    override suspend fun update(transform: (PluginState) -> PluginState) {
        dataStore.edit { prefs ->
            prefs[KEY] =
                json.encodeToString(PluginState.serializer(), transform(decode(prefs[KEY])))
        }
    }

    private fun decode(text: String?): PluginState =
        text?.let { json.decodeFromString(PluginState.serializer(), it) } ?: PluginState()

    companion object {
        private val KEY = stringPreferencesKey("plugins")
        private val json = Json { ignoreUnknownKeys = true }

        /** [path] must end in `.preferences_pb`. */
        fun create(path: String): DataStorePluginStore =
            DataStorePluginStore(PreferenceDataStoreFactory.createWithPath(produceFile = { path.toPath() }))
    }
}

/**
 * Edits the active profile's choices in [store]: which plugins are on, and which of a plugin's pages are shown and
 * fetched. [profileId] names the active profile.
 */
class PluginChoices internal constructor(
    private val store: PluginStore,
    private val profileId: Flow<String>,
) {
    private val current = combine(store.state, profileId) { state, id -> state.of(id) }

    /** Ids of the plugins the active profile turned off. */
    val off: Flow<Set<String>> = current.map { it.off }

    /** Each plugin's hidden page ids, by plugin id. */
    val hiddenPages: Flow<Map<String, Set<String>>> = current.map { it.hiddenPages }

    suspend fun setOn(
        pluginId: String,
        on: Boolean,
    ) = update { it.copy(off = if (on) it.off - pluginId else it.off + pluginId) }

    suspend fun setPageShown(
        pluginId: String,
        pageId: String,
        shown: Boolean,
    ) = update { plugins ->
        val hidden = plugins.hiddenPages[pluginId].orEmpty().let { if (shown) it - pageId else it + pageId }
        plugins.copy(
            hiddenPages =
                if (hidden.isEmpty()) {
                    plugins.hiddenPages - pluginId
                } else {
                    plugins.hiddenPages +
                        (pluginId to hidden)
                },
        )
    }

    private suspend fun update(transform: (ProfilePlugins) -> ProfilePlugins) {
        val id = profileId.first()
        store.update { it.updating(id, transform) }
    }
}
