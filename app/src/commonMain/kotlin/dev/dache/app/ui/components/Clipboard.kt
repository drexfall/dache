package dev.dache.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import kotlinx.coroutines.launch

/**
 * [text] as plain text for the system clipboard. A [sensitive] clip is marked so, where the platform can, so the
 * system doesn't preview it or offer it to the keyboard's clipboard history.
 */
expect fun plainTextClip(
    text: String,
    sensitive: Boolean = false,
): ClipEntry

/** Puts text on the system clipboard. */
fun interface TextCopier {
    fun copy(text: String)
}

@Composable
fun rememberTextCopier(sensitive: Boolean = false): TextCopier {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    return remember(clipboard, scope, sensitive) {
        TextCopier { text -> scope.launch { clipboard.setClipEntry(plainTextClip(text, sensitive)) } }
    }
}
