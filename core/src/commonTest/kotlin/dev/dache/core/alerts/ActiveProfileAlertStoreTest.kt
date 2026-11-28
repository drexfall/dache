package dev.dache.core.alerts

import dev.dache.core.fakes.InMemoryProfileAlertStore
import dev.dache.core.model.Profile
import dev.dache.core.model.Profiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ActiveProfileAlertStoreTest {
    private val work = Profile("work", "Work")
    private val home = Profile("home", "Home")
    private val profiles = MutableStateFlow(Profiles(listOf(work, home), work.id))
    private val perProfile = InMemoryProfileAlertStore()
    private val settings get() = perProfile.settings

    @Test
    fun readsAndWritesTheActiveProfilesSettings() =
        runTest {
            val store = ActiveProfileAlertStore(perProfile, profiles)

            store.setAlertSettings(AlertSettings(enabled = true))
            assertEquals(mapOf("work" to AlertSettings(enabled = true)), settings.value)
            assertEquals(AlertSettings(enabled = true), store.alertSettings.first())
        }

    @Test
    fun switchingProfilesSwitchesTheSettings() =
        runTest {
            val store = ActiveProfileAlertStore(perProfile, profiles)
            store.setAlertSettings(AlertSettings(enabled = true))

            profiles.value = profiles.value.copy(activeId = home.id)
            assertEquals(AlertSettings(), store.alertSettings.first())

            store.setAlertSettings(AlertSettings(intervalMinutes = 60))
            assertEquals(AlertSettings(enabled = true), settings.value["work"], "work keeps its own")
        }
}
