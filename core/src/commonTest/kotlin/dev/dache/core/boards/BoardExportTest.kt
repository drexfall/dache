package dev.dache.core.boards

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BoardExportTest {
    private val board =
        Board(
            "b",
            "Release health · prod!",
            "default",
            widgets = listOf(Widget("w", Datapoint.DEPLOYS, WidgetChart.BARS, title = "Ships")),
            layouts = mapOf(Orientation.LANDSCAPE to mapOf("w" to Placement(3, 1, 6, 4))),
        )

    @Test
    fun theFileHoldsTheWholeBoardWithBothLayoutsWrittenOut() {
        val text = BoardExport.encode(board)
        val read = Json.decodeFromString(Board.serializer(), text)

        assertEquals(board.widgets, read.widgets)
        assertEquals(Placement(3, 1, 6, 4), read.layouts.getValue(Orientation.LANDSCAPE).getValue("w"))
        assertEquals(
            board.layout(Orientation.PORTRAIT),
            read.layouts.getValue(Orientation.PORTRAIT),
            "portrait as it shows, though it was never arranged",
        )
        assertTrue("\n" in text, "indented, so it reads as text")
    }

    @Test
    fun aWrittenFileReadsBackAndAnythingElseDoesNot() {
        val read = BoardExport.decode(BoardExport.encode(board))

        assertEquals(board.widgets, read?.widgets)
        assertEquals(board.name, read?.name)
        assertNull(BoardExport.decode("not json"))
        assertNull(BoardExport.decode("""{"just":"something"}"""))
        assertEquals(
            "Ops",
            BoardExport.decode("""{"id":"b","name":"Ops","profileId":"p","fromTheFuture":true}""")?.name,
            "fields it doesn't know are skipped",
        )
    }

    @Test
    fun theFileIsNamedAfterTheBoard() {
        assertEquals("release-health-prod.json", BoardExport.fileName(board))
        assertEquals("board.json", BoardExport.fileName(board.copy(name = " ?! ")))
    }
}
