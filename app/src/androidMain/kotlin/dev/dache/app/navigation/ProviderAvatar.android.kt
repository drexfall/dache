package dev.dache.app.navigation

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize

// Compose has no SVG decoder on Android. Favicons are picked raster-first and manifest icons must be raster, so
// this only leaves a letter for a site whose sole icon is an SVG.
internal actual fun decodeSvg(
    bytes: ByteArray,
    density: Density,
): Painter? = null

internal actual fun rasterSize(bytes: ByteArray): IntSize? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    return IntSize(bounds.outWidth, bounds.outHeight).takeIf { it.width > 0 && it.height > 0 }
}
