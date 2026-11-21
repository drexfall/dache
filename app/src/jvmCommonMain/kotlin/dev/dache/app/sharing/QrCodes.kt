package dev.dache.app.sharing

import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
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
