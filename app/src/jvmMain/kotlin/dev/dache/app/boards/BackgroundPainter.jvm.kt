package dev.dache.app.boards

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data

/**
 * Decodes with Skia. An animation is decoded a frame at a time as it plays, each frame on top of the one before,
 * so only one frame is held however long it runs.
 */
@Composable
actual fun rememberBackgroundPainter(bytes: ByteArray): Painter? {
    val codec by produceState<Codec?>(null, bytes) { value = withContext(Dispatchers.Default) { codecOf(bytes) } }
    val current = codec ?: return null
    var frame by remember(current) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(current) {
        val canvas = Bitmap().apply { allocPixels(current.imageInfo) }
        val count = current.frameCount.coerceAtLeast(1)
        var index = 0
        do {
            val prior = if (index == 0) -1 else index - 1
            val decoded = withContext(Dispatchers.Default) { decodeFrame(current, canvas, index, prior) }
            frame = decoded ?: frame
            if (count > 1) {
                delay(
                    current
                        .getFrameInfo(index)
                        .duration
                        .toLong()
                        .coerceAtLeast(MIN_FRAME_MILLIS),
                )
            }
            index = (index + 1) % count
            // A still image, or a frame that won't decode, stops here.
        } while (count > 1 && decoded != null)
    }
    return frame?.let { remember(it) { BitmapPainter(it) } }
}

@Suppress("TooGenericExceptionCaught", "SwallowedException")
private fun codecOf(bytes: ByteArray): Codec? =
    try {
        Codec.makeFromData(Data.makeFromBytes(bytes))
    } catch (e: Exception) {
        null
    }

/** Frame [index] drawn over [canvas], which holds frame [prior]; a copy, since [canvas] is drawn over next. */
@Suppress("TooGenericExceptionCaught", "SwallowedException")
private fun decodeFrame(
    codec: Codec,
    canvas: Bitmap,
    index: Int,
    prior: Int,
): ImageBitmap? =
    try {
        codec.readPixels(canvas, index, prior)
        canvas.makeClone().asComposeImageBitmap()
    } catch (e: Exception) {
        null
    }

/** Browsers draw frames shorter than this at this length; so do we, so a 0 ms GIF doesn't spin. */
private const val MIN_FRAME_MILLIS = 20L
