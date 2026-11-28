package dev.dache.app.boards

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Decodes with the platform. From Android 9 an animated GIF or WebP plays as an [AnimatedImageDrawable], which
 * decodes its frames on its own thread; before that, and for still images, the first frame is shown.
 */
@Composable
actual fun rememberBackgroundPainter(bytes: ByteArray): Painter? {
    val painter by produceState<Painter?>(null, bytes) { value = withContext(Dispatchers.Default) { decode(bytes) } }
    DisposableEffect(painter) {
        val animated = painter as? AnimatedPainter
        animated?.start()
        onDispose { animated?.stop() }
    }
    return painter
}

@Suppress("TooGenericExceptionCaught", "SwallowedException")
private fun decode(bytes: ByteArray): Painter? =
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val drawable =
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                    // A background never needs more than a large screen's worth of pixels.
                    val scale = MAX_SIDE.toFloat() / maxOf(info.size.width, info.size.height)
                    if (scale < 1f) {
                        decoder.setTargetSize(
                            (info.size.width * scale).roundToInt().coerceAtLeast(1),
                            (info.size.height * scale).roundToInt().coerceAtLeast(1),
                        )
                    }
                }
            when (drawable) {
                is AnimatedImageDrawable -> AnimatedPainter(drawable)
                // Already decoded at the size asked for above; decoding again would be at full size.
                is BitmapDrawable -> BitmapPainter(drawable.bitmap.asImageBitmap())
                else -> stillOf(bytes)
            }
        } else {
            stillOf(bytes)
        }
    } catch (e: Exception) {
        null
    }

/** The first frame, decoded no larger than a background needs. */
private fun stillOf(bytes: ByteArray): Painter? = decodeImage(bytes, MAX_SIDE)?.let(::BitmapPainter)

/** Draws [drawable] and redraws whenever it says its frame changed. */
private class AnimatedPainter(
    private val drawable: AnimatedImageDrawable,
) : Painter() {
    private var tick by mutableIntStateOf(0)
    private val handler = Handler(Looper.getMainLooper())

    // Held here: a drawable keeps only a weak reference to its callback, so without this one it could be
    // collected and the animation would stop redrawing.
    private val callback =
        object : Drawable.Callback {
            override fun invalidateDrawable(who: Drawable) {
                tick++
            }

            override fun scheduleDrawable(
                who: Drawable,
                what: Runnable,
                `when`: Long,
            ) {
                handler.postAtTime(what, `when`)
            }

            override fun unscheduleDrawable(
                who: Drawable,
                what: Runnable,
            ) {
                handler.removeCallbacks(what)
            }
        }

    init {
        drawable.callback = callback
    }

    fun start() = drawable.start()

    fun stop() = drawable.stop()

    override val intrinsicSize: Size
        get() = Size(drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())

    override fun DrawScope.onDraw() {
        // Read so a new frame redraws.
        tick
        drawIntoCanvas { canvas ->
            drawable.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
            drawable.draw(canvas.nativeCanvas)
        }
    }
}

private const val MAX_SIDE = 2560
