package dev.dache.android.alerts

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.dache.android.DacheApplication
import dev.dache.core.alerts.AlertSchedule
import dev.dache.core.alerts.AlertSettings
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/** One background check: refresh each profile that is due, then notify about anything new on its channels. */
class BackgroundCheckWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as DacheApplication).container
        // Scheduled while any profile has checks on; each profile's own setting is checked in the run.
        if (!container.alertSchedule.first().enabled) return Result.success()
        val alerts = container.backgroundCheck.run()
        // A plugin installed or a category switched on since the app last ran needs its channel first.
        (applicationContext as DacheApplication).syncNotificationCategories()
        val hideDetails =
            container.settingsStore.appLock
                .first()
                .widgetDetailsHidden
        AlertNotifier(applicationContext).show(alerts, hideDetails)
        return Result.success()
    }
}

object BackgroundChecks {
    private const val WORK_NAME = "dache-background-check"

    /**
     * Runs checks every [AlertSchedule.intervalMinutes], the most frequent profile's interval, while there is a
     * network, or stops them when no profile has them on. Each run checks only the profiles that are due.
     */
    fun schedule(
        context: Context,
        schedule: AlertSchedule,
    ) {
        val work = WorkManager.getInstance(context)
        if (!schedule.enabled) {
            work.cancelUniqueWork(WORK_NAME)
            return
        }
        val interval = schedule.intervalMinutes.coerceAtLeast(AlertSettings.MIN_INTERVAL_MINUTES).toLong()
        val request =
            PeriodicWorkRequestBuilder<BackgroundCheckWorker>(interval, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
        work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
