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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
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

/** How opaque the widget card being drawn is; each widget sets its own over a board's background. */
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

/** A background ready to draw, wherever it's needed: behind the page, and again inside each frosted card. */
sealed interface BackdropArt {
    @Composable
    fun Draw(modifier: Modifier)

    class Picture(
        private val painter: Painter,
    ) : BackdropArt {
        @Composable
        override fun Draw(modifier: Modifier) =
            Image(painter, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
    }

    /** [cycle] is shared, so every copy of the preset moves in step. */
    class Moving(
        private val preset: BackgroundPreset,
        private val cycle: State<Float>,
    ) : BackdropArt {
        @Composable
        override fun Draw(modifier: Modifier) = PresetCanvas(preset, cycle.value, modifier)
    }
}

/** [background] ready to draw: its uploaded image, or its preset. Null while the image loads, or once it's gone. */
@Composable
fun rememberBackdropArt(background: BoardBackground): BackdropArt? {
    val image = background.image
    val preset = BackgroundPresets.firstOrNull { it.id == background.preset }
    return when {
        image != null -> {
            val images = LocalBackgroundImages.current
            val bytes by produceState<ByteArray?>(null, image) { value = images.load(image) }
            val painter = bytes?.let { rememberBackgroundPainter(it) }
            remember(painter) { painter?.let(BackdropArt::Picture) }
        }
        preset != null -> {
            val cycle = rememberCycle()
            remember(preset, cycle) { BackdropArt.Moving(preset, cycle) }
        }
        else -> null
    }
}

/** The background a board drew, and where on screen, so a card can frost the part behind it. */
@Stable
class Backdrop {
    var art: BackdropArt? by mutableStateOf(null)
        internal set
    var origin: Offset by mutableStateOf(Offset.Zero)
        internal set
    var size: IntSize by mutableStateOf(IntSize.Zero)
        internal set
}

/** The board's [Backdrop] for cards drawn over it; null where a board has no background. */
val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** [background] filling the space it's given, as a preview: the background picker's tiles. */
@Composable
fun BoardBackgroundLayer(
    background: BoardBackground,
    modifier: Modifier = Modifier,
) {
    rememberBackdropArt(background)?.Draw(modifier.fillMaxSize())
}

/**
 * [content] in front of [background], drawn sharp, with a [Backdrop] for the widget cards that frost it; [content]
 * gets the colour to give its page, transparent over a background so it shows.
 */
@Composable
fun BoardBackdrop(
    background: BoardBackground?,
    content: @Composable (containerColor: Color) -> Unit,
) {
    val backdrop = remember { Backdrop() }
    val art = background?.let { rememberBackdropArt(it) }
    backdrop.art = art
    Box(Modifier.fillMaxSize()) {
        art?.Draw(
            Modifier.fillMaxSize().onGloballyPositioned {
                backdrop.origin = it.positionInWindow()
                backdrop.size = it.size
            },
        )
        CompositionLocalProvider(LocalBackdrop provides backdrop.takeIf { background != null }) {
            content(if (background != null) Color.Transparent else MaterialTheme.colorScheme.background)
        }
    }
}

/**
 * The part of the board's background behind this spot, blurred and clipped to [shape]: a widget
 * card's frosted glass. Nothing without a background. (Android draws blur from Android 12; before that the card
 * is see-through without it.)
 */
@Composable
fun Frost(
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    val backdrop = LocalBackdrop.current ?: return
    val art = backdrop.art ?: return
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(modifier.clip(shape).onGloballyPositioned { origin = it.positionInWindow() }) {
        art.Draw(
            Modifier
                .layout { measurable, constraints ->
                    // The whole background, placed so the part behind this card lines up with it.
                    val placeable = measurable.measure(Constraints.fixed(backdrop.size.width, backdrop.size.height))
                    layout(
                        constraints.maxWidth,
                        constraints.maxHeight,
                    ) { placeable.place((backdrop.origin - origin).round()) }
                }.blur(FROST_BLUR),
        )
    }
}

/** [preset]'s blobs moving on their own, for a preview. */
@Composable
fun PresetBackground(
    preset: BackgroundPreset,
    modifier: Modifier = Modifier,
) {
    PresetCanvas(preset, rememberCycle().value, modifier)
}

/** How far through its loop a preset is, from 0 to 1. */
@Composable
private fun rememberCycle(): State<Float> =
    rememberInfiniteTransition().animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(CYCLE_MILLIS, easing = LinearEasing)),
    )

/** [preset]'s blobs at [cycle], each circling its own way once a cycle. */
@Composable
private fun PresetCanvas(
    preset: BackgroundPreset,
    cycle: Float,
    modifier: Modifier,
) {
    Canvas(modifier) {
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

/** Strong enough to read text over any background, soft enough that its colours still show. */
private val FROST_BLUR = 24.dp
private const val CYCLE_MILLIS = 24_000
private const val MIDDLE = 0.5f
private const val ORBIT = 0.32f
private const val BLOB_SIZE = 0.55f
private const val BLOB_ALPHA = 0.7f
