package dev.dache.core.account

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.dache.core.model.ConnectedAccount
import dev.dache.core.model.Profile
import dev.dache.core.model.Profiles
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import okio.Path.Companion.toPath

/** Accounts and the profiles that group them, in one file so neither outlives the other's format. */
class DataStoreAccountStore(
    private val dataStore: DataStore<Preferences>,
) : AccountStore,
    ProfileStore {
    override val accounts: Flow<List<ConnectedAccount>> = dataStore.data.map { prefs -> readAccounts(prefs).first }

    override suspend fun update(transform: (List<ConnectedAccount>) -> List<ConnectedAccount>) {
        dataStore.edit { prefs ->
            val (current, unreadable) = readAccounts(prefs)
            // Entries this build can't read, such as a newer build's, are written back as they were.
            val next = transform(current).map { json.encodeToJsonElement(ConnectedAccount.serializer(), it) }
            prefs[KEY] = JsonArray(next + unreadable).toString()
        }
    }

    override val profiles: Flow<Profiles> = dataStore.data.map(::readProfiles)

    override suspend fun updateProfiles(transform: (Profiles) -> Profiles) {
        dataStore.edit { prefs ->
            val next = transform(readProfiles(prefs)).normalized()
            prefs[PROFILES_KEY] = json.encodeToString(next.all)
            prefs[ACTIVE_PROFILE_KEY] = next.activeId
        }
    }

    private fun readProfiles(prefs: Preferences): Profiles =
        Profiles(
            all = entries(prefs[PROFILES_KEY]).mapNotNull { decode(Profile.serializer(), it) },
            activeId = prefs[ACTIVE_PROFILE_KEY] ?: Profile.DEFAULT_ID,
        ).normalized()

    /**
     * The accounts that read, and the stored entries that don't. One account that doesn't read is skipped rather
     * than hiding the others or stopping the app from starting.
     */
    private fun readAccounts(prefs: Preferences): Pair<List<ConnectedAccount>, List<JsonElement>> {
        val read = entries(prefs[KEY]).map { it to decode(ConnectedAccount.serializer(), it) }
        return read.mapNotNull { it.second } to read.filter { it.second == null }.map { it.first }
    }

    /** The elements of the JSON array in [text]; empty when there is none or it isn't one. */
    private fun entries(text: String?): List<JsonElement> =
        text?.let { runCatching { json.parseToJsonElement(it).jsonArray }.getOrNull() }.orEmpty()

    private fun <T> decode(
        serializer: KSerializer<T>,
        element: JsonElement,
    ): T? = runCatching { json.decodeFromJsonElement(serializer, element) }.getOrNull()

    companion object {
        private val KEY = stringPreferencesKey("accounts")
        private val PROFILES_KEY = stringPreferencesKey("profiles")
        private val ACTIVE_PROFILE_KEY = stringPreferencesKey("active_profile")
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * [path] must end in `.preferences_pb`. A file that no longer reads at all starts over empty rather than
         * stopping the app from starting every time.
         */
        fun create(path: String): DataStoreAccountStore =
            DataStoreAccountStore(
                PreferenceDataStoreFactory.createWithPath(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    produceFile = { path.toPath() },
                ),
            )
    }
}
