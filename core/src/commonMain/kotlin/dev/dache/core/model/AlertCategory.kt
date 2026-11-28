package dev.dache.core.model

/**
 * A kind of problem a provider can notify about, declared by its plugin. Resources of [kind] (and of [service],
 * for service resources, when set) alert while their status name is in [statuses]. [enabledByDefault] applies
 * until the user chooses for a profile.
 */
data class AlertCategory(
    val id: String,
    val label: String,
    val description: String?,
    val kind: ResourceKind,
    val service: String?,
    val statuses: Set<String>,
    val enabledByDefault: Boolean = true,
    val importance: AlertImportance = AlertImportance.DEFAULT,
) {
    /** Names this category across providers, as `plugin/category`; users' choices are stored under it. */
    fun key(provider: ProviderId): String = "${provider.id}/$id"
}

enum class AlertImportance { HIGH, DEFAULT, LOW }
