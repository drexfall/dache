package dev.dache.app.boards

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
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

// Reads the size first, then decodes every n-th pixel, so a phone photo never needs its full size in memory.
@Suppress("TooGenericExceptionCaught", "SwallowedException")
internal actual fun decodeImage(
    bytes: ByteArray,
    maxSide: Int,
): ImageBitmap? =
    try {
        val options = sampledOptions(bytes, maxSide)
        options?.let { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }?.asImageBitmap()
    } catch (e: Exception) {
        null
    }

/** Options that decode [bytes] at the coarsest sample still [maxSide] wide; null if it isn't an image or too big. */
private fun sampledOptions(
    bytes: ByteArray,
    maxSide: Int,
): BitmapFactory.Options? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val (width, height) = bounds.outWidth to bounds.outHeight
    if (width <= 0 || height <= 0) return null
    var sample = 1
    while (maxOf(width, height) / (sample * 2) >= maxSide) sample *= 2
    val decodedPixels = (width.toLong() / sample) * (height.toLong() / sample)
    return BitmapFactory.Options().apply { inSampleSize = sample }.takeIf { decodedPixels <= MAX_DECODED_PIXELS }
}
