package dev.dache.core.boards

import kotlinx.serialization.json.Json

/**
 * A board as a file of its own: readable JSON of everything it's made of, both layouts included, and read back
 * from one with [decode].
 */
object BoardExport {
    /** Larger than any board file the app writes, icon included; anything bigger isn't one. */
    const val MAX_FILE_BYTES = 2 * 1024 * 1024

    private val json =
        Json {
            prettyPrint = true
            encodeDefaults = true
        }

    // Lenient about fields it doesn't know, so a file from a newer version still reads.
    private val reader = Json { ignoreUnknownKeys = true }

    /** [board] as JSON, with a layout for each orientation written out in full, as it shows. */
    fun encode(board: Board): String =
        json.encodeToString(
            Board.serializer(),
            board.copy(layouts = Orientation.entries.associateWith { board.layout(it) }),
        )

    /** The board in [text], as written by [encode], or null when it isn't one. */
    @Suppress("SwallowedException")
    fun decode(text: String): Board? =
        try {
            reader.decodeFromString(Board.serializer(), text)
        } catch (e: IllegalArgumentException) {
            // Covers SerializationException: not JSON, or not a board.
            null
        }

    /** A file name for [board]: its name in lowercase words joined by dashes, or "board" when that leaves nothing. */
    fun fileName(board: Board): String {
        val stem =
            board.name
                .lowercase()
                .split(Regex("[^\\p{L}\\p{N}]+"))
                .filter { it.isNotEmpty() }
                .joinToString("-")
                .ifEmpty { "board" }
        return "$stem.json"
    }
}
