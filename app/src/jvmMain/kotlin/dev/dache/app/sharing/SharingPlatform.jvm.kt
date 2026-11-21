// Every failure here is reported to the caller as null or false, which is all it can act on.
@file:Suppress("SwallowedException")

package dev.dache.app.sharing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.WriterException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.IOException
import javax.imageio.ImageIO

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
    val callback = rememberUpdatedState(onOpened)
    return remember {
        {
            chooseFile("Open a Dache setup", FileDialog.LOAD, filter = { it.endsWith(".json") })?.let { file ->
                val text =
                    try {
                        file.takeIf { it.length() <= ProfileConfigCodec.MAX_SETUP_BYTES }?.readText()
                    } catch (e: IOException) {
                        null
                    }
                callback.value(text)
            }
        }
    }
}

@Composable
actual fun rememberSetupFileSaver(onSaved: (Boolean) -> Unit): (fileName: String, text: String) -> Unit {
    val callback = rememberUpdatedState(onSaved)
    return remember {
        { fileName, text ->
            chooseFile("Save the setup", FileDialog.SAVE, suggested = fileName)?.let { file ->
                val written =
                    try {
                        file.writeText(text)
                        true
                    } catch (e: IOException) {
                        false
                    }
                callback.value(written)
            }
        }
    }
}

/** A desktop has no scanner: the user picks a screenshot or photo of the code instead. */
@Composable
actual fun rememberQrScanner(onScanned: (String?) -> Unit): () -> Unit {
    val callback = rememberUpdatedState(onScanned)
    return remember {
        {
            chooseFile("Open a picture of a QR code", FileDialog.LOAD, filter = { name ->
                name.substringAfterLast('.').lowercase() in setOf("png", "jpg", "jpeg", "gif", "bmp")
            })?.let { callback.value(readQrCode(it)) }
        }
    }
}

@Suppress("TooGenericExceptionCaught", "SwallowedException")
private fun readQrCode(file: File): String? =
    try {
        val image = ImageIO.read(file)
        val pixels = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(image.width, image.height, pixels)))
        QRCodeReader().decode(bitmap, mapOf(DecodeHintType.TRY_HARDER to true)).text
    } catch (e: Exception) {
        null
    }

private fun chooseFile(
    title: String,
    mode: Int,
    suggested: String? = null,
    filter: (String) -> Boolean = { true },
): File? {
    val dialog = FileDialog(null as Frame?, title, mode)
    dialog.setFilenameFilter { _, name -> filter(name) }
    suggested?.let { dialog.file = it }
    dialog.isVisible = true
    val name = dialog.file ?: return null
    return File(dialog.directory, name)
}
