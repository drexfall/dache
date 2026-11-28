package dev.dache.core.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import dev.dache.core.alerts.AlertSettings
import dev.dache.core.alerts.ProfileAlertState
import dev.dache.core.security.IntegritySignal
import dev.dache.core.security.IntegrityWarningSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class DataStoreSettingsStoreTest {
    @Test
    fun confirmLinksDefaultsOnAndPersists() =
        runTest {
            val file = Files.createTempDirectory("dache-settings").resolve("settings.preferences_pb").toString()
            val store = DataStoreSettingsStore.create(file)

            assertTrue(store.confirmExternalLinks.first())
            store.setConfirmExternalLinks(false)
            assertFalse(store.confirmExternalLinks.first())
            store.setConfirmExternalLinks(true)
            assertTrue(store.confirmExternalLinks.first())
        }

    @Test
    fun appLockDefaultsOffAndPersists() =
        runTest {
            val file = Files.createTempDirectory("dache-settings").resolve("settings.preferences_pb").toString()
            val store = DataStoreSettingsStore.create(file)

            assertEquals(AppLockSettings(), store.appLock.first())
            val changed = AppLockSettings(enabled = true, timeout = LockTimeout.FIVE_MINUTES, hideWidgetDetails = false)
            store.setAppLock(changed)
            assertEquals(changed, store.appLock.first())
        }

    @Test
    fun integrityWarningDefaultsToUnseenAndPersists() =
        runTest {
            val file = Files.createTempDirectory("dache-settings").resolve("settings.preferences_pb").toString()
            val store = DataStoreSettingsStore.create(file)

            assertEquals(IntegrityWarningSettings(), store.integrityWarning.first())
            val changed =
                IntegrityWarningSettings(
                    seen = setOf(IntegritySignal.SU_BINARY, IntegritySignal.BOOTLOADER_UNLOCKED),
                    neverShow = true,
                )
            store.setIntegrityWarning(changed)
            assertEquals(changed, store.integrityWarning.first())
        }

    @Test
    fun settingsSavedWithASwitchPerKindReadAsCategoryOverrides() =
        runTest {
            val file = Files.createTempDirectory("dache-settings").resolve("settings.preferences_pb").toString()
            val dataStore = PreferenceDataStoreFactory.createWithPath(produceFile = { file.toPath() })
            // A profile's settings as builds before alert categories wrote them.
            dataStore.edit {
                it[stringPreferencesKey("alerts_by_profile")] =
                    """{"work":{"enabled":true,"intervalMinutes":30,"monitors":false}}"""
            }

            assertEquals(
                AlertSettings(enabled = true, intervalMinutes = 30, overrides = mapOf("*/monitorDown" to false)),
                DataStoreSettingsStore(dataStore).alertSettings("work").first(),
            )
        }

    @Test
    fun checkStatesReplaceTheReportedSetFromBeforeProfiles() =
        runTest {
            val file = Files.createTempDirectory("dache-settings").resolve("settings.preferences_pb").toString()
            val dataStore = PreferenceDataStoreFactory.createWithPath(produceFile = { file.toPath() })
            dataStore.edit {
                it[stringSetPreferencesKey("reported_alerts")] =
                    setOf("MONITOR_DOWN|a|uptimerobot|MONITOR|api|")
            }
            val store = DataStoreSettingsStore(dataStore)
            assertEquals(setOf("MONITOR_DOWN|a|uptimerobot|MONITOR|api|"), store.legacyReported())

            val states = mapOf("work" to ProfileAlertState(setOf("k"), Instant.parse("2026-11-15T10:00:00Z")))
            store.setAlertStates(states)

            assertEquals(states, store.alertStates())
            assertNull(store.legacyReported())
        }

    @Test
    fun eachProfileKeepsItsOwnAlertSettingsStartingFromTheSharedOnes() =
        runTest {
            val file = Files.createTempDirectory("dache-settings").resolve("settings.preferences_pb").toString()
            val dataStore = PreferenceDataStoreFactory.createWithPath(produceFile = { file.toPath() })
            // Written the way the app stored alerts before they were per profile.
            dataStore.edit {
                it[booleanPreferencesKey("alerts")] = true
                it[intPreferencesKey("alert_interval_minutes")] = 60
                it[booleanPreferencesKey("alert_ci")] = false
            }
            val store = DataStoreSettingsStore(dataStore)
            // A kind switched off then is its category switched off for every plugin now.
            val shared = AlertSettings(enabled = true, intervalMinutes = 60, overrides = mapOf("*/ciFailed" to false))

            assertEquals(shared, store.alertSettings("work").first())
            assertEquals(shared, store.alertSettings("home").first())

            val own = AlertSettings(enabled = false, overrides = mapOf("github/ciFailed" to true))
            store.setAlertSettings("work", own)
            assertEquals(own, store.alertSettings("work").first())
            assertEquals(mapOf("work" to own, "home" to shared), store.alertSettings(listOf("work", "home")).first())
            assertEquals(shared, store.alertSettings("home").first(), "another profile keeps what it had")

            store.keepProfiles(setOf("home"))
            assertEquals(shared, store.alertSettings("work").first(), "a deleted profile's own settings are gone")
        }

    @Test
    fun storedValuesThatDoNotReadLoseOnlyTheEntriesThatDoNot() =
        runTest {
            val file = Files.createTempDirectory("dache-settings").resolve("settings.preferences_pb").toString()
            val dataStore = PreferenceDataStoreFactory.createWithPath(produceFile = { file.toPath() })
            dataStore.edit {
                it[stringPreferencesKey("alerts_by_profile")] =
                    """{"work":{"enabled":true,"intervalMinutes":30},"home":{"enabled":"maybe"}}"""
                it[stringPreferencesKey("alert_states")] = "{\"work\":"
                it[stringPreferencesKey("write_log")] = "[5]"
            }
            val store = DataStoreSettingsStore(dataStore)

            assertEquals(AlertSettings(enabled = true, intervalMinutes = 30), store.alertSettings("work").first())
            assertEquals(AlertSettings(), store.alertSettings("home").first(), "falls back to the shared settings")
            assertEquals(emptyMap(), store.alertStates())
            assertEquals(emptyList(), store.entries.first())
        }

    @Test
    fun aFileThatIsNotPreferencesStartsOverFromTheDefaults() =
        runTest {
            val file = Files.createTempDirectory("dache-settings").resolve("settings.preferences_pb")
            // A length-delimited field that claims more bytes than there are.
            Files.write(file, byteArrayOf(0x0A, 0x7F, 0x01))

            assertTrue(DataStoreSettingsStore.create(file.toString()).confirmExternalLinks.first())
        }
}
