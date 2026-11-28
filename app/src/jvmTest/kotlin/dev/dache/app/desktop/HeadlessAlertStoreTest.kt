package dev.dache.app.desktop

import dev.dache.app.ui.InMemoryAlertStore
import dev.dache.core.alerts.ProfileAlertState
import dev.dache.core.alerts.ProfileAlertStore
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class HeadlessAlertStoreTest {
    /** The app's store: settings only. The check must never read or write the app's copy of its state. */
    private val app: ProfileAlertStore =
        object : ProfileAlertStore by InMemoryAlertStore() {
            override suspend fun alertStates(): Map<String, ProfileAlertState> = error("the check must not read it")

            override suspend fun setAlertStates(states: Map<String, ProfileAlertState>) = error("nor write it")
        }

    private val file = Files.createTempDirectory("dache").toFile().resolve("reported-alerts")

    @Test
    fun eachProfilesStateLivesInTheChecksOwnFile() =
        runTest {
            val store = HeadlessAlertStore(app, file)
            assertEquals(emptyMap(), store.alertStates())

            val states =
                mapOf(
                    "work" to ProfileAlertState(setOf("a", "b"), Instant.parse("2026-11-15T10:00:00Z"), setOf("x/y")),
                    "home" to ProfileAlertState(),
                )
            store.setAlertStates(states)

            assertEquals(states, store.alertStates())
            assertNull(store.legacyReported())
        }

    @Test
    fun aFileFromBeforeStatesPerProfileIsTheLegacyReportedSet() =
        runTest {
            // One reported key per line, as the check wrote before profiles had states of their own.
            file.writeText("b\na\n")
            val store = HeadlessAlertStore(app, file)

            assertEquals(setOf("a", "b"), store.legacyReported())
            assertEquals(emptyMap(), store.alertStates())

            store.setAlertStates(mapOf("work" to ProfileAlertState()))
            assertNull(store.legacyReported(), "written over by the first check")
        }

    @Test
    fun aFileCutShortReadsAsNoStatesAndIsWrittenOver() =
        runTest {
            val store = HeadlessAlertStore(app, file)
            store.setAlertStates(mapOf("work" to ProfileAlertState(setOf("a"))))
            file.writeText(file.readText().dropLast(5))

            assertEquals(emptyMap(), store.alertStates())

            val states = mapOf("home" to ProfileAlertState(setOf("b")))
            store.setAlertStates(states)
            assertEquals(states, store.alertStates())
        }
}
