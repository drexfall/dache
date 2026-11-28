package dev.dache.app.boards

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.dache.core.boards.Board
import dev.dache.core.boards.BoardGrid
import dev.dache.core.boards.Orientation
import dev.dache.core.boards.Placement
import dev.dache.core.boards.Widget

/** Every widget's placement, by widget id. */
typealias Layout = Map<String, Placement>

/**
 * A widget being dragged: one already on the board, or a new one from the library ([isNew]) that joins the board
 * once it's over the canvas. [pointer] is in window coordinates; the ghost is drawn [grab] up and left of it.
 * [cell] is the grid cell the ghost's top-left corner snaps to, or null while it's off the canvas.
 */
data class EditorDrag(
    val widget: Widget,
    val isNew: Boolean,
    val pointer: Offset,
    val grab: Offset,
    val size: Size,
    val cell: Pair<Int, Int>? = null,
)

/**
 * The editor's working copy of a board: its widgets, and a layout for each [Orientation]. Moving and resizing
 * change only the layout for the current [orientation]; adding and removing a widget change both. Every finished
 * change goes to [save]; a drag or resize in progress only changes the copy, so the board is written once when it
 * ends.
 */
@Stable
class BoardEditorState(
    board: Board,
    orientation: Orientation,
    selected: String?,
    private val save: (List<Widget>, Map<Orientation, Layout>) -> Unit,
    private val newId: () -> String,
) {
    var widgets by mutableStateOf(board.widgets.map { it.normalized() })
        private set

    var layouts by mutableStateOf(Orientation.entries.associateWith { board.layout(it) })
        private set

    /** Which layout is being edited: the one for the way the screen is now. Turning it drops a drag under way. */
    var orientation by mutableStateOf(orientation)
        private set

    var selectedId by mutableStateOf(selected?.takeIf { id -> board.widgets.any { it.id == id } })
        private set

    var drag by mutableStateOf<EditorDrag?>(null)
        private set

    /** The layout a drag or resize started from; each step is worked out from it, so pushed widgets come back. */
    private var gestureStart: Layout? = null

    val selected: Widget? get() = widgets.firstOrNull { it.id == selectedId }

    /** Whether the board has room for another widget; it holds at most [Board.MAX_WIDGETS]. */
    val canAdd: Boolean get() = widgets.size < Board.MAX_WIDGETS

    /** Where every widget sits in the current [orientation]. */
    val layout: Layout get() = layouts.getValue(orientation)

    fun turnTo(orientation: Orientation) {
        if (orientation == this.orientation) return
        val current = drag
        val start = gestureStart
        drag = null
        gestureStart = null
        if (start != null) {
            if (current?.isNew == true) widgets = widgets.filterNot { it.id == current.widget.id }
            layouts = layouts.with(this.orientation, start)
        }
        this.orientation = orientation
    }

    fun select(id: String?) {
        selectedId = id
    }

    /**
     * [widget] in place of the one with its id: its settings, not where it is. A new chart brings its own default
     * size, in each orientation where the widget is still at the old chart's.
     */
    fun update(widget: Widget) {
        val next = widget.normalized()
        val old = widgets.firstOrNull { it.id == next.id } ?: return
        val resized =
            if (old.chart == next.chart) {
                layouts
            } else {
                layouts.mapValues { (orientation, layout) ->
                    val placement = layout[next.id]
                    val (span, height) = next.chart.defaultSize(orientation)
                    if (placement == null || placement.span to placement.height != old.chart.defaultSize(orientation)) {
                        layout
                    } else {
                        BoardGrid.put(layout, next.id, placement.copy(span = span, height = height))
                    }
                }
            }
        commit(widgets.map { if (it.id == next.id) next else it }, resized)
    }

    fun remove(id: String) {
        if (selectedId == id) selectedId = null
        commit(widgets.filterNot { it.id == id }, layouts.mapValues { (_, layout) -> layout - id })
    }

    /**
     * Moves or resizes widget [id] in this orientation to wherever [change] puts it, pushing what's in the way
     * down, and saves. A [preview], e.g. while a resize handle is dragged, works from where the gesture started and
     * isn't saved until [endGesture].
     */
    fun reshape(
        id: String,
        preview: Boolean = false,
        change: (Placement) -> Placement,
    ) {
        val start = if (preview) gestureStart ?: layout.also { gestureStart = it } else layout
        val placement = start[id] ?: return
        val next = layouts.with(orientation, BoardGrid.put(start, id, change(placement)))
        when {
            preview -> layouts = next
            next != layouts -> commit(widgets, next)
        }
    }

    /** Adds a copy of library [template] in the first free spot, either way up, and selects it. */
    fun add(template: Widget) {
        if (!canAdd) return
        val widget = template.copy(id = newId()).normalized()
        selectedId = widget.id
        commit(widgets + widget, layouts.mapValues { (orientation, layout) -> layout.withFree(widget, orientation) })
    }

    /**
     * Starts dragging [widget]: one on the board, or a library template when [isNew], which gets an id of its own
     * and joins the board once it's over the canvas.
     */
    fun startDrag(
        widget: Widget,
        isNew: Boolean,
        pointer: Offset,
        grab: Offset,
        size: Size,
    ) {
        if (isNew && !canAdd) return
        val dragged = if (isNew) widget.copy(id = newId()).normalized() else widget
        if (!isNew) selectedId = widget.id
        gestureStart = layout
        drag = EditorDrag(dragged, isNew, pointer, grab, size)
    }

    /**
     * Follows the pointer to [pointer], with the ghost's top-left over grid [cell], or off the canvas when [cell]
     * is null. A new widget off the canvas leaves the board again; otherwise the dragged widget goes to the cell,
     * and whatever is in its way moves down.
     */
    fun dragTo(
        pointer: Offset,
        cell: Pair<Int, Int>?,
    ) {
        val current = drag ?: return
        val start = gestureStart ?: return
        drag = current.copy(pointer = pointer, cell = cell)
        val id = current.widget.id
        val onBoard = widgets.any { it.id == id }
        when {
            cell == null ->
                if (current.isNew && onBoard) {
                    widgets = widgets.filterNot { it.id == id }
                    layouts = layouts.with(orientation, start)
                }
            cell != current.cell || !onBoard -> {
                if (!onBoard) widgets = widgets + current.widget
                val (span, height) =
                    start[id]?.let { it.span to it.height } ?: current.widget.chart.defaultSize(orientation)
                val target = Placement(cell.first, cell.second, span, height)
                layouts = layouts.with(orientation, BoardGrid.put(start, id, target))
            }
        }
    }

    /**
     * Ends the drag or resize under way and saves it. A dragged widget is dropped where it is; a new one is kept
     * only if it made it onto the canvas.
     */
    fun endGesture() {
        if (gestureStart == null) return
        gestureStart = null
        val dropped = drag?.widget?.takeIf { widget -> widgets.any { it.id == widget.id } }
        drag = null
        if (dropped == null) {
            commit(widgets, layouts)
        } else {
            selectedId = dropped.id
            // A new widget also needs a spot in the layout for the other way up.
            commit(widgets, layouts.mapValues { (orientation, layout) -> layout.withFree(dropped, orientation) })
        }
    }

    private fun commit(
        widgets: List<Widget>,
        layouts: Map<Orientation, Layout>,
    ) {
        this.widgets = widgets
        this.layouts = layouts
        save(widgets, layouts)
    }
}

/** These layouts with [layout] as [orientation]'s. */
private fun Map<Orientation, Layout>.with(
    orientation: Orientation,
    layout: Layout,
): Map<Orientation, Layout> = this + (orientation to layout)

/** This layout with [widget] in the first free spot at its default size for [orientation], unless it has one. */
private fun Layout.withFree(
    widget: Widget,
    orientation: Orientation,
): Layout {
    if (widget.id in this) return this
    val (span, height) = widget.chart.defaultSize(orientation)
    return this + (widget.id to BoardGrid.firstFree(values, span, height))
}
