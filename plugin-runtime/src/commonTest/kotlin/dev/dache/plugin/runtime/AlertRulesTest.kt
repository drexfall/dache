package dev.dache.plugin.runtime

import dev.dache.core.model.AlertCategory
import dev.dache.core.model.AlertImportance
import dev.dache.core.model.ResourceKind
import dev.dache.plugin.api.AlertImportanceSpec
import dev.dache.plugin.api.AlertSpec
import dev.dache.plugin.api.ManifestJson
import dev.dache.plugin.api.PluginManifest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AlertRulesTest {
    private val deployFailed =
        AlertSpec(
            id = "deployFailed",
            label = "Deploy failed",
            description = "The latest deploy failed.",
            kind = "site",
            statuses = listOf("FAILED"),
            importance = AlertImportanceSpec.HIGH,
        )
    private val valid =
        TestManifests.sites.copy(
            manifestVersion = ManifestJson.ALERTS_VERSION,
            alerts = listOf(deployFailed),
        )

    private fun problems(manifest: PluginManifest) = ManifestValidator.validate(manifest).map { it.toString() }

    private fun assertProblem(
        expected: String,
        vararg alerts: AlertSpec,
    ) {
        val actual = problems(valid.copy(alerts = alerts.toList()))
        assertTrue(actual.any { expected in it }, "expected \"$expected\" in $actual")
    }

    @Test
    fun aValidAlertBecomesACategory() {
        assertEquals(emptyList(), problems(valid))
        assertEquals(
            listOf(
                AlertCategory(
                    "deployFailed",
                    "Deploy failed",
                    "The latest deploy failed.",
                    ResourceKind.SITE,
                    null,
                    setOf("FAILED"),
                    enabledByDefault = true,
                    importance = AlertImportance.HIGH,
                ),
            ),
            AlertRules.categories(valid),
        )
    }

    @Test
    fun alertsNeedManifestVersionTwo() {
        assertTrue(problems(valid.copy(manifestVersion = 1)).any { "needs manifestVersion 2" in it })
        assertEquals(emptyList(), problems(TestManifests.sites), "version 1 without alerts still loads")
    }

    @Test
    fun eachAlertWatchesAKindThePluginListsByARealStatus() {
        assertProblem("can't alert on \"dnsRecord\"", deployFailed.copy(kind = "dnsRecord"))
        assertProblem(
            "the plugin lists no monitor resources",
            deployFailed.copy(kind = "monitor", statuses = listOf("DOWN")),
        )
        assertProblem("\"DOWN\" isn't a site status", deployFailed.copy(statuses = listOf("DOWN")))
        assertProblem("name at least one status", deployFailed.copy(statuses = emptyList()))
        assertProblem("only service alerts name a service", deployFailed.copy(service = "bucket"))
    }

    @Test
    fun idsAreStableNamesUsedOnce() {
        assertProblem("must match", deployFailed.copy(id = "Deploy failed"))
        assertProblem("alert id \"deployFailed\" is used twice", deployFailed, deployFailed.copy(label = "Again"))
        assertProblem("alerts[0].label: must not be blank", deployFailed.copy(label = " "))
    }
}
