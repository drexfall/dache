package dev.dache.app.desktop

import dev.dache.core.alerts.AlertSchedule
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SystemdTimerTest {
    private val dir = Files.createTempDirectory("dache-units").toFile()
    private val commands = mutableListOf<List<String>>()
    private var failWith: String? = null
    private val runner =
        CommandRunner { command ->
            commands += command
            failWith?.let { 1 to it } ?: (0 to "")
        }
    private val timer = SystemdTimer(dir, listOf("/opt/Dache 1.0/dache.AppImage"), runner)
    private val isWindows = System.getProperty("os.name").startsWith("Windows")

    @Test
    fun turningChecksOnWritesAndEnablesTheTimer() {
        assertNull(timer.apply(AlertSchedule(enabled = true, intervalMinutes = 30)))

        val service = dir.resolve("dache-check.service").readText()
        assertTrue("ExecStart=\"/opt/Dache 1.0/dache.AppImage\" --check" in service, service)
        assertTrue("TimeoutStartSec=10min" in service, service)
        assertTrue("OnUnitActiveSec=30min" in dir.resolve("dache-check.timer").readText())
        assertTrue(listOf("systemctl", "--user", "enable", "--now", "dache-check.timer") in commands)
    }

    @Test
    fun turningChecksOffRemovesTheUnits() {
        timer.apply(AlertSchedule(enabled = true))
        commands.clear()

        assertNull(timer.apply(AlertSchedule(enabled = false)))

        assertFalse(dir.resolve("dache-check.timer").exists())
        assertFalse(dir.resolve("dache-check.service").exists())
        assertEquals(listOf("systemctl", "--user", "disable", "--now", "dache-check.timer"), commands.first())
    }

    @Test
    fun offWithNothingInstalledTouchesNothing() {
        assertNull(timer.apply(AlertSchedule(enabled = false)))
        assertTrue(commands.isEmpty())
    }

    @Test
    fun aSystemctlFailureIsReported() {
        failWith = "Failed to connect to bus"

        assertEquals("Failed to connect to bus", timer.apply(AlertSchedule(enabled = true)))
    }

    @Test
    fun quotingEscapesSpecifiersAndQuotes() {
        assertEquals("\"a \\\"b\\\" 100%% \$\$HOME\"", SystemdTimer.quote("a \"b\" 100% \$HOME"))
    }

    @Test
    fun aPathWithANewlineIsRefusedBeforeAnythingIsWritten() {
        val broken = SystemdTimer(dir, listOf("/opt/Dache\nExecStartPre=/bin/evil"), runner)

        assertNotNull(broken.apply(AlertSchedule(enabled = true)))
        assertFalse(dir.resolve("dache-check.service").exists())
        assertTrue(commands.isEmpty())
    }

    @Test
    fun aCommandThatOutlivesItsTimeoutIsKilledAndFails() {
        if (isWindows) return
        val started = System.nanoTime()

        val (code, output) = CommandRunner.system(timeoutSeconds = 1).run(listOf("sleep", "30"))

        assertEquals(-1, code, output)
        assertTrue(System.nanoTime() - started < 20_000_000_000L, "returned before sleep finished")
    }

    @Test
    fun aCommandsExitCodeAndOutputAreReturned() {
        if (isWindows) return

        assertEquals(3 to "hi\n", CommandRunner.system(timeoutSeconds = 10).run(listOf("sh", "-c", "echo hi; exit 3")))
    }

    @Test
    fun anAppImageLaunchesItself() {
        assertEquals(
            listOf("/x/Dache.AppImage"),
            SystemdTimer.currentLauncher {
                if (it ==
                    "APPIMAGE"
                ) {
                    "/x/Dache.AppImage"
                } else {
                    null
                }
            },
        )
    }
}
