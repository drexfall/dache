// Every failure here is reported to the caller as null or false, which is all it can act on.
@file:Suppress("SwallowedException")

package dev.dache.app.sharing

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import java.io.ByteArrayOutputStream
import java.io.IOException

actual fun qrCodeOf(text: String): QrCode? =
    try {
        val matrix = Encoder.encode(text, ErrorCorrectionLevel.L, mapOf(EncodeHintType.MARGIN to 0)).matrix
        val size = matrix.width
        QrCode(size, BooleanArray(size * size) { matrix.get(it % size, it / size).toInt() == 1 })
    } catch (e: WriterException) {
        null
    }

@Composable
actual fun rememberSetupFileOpener(onOpened: (String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val callback = rememberUpdatedState(onOpened)
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { callback.value(context.readText(it)) }
        }
    return { launcher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
}

@Composable
actual fun rememberSetupFileSaver(onSaved: (Boolean) -> Unit): (fileName: String, text: String) -> Unit {
    val context = LocalContext.current
    val callback = rememberUpdatedState(onSaved)
    // The text waits here while the user picks where it goes.
    val pending = remember { arrayOfNulls<String>(1) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val text = pending[0]
            pending[0] = null
            if (uri != null && text != null) callback.value(context.writeText(uri, text))
        }
    return { fileName, text ->
        pending[0] = text
        launcher.launch(fileName)
    }
}

/** Google's code scanner: it opens its own camera screen, so the app never asks for the camera. */
@Composable
actual fun rememberQrScanner(onScanned: (String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val callback = rememberUpdatedState(onScanned)
    return remember(context) {
        {
            val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
            GmsBarcodeScanning
                .getClient(context, options)
                .startScan()
                .addOnSuccessListener { callback.value(it.rawValue) }
                .addOnFailureListener { callback.value(null) }
        }
    }
}

private fun Context.readText(uri: Uri): String? =
    try {
        contentResolver.openInputStream(uri)?.use { stream ->
            // Read in chunks and give up past the limit (readNBytes needs Android 13).
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(READ_BUFFER)
            var read = stream.read(buffer)
            while (read >= 0 && out.size() <= ProfileConfigCodec.MAX_SETUP_BYTES) {
                out.write(buffer, 0, read)
                read = stream.read(buffer)
            }
            out.takeIf { it.size() <= ProfileConfigCodec.MAX_SETUP_BYTES }?.toByteArray()?.decodeToString()
        }
    } catch (e: IOException) {
        null
    }

private fun Context.writeText(
    uri: Uri,
    text: String,
): Boolean =
    try {
        contentResolver.openOutputStream(uri)?.use { it.write(text.encodeToByteArray()) } != null
    } catch (e: IOException) {
        false
    }

private const val READ_BUFFER = 8 * 1024
