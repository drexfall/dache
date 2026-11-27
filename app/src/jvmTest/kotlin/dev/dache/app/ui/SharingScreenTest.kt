package dev.dache.app.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.dache.app.sharing.ImportResult
import dev.dache.app.sharing.ImportTarget
import dev.dache.app.sharing.MergeMode
import dev.dache.app.sharing.ReceivedSetup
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

            override fun importReceived(target: ImportTarget) {
                calls += "into:$target"
            }

            override fun cancelReceived() {
                calls += "cancel"
            }

            override fun dismissResult() {
                calls += "dismiss"
            }
        }

    private fun show(
        qrText: String?,
        result: ImportResult? = null,
        received: ReceivedSetup? = null,
    ) {
        rule.setContent {
            TestHost {
                SharingScreen(
                    qrText,
                    message = null,
                    result = result,
                    actions = actions,
                    onOpenMenu = null,
                    received = received,
                )
            }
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

        rule.onNodeWithText("Imported into “Work”").assertExists()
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

    private val received = ReceivedSetup("Work", "Work 2", listOf(Profile("p1", ""), Profile("p2", "Work")))

    @Test
    fun aReceivedSetupGoesToANewProfileNamedAsOnTheOtherDevice() {
        show("DACHE1:abc", received = received)
        rule.onNodeWithText("Received “Work”").assertExists()
        rule.onNodeWithText("New profile “Work 2”").assertExists()
        rule.onNodeWithText("Combine").assertDoesNotExist()

        // The page has its own Import button for pasted text; the dialog's is the last.
        rule.onAllNodesWithText("Import").onLast().performClick()
        assertEquals(listOf("into:NewProfile"), calls)
    }

    @Test
    fun aReceivedSetupCanBeCombinedIntoAProfileHere() {
        show("DACHE1:abc", received = received)
        rule.onNodeWithText("Default").performClick()

        // The page has its own Import button for pasted text; the dialog's is the last.
        rule.onAllNodesWithText("Import").onLast().performClick()
        assertEquals(listOf("into:${ImportTarget.Existing("p1", MergeMode.COMBINE)}"), calls)
    }

    @Test
    fun replacingAProfileSaysSoOnTheButton() {
        show("DACHE1:abc", received = received)
        rule.onNodeWithText("Work").performClick()
        rule.onNodeWithText("Replace").performClick()

        // The mode's title and the button now both read Replace; the button is the last.
        rule.onAllNodesWithText("Replace").onLast().performClick()
        assertEquals(listOf("into:${ImportTarget.Existing("p2", MergeMode.REPLACE)}"), calls)
    }

    @Test
    fun cancellingDropsTheReceivedSetup() {
        show("DACHE1:abc", received = received)
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("cancel"), calls)
    }
}
