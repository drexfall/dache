package dev.dache.app.ui

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dache.app.boards.BackgroundPicker
import dev.dache.core.boards.BoardBackground
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class BackgroundPickerTest {
    @get:Rule
    val rule = createComposeRule()

    private val changes = mutableListOf<BoardBackground?>()

    private fun show(background: BoardBackground?) {
        rule.setContent {
            TestHost { BackgroundPicker(background, onChange = { changes += it }, onUpload = {}) }
        }
    }

    @Test
    fun aPresetReplacesTheImageAndKeepsTheBlur() {
        show(BoardBackground(image = "img", blur = 12, cardOpacity = 0.6f))

        rule.onNodeWithContentDescription("Uploaded background").assertIsSelected()
        rule.onNodeWithContentDescription("Sunset").performClick()

        assertEquals(
            listOf<BoardBackground?>(BoardBackground(preset = "sunset", blur = 12, cardOpacity = 0.6f)),
            changes,
        )
    }

    @Test
    fun withoutABackgroundThereIsNothingToBlur() {
        show(null)

        rule.onNodeWithContentDescription("No background").assertIsSelected()
        rule.onNodeWithText("Blur: 0").assertDoesNotExist()
        rule.onNodeWithContentDescription("Aurora").performClick()
        assertEquals(listOf<BoardBackground?>(BoardBackground(preset = "aurora")), changes)
    }
}
