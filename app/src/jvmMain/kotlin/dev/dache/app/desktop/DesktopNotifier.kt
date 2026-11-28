package dev.dache.app.desktop

import dev.dache.app.alerts.NotificationAccess
import dev.dache.core.alerts.Alert

/** Shows background check alerts on the desktop, and says whether it can. */
interface DesktopNotifier : NotificationAccess {
    /** With [hideDetails] (the app lock's "hide names"), says what kind of thing broke but not which. */
    fun show(
        alerts: List<Alert>,
        hideDetails: Boolean,
    )
}

/**
 * A notification's title: the alert's own, or with [hideDetails] only its provider and category. A named profile
 * leads, so alerts of several profiles can be told apart.
 */
fun notificationTitle(
    alert: Alert,
    hideDetails: Boolean,
): String {
    val title = if (hideDetails) "${alert.provider.displayName}: ${alert.category.label}" else alert.title
    return if (alert.profile.name.isBlank()) title else "${alert.profile.name} · $title"
}
