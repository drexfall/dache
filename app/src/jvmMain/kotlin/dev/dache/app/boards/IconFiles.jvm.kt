package dev.dache.app.boards

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.IOException

private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp", "ico", "svg", "bmp")

@Composable
actual fun rememberImageFilePicker(
    maxBytes: Int,
    title: String,
    onPicked: (ByteArray?) -> Unit,
): () -> Unit {
    val callback = rememberUpdatedState(onPicked)
    return remember(maxBytes, title) {
        {
            val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
            dialog.setFilenameFilter { _, name -> name.substringAfterLast('.').lowercase() in IMAGE_EXTENSIONS }
            dialog.isVisible = true
            val name = dialog.file
            if (name != null) {
                val file = File(dialog.directory, name)
                val bytes =
                    try {
                        file.takeIf { it.length() <= maxBytes }?.readBytes()
                    } catch (_: IOException) {
                        null
                    }
                callback.value(bytes)
            }
        }
    }
}

@Composable
actual fun rememberJsonFileOpener(
    maxBytes: Int,
    onOpened: (String?) -> Unit,
): () -> Unit {
    val callback = rememberUpdatedState(onOpened)
    return remember(maxBytes) {
        {
            val dialog = FileDialog(null as Frame?, "Import a board", FileDialog.LOAD)
            dialog.setFilenameFilter { _, name -> name.endsWith(".json", ignoreCase = true) }
            dialog.isVisible = true
            val name = dialog.file
            if (name != null) {
                val text =
                    try {
                        File(dialog.directory, name).takeIf { it.length() <= maxBytes }?.readText()
                    } catch (_: IOException) {
                        null
                    }
                callback.value(text)
            }
        }
    }
}

@Composable
actual fun rememberJsonFileSaver(onSaved: (Boolean) -> Unit): (fileName: String, text: String) -> Unit {
    val callback = rememberUpdatedState(onSaved)
    return remember {
        { fileName, text ->
            val dialog = FileDialog(null as Frame?, "Save the board", FileDialog.SAVE)
            dialog.file = fileName
            dialog.isVisible = true
            val name = dialog.file
            if (name != null) {
                // Some platforms' dialogs drop the extension the suggestion had.
                val file = File(dialog.directory, if (name.contains('.')) name else "$name.json")
                val written =
                    try {
                        file.writeText(text)
                        true
                    } catch (_: IOException) {
                        false
                    }
                callback.value(written)
            }
        }
    }
}

internal actual fun ImageBitmap.encodeToPng(): ByteArray? =
    Image.makeFromBitmap(asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes

// Skia reads the size from the header without decoding, then decodes at full size: it has no reduced decode for
// every format, and the desktop has the memory for anything under the pixel limit.
@Suppress("TooGenericExceptionCaught", "SwallowedException")
internal actual fun decodeImage(
    bytes: ByteArray,
    maxSide: Int,
): ImageBitmap? =
    try {
        val codec = Codec.makeFromData(Data.makeFromBytes(bytes))
        if (codec.width.toLong() * codec.height > MAX_DECODED_PIXELS) {
            null
        } else {
            Image.makeFromEncoded(bytes).toComposeImageBitmap()
        }
    } catch (e: Exception) {
        null
    }
