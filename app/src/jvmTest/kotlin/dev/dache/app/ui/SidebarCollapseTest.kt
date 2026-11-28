package dev.dache.app.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import dev.dache.app.DacheApp
import dev.dache.core.model.ConnectedAccount
import dev.dache.core.model.ProviderId
import org.junit.Rule
import org.junit.Test

class SidebarCollapseTest {
    @get:Rule
    val rule = createComposeRule()

    private fun count(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun hasDescription(text: String) =
        rule.onAllNodesWithContentDescription(text).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theSidebarCollapsesToARailOfIconsAndExpandsAgain() {
        val container = testContainer(listOf(ConnectedAccount("acc-1", ProviderId.NETLIFY, "acme")))
        rule.setContent { TestHost { DacheApp(container) } }
        // The home board's name shows in the sidebar and as the page title.
        rule.waitUntil(TIMEOUT) { count("Overview") == 2 }

        rule.onNodeWithContentDescription("Collapse sidebar").performClick()
        // The rail names its icons to screen readers instead of showing text.
        rule.waitUntil(TIMEOUT) { count("Overview") == 1 && hasDescription("Expand sidebar") }
        rule.onNodeWithContentDescription("Netlify · acme", substring = true).performClick()
        rule.waitUntil(TIMEOUT) { hasDescription("Account settings") }

        rule.onNodeWithContentDescription("Expand sidebar").performClick()
        rule.waitUntil(TIMEOUT) { count("Overview") == 1 && hasDescription("Collapse sidebar") && count("acme") >= 1 }
    }

    private companion object {
        const val TIMEOUT = 15_000L
    }
}
