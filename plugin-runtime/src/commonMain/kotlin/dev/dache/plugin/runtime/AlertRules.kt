package dev.dache.plugin.runtime

import dev.dache.core.model.AlertCategory
import dev.dache.core.model.AlertImportance
import dev.dache.core.model.CertificateStatus
import dev.dache.core.model.DeployStatus
import dev.dache.core.model.MonitorStatus
import dev.dache.core.model.ResourceKind
import dev.dache.core.model.ServerStatus
import dev.dache.core.model.ServiceStatus
import dev.dache.plugin.api.AlertImportanceSpec
import dev.dache.plugin.api.AlertSpec
import dev.dache.plugin.api.ManifestJson
import dev.dache.plugin.api.PluginManifest
import dev.dache.plugin.runtime.mapping.ManifestKind

/**
 * The resource kinds an alert can watch, with the status names it may name. A site alerts on its latest deploy,
 * a CI run per workflow on its latest run, a domain on any of its certificates.
 */
internal enum class AlertKind(
    val manifestKind: ManifestKind,
    val resourceKind: ResourceKind,
    val statuses: Set<String>,
) {
    SITE(ManifestKind.SITE, ResourceKind.SITE, DeployStatus.entries.names()),
    CI_RUN(ManifestKind.CI_RUN, ResourceKind.CI_RUN, DeployStatus.entries.names()),
    MONITOR(ManifestKind.MONITOR, ResourceKind.MONITOR, MonitorStatus.entries.names()),
    SERVER(ManifestKind.SERVER, ResourceKind.SERVER, ServerStatus.entries.names()),
    SERVICE(ManifestKind.SERVICE, ResourceKind.SERVICE, ServiceStatus.entries.names()),
    DOMAIN(ManifestKind.DOMAIN, ResourceKind.DOMAIN, CertificateStatus.entries.names()),
    ;

    companion object {
        fun named(kind: String): AlertKind? = entries.firstOrNull { it.manifestKind.kindName == kind }
    }
}

private fun List<Enum<*>>.names(): Set<String> = map { it.name }.toSet()

/** Checks a manifest's alerts: ids, labels, that each watches a kind the plugin lists, and real statuses. */
internal object AlertRules {
    const val MAX_ALERTS = 20
    private val idPattern = Regex("[a-z][A-Za-z0-9]{0,39}")

    fun check(manifest: PluginManifest): List<ManifestProblem> =
        buildList {
            if (manifest.alerts.isEmpty()) return@buildList
            if (manifest.manifestVersion < ManifestJson.ALERTS_VERSION) {
                add(ManifestProblem("alerts", "needs manifestVersion ${ManifestJson.ALERTS_VERSION}"))
            }
            if (manifest.alerts.size > MAX_ALERTS) add(ManifestProblem("alerts", "at most $MAX_ALERTS alerts"))
            manifest.alerts.groupBy { it.id }.filterValues { it.size > 1 }.keys.forEach {
                add(ManifestProblem("alerts", "alert id \"$it\" is used twice"))
            }
            manifest.alerts.forEachIndexed { index, alert -> addAll(alert(manifest, "alerts[$index]", alert)) }
        }

    private fun alert(
        manifest: PluginManifest,
        path: String,
        alert: AlertSpec,
    ): List<ManifestProblem> {
        val problems = mutableListOf<ManifestProblem>()
        if (!idPattern.matches(alert.id)) problems += ManifestProblem("$path.id", "must match ${idPattern.pattern}")
        if (alert.label.isBlank()) problems += ManifestProblem("$path.label", "must not be blank")
        val kind = AlertKind.named(alert.kind)
        if (kind == null) {
            val supported = AlertKind.entries.joinToString { it.manifestKind.kindName }
            return problems + ManifestProblem("$path.kind", "can't alert on \"${alert.kind}\"; supported: $supported")
        }
        if (manifest.resources.none { it.kind == alert.kind }) {
            problems += ManifestProblem("$path.kind", "the plugin lists no ${alert.kind} resources")
        }
        val services = manifest.resources.mapNotNull { it.service?.id }
        when {
            alert.service != null && kind != AlertKind.SERVICE ->
                problems += ManifestProblem("$path.service", "only service alerts name a service")
            alert.service != null && alert.service !in services ->
                problems += ManifestProblem("$path.service", "no service \"${alert.service}\" in resources")
        }
        if (alert.statuses.isEmpty()) problems += ManifestProblem("$path.statuses", "name at least one status")
        alert.statuses.filterNot { it in kind.statuses }.forEach {
            problems +=
                ManifestProblem(
                    "$path.statuses",
                    "\"$it\" isn't a ${alert.kind} status; one of ${kind.statuses.sorted()}",
                )
        }
        return problems
    }

    /** [manifest]'s alerts as the app's categories; the manifest must have passed [check]. */
    fun categories(manifest: PluginManifest): List<AlertCategory> =
        manifest.alerts.mapNotNull { alert ->
            val kind = AlertKind.named(alert.kind) ?: return@mapNotNull null
            AlertCategory(
                id = alert.id,
                label = alert.label,
                description = alert.description,
                kind = kind.resourceKind,
                service = alert.service,
                statuses = alert.statuses.toSet(),
                enabledByDefault = alert.default,
                importance =
                    when (alert.importance) {
                        AlertImportanceSpec.HIGH -> AlertImportance.HIGH
                        AlertImportanceSpec.DEFAULT -> AlertImportance.DEFAULT
                        AlertImportanceSpec.LOW -> AlertImportance.LOW
                    },
            )
        }
}
