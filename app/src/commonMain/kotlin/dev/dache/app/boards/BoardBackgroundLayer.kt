package dev.dache.app.boards

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import dev.dache.app.resources.Res
import dev.dache.app.resources.background_preset_aurora
import dev.dache.app.resources.background_preset_nebula
import dev.dache.app.resources.background_preset_ocean
import dev.dache.app.resources.background_preset_sunset
import dev.dache.core.boards.BoardBackground
import org.jetbrains.compose.resources.StringResource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** How opaque widget cards are; a board with a background lowers it so the background shows through. */
val LocalCardOpacity = compositionLocalOf { 1f }

/** Reads uploaded background images by id. */
fun interface BackgroundImages {
    suspend fun load(id: String): ByteArray?
}

val LocalBackgroundImages = staticCompositionLocalOf { BackgroundImages { null } }

/**
 * [bytes] as a painter: a still image, or an animation that plays for as long as it's shown. Null while it's
 * decoding, or when it isn't an image this platform reads.
 */
@Composable
expect fun rememberBackgroundPainter(bytes: ByteArray): Painter?

/** One of the app's animated backgrounds: soft blobs of [blobs] drifting over [base]. */
class BackgroundPreset(
    val id: String,
    val label: StringResource,
    val base: Color,
    val blobs: List<Color>,
)

/** The presets, in the order the editor offers them. */
val BackgroundPresets =
    listOf(
        BackgroundPreset(
            "aurora",
            Res.string.background_preset_aurora,
            Color(0xFF0B1D26),
            listOf(Color(0xFF2DD4BF), Color(0xFF8B5CF6), Color(0xFF22C55E)),
        ),
        BackgroundPreset(
            "sunset",
            Res.string.background_preset_sunset,
            Color(0xFF2A0F1E),
            listOf(Color(0xFFF97316), Color(0xFFEC4899), Color(0xFFFACC15)),
        ),
        BackgroundPreset(
            "ocean",
            Res.string.background_preset_ocean,
            Color(0xFF06142E),
            listOf(Color(0xFF0EA5E9), Color(0xFF14B8A6), Color(0xFF6366F1)),
        ),
        BackgroundPreset(
            "nebula",
            Res.string.background_preset_nebula,
            Color(0xFF120A26),
            listOf(Color(0xFFA855F7), Color(0xFF3B82F6), Color(0xFFF472B6)),
        ),
    )

/**
 * [background] filling the space behind a board: its uploaded image, cropped to fill, or its preset, softened by
 * its blur. Nothing for a background with neither, or an image that's gone.
 */
@Composable
fun BoardBackgroundLayer(
    background: BoardBackground,
    modifier: Modifier = Modifier,
) {
    val blurred = modifier.fillMaxSize().then(if (background.blur > 0) Modifier.blur(background.blur.dp) else Modifier)
    val image = background.image
    val preset = BackgroundPresets.firstOrNull { it.id == background.preset }
    when {
        image != null -> {
            val images = LocalBackgroundImages.current
            val bytes by produceState<ByteArray?>(null, image) { value = images.load(image) }
            val painter = bytes?.let { rememberBackgroundPainter(it) } ?: return
            Image(painter, contentDescription = null, contentScale = ContentScale.Crop, modifier = blurred)
        }
        preset != null -> PresetBackground(preset, blurred)
    }
}

/**
 * [content] in front of [background], with widget cards as see-through as it asks; [content] gets the colour to
 * give its page, transparent over a background so it shows.
 */
@Composable
fun BoardBackdrop(
    background: BoardBackground?,
    content: @Composable (containerColor: Color) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        background?.let { BoardBackgroundLayer(it) }
        CompositionLocalProvider(LocalCardOpacity provides (background?.cardOpacity ?: 1f)) {
            content(if (background != null) Color.Transparent else MaterialTheme.colorScheme.background)
        }
    }
}

/** [preset]'s blobs, each circling its own way once a cycle. */
@Composable
fun PresetBackground(
    preset: BackgroundPreset,
    modifier: Modifier = Modifier,
) {
    val cycle by rememberInfiniteTransition().animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(CYCLE_MILLIS, easing = LinearEasing)),
    )
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(preset.base)
            preset.blobs.forEachIndexed { index, color ->
                val angle = (cycle + index.toFloat() / preset.blobs.size) * 2 * PI.toFloat()
                // Each blob takes a different path: one loop, then two, then three, per cycle.
                val center =
                    Offset(
                        size.width * (MIDDLE + ORBIT * cos(angle * (index + 1))),
                        size.height * (MIDDLE + ORBIT * sin(angle)),
                    )
                val radius = size.maxDimension * BLOB_SIZE
                drawCircle(
                    Brush.radialGradient(listOf(color.copy(alpha = BLOB_ALPHA), Color.Transparent), center, radius),
                    radius,
                    center,
                )
            }
        }
    }
}

private const val CYCLE_MILLIS = 24_000
private const val MIDDLE = 0.5f
private const val ORBIT = 0.32f
private const val BLOB_SIZE = 0.55f
private const val BLOB_ALPHA = 0.7f
