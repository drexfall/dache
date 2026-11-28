package dev.dache.app.desktop

import dev.dache.core.alerts.Alert

/**
 * Linux notifications through `notify-send`, which every freedesktop.org notification server understands.
 * [CommandRunner.System] gives up on a call that hangs, such as when no notification server answers.
 */
class NotifySendNotifier(
    private val runner: CommandRunner = CommandRunner.System,
) : DesktopNotifier {
    override fun isGranted(): Boolean = runner.run(listOf("notify-send", "--version")).first == 0

    override suspend fun request(): Boolean = isGranted()

    // There is no per-app switch to send people to; without notify-send the card says so.
    override fun openSettings() = Unit

    override fun show(
        alerts: List<Alert>,
        hideDetails: Boolean,
    ) {
        alerts.forEach { alert ->
            val title = notificationTitle(alert, hideDetails)
            val body = if (hideDetails) "" else alert.body
            // "--" ends the options, so a title that starts with "-" is shown rather than parsed as one.
            runner.run(listOf("notify-send", "--app-name=dache", "--icon=dialog-warning", "--", title, body))
        }
    }
}
