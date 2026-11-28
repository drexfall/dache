package dev.dache.core.boards

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BoardGridTest {
    private fun stat(id: String) = Widget(id, Datapoint.DEPLOYS, WidgetChart.STAT)

    @Test
    fun aWidgetPutOnAnEmptySpotStaysThereGapsAndAll() {
        val layout = BoardGrid.put(emptyMap(), "a", Placement(6, 4, 3, 2))

        assertEquals(Placement(6, 4, 3, 2), layout.getValue("a"), "nothing pulls it up or left")
    }

    @Test
    fun aWidgetPutOverOthersPushesThemDownAndThoseUnderThemAlong() {
        val layout =
            mapOf(
                "a" to Placement(0, 0, 6, 2),
                "b" to Placement(0, 2, 6, 2),
                "c" to Placement(6, 0, 6, 2),
            )

        val moved = BoardGrid.put(layout, "new", Placement(0, 0, 4, 3))

        assertEquals(Placement(0, 0, 4, 3), moved.getValue("new"))
        assertEquals(Placement(0, 3, 6, 2), moved.getValue("a"), "pushed just below the new one")
        assertEquals(Placement(0, 5, 6, 2), moved.getValue("b"), "pushed along by a")
        assertEquals(Placement(6, 0, 6, 2), moved.getValue("c"), "out of the way: stays")
    }

    @Test
    fun movingAWidgetAwayLeavesTheOthersWhereTheyWere() {
        val layout = mapOf("a" to Placement(0, 0, 3, 2), "b" to Placement(3, 0, 3, 2))

        val moved = BoardGrid.put(layout, "a", Placement(0, 6, 3, 2))

        assertEquals(Placement(3, 0, 3, 2), moved.getValue("b"))
        assertEquals(Placement(0, 6, 3, 2), moved.getValue("a"))
    }

    @Test
    fun placementsAreKeptInsideTheGrid() {
        assertEquals(Placement(9, 0, 3, 2), Placement(11, -3, 3, 1).normalized())
        assertEquals(
            Placement(0, 0, BoardGrid.COLUMNS, BoardGrid.MAX_HEIGHT),
            Placement(4, 0, 40, 99).normalized(),
        )
        assertEquals(BoardGrid.MIN_SPAN, Placement(0, 0, 0, 2).normalized().span)
        assertEquals(BoardGrid.MAX_ROW, Placement(0, 2_000_000, 3, 2).normalized().row, "no row too far down to draw")
    }

    @Test
    fun aBoardKeepsAtMostItsLimitOfWidgetsEachIdOnce() {
        val board = Board("b", "B", "p")
        val many = (0..Board.MAX_WIDGETS + 5).map { stat("w$it") }

        val saved = board.withWidgets(listOf(stat("same"), stat("same")) + many)

        assertEquals(Board.MAX_WIDGETS, saved.widgets.size)
        assertEquals(1, saved.widgets.count { it.id == "same" })
        val full = board.withWidgets(many)
        assertEquals(full, full.withWidget(stat("one-more")), "a full board takes no more")
    }

    @Test
    fun aCraftedLayoutStaysShortEnoughToDraw() {
        val widgets = (0 until Board.MAX_WIDGETS).map { stat("w$it") }
        val tall = widgets.associate { it.id to Placement(0, Int.MAX_VALUE - 1, BoardGrid.COLUMNS, 99) }
        val board =
            Board("b", "B", "p").withWidgets(widgets, mapOf(Orientation.LANDSCAPE to tall))

        val rows = BoardGrid.rows(board.layout(Orientation.LANDSCAPE).values)

        assertEquals(BoardGrid.MAX_ROW + Board.MAX_WIDGETS * BoardGrid.MAX_HEIGHT, rows)
    }

    @Test
    fun theFirstFreeSpotFillsAGapBesideATallWidget() {
        val taken = listOf(Placement(0, 0, 6, 4), Placement(6, 0, 6, 2))

        assertEquals(Placement(6, 2, 3, 2), BoardGrid.firstFree(taken, 3, 2))
        assertEquals(Placement(0, 4, 12, 2), BoardGrid.firstFree(taken, 12, 2))
    }

    @Test
    fun overlappingSavedPlacementsAreMovedDownAndMissingOnesGetAFreeSpot() {
        val board =
            Board(
                "b",
                "Ops",
                "default",
                widgets = listOf(stat("a"), stat("b"), stat("c")),
                layouts =
                    mapOf(
                        Orientation.LANDSCAPE to
                            mapOf("a" to Placement(0, 0, 6, 2), "b" to Placement(3, 1, 6, 2)),
                    ),
            )

        val layout = board.layout(Orientation.LANDSCAPE)

        assertEquals(Placement(0, 0, 6, 2), layout.getValue("a"))
        assertEquals(Placement(3, 2, 6, 2), layout.getValue("b"), "moved below a")
        assertEquals(Placement(6, 0, 3, 2), layout.getValue("c"), "a stat's default size, first free spot")
    }

    @Test
    fun portraitStartsFromLandscapeTwiceAsWide() {
        val board =
            Board(
                "b",
                "Ops",
                "default",
                widgets = listOf(stat("a"), stat("b"), stat("c")),
                layouts =
                    mapOf(
                        Orientation.LANDSCAPE to
                            mapOf(
                                "c" to Placement(0, 0, 6, 4),
                                "a" to Placement(6, 0, 3, 2),
                                "b" to Placement(9, 0, 3, 2),
                            ),
                    ),
            )

        val portrait = board.layout(Orientation.PORTRAIT)

        assertEquals(Placement(0, 0, 12, 4), portrait.getValue("c"))
        assertEquals(Placement(0, 4, 6, 2), portrait.getValue("a"))
        assertEquals(Placement(6, 4, 6, 2), portrait.getValue("b"))
    }

    @Test
    fun eachOrientationKeepsItsOwnLayout() {
        val landscape = mapOf("a" to Placement(0, 0, 3, 2))
        val portrait = mapOf("a" to Placement(6, 8, 6, 4))
        val board =
            Board(
                "b",
                "Ops",
                "default",
                widgets = listOf(stat("a")),
                layouts = mapOf(Orientation.LANDSCAPE to landscape, Orientation.PORTRAIT to portrait),
            )

        assertEquals(landscape, board.layout(Orientation.LANDSCAPE))
        assertEquals(portrait, board.layout(Orientation.PORTRAIT))
    }

    @Test
    fun boardsWithoutALayoutStillLoad() {
        val json = Json { ignoreUnknownKeys = true }
        val board =
            json.decodeFromString<Board>(
                """{"id":"b","name":"Ops","profileId":"default","widgets":[{"id":"w","datapoint":"SITES","span":2}]}""",
            )

        assertEquals(WidgetChart.STAT, board.widgets.single().chart)
        assertEquals(Placement(0, 0, 3, 2), board.layout(Orientation.LANDSCAPE).getValue("w"))
        assertEquals(Placement(0, 0, 6, 2), board.layout(Orientation.PORTRAIT).getValue("w"))
        assertEquals(board, json.decodeFromString<Board>(json.encodeToString(board)))
    }

    @Test
    fun hitFindsTheWidgetCoveringACell() {
        val layout = mapOf("a" to Placement(0, 0, 6, 4), "b" to Placement(6, 0, 3, 2))

        assertEquals("a", BoardGrid.hit(layout, 5, 3))
        assertEquals("b", BoardGrid.hit(layout, 8, 1))
        assertNull(BoardGrid.hit(layout, 9, 0))
    }
}
