package dev.dache.app.boards

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.runtime.Composable
import dev.dache.app.resources.Res
import dev.dache.app.resources.board_customize
import dev.dache.app.resources.board_open_editor
import dev.dache.app.resources.context_widget_duplicate
import dev.dache.app.resources.context_widget_edit
import dev.dache.app.resources.context_widget_remove
import dev.dache.app.ui.components.ContextMenuItem
import dev.dache.core.boards.Board
import dev.dache.core.boards.Widget
import org.jetbrains.compose.resources.stringResource

/**
 * A right click on [widget] on the board: edit it, copy it into the first free spot (while the board has room) or
 * remove it, which [onRemove] confirms first, then edit the whole board or its name and icon. The same things a
 * touch user reaches through a long press and the top bar.
 */
@Composable
internal fun boardWidgetMenu(
    widget: Widget,
    board: Board,
    actions: BoardActions,
    onEdit: (widgetId: String?) -> Unit,
    onCustomize: () -> Unit,
    onRemove: () -> Unit,
): List<ContextMenuItem> =
    listOf(
        ContextMenuItem(stringResource(Res.string.context_widget_edit), icon = Icons.Filled.Edit) {
            onEdit(widget.id)
        },
        ContextMenuItem(
            stringResource(Res.string.context_widget_duplicate),
            enabled = board.widgets.size < Board.MAX_WIDGETS,
        ) {
            // Without a spot of its own, the copy goes in the first free one.
            actions.saveWidgets(board.widgets + widget.copy(id = actions.newWidgetId()), board.layouts)
        },
        ContextMenuItem(
            stringResource(Res.string.context_widget_remove),
            icon = Icons.Filled.Delete,
            destructive = true,
            onClick = onRemove,
        ),
        ContextMenuItem(stringResource(Res.string.board_open_editor), startsGroup = true) { onEdit(null) },
        ContextMenuItem(stringResource(Res.string.board_customize), onClick = onCustomize),
    )

/**
 * A right click on [widget] in the editor: copy it or remove it. Moving it is in the properties' Layout section,
 * a cell at a time, or by dragging.
 */
@Composable
internal fun canvasWidgetMenu(
    widget: Widget,
    state: BoardEditorState,
): List<ContextMenuItem> =
    listOf(
        ContextMenuItem(stringResource(Res.string.context_widget_duplicate), enabled = state.canAdd) {
            state.add(widget)
        },
        // No icons here: one on remove alone would leave the other entry indented around an empty slot.
        ContextMenuItem(stringResource(Res.string.context_widget_remove), destructive = true, startsGroup = true) {
            state.remove(widget.id)
        },
    )
