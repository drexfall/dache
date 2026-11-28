package dev.dache.app.boards

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import dev.dache.app.resources.background_dialog
import dev.dache.app.resources.background_none
import dev.dache.app.resources.background_not_image
import dev.dache.app.resources.background_title
import dev.dache.app.resources.background_too_large
import dev.dache.app.resources.background_upload
import dev.dache.app.resources.background_uploaded
import dev.dache.app.resources.widget_field_frosted
import dev.dache.app.resources.widget_field_opacity
import dev.dache.core.boards.BoardBackground
import dev.dache.core.boards.Widget
import dev.dache.core.model.IconFormat
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/**
 * A board's background: none, one of [BackgroundPresets] (each previewed as it moves), the uploaded image, or an
 * upload. How much of it each widget shows, and how blurred, is that widget's own setting.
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
    }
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
internal val BACKGROUND_FORMATS = setOf(IconFormat.PNG, IconFormat.JPEG, IconFormat.GIF, IconFormat.WEBP)

private val TILE_WIDTH = 64.dp
private val TILE_HEIGHT = 44.dp

/** How much of the board's background shows through [widget]'s card, saved once let go, and whether it's frosted. */
@Composable
internal fun GlassFields(
    widget: Widget,
    change: (Widget) -> Unit,
) {
    var opacity by remember(widget.id, widget.opacity) { mutableFloatStateOf(widget.opacity) }
    Field(stringResource(Res.string.widget_field_opacity, (opacity * PERCENT).roundToInt())) {
        Slider(
            value = opacity,
            onValueChange = { opacity = it },
            onValueChangeFinished = { change(widget.copy(opacity = opacity)) },
            valueRange = Widget.MIN_OPACITY..1f,
        )
    }
    Row(
        Modifier.fillMaxWidth().toggleable(
            value = widget.frosted,
            role = Role.Switch,
            onValueChange = { change(widget.copy(frosted = it)) },
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(Res.string.widget_field_frosted),
            Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
        )
        Switch(checked = widget.frosted, onCheckedChange = null)
    }
}

private const val PERCENT = 100
