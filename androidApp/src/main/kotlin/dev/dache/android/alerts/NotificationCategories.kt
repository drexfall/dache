package dev.dache.android.alerts

import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import dev.dache.android.R
import dev.dache.app.alerts.AlertChannels
import dev.dache.core.alerts.AlertSettings
import dev.dache.core.model.AlertCategory
import dev.dache.core.model.AlertImportance
import dev.dache.core.model.ConnectedAccount
import dev.dache.core.model.Profile
import dev.dache.core.model.ProviderId

/**
 * Mirrors each profile's alert categories as Android notification categories: a channel group per profile with
 * checks on, and a channel per provider and category it alerts on, so the system settings can silence, block or
 * change the sound of each. A category switched off in dache has no channel; Android remembers a deleted channel's
 * settings and restores them if it comes back.
 */
class NotificationCategories(
    private val context: Context,
) : AlertChannels {
    private val manager: NotificationManager get() = context.getSystemService(NotificationManager::class.java)

    /** Creates, renames and deletes channels and groups so they match [settings]. */
    fun sync(
        profiles: List<Profile>,
        accounts: List<ConnectedAccount>,
        settings: Map<String, AlertSettings>,
        categories: (profileId: String, provider: ProviderId) -> List<AlertCategory>,
    ) {
        val manager = manager
        val groups = mutableListOf<NotificationChannelGroup>()
        val channels = mutableListOf<NotificationChannel>()
        profiles.forEach { profile ->
            val config = settings[profile.id]?.takeIf { it.enabled } ?: return@forEach
            groups += NotificationChannelGroup(groupId(profile.id), profileName(profile))
            accounts
                .filter { it.profileId == profile.id }
                .map { it.providerId }
                .distinct()
                .forEach { provider ->
                    categories(profile.id, provider).filter { config.allows(it, provider) }.forEach { category ->
                        channels += channel(profile.id, provider, category)
                    }
                }
        }
        manager.createNotificationChannelGroups(groups)
        manager.createNotificationChannels(channels)
        val keepChannels = channels.map { it.id }.toSet()
        manager.notificationChannels
            .filter { (it.id.startsWith(CHANNEL_PREFIX) && it.id !in keepChannels) || it.id == LEGACY_CHANNEL }
            .forEach { manager.deleteNotificationChannel(it.id) }
        val keepGroups = groups.map { it.id }.toSet()
        manager.notificationChannelGroups
            .filter { it.id.startsWith(GROUP_PREFIX) && it.id !in keepGroups }
            .forEach { manager.deleteNotificationChannelGroup(it.id) }
    }

    override fun isBlocked(
        profileId: String,
        categoryKey: String,
    ): Boolean {
        val manager = manager
        val groupBlocked =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                manager.getNotificationChannelGroup(groupId(profileId))?.isBlocked == true
        val channel = manager.getNotificationChannel(channelId(profileId, categoryKey))
        return !manager.areNotificationsEnabled() ||
            groupBlocked ||
            channel?.importance == NotificationManager.IMPORTANCE_NONE
    }

    override fun openSettings(
        profileId: String,
        categoryKey: String,
    ) {
        val channel = channelId(profileId, categoryKey)
        val intent =
            if (manager.getNotificationChannel(channel) != null) {
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, channel)
            } else {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            }
        context.startActivity(
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun channel(
        profileId: String,
        provider: ProviderId,
        category: AlertCategory,
    ): NotificationChannel =
        NotificationChannel(
            channelId(profileId, category.key(provider)),
            "${provider.displayName}: ${category.label}",
            when (category.importance) {
                AlertImportance.HIGH -> NotificationManager.IMPORTANCE_HIGH
                AlertImportance.DEFAULT -> NotificationManager.IMPORTANCE_DEFAULT
                AlertImportance.LOW -> NotificationManager.IMPORTANCE_LOW
            },
        ).apply {
            group = groupId(profileId)
            category.description?.let { description = it }
        }

    private fun profileName(profile: Profile): String =
        profile.name.ifBlank { context.getString(R.string.profile_default) }

    companion object {
        private const val CHANNEL_PREFIX = "alert:"
        private const val GROUP_PREFIX = "profile:"

        /** The single channel builds before profiles posted to. */
        private const val LEGACY_CHANNEL = "alerts"

        fun channelId(
            profileId: String,
            categoryKey: String,
        ): String = "$CHANNEL_PREFIX$profileId:$categoryKey"

        fun groupId(profileId: String): String = "$GROUP_PREFIX$profileId"
    }
}
