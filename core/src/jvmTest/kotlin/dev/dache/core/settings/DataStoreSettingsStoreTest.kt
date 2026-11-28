package dev.dache.core.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import dev.dache.core.alerts.AlertSettings
import dev.dache.core.security.IntegritySignal
import dev.dache.core.security.IntegrityWarningSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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
    fun eachProfileKeepsItsOwnAlertSettingsStartingFromTheSharedOnes() =
        runTest {
            val file = Files.createTempDirectory("dache-settings").resolve("settings.preferences_pb").toString()
            val dataStore = PreferenceDataStoreFactory.createWithPath(produceFile = { file.toPath() })
            // Written the way the app stored alerts before they were per profile.
            dataStore.edit {
                it[booleanPreferencesKey("alerts")] = true
                it[intPreferencesKey("alert_interval_minutes")] = 60
            }
            val store = DataStoreSettingsStore(dataStore)
            val shared = AlertSettings(enabled = true, intervalMinutes = 60)

            assertEquals(shared, store.alertSettings("work").first())
            assertEquals(shared, store.alertSettings("home").first())

            store.setAlertSettings("work", AlertSettings(enabled = false, ci = false))
            assertEquals(AlertSettings(enabled = false, ci = false), store.alertSettings("work").first())
            assertEquals(shared, store.alertSettings("home").first(), "another profile keeps what it had")

            store.keepProfiles(setOf("home"))
            assertEquals(shared, store.alertSettings("work").first(), "a deleted profile's own settings are gone")
        }
}
