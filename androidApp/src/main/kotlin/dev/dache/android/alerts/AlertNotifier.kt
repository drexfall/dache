package dev.dache.android.alerts

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.dache.android.MainActivity
import dev.dache.android.R
import dev.dache.core.alerts.Alert
import dev.dache.core.model.Profile

/**
 * Posts one notification per alert on its profile's channel for its category, grouped per profile. With [show]'s
 * hideDetails (the app lock's "hide names" option), notifications say what kind of thing broke but not which,
 * since they show on the lock screen. Channels must exist first; see [NotificationCategories.sync].
 */
class AlertNotifier(
    private val context: Context,
) {
    fun show(
        alerts: List<Alert>,
        hideDetails: Boolean,
    ) {
        if (alerts.isEmpty() || !canNotify()) return
        val manager = NotificationManagerCompat.from(context)
        // Several profiles say which one an alert came from.
        val named =
            alerts.map { it.profile.id }.distinct().size > 1 ||
                alerts
                    .first()
                    .profile.name
                    .isNotBlank()
        alerts.groupBy { it.profile }.forEach { (profile, found) -> show(manager, profile, found, hideDetails, named) }
    }

    /** [found]'s notifications, grouped under a summary when there are several. */
    private fun show(
        manager: NotificationManagerCompat,
        profile: Profile,
        found: List<Alert>,
        hideDetails: Boolean,
        named: Boolean,
    ) {
        val group = "$GROUP.${profile.id}"
        val channel = { alert: Alert -> NotificationCategories.channelId(profile.id, alert.categoryKey) }
        val profileName = profile.name.ifBlank { context.getString(R.string.profile_default) }
        found.forEach { alert ->
            val notification =
                builder(channel(alert))
                    .setContentTitle(
                        if (hideDetails) "${alert.provider.displayName}: ${alert.category.label}" else alert.title,
                    ).apply {
                        if (!hideDetails) setContentText(alert.body)
                        if (named) setSubText(profileName)
                    }.setGroup(group)
                    .build()
            notify(manager, alert.key.hashCode(), notification)
        }
        if (found.size > 1) {
            val summary =
                builder(channel(found.first()))
                    .setContentTitle(
                        context.resources.getQuantityString(R.plurals.alerts_summary, found.size, found.size),
                    ).apply { if (named) setSubText(profileName) }
                    .setGroup(group)
                    .setGroupSummary(true)
                    .build()
            notify(manager, group.hashCode(), summary)
        }
    }

    private fun builder(channel: String): NotificationCompat.Builder =
        NotificationCompat
            .Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_dache)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(NotificationCompat.CATEGORY_STATUS)

    private fun openApp(): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP,
            ),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun canNotify(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    // Checked by canNotify(); lint can't see through it.
    @Suppress("MissingPermission")
    private fun notify(
        manager: NotificationManagerCompat,
        id: Int,
        notification: android.app.Notification,
    ) {
        if (canNotify()) manager.notify(id, notification)
    }

    private companion object {
        const val GROUP = "dev.dache.alerts"
    }
}
