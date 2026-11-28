package dev.dache.app.ui.components

import android.content.ClipData
import android.os.PersistableBundle
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.toClipEntry

actual fun plainTextClip(
    text: String,
    sensitive: Boolean,
): ClipEntry =
    ClipData
        .newPlainText("", text)
        .apply {
            // ClipDescription.EXTRA_IS_SENSITIVE, which Android 13 added; older versions ignore it.
            if (sensitive) description.extras = PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
        }.toClipEntry()

private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
