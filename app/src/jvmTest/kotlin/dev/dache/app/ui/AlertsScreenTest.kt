package dev.dache.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dache.app.alerts.AlertChannels
import dev.dache.app.alerts.AlertsScreen
import dev.dache.app.alerts.BackgroundChecksCard
import dev.dache.app.alerts.NotificationAccess
import dev.dache.app.alerts.ProviderAlerts
import dev.dache.core.alerts.AlertSettings
import dev.dache.core.model.AlertCategory
import dev.dache.core.model.Profile
import dev.dache.core.model.ProviderId
import dev.dache.core.model.ResourceKind
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class AlertsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val deployFailed =
        AlertCategory(
            "deployFailed",
            "Deploy failed",
            "The latest deploy failed.",
            ResourceKind.SITE,
            null,
            setOf("FAILED"),
        )
    private val off =
        AlertCategory(
            "siteOff",
            "Site off",
            null,
            ResourceKind.SITE,
            null,
            setOf("CANCELLED"),
            enabledByDefault = false,
        )
    private val access =
        object : NotificationAccess {
            override fun isGranted() = true

            override suspend fun request() = true

            override fun openSettings() = Unit
        }
    private val opened = mutableListOf<String>()
    private val channels =
        object : AlertChannels {
            override fun isBlocked(
                profileId: String,
                categoryKey: String,
            ) = categoryKey == "netlify/deployFailed"

            override fun openSettings(
                profileId: String,
                categoryKey: String,
            ) {
                opened += "$profileId:$categoryKey"
            }
        }

    private fun show(initial: AlertSettings): () -> AlertSettings {
        var settings by mutableStateOf(initial)
        rule.setContent {
            TestHost {
                AlertsScreen(
                    profile = Profile("work", "Work"),
                    settings = settings,
                    providers = listOf(ProviderAlerts(ProviderId.NETLIFY, listOf(deployFailed, off))),
                    channels = channels,
                    onChange = { settings = it },
                    isRefreshing = false,
                    onRefresh = {},
                    onOpenMenu = null,
                )
            }
        }
        return { settings }
    }

    @Test
    fun categoriesComeFromThePluginWithTheirDefaults() {
        val settings = show(AlertSettings(enabled = true))

        rule.onNodeWithText("Profile: Work").assertExists()
        rule.onNodeWithText("Netlify").assertExists()
        rule.onNodeWithText("Deploy failed").assertIsOn()
        rule.onNodeWithText("Site off").assertIsOff().performClick()

        assertEquals(mapOf("netlify/siteOff" to true), settings().overrides)
    }

    @Test
    fun aKindSwitchedOffBeforeCategoriesStaysOff() {
        show(AlertSettings.fromKinds(enabled = true, intervalMinutes = 15, deploys = false))

        rule.onNodeWithText("Deploy failed").assertIsOff()
    }

    @Test
    fun aCategoryTheSystemBlocksLinksToItsSettings() {
        show(AlertSettings(enabled = true))

        rule.onNodeWithText("Blocked in system settings").assertExists()
        rule.onNodeWithText("System settings for Deploy failed").performClick()

        assertEquals(listOf("work:netlify/deployFailed"), opened)
    }

    @Test
    fun withChecksOffTheChoicesWaitForThem() {
        show(AlertSettings())

        rule.onNodeWithText("Background checks are off", substring = true).assertExists()
        rule.onNodeWithText("Blocked in system settings").assertDoesNotExist()
    }

    @Test
    fun theChecksCardNamesOtherProfilesAndOpensTheChoices() {
        var settings by mutableStateOf(AlertSettings())
        var chose = 0
        rule.setContent {
            TestHost {
                BackgroundChecksCard(
                    settings,
                    access,
                    onChange = { settings = it },
                    otherProfiles = listOf("Default"),
                    onChooseAlerts = { chose++ },
                )
            }
        }

        rule.onNodeWithText("Also on for: Default").assertExists()
        rule.onNodeWithText("Background checks").performClick()
        rule.waitForIdle()
        assertEquals(true, settings.enabled)

        rule.onNodeWithText("Choose what notifies").performClick()
        assertEquals(1, chose)
    }
}
