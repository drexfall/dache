package dev.dache.app.sharing

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class QrCodesTest {
    /** [code] as a camera frame's brightness plane: [scale] pixels a module, on white, in a larger frame. */
    private fun frame(
        code: QrCode,
        scale: Int,
        margin: Int = 40,
    ): Triple<ByteArray, Int, Int> {
        val side = code.size * scale + margin * 2
        val width = side + 100
        val pixels = ByteArray(width * side) { WHITE }
        for (y in 0 until code.size) {
            for (x in 0 until code.size) {
                if (!code[x, y]) continue
                for (dy in 0 until scale) {
                    for (dx in 0 until scale) pixels[(margin + y * scale + dy) * width + margin + x * scale + dx] = 0
                }
            }
        }
        return Triple(pixels, width, side)
    }

    @Test
    fun aNearbyLinkReadsBack() {
        val link = "dache-nearby:192.168.29.53:47913/AAAAAAAAAAAAAAAAAAAAAA/" + "B".repeat(43)
        val (pixels, width, height) = frame(assertNotNull(qrCodeOf(link)), scale = 6)
        assertEquals(link, readQrLuminance(pixels, width, height))
    }

    @Test
    fun aDenseSetupCodeReadsBack() {
        // Close to a full code: what a profile with many boards and accounts makes.
        val setup = "DACHE1:" + Random(1).nextBytes(1800).joinToString("") { "%02x".format(it) }.take(2400)
        val (pixels, width, height) = frame(assertNotNull(qrCodeOf(setup)), scale = 3)
        assertEquals(setup, readQrLuminance(pixels, width, height))
    }

    @Test
    fun aFrameWithoutACodeReadsNothing() {
        assertNull(readQrLuminance(ByteArray(640 * 480) { WHITE }, 640, 480))
    }

    private companion object {
        const val WHITE: Byte = -1
    }
}
