package dev.dache.app.ui

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dache.app.plugins.PluginSettingsScreen
import dev.dache.core.model.ServicePage
import dev.dache.plugin.fixtures.FixturePlugins
import dev.dache.plugin.registry.Plugin
import dev.dache.plugin.registry.PluginSource
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class PluginSettingsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val netlify = Plugin(FixturePlugins.manifests.single { it.id == "netlify" }, PluginSource.REGISTRY)
    private val pages = listOf(ServicePage("sites", "Sites"), ServicePage("dns", "DNS"))
    private val changes = mutableListOf<String>()

    private fun show(on: Boolean) {
        rule.setContent {
            TestHost {
                PluginSettingsScreen(
                    plugin = netlify,
                    pages = pages,
                    on = on,
                    hiddenPages = setOf("dns"),
                    accountCount = 2,
                    onSetOn = { changes += "on=$it" },
                    onSetPageShown = { page, shown -> changes += "$page=$shown" },
                    onOpenMenu = null,
                )
            }
        }
    }

    @Test
    fun theSwitchAndTheServicesReportTheirChanges() {
        show(on = true)
        rule.onNodeWithText("This profile has 2 accounts of it.").assertExists()
        rule.onNodeWithText("Sites").assertIsOn()
        rule.onNodeWithText("DNS").assertIsOff()

        rule.onNodeWithText("DNS").performClick()
        rule.onNodeWithText("Sites").performClick()
        rule.onNodeWithText("Use Netlify").performClick()
        assertEquals(listOf("dns=true", "sites=false", "on=false"), changes)
    }

    @Test
    fun servicesCantBeChosenWhileThePluginIsOff() {
        show(on = false)
        rule.onNodeWithText("Sites").assertIsNotEnabled()
    }
}
