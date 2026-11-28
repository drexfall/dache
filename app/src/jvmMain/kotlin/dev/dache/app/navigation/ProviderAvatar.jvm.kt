package dev.dache.app.navigation

import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import org.jetbrains.compose.resources.decodeToSvgPainter
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data

internal actual fun decodeSvg(
    bytes: ByteArray,
    density: Density,
): Painter? = bytes.decodeToSvgPainter(density)

// Skia's codec reads the header only; for an ICO, that of the entry it would decode.
@Suppress("TooGenericExceptionCaught", "SwallowedException")
internal actual fun rasterSize(bytes: ByteArray): IntSize? =
    try {
        Codec.makeFromData(Data.makeFromBytes(bytes)).use { IntSize(it.width, it.height) }
    } catch (e: Exception) {
        null
    }
