package dev.dache.app.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.dache.app.resources.Res
import dev.dache.app.resources.widget_field_height
import dev.dache.app.resources.widget_field_position
import dev.dache.app.resources.widget_field_size
import dev.dache.app.resources.widget_field_width
import dev.dache.app.resources.widget_height_rows
import dev.dache.app.resources.widget_layout_landscape
import dev.dache.app.resources.widget_layout_portrait
import dev.dache.app.resources.widget_move_down
import dev.dache.app.resources.widget_move_left
import dev.dache.app.resources.widget_move_right
import dev.dache.app.resources.widget_move_up
import dev.dache.app.resources.widget_narrower
import dev.dache.app.resources.widget_shorter
import dev.dache.app.resources.widget_taller
import dev.dache.app.resources.widget_wider
import dev.dache.app.resources.widget_width_columns
import dev.dache.app.ui.components.DacheIconButton
import dev.dache.app.ui.theme.LocalChartColors
import dev.dache.core.boards.BoardGrid
import dev.dache.core.boards.Orientation
import dev.dache.core.boards.Placement
import org.jetbrains.compose.resources.stringResource

/** Where the widget sits in the layout being edited, and how big it is there. */
@Composable
internal fun LayoutFields(
    id: String,
    title: String,
    placement: Placement,
    state: BoardEditorState,
) {
    val (span, height) = placement.span to placement.height
    Text(
        stringResource(
            if (state.orientation == Orientation.PORTRAIT) {
                Res.string.widget_layout_portrait
            } else {
                Res.string.widget_layout_landscape
            },
        ),
        style = MaterialTheme.typography.bodySmall,
        color = LocalChartColors.current.secondaryText,
    )
    val resize = { span: Int, height: Int -> { state.reshape(id) { it.copy(span = span, height = height) } } }
    val move = { columns: Int, rows: Int ->
        state.reshape(id) { it.copy(column = it.column + columns, row = it.row + rows) }
    }
    Field(stringResource(Res.string.widget_field_size)) {
        Stepper(
            label = stringResource(Res.string.widget_field_width),
            value = stringResource(Res.string.widget_width_columns, span, BoardGrid.COLUMNS),
            less =
                stringResource(Res.string.widget_narrower, title) to
                    resize(span - 1, height).takeIf { span > BoardGrid.MIN_SPAN },
            more =
                stringResource(Res.string.widget_wider, title) to
                    resize(span + 1, height).takeIf { span < BoardGrid.COLUMNS },
        )
        Stepper(
            label = stringResource(Res.string.widget_field_height),
            value = stringResource(Res.string.widget_height_rows, height),
            less =
                stringResource(Res.string.widget_shorter, title) to
                    resize(span, height - 1).takeIf { height > BoardGrid.MIN_HEIGHT },
            more =
                stringResource(Res.string.widget_taller, title) to
                    resize(span, height + 1).takeIf { height < BoardGrid.MAX_HEIGHT },
        )
    }
    Field(stringResource(Res.string.widget_field_position)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Nudge(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                stringResource(Res.string.widget_move_left, title),
                enabled = placement.column > 0,
            ) { move(-1, 0) }
            Nudge(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                stringResource(Res.string.widget_move_right, title),
                enabled = placement.column + span < BoardGrid.COLUMNS,
            ) { move(1, 0) }
            Nudge(
                Icons.Filled.KeyboardArrowUp,
                stringResource(Res.string.widget_move_up, title),
                enabled = placement.row > 0,
            ) { move(0, -1) }
            Nudge(
                Icons.Filled.KeyboardArrowDown,
                stringResource(Res.string.widget_move_down, title),
                enabled = placement.row < BoardGrid.MAX_ROW,
            ) { move(0, 1) }
        }
    }
}

/** One step of moving a widget by a cell; [label] says which way, for screen readers. */
@Composable
private fun Nudge(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    OutlinedIconButton(onClick = onClick, enabled = enabled, shape = RectangleShape) {
        Icon(icon, contentDescription = label)
    }
}

@OptIn(ExperimentalLayoutApi::class)
/** A value with a button either side; a null action disables its button, e.g. at the smallest size. */
@Composable
private fun Stepper(
    label: String,
    value: String,
    less: Pair<String, (() -> Unit)?>,
    more: Pair<String, (() -> Unit)?>,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        DacheIconButton(
            onClick = { less.second?.invoke() },
            enabled = less.second != null,
            modifier = Modifier.semantics { contentDescription = less.first },
        ) { Text("−", style = MaterialTheme.typography.titleMedium) }
        Text(
            value,
            modifier = Modifier.widthIn(min = 96.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
        )
        DacheIconButton(
            onClick = { more.second?.invoke() },
            enabled = more.second != null,
            modifier = Modifier.semantics { contentDescription = more.first },
        ) { Icon(Icons.Filled.Add, contentDescription = null) }
    }
}
