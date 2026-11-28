package dev.dache.android

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import dev.dache.android.alerts.BackgroundChecks
import dev.dache.android.alerts.NotificationCategories
import dev.dache.android.widget.DacheWidgets
import dev.dache.app.AppContainer
import dev.dache.app.AppStores
import dev.dache.core.account.DataStoreAccountStore
import dev.dache.core.boards.FileBackgroundStore
import dev.dache.core.boards.FileBoardStore
import dev.dache.core.dashboard.FileHistoryStore
import dev.dache.core.dashboard.FileSnapshotStore
import dev.dache.core.icons.FileIconStore
import dev.dache.core.security.TinkTokenVault
import dev.dache.core.settings.DataStoreSettingsStore
import dev.dache.plugin.registry.DataStorePluginStore
import dev.dache.plugin.runtime.RequestLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File

class DacheApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val container: AppContainer by lazy {
        val settings = DataStoreSettingsStore.create(File(filesDir, "settings.preferences_pb").absolutePath)
        val accounts = DataStoreAccountStore.create(File(filesDir, "accounts.preferences_pb").absolutePath)
        AppContainer(
            vault = TinkTokenVault(this),
            stores =
                AppStores(
                    accounts = accounts,
                    profiles = accounts,
                    settings = settings,
                    alerts = settings,
                    writeLog = settings,
                    plugins = DataStorePluginStore.create(File(filesDir, "plugins.preferences_pb").absolutePath),
                    snapshots = FileSnapshotStore(FileSystem.SYSTEM, File(filesDir, "snapshots").toOkioPath()),
                    history = FileHistoryStore(FileSystem.SYSTEM, File(filesDir, "history").toOkioPath()),
                    icons = FileIconStore(FileSystem.SYSTEM, File(filesDir, "icons").toOkioPath()),
                    boards = FileBoardStore(FileSystem.SYSTEM, File(filesDir, "boards").toOkioPath()),
                    backgrounds = FileBackgroundStore(FileSystem.SYSTEM, File(filesDir, "backgrounds").toOkioPath()),
                ),
            scope = appScope,
            // Request logging is debug-only; release builds never log requests.
            requestLogger = if (isDebuggable()) RequestLogger.Console else RequestLogger.None,
        )
    }

    /**
     * Creates and deletes notification channels so they match what each profile alerts on, with the categories its
     * own plugins declare.
     */
    suspend fun syncNotificationCategories() {
        val repository = container.accountRepository
        val profiles = repository.profiles.first().all
        val settings = container.alertSettings(profiles.map { it.id }).first()
        val providers =
            profiles.filter { settings[it.id]?.enabled == true }.associate {
                it.id to
                    container.plugins.providersFor(it.id)
            }
        NotificationCategories(this).sync(
            profiles = profiles,
            accounts = repository.accounts.first(),
            settings = settings,
            categories = { profileId, provider -> providers[profileId]?.get(provider)?.alertCategories.orEmpty() },
        )
    }

    private fun isDebuggable() = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    override fun onCreate() {
        super.onCreate()
        // Process-wide start and stop: rotation and one activity replacing another don't count as leaving.
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) = container.appLock.onForeground()

                override fun onStop(owner: LifecycleOwner) = container.appLock.onBackground()
            },
        )
        // Keep Android's notification categories in step with each profile's alerts, accounts and plugins.
        appScope.launch {
            combine(
                container.alertStore.alertSettings,
                container.alertSchedule,
                container.accountRepository.profiles,
                container.accountRepository.accounts,
                container.accountRepository.catalog.providers,
            ) { _, _, _, _, _ -> }.collect { syncNotificationCategories() }
        }
        // Keep WorkManager's schedule in step with the background check settings.
        appScope.launch {
            container.alertSchedule.collect { BackgroundChecks.schedule(this@DacheApplication, it) }
        }
        // Push fresh data to home-screen widgets whenever the dashboard changes.
        appScope.launch {
            container.dashboardRepository.state
                .map { it.lastUpdated to it.accounts }
                .distinctUntilChanged()
                .drop(1)
                .collect { DacheWidgets.updateAll(this@DacheApplication) }
        }
        // Redraw widgets when they start or stop hiding names, not only on the next refresh.
        appScope.launch {
            container.settingsStore.appLock
                .map { it.widgetDetailsHidden }
                .distinctUntilChanged()
                .drop(1)
                .collect { DacheWidgets.updateAll(this@DacheApplication) }
        }
    }
}
