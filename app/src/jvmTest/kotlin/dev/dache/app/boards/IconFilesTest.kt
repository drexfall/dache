package dev.dache.app.boards

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import dev.dache.core.model.IconFormat
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.skia.Bitmap
import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IconFilesTest {
    @Test
    fun aLargeImageIsScaledDownToAnIcon() {
        // Noise doesn't compress, so the PNG is far over the icon size limit before scaling.
        val photo = noise(1200, 600)
        val bytes = assertNotNull(photo.encodeToPng())
        assertTrue(bytes.size > IconFormat.MAX_BYTES)

        val icon = assertNotNull(iconFromUpload(bytes))

        assertEquals(IconFormat.PNG, icon.format)
        val scaled = icon.bytes.decodeToImageBitmap()
        assertEquals(128 to 64, scaled.width to scaled.height, "fits 128 on its longest side, aspect kept")
    }

    @Test
    fun aSmallImageKeepsItsSize() {
        val icon = assertNotNull(iconFromUpload(assertNotNull(noise(32, 32).encodeToPng())))
        assertEquals(32, icon.bytes.decodeToImageBitmap().width)
    }

    @Test
    fun anSvgIsKeptAsItIs() {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1 1"/>""".encodeToByteArray()
        assertEquals(IconFormat.SVG, iconFromUpload(svg)?.format)
    }

    @Test
    fun somethingThatIsntAnImageIsRefused() {
        assertNull(iconFromUpload("not an image".encodeToByteArray()))
        assertNull(iconFromUpload(ByteArray(0)))
    }

    @Test
    fun anImageThatWouldDecodeTooLargeIsRefusedBeforeDecoding() {
        // A few dozen bytes whose header claims 100,000 pixels square: 40 GB once decoded.
        assertNull(iconFromUpload(pngHeader(100_000, 100_000)))
    }

    /** A PNG with only its header and end: enough for a decoder to read the size it claims. */
    private fun pngHeader(
        width: Int,
        height: Int,
    ): ByteArray {
        fun chunk(
            type: String,
            data: ByteArray,
        ): ByteArray {
            val body = type.encodeToByteArray() + data
            val crc = CRC32().apply { update(body) }.value.toInt()
            return ByteBuffer.allocate(4).putInt(data.size).array() + body + ByteBuffer.allocate(4).putInt(crc).array()
        }
        val header =
            ByteBuffer
                .allocate(13)
                .putInt(width)
                .putInt(height)
                .put(byteArrayOf(8, 6, 0, 0, 0))
                .array()
        val signature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
        return signature + chunk("IHDR", header) + chunk("IEND", ByteArray(0))
    }

    /** Random opaque pixels, which PNG can't compress. */
    private fun noise(
        width: Int,
        height: Int,
    ): ImageBitmap {
        val bitmap = Bitmap()
        bitmap.allocN32Pixels(width, height)
        val pixels = Random(1).nextBytes(width * height * 4)
        for (i in 3 until pixels.size step 4) pixels[i] = 0xFF.toByte()
        bitmap.installPixels(pixels)
        return bitmap.asComposeImageBitmap()
    }
}
