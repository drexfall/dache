package dev.dache.app.desktop

import dev.dache.core.alerts.AlertSchedule
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/** Runs a command and returns its exit code with whatever it printed. */
fun interface CommandRunner {
    fun run(command: List<String>): Pair<Int, String>

    companion object {
        val System = system(TIMEOUT_SECONDS)

        /**
         * Output goes to a file rather than a pipe, so a command that never exits, or leaves a child holding its
         * output open, can't block past [timeoutSeconds]. A command that runs out of time is killed and fails.
         */
        internal fun system(timeoutSeconds: Long) =
            CommandRunner { command ->
                try {
                    val output = Files.createTempFile("dache-command", ".log").toFile()
                    try {
                        runWithin(command, output, timeoutSeconds)
                    } finally {
                        output.delete()
                    }
                } catch (e: IOException) {
                    -1 to (e.message ?: "could not run ${command.first()}")
                }
            }

        private fun runWithin(
            command: List<String>,
            output: File,
            timeoutSeconds: Long,
        ): Pair<Int, String> {
            val process = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output).start()
            process.outputStream.close()
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly().waitFor()
                return -1 to "${command.first()} did not finish within $timeoutSeconds seconds"
            }
            return process.exitValue() to output.readText()
        }

        private const val TIMEOUT_SECONDS = 30L
    }
}

/**
 * Background checks on Linux: a systemd user timer that runs `dache --check` every [AlertSchedule.intervalMinutes].
 * [apply] writes and enables the units while checks are on, and disables and deletes them when they're off.
 * [launcher] is the command that starts dache, from [currentLauncher]. The service has no network ordering:
 * `network-online.target` isn't reachable from a user unit, so a check that runs before the network is up simply
 * fails that account and the next run, [AlertSchedule.intervalMinutes] later, reports what it finds.
 */
class SystemdTimer(
    private val unitDir: File = File(System.getProperty("user.home"), ".config/systemd/user"),
    private val launcher: List<String>,
    private val runner: CommandRunner = CommandRunner.System,
) : BackgroundScheduler {
    private val service = File(unitDir, "$NAME.service")
    private val timer = File(unitDir, "$NAME.timer")

    /** Null when the system agrees, else what went wrong, to show under the setting. */
    override fun apply(schedule: AlertSchedule): String? =
        if (schedule.enabled) install(schedule.intervalMinutes) else uninstall()

    private fun install(minutes: Int): String? {
        val unit =
            try {
                serviceUnit()
            } catch (e: IllegalArgumentException) {
                return e.message
            }
        unitDir.mkdirs()
        service.writeText(unit)
        timer.writeText(timerUnit(minutes))
        return systemctl("daemon-reload") ?: systemctl("enable", "--now", "$NAME.timer")
            ?: systemctl("restart", "$NAME.timer")
    }

    private fun uninstall(): String? {
        if (!timer.exists() && !service.exists()) return null
        // The timer may already be gone from systemd's view; deleting the files is what matters.
        systemctl("disable", "--now", "$NAME.timer")
        timer.delete()
        service.delete()
        return systemctl("daemon-reload")
    }

    private fun systemctl(vararg args: String): String? {
        val (code, output) = runner.run(listOf("systemctl", "--user") + args)
        return if (code == 0) null else output.trim().ifEmpty { "systemctl ${args.first()} failed ($code)" }
    }

    fun serviceUnit(): String =
        """
        |[Unit]
        |Description=Dache background check
        |
        |[Service]
        |Type=oneshot
        |TimeoutStartSec=10min
        |ExecStart=${launcher.joinToString(" ") { quote(it) }} --check
        |
        """.trimMargin()

    fun timerUnit(minutes: Int): String =
        """
        |[Unit]
        |Description=Run Dache's background check every $minutes minutes
        |
        |[Timer]
        |OnBootSec=2min
        |OnUnitActiveSec=${minutes}min
        |Persistent=true
        |
        |[Install]
        |WantedBy=timers.target
        |
        """.trimMargin()

    override val name: String = "$NAME.timer"

    companion object {
        const val NAME = "dache-check"

        /**
         * systemd's quoting: wrap in double quotes, escape backslashes, quotes, `%` specifiers and `$` variables.
         * A control character, such as a newline, would end or garble the line, so it is refused.
         */
        fun quote(arg: String): String {
            require(arg.none { it.isISOControl() }) { "dache's path has a control character systemd can't run" }
            val escaped =
                arg
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("%", "%%")
                    .replace("$", "$$")
            return "\"$escaped\""
        }

        /**
         * How to start this dache again: the AppImage, the packaged launcher, or the running JVM with its class path.
         */
        fun currentLauncher(env: (String) -> String? = System::getenv): List<String> =
            env("APPIMAGE")?.let { listOf(it) }
                ?: System.getProperty("jpackage.app-path")?.let { listOf(it) }
                ?: listOf(
                    ProcessHandle
                        .current()
                        .info()
                        .command()
                        .orElse("java"),
                    "-cp",
                    System.getProperty("java.class.path"),
                    "dev.dache.app.MainKt",
                )
    }
}
