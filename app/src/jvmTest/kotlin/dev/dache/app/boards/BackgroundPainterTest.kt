package dev.dache.app.boards

import androidx.compose.ui.graphics.asComposeImageBitmap
import org.jetbrains.skia.Bitmap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class BackgroundPainterTest {
    @Test
    fun aLargeStillBackgroundIsKeptAtAScreensWorth() {
        val bitmap = Bitmap().apply { allocN32Pixels(MAX_SIDE * 2, MAX_SIDE / 2) }
        val png = assertNotNull(bitmap.asComposeImageBitmap().encodeToPng())

        val still = assertIs<Decoded.Still>(decode(png))

        assertEquals(MAX_SIDE to MAX_SIDE / 4, still.image.width to still.image.height)
    }

    @Test
    fun somethingThatIsntAnImageDecodesToNothing() {
        assertNull(decode("not an image".encodeToByteArray()))
    }
}
