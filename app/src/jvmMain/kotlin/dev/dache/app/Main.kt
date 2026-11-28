package dev.dache.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.dache.app.alerts.BackgroundChecksPlatform
import dev.dache.app.desktop.DesktopNotifier
import dev.dache.app.desktop.DesktopPlatform
import dev.dache.app.desktop.HeadlessAlertStore
import dev.dache.app.navigation.BackRequests
import dev.dache.app.resources.Res
import dev.dache.app.resources.alerts_timer_failed
import dev.dache.app.resources.app_name
import dev.dache.core.account.DataStoreAccountStore
import dev.dache.core.boards.FileBackgroundStore
import dev.dache.core.boards.FileBoardStore
import dev.dache.core.dashboard.FileHistoryStore
import dev.dache.core.dashboard.FileSnapshotStore
import dev.dache.core.icons.FileIconStore
import dev.dache.core.settings.DataStoreSettingsStore
import dev.dache.plugin.registry.DataStorePluginStore
import dev.dache.plugin.runtime.RequestLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.jetbrains.compose.resources.stringResource
import java.awt.Dimension
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.system.exitProcess

/** `--check` runs one background check without a window, for the system's scheduler; otherwise the app starts. */
fun main(args: Array<String>) {
    val headless = "--check" in args
    val platform = DesktopPlatform.current()
    val dataDir = platform.dataDir
    makePrivateDir(dataDir)
    val container =
        AppContainer(
            vault = platform.vault,
            stores = stores(dataDir, headless),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            // Off unless a developer opts in; requests are redacted either way.
            requestLogger = if (System.getenv("DACHE_LOG_HTTP") == "1") RequestLogger.Console else RequestLogger.None,
        )
    if (headless) exitProcess(runCheck(container, platform.notifier))
    val timerProblem = MutableStateFlow<String?>(null)
    // Keep the system's schedule in step with the setting, and its launcher pointing at this copy of dache.
    container.scope.launch(Dispatchers.IO) {
        container.alertSchedule.collect { timerProblem.value = platform.scheduler.apply(it) }
    }
    val backgroundChecks =
        BackgroundChecksPlatform(platform.notifier) {
            val problem by timerProblem.collectAsState()
            TimerNote(problem, platform)
        }
    val backRequests = BackRequests()
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = stringResource(Res.string.app_name),
            state = rememberWindowState(width = 1320.dp, height = 860.dp),
            // Desktop convention: F5 or Ctrl/Cmd+R refreshes.
            onPreviewKeyEvent = { event ->
                val refresh =
                    event.type == KeyEventType.KeyDown &&
                        (event.key == Key.F5 || (event.key == Key.R && (event.isCtrlPressed || event.isMetaPressed)))
                if (refresh) container.refreshInBackground()
                refresh
            },
            // Esc or Alt+Left goes back a page. After the content had its turn, so an open dialog takes Esc first.
            onKeyEvent = { event ->
                val back =
                    event.type == KeyEventType.KeyDown &&
                        (event.key == Key.Escape || (event.key == Key.DirectionLeft && event.isAltPressed))
                if (back) backRequests.request()
                back
            },
        ) {
            window.minimumSize = Dimension(MIN_WIDTH, MIN_HEIGHT)
            DacheApp(container, backgroundChecks = backgroundChecks, backRequests = backRequests)
        }
    }
}

/**
 * Creates [dir], open to its owner only on POSIX systems: tokens live in the keyring there, but account names,
 * snapshots and settings are no one else's business either. On Windows the user profile's own ACLs apply.
 */
private fun makePrivateDir(dir: File) {
    dir.mkdirs()
    try {
        Files.setPosixFilePermissions(dir.toPath(), PosixFilePermissions.fromString("rwx------"))
    } catch (_: UnsupportedOperationException) {
        // Not a POSIX file system.
    } catch (_: IOException) {
        // A folder someone else owns, say; the app works without it, as it did before.
    }
}

/** Everything the desktop app persists, under [dataDir]. A headless check keeps its alert state in its own file. */
private fun stores(
    dataDir: File,
    headless: Boolean,
): AppStores {
    val settings = DataStoreSettingsStore.create(File(dataDir, "settings.preferences_pb").absolutePath)
    val accounts = DataStoreAccountStore.create(File(dataDir, "accounts.preferences_pb").absolutePath)
    return AppStores(
        accounts = accounts,
        profiles = accounts,
        settings = settings,
        alerts = if (headless) HeadlessAlertStore(settings, File(dataDir, "reported-alerts")) else settings,
        writeLog = settings,
        plugins = DataStorePluginStore.create(File(dataDir, "plugins.preferences_pb").absolutePath),
        snapshots = FileSnapshotStore(FileSystem.SYSTEM, File(dataDir, "snapshots").toOkioPath()),
        history = FileHistoryStore(FileSystem.SYSTEM, File(dataDir, "history").toOkioPath()),
        icons = FileIconStore(FileSystem.SYSTEM, File(dataDir, "icons").toOkioPath()),
        boards = FileBoardStore(FileSystem.SYSTEM, File(dataDir, "boards").toOkioPath()),
        backgrounds = FileBackgroundStore(FileSystem.SYSTEM, File(dataDir, "backgrounds").toOkioPath()),
    )
}

private const val MIN_WIDTH = 400
private const val MIN_HEIGHT = 600

/** One check: notifies about anything new and returns the exit code. Does nothing when checks were turned off. */
private fun runCheck(
    container: AppContainer,
    notifier: DesktopNotifier,
): Int =
    runBlocking {
        // Checks are scheduled while any profile has them on; each profile's own setting is checked in the run.
        if (!container.alertSchedule.first().enabled) return@runBlocking 0
        val alerts = container.backgroundCheck.run()
        val hideDetails =
            container.settingsStore.appLock
                .first()
                .widgetDetailsHidden
        notifier.show(alerts, hideDetails)
        0
    }

@Composable
private fun TimerNote(
    problem: String?,
    platform: DesktopPlatform,
) {
    Text(
        problem?.let { stringResource(Res.string.alerts_timer_failed, it) }
            ?: stringResource(platform.scheduleNote, platform.scheduler.name),
        style = MaterialTheme.typography.bodySmall,
        color = if (problem == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
    )
}
