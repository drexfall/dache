package dev.dache.app.boards

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.dache.app.resources.Res
import dev.dache.app.resources.background_blur
import dev.dache.app.resources.background_card_opacity
import dev.dache.app.resources.background_dialog
import dev.dache.app.resources.background_none
import dev.dache.app.resources.background_not_image
import dev.dache.app.resources.background_title
import dev.dache.app.resources.background_too_large
import dev.dache.app.resources.background_upload
import dev.dache.app.resources.background_uploaded
import dev.dache.core.boards.BoardBackground
import dev.dache.core.model.IconFormat
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/**
 * A board's background: none, one of [BackgroundPresets] (each previewed as it moves), the uploaded image, or an
 * upload. With one chosen, sliders set its blur and how see-through the widget cards are; they save when let go.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackgroundPicker(
    background: BoardBackground?,
    onChange: (BoardBackground?) -> Unit,
    onUpload: (ByteArray) -> Unit,
    modifier: Modifier = Modifier,
) {
    var error by remember { mutableStateOf<StringResource?>(null) }
    val pick =
        rememberImageFilePicker(
            BoardBackground.MAX_IMAGE_BYTES,
            stringResource(Res.string.background_dialog),
        ) { bytes ->
            error =
                when {
                    bytes == null -> Res.string.background_too_large
                    IconFormat.sniff(bytes) !in BACKGROUND_FORMATS -> Res.string.background_not_image
                    else -> null
                }
            if (error == null && bytes != null) onUpload(bytes)
        }
    val current = background ?: BoardBackground()

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.background_title), style = MaterialTheme.typography.labelLarge)
        FlowRow(
            Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BackgroundTile(stringResource(Res.string.background_none), selected = background == null, onClick = {
                onChange(null)
            }) { Icon(Icons.Filled.Clear, contentDescription = null) }
            BackgroundPresets.forEach { preset ->
                BackgroundTile(stringResource(preset.label), selected = current.preset == preset.id, onClick = {
                    onChange(current.copy(preset = preset.id, image = null))
                }) { PresetBackground(preset, Modifier.fillMaxSize()) }
            }
            current.image?.let {
                BackgroundTile(stringResource(Res.string.background_uploaded), selected = true, onClick = {}) {
                    BoardBackgroundLayer(BoardBackground(image = it))
                }
            }
            BackgroundTile(stringResource(Res.string.background_upload), selected = null, onClick = pick) {
                Icon(Icons.Filled.Add, contentDescription = null)
            }
        }
        error?.let {
            Text(
                stringResource(it),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (background != null) {
            Sliders(background, onChange)
        }
    }
}

/** Blur and card opacity; each shows its value while dragged and saves once let go. */
@Composable
private fun Sliders(
    background: BoardBackground,
    onChange: (BoardBackground) -> Unit,
) {
    var blur by remember(background.blur) { mutableFloatStateOf(background.blur.toFloat()) }
    var opacity by remember(background.cardOpacity) { mutableFloatStateOf(background.cardOpacity) }
    Text(stringResource(Res.string.background_blur, blur.roundToInt()), style = MaterialTheme.typography.bodyMedium)
    Slider(
        value = blur,
        onValueChange = { blur = it },
        onValueChangeFinished = { onChange(background.copy(blur = blur.roundToInt())) },
        valueRange = 0f..BoardBackground.MAX_BLUR.toFloat(),
    )
    Text(
        stringResource(Res.string.background_card_opacity, (opacity * PERCENT).roundToInt()),
        style = MaterialTheme.typography.bodyMedium,
    )
    Slider(
        value = opacity,
        onValueChange = { opacity = it },
        onValueChangeFinished = { onChange(background.copy(cardOpacity = opacity)) },
        valueRange = BoardBackground.MIN_CARD_OPACITY..1f,
    )
}

/** A choice in the picker, or with [selected] null a button beside them. */
@Composable
private fun BackgroundTile(
    label: String,
    selected: Boolean?,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val choice =
        if (selected == null) {
            Modifier.clickable(role = Role.Button, onClick = onClick)
        } else {
            Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
        }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = colors.surface,
        contentColor = colors.onSurfaceVariant,
        border =
            if (selected == true) BorderStroke(2.dp, colors.primary) else BorderStroke(1.dp, colors.outlineVariant),
        modifier =
            Modifier
                .size(TILE_WIDTH, TILE_HEIGHT)
                .clip(MaterialTheme.shapes.small)
                .then(choice)
                .semantics { contentDescription = label },
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

/** What uploads may be: still or animated formats both platforms decode. */
private val BACKGROUND_FORMATS = setOf(IconFormat.PNG, IconFormat.JPEG, IconFormat.GIF, IconFormat.WEBP)

private val TILE_WIDTH = 64.dp
private val TILE_HEIGHT = 44.dp
private const val PERCENT = 100
