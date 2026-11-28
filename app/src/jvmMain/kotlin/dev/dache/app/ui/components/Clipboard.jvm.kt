package dev.dache.app.ui.components

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import java.awt.datatransfer.StringSelection

// Wrapping an AWT transferable is the desktop's only way to build a ClipEntry.
@OptIn(ExperimentalComposeUiApi::class)
actual fun plainTextClip(
    text: String,
    // Desktop clipboards have no such flag.
    @Suppress("UNUSED_PARAMETER") sensitive: Boolean,
): ClipEntry = ClipEntry(StringSelection(text))
