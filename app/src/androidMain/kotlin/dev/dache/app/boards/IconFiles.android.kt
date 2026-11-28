package dev.dache.app.boards

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import dev.dache.app.plugins.readNBytesCompat
import java.io.ByteArrayOutputStream
import java.io.IOException

@Composable
actual fun rememberImageFilePicker(
    maxBytes: Int,
    // The system picker has its own heading.
    @Suppress("UNUSED_PARAMETER") title: String,
    onPicked: (ByteArray?) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val callback = rememberUpdatedState(onPicked)
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            val bytes =
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        // One byte over the limit is enough to know it's too large.
                        input.readNBytesCompat(maxBytes + 1).takeIf { it.size <= maxBytes }
                    }
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            callback.value(bytes)
        }
    return { launcher.launch(arrayOf("image/*")) }
}

@Composable
actual fun rememberJsonFileOpener(
    maxBytes: Int,
    onOpened: (String?) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val callback = rememberUpdatedState(onOpened)
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            val text =
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.readNBytesCompat(maxBytes + 1).takeIf { it.size <= maxBytes }?.decodeToString()
                    }
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            callback.value(text)
        }
    // Some file managers label JSON as plain text or as nothing in particular.
    return { launcher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
}

@Composable
actual fun rememberJsonFileSaver(onSaved: (Boolean) -> Unit): (fileName: String, text: String) -> Unit {
    val context = LocalContext.current
    val callback = rememberUpdatedState(onSaved)
    // The text waits here while the user picks where it goes.
    val pending = remember { arrayOfNulls<String>(1) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val text = pending[0]
            pending[0] = null
            if (uri == null || text == null) return@rememberLauncherForActivityResult
            val written =
                try {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(text.encodeToByteArray()) } != null
                } catch (_: IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            callback.value(written)
        }
    return { fileName, text ->
        pending[0] = text
        launcher.launch(fileName)
    }
}

private const val PNG_QUALITY = 100

internal actual fun ImageBitmap.encodeToPng(): ByteArray? {
    val out = ByteArrayOutputStream()
    return if (asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)) out.toByteArray() else null
}
