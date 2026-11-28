package dev.dache.core.alerts

import dev.dache.core.fakes.InMemoryProfileAlertStore
import dev.dache.core.model.Profile
import dev.dache.core.model.Profiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class AlertScheduleTest {
    @Test
    fun thePlatformWakesAsOftenAsTheMostFrequentProfileWithChecksOn() {
        val settings =
            listOf(
                AlertSettings(enabled = true, intervalMinutes = 60),
                AlertSettings(enabled = true, intervalMinutes = 30),
                AlertSettings(enabled = false, intervalMinutes = 15),
            )

        assertEquals(AlertSchedule(true, 30), AlertSchedule.of(settings))
        assertEquals(AlertSchedule.OFF, AlertSchedule.of(listOf(AlertSettings())))
    }

    @Test
    fun theScheduleFollowsProfilesMadeAndDeleted() =
        runTest {
            val work = Profile("work", "Work")
            val profiles = MutableStateFlow(Profiles(listOf(Profile.DEFAULT), Profile.DEFAULT_ID))
            val store = InMemoryProfileAlertStore(mapOf(work.id to AlertSettings(enabled = true, intervalMinutes = 60)))
            val schedule = store.schedule(profiles)

            assertEquals(AlertSchedule.OFF, schedule.first(), "work's settings don't count until it's a profile")
            profiles.value = Profiles(listOf(Profile.DEFAULT, work), work.id)
            assertEquals(AlertSchedule(true, 60), schedule.first())
        }
}
