package dev.dache.app.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.dache.app.sharing.ImportResult
import dev.dache.app.sharing.SharedAccount
import dev.dache.app.sharing.SharingActions
import dev.dache.app.sharing.SharingScreen
import dev.dache.core.model.Profile
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class SharingScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val calls = mutableListOf<String>()
    private val acme = SharedAccount("netlify", "acme")

    private val actions =
        object : SharingActions {
            override fun saveFile() {
                calls += "save"
            }

            override fun copyText() {
                calls += "copy"
            }

            override fun scan() {
                calls += "scan"
            }

            override fun openFile() {
                calls += "open"
            }

            override fun importText(text: String) {
                calls += "import:$text"
            }

            override fun connect(account: SharedAccount) {
                calls += "connect:${account.displayName}"
            }

            override fun openPlugins() {
                calls += "plugins"
            }

            override fun dismissResult() {
                calls += "dismiss"
            }
        }

    private fun show(
        qrText: String?,
        result: ImportResult? = null,
    ) {
        rule.setContent {
            TestHost { SharingScreen(qrText, message = null, result = result, actions = actions, onOpenMenu = null) }
        }
    }

    @Test
    fun aSmallSetupShowsAsAQrCodeAndALargeOneSaysWhy() {
        show("DACHE1:abc")
        rule.onNodeWithContentDescription("QR code of this profile’s setup").assertExists()

        rule.onNodeWithText("Copy as text").performClick()
        rule.onNodeWithText("Save to a file").performClick()
        assertEquals(listOf("copy", "save"), calls)
    }

    @Test
    fun aSetupTooLargeForACodeSaysSo() {
        show("DACHE1:" + "x".repeat(5000))
        rule.onNodeWithText("Too large for a QR code. Save it to a file or send it to a nearby device.").assertExists()
    }

    @Test
    fun pastedTextIsImportedAndTheResultOffersToFinish() {
        show(
            "DACHE1:abc",
            ImportResult(Profile("p2", "Work"), needsToken = listOf(acme), pluginsToInstall = listOf("coolify")),
        )

        rule.onNodeWithText("Imported as “Work”").assertExists()
        rule.onNodeWithText("Connect netlify · acme").performClick()
        rule.onNodeWithText("Open Plugins").performClick()
        assertEquals(listOf("connect:acme", "plugins"), calls)
    }

    @Test
    fun pastedTextGoesToImport() {
        show("DACHE1:abc")
        rule.onNodeWithText("Or paste a shared setup").performTextInput("DACHE1:xyz")
        rule.onNodeWithText("Import").performClick()
        assertEquals(listOf("import:DACHE1:xyz"), calls)
    }
}
