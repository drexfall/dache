package dev.dache.app.sharing

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.WriterException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/** Low error correction: the codes are read off screens, and it leaves the most room for the setup. */
actual fun qrCodeOf(text: String): QrCode? =
    try {
        val matrix = Encoder.encode(text, ErrorCorrectionLevel.L, mapOf(EncodeHintType.MARGIN to 0)).matrix
        val size = matrix.width
        QrCode(size, BooleanArray(size * size) { matrix.get(it % size, it / size).toInt() == 1 })
    } catch (
        @Suppress("SwallowedException") e: WriterException,
    ) {
        null
    }

/**
 * The QR code in a [width] × [height] picture given as one brightness byte per pixel, row by row, as a camera's
 * first plane carries it; null when there's none, or it can't be read yet.
 */
fun readQrLuminance(
    luminance: ByteArray,
    width: Int,
    height: Int,
): String? =
    try {
        val source = PlanarYUVLuminanceSource(luminance, width, height, 0, 0, width, height, false)
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)).text
    } catch (
        @Suppress("SwallowedException") e: ReaderException,
    ) {
        null
    }
