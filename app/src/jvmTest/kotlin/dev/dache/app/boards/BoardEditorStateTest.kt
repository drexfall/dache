package dev.dache.app.boards

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.dache.core.boards.Board
import dev.dache.core.boards.Datapoint
import dev.dache.core.boards.Orientation
import dev.dache.core.boards.Placement
import dev.dache.core.boards.Widget
import dev.dache.core.boards.WidgetChart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BoardEditorStateTest {
    private val alpha = Widget("a", Datapoint.DEPLOYS, WidgetChart.STAT)
    private val beta = Widget("b", Datapoint.SITES, WidgetChart.LIST)
    private var saved: Map<Orientation, Layout> = emptyMap()
    private var ids = 0

    private fun editor(orientation: Orientation = Orientation.LANDSCAPE) =
        BoardEditorState(
            Board("board", "Ops", "default", listOf(alpha, beta)),
            orientation,
            selected = null,
            save = { _, layouts -> saved = layouts },
            newId = { "new-${ids++}" },
        )

    @Test
    fun movingInOneOrientationLeavesTheOtherAlone() {
        val state = editor()
        val landscape = state.layout

        state.turnTo(Orientation.PORTRAIT)
        val portrait = state.layout
        val moved = portrait.getValue("a").let { it.copy(column = it.column + 2, row = it.row + 3) }
        state.reshape("a") { moved }

        assertEquals(moved, state.layout["a"])
        assertEquals(landscape, saved.getValue(Orientation.LANDSCAPE), "landscape kept as it was")
        state.turnTo(Orientation.LANDSCAPE)
        assertEquals(landscape, state.layout)
    }

    @Test
    fun aNewWidgetGetsASpotEitherWayUp() {
        val state = editor()

        state.add(Widget("", Datapoint.UPTIME, WidgetChart.STRIP))

        assertEquals(Placement(0, 6, 6, 4), saved.getValue(Orientation.LANDSCAPE)["new-0"], "under the list")
        assertEquals(Placement(0, 8, 12, 4), saved.getValue(Orientation.PORTRAIT)["new-0"], "full width in portrait")
        assertEquals("new-0", state.selectedId)
    }

    @Test
    fun turningMidDragPutsEverythingBack() {
        val state = editor()
        val before = state.layouts

        state.startDrag(alpha, isNew = false, pointer = Offset.Zero, grab = Offset.Zero, size = Size(1f, 1f))
        state.dragTo(Offset.Zero, 3 to 0)
        assertTrue(state.layout.getValue("b").row > 0, "pushed out of the way while dragging")
        state.turnTo(Orientation.PORTRAIT)

        assertNull(state.drag)
        assertEquals(before, state.layouts)
        state.endGesture()
        assertEquals(emptyMap(), saved, "nothing saved")
    }
}
