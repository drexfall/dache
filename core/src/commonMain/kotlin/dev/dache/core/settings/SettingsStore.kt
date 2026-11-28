package dev.dache.core.settings

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import dev.dache.core.actions.WriteLog
import dev.dache.core.actions.WriteLogEntry
import dev.dache.core.alerts.AlertSettings
import dev.dache.core.alerts.ProfileAlertState
import dev.dache.core.alerts.ProfileAlertStore
import dev.dache.core.alerts.alertSettingsSerializer
import dev.dache.core.alerts.alertStatesSerializer
import dev.dache.core.security.IntegritySignal
import dev.dache.core.security.IntegrityWarningSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okio.Path.Companion.toPath

/** Non-secret user preferences. */
interface SettingsStore {
    /** Whether to ask before leaving the app for an external link. Defaults to true. */
    val confirmExternalLinks: Flow<Boolean>

    suspend fun setConfirmExternalLinks(confirm: Boolean)

    val appLock: Flow<AppLockSettings>

    suspend fun setAppLock(settings: AppLockSettings)

    val integrityWarning: Flow<IntegrityWarningSettings>

    suspend fun setIntegrityWarning(settings: IntegrityWarningSettings)
}

@Suppress("TooManyFunctions")
class DataStoreSettingsStore(
    private val dataStore: DataStore<Preferences>,
) : SettingsStore,
    ProfileAlertStore,
    WriteLog {
    override val confirmExternalLinks: Flow<Boolean> = dataStore.data.map { it[CONFIRM_LINKS] ?: true }

    override suspend fun setConfirmExternalLinks(confirm: Boolean) {
        dataStore.edit { it[CONFIRM_LINKS] = confirm }
    }

    override val appLock: Flow<AppLockSettings> =
        dataStore.data.map { prefs ->
            val defaults = AppLockSettings()
            AppLockSettings(
                enabled = prefs[APP_LOCK] ?: defaults.enabled,
                timeout = LockTimeout.entries.firstOrNull { it.name == prefs[LOCK_TIMEOUT] } ?: defaults.timeout,
                hideWidgetDetails = prefs[HIDE_WIDGET_DETAILS] ?: defaults.hideWidgetDetails,
            )
        }

    override suspend fun setAppLock(settings: AppLockSettings) {
        dataStore.edit {
            it[APP_LOCK] = settings.enabled
            it[LOCK_TIMEOUT] = settings.timeout.name
            it[HIDE_WIDGET_DETAILS] = settings.hideWidgetDetails
        }
    }

    override val integrityWarning: Flow<IntegrityWarningSettings> =
        dataStore.data.map { prefs ->
            IntegrityWarningSettings(
                seen =
                    prefs[INTEGRITY_SEEN]
                        .orEmpty()
                        .mapNotNull { name -> IntegritySignal.entries.firstOrNull { it.name == name } }
                        .toSet(),
                neverShow = prefs[INTEGRITY_NEVER_SHOW] ?: false,
            )
        }

    override suspend fun setIntegrityWarning(settings: IntegrityWarningSettings) {
        dataStore.edit {
            it[INTEGRITY_SEEN] = settings.seen.map { signal -> signal.name }.toSet()
            it[INTEGRITY_NEVER_SHOW] = settings.neverShow
        }
    }

    /**
     * A profile's own settings once it has any; until then the settings from before alerts were per profile, so
     * every profile starts where the app was.
     */
    override fun alertSettings(profileId: String): Flow<AlertSettings> =
        dataStore.data.map { prefs -> alertsByProfile(prefs)[profileId] ?: sharedAlertSettings(prefs) }

    override fun alertSettings(profileIds: Collection<String>): Flow<Map<String, AlertSettings>> =
        dataStore.data.map { prefs ->
            val own = alertsByProfile(prefs)
            val shared = sharedAlertSettings(prefs)
            profileIds.associateWith { own[it] ?: shared }
        }

    override suspend fun setAlertSettings(
        profileId: String,
        settings: AlertSettings,
    ) {
        dataStore.edit { prefs ->
            prefs[ALERTS_BY_PROFILE] =
                alertJson.encodeToString(alertSettingsSerializer, alertsByProfile(prefs) + (profileId to settings))
        }
    }

    override suspend fun keepProfiles(profileIds: Set<String>) {
        dataStore.edit { prefs ->
            val kept = alertsByProfile(prefs).filterKeys { it in profileIds }
            prefs[ALERTS_BY_PROFILE] = alertJson.encodeToString(alertSettingsSerializer, kept)
        }
    }

    private fun alertsByProfile(prefs: Preferences): Map<String, AlertSettings> =
        alertJson.readEachValue(prefs[ALERTS_BY_PROFILE], AlertSettings.serializer())

    private fun sharedAlertSettings(prefs: Preferences): AlertSettings =
        AlertSettings.fromKinds(
            enabled = prefs[ALERTS] ?: false,
            intervalMinutes = prefs[ALERT_INTERVAL] ?: AlertSettings.MIN_INTERVAL_MINUTES,
            deploys = prefs[ALERT_DEPLOYS] ?: true,
            monitors = prefs[ALERT_MONITORS] ?: true,
            ci = prefs[ALERT_CI] ?: true,
        )

    override suspend fun alertStates(): Map<String, ProfileAlertState> =
        alertJson.readEachValue(dataStore.data.first()[ALERT_STATES], ProfileAlertState.serializer())

    override suspend fun setAlertStates(states: Map<String, ProfileAlertState>) {
        dataStore.edit {
            it[ALERT_STATES] = alertJson.encodeToString(alertStatesSerializer, states)
            // Each profile took its own from these on its first check since.
            it.remove(REPORTED_ALERTS)
        }
    }

    override suspend fun legacyReported(): Set<String>? = dataStore.data.first()[REPORTED_ALERTS]

    override val entries: Flow<List<WriteLogEntry>> =
        dataStore.data.map { prefs -> logJson.readEach(prefs[WRITE_LOG], WriteLogEntry.serializer()) }

    override suspend fun append(entry: WriteLogEntry) {
        dataStore.edit { prefs ->
            val current = logJson.readEach(prefs[WRITE_LOG], WriteLogEntry.serializer())
            prefs[WRITE_LOG] =
                logJson.encodeToString(logSerializer, (listOf(entry) + current).take(WriteLog.MAX_ENTRIES))
        }
    }

    companion object {
        private val WRITE_LOG = stringPreferencesKey("write_log")
        private val logJson = Json { ignoreUnknownKeys = true }
        private val logSerializer = ListSerializer(WriteLogEntry.serializer())
        private val ALERTS_BY_PROFILE = stringPreferencesKey("alerts_by_profile")
        private val alertJson = Json { ignoreUnknownKeys = true }
        private val ALERT_STATES = stringPreferencesKey("alert_states")

        // The settings from before alerts were per profile; read only, as every profile's starting point.
        private val ALERTS = booleanPreferencesKey("alerts")
        private val ALERT_INTERVAL = intPreferencesKey("alert_interval_minutes")
        private val ALERT_DEPLOYS = booleanPreferencesKey("alert_deploys")
        private val ALERT_MONITORS = booleanPreferencesKey("alert_monitors")
        private val ALERT_CI = booleanPreferencesKey("alert_ci")
        private val REPORTED_ALERTS = stringSetPreferencesKey("reported_alerts")
        private val INTEGRITY_SEEN = stringSetPreferencesKey("integrity_warning_seen")
        private val INTEGRITY_NEVER_SHOW = booleanPreferencesKey("integrity_warning_never_show")
        private val CONFIRM_LINKS = booleanPreferencesKey("confirm_external_links")
        private val APP_LOCK = booleanPreferencesKey("app_lock")
        private val LOCK_TIMEOUT = stringPreferencesKey("app_lock_timeout")
        private val HIDE_WIDGET_DETAILS = booleanPreferencesKey("hide_widget_details")

        /**
         * [path] must end in `.preferences_pb` and must not be shared with another DataStore. A file that no longer
         * reads starts over from the defaults rather than stopping the app from starting.
         */
        fun create(path: String): DataStoreSettingsStore =
            DataStoreSettingsStore(
                PreferenceDataStoreFactory.createWithPath(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    produceFile = { path.toPath() },
                ),
            )
    }
}

/**
 * Every element of the JSON array in [text] that reads as [serializer]'s; empty when [text] isn't an array. One
 * entry that doesn't read, such as a newer build's, is skipped rather than stopping the app from starting.
 */
private fun <T> Json.readEach(
    text: String?,
    serializer: KSerializer<T>,
): List<T> {
    val elements = text?.let { runCatching { parseToJsonElement(it).jsonArray }.getOrNull() }.orEmpty()
    return elements.mapNotNull { runCatching { decodeFromJsonElement(serializer, it) }.getOrNull() }
}

/** Every value of the JSON object in [text] that reads as [serializer]'s, by key; empty when it isn't an object. */
private fun <T> Json.readEachValue(
    text: String?,
    serializer: KSerializer<T>,
): Map<String, T> {
    val entries = text?.let { runCatching { parseToJsonElement(it).jsonObject }.getOrNull() }.orEmpty()
    return entries
        .mapNotNull { (key, value) ->
            runCatching { decodeFromJsonElement(serializer, value) }.getOrNull()?.let { key to it }
        }.toMap()
}
