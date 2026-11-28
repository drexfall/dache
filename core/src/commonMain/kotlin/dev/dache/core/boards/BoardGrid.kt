package dev.dache.core.boards

import kotlinx.serialization.Serializable

/**
 * Where one widget sits on a [BoardGrid]: its top-left cell, and how many columns and rows it covers. Columns are
 * shares of the screen's width, so a layout fits any screen; rows are a fixed height, and a board grows down as
 * far as its widgets go.
 */
@Serializable
data class Placement(
    val column: Int,
    val row: Int,
    val span: Int,
    val height: Int,
) {
    /** The first row below it. */
    val bottom: Int get() = row + height

    fun contains(
        column: Int,
        row: Int,
    ): Boolean = column in this.column until this.column + span && row in this.row until bottom

    fun overlaps(other: Placement): Boolean =
        column < other.column + other.span &&
            other.column < column + span &&
            row < other.bottom &&
            other.row < bottom

    /**
     * This placement made valid: inside the grid's columns, starting no lower than [BoardGrid.MAX_ROW], no smaller or
     * bigger than allowed.
     */
    fun normalized(): Placement {
        val span = span.coerceIn(BoardGrid.MIN_SPAN, BoardGrid.COLUMNS)
        return Placement(
            column = column.coerceIn(0, BoardGrid.COLUMNS - span),
            row = row.coerceIn(0, BoardGrid.MAX_ROW),
            span = span,
            height = height.coerceIn(BoardGrid.MIN_HEIGHT, BoardGrid.MAX_HEIGHT),
        )
    }
}

/**
 * The grid boards are laid out on: [COLUMNS] columns across, as many rows down as needed. Widgets sit exactly
 * where they're put, gaps and all; putting one where others are moves those down out of its way. The board and
 * its editor share this, so the editor shows exactly what the board will.
 */
object BoardGrid {
    const val COLUMNS = 12
    const val MIN_SPAN = 2
    const val MIN_HEIGHT = 2
    const val MAX_HEIGHT = 16

    /**
     * The lowest row a widget may start on. With at most [Board.MAX_WIDGETS] widgets pushed below it, a board stays
     * short enough to measure, so a crafted board file or shared setup can't ask for a height that crashes it.
     */
    const val MAX_ROW = 200

    /** How many rows [placements] cover. */
    fun rows(placements: Collection<Placement>): Int = placements.maxOfOrNull { it.bottom } ?: 0

    /** The widget whose placement covers a cell, or null when the cell is empty. */
    fun <K> hit(
        layout: Map<K, Placement>,
        column: Int,
        row: Int,
    ): K? = layout.entries.firstOrNull { it.value.contains(column, row) }?.key

    /** [layout]'s widgets in reading order: by row, then by column. */
    fun <K> readingOrder(layout: Map<K, Placement>): List<K> =
        layout.entries.sortedWith(compareBy({ it.value.row }, { it.value.column })).map { it.key }

    /** The first spot, from the top-left in reading order, where a widget [span] wide and [height] tall fits. */
    fun firstFree(
        taken: Collection<Placement>,
        span: Int,
        height: Int,
    ): Placement {
        val size = Placement(0, 0, span, height).normalized()
        var row = 0
        while (true) {
            for (column in 0..COLUMNS - size.span) {
                val spot = size.copy(column = column, row = row)
                if (taken.none { it.overlaps(spot) }) return spot
            }
            row++
        }
    }

    /**
     * [layout] with widget [key] at [target], made valid. Every other widget in its way moves straight down until
     * it's clear, pushing those under it along; nothing else moves, and nothing moves up into the gaps left.
     */
    fun <K> put(
        layout: Map<K, Placement>,
        key: K,
        target: Placement,
    ): Map<K, Placement> {
        val moved = target.normalized()
        val settled = mutableListOf(moved)
        val result = linkedMapOf(key to moved)
        for (other in readingOrder(layout - key)) {
            val placement = clearOf(settled, layout.getValue(other))
            settled += placement
            result[other] = placement
        }
        return result
    }

    /**
     * A placement for each of [ids]: its [saved] one, made valid, where there is one, moved down where it overlaps
     * one above it; and the first free spot at [defaultSize] (columns, rows) for those without.
     */
    fun <K> complete(
        ids: List<K>,
        saved: Map<K, Placement>,
        defaultSize: (K) -> Pair<Int, Int>,
    ): Map<K, Placement> {
        val layout = LinkedHashMap<K, Placement>()
        for (id in readingOrder(saved.filterKeys { it in ids })) {
            layout[id] = clearOf(layout.values, saved.getValue(id).normalized())
        }
        return pack(ids.filter { it !in saved }, layout, defaultSize)
    }

    /**
     * A portrait layout from [landscape]: the same widgets in the same reading order, each twice as wide (a
     * quarter of the screen becomes half), packed from the top-left. [ids] are every widget, in case one has no
     * landscape placement.
     */
    fun <K> portraitFrom(
        landscape: Map<K, Placement>,
        ids: List<K>,
    ): Map<K, Placement> {
        val order = readingOrder(landscape.filterKeys { it in ids }) + ids.filter { it !in landscape }
        return pack(order, emptyMap()) { id ->
            val placement = landscape[id] ?: Placement(0, 0, COLUMNS, MIN_HEIGHT)
            (placement.span * 2).coerceAtMost(COLUMNS) to placement.height
        }
    }

    /** [layout] with each of [ids], in order, in the first free spot for its [size]. */
    private fun <K> pack(
        ids: List<K>,
        layout: Map<K, Placement>,
        size: (K) -> Pair<Int, Int>,
    ): Map<K, Placement> {
        val result = LinkedHashMap(layout)
        for (id in ids) {
            val (span, height) = size(id)
            result[id] = firstFree(result.values, span, height)
        }
        return result
    }

    /** [placement], moved down until it overlaps none of [taken]. */
    private fun clearOf(
        taken: Collection<Placement>,
        placement: Placement,
    ): Placement {
        var clear = placement
        while (true) {
            val blocking = taken.filter { it.overlaps(clear) }
            if (blocking.isEmpty()) return clear
            clear = clear.copy(row = blocking.maxOf { it.bottom })
        }
    }
}
