package dev.dache.core.boards

import kotlinx.serialization.Serializable

/**
 * A board the user put together: its [widgets], and where each sits on a [BoardGrid] in each [Orientation]. The
 * widgets are the same either way up; only where they sit and how big they are can differ. A widget missing from
 * [layouts] is given a spot by [layout]. It belongs to one profile and shows that profile's accounts. [icon] is
 * shown beside its name; null shows the default. [background] is drawn behind the widgets; null is the app's
 * plain surface.
 */
@Serializable
data class Board(
    val id: String,
    val name: String,
    val profileId: String,
    val widgets: List<Widget> = emptyList(),
    val icon: BoardIcon? = null,
    val background: BoardBackground? = null,
    val layouts: Map<Orientation, Map<String, Placement>> = emptyMap(),
) {
    fun widget(id: String): Widget? = widgets.firstOrNull { it.id == id }

    /**
     * Where every widget sits when the screen is [orientation]: each one's saved placement, made valid and moved
     * down where it would overlap another. A widget without one goes in the first free spot at its chart's default
     * size. A board never arranged in portrait starts from its landscape layout, each widget twice as wide.
     */
    fun layout(orientation: Orientation): Map<String, Placement> {
        val landscape = layouts[Orientation.LANDSCAPE].orEmpty()
        val saved = layouts[orientation].orEmpty()
        if (orientation == Orientation.PORTRAIT && saved.isEmpty() && landscape.isNotEmpty()) {
            return BoardGrid.portraitFrom(layout(Orientation.LANDSCAPE), widgets.map { it.id })
        }
        return BoardGrid.complete(
            ids = widgets.map { it.id },
            saved = saved,
            defaultSize = { id -> widget(id)!!.chart.defaultSize(orientation) },
        )
    }

    /** [widget] in place of the one with its id, or added at the end while there's room for it. */
    fun withWidget(widget: Widget): Board {
        val normalized = widget.normalized()
        val index = widgets.indexOfFirst { it.id == widget.id }
        return when {
            index >= 0 -> copy(widgets = widgets.toMutableList().apply { set(index, normalized) })
            widgets.size < MAX_WIDGETS -> copy(widgets = widgets + normalized)
            else -> this
        }
    }

    fun withoutWidget(id: String): Board =
        copy(widgets = widgets.filterNot { it.id == id }, layouts = layouts.mapValues { (_, layout) -> layout - id })

    /**
     * These [widgets], each made valid, placed by [layouts]; what the editor saves. A widget whose id another has
     * already taken is dropped, and so is every widget past [MAX_WIDGETS].
     */
    fun withWidgets(
        widgets: List<Widget>,
        layouts: Map<Orientation, Map<String, Placement>> = this.layouts,
    ): Board {
        val kept = widgets.distinctBy { it.id }.take(MAX_WIDGETS)
        val ids = kept.map { it.id }.toSet()
        return copy(
            widgets = kept.map { it.normalized() },
            layouts =
                layouts.mapValues { (_, layout) ->
                    layout.filterKeys { it in ids }.mapValues { (_, placement) -> placement.normalized() }
                },
        )
    }

    companion object {
        const val MAX_NAME_LENGTH = 40

        /** The most widgets a board holds; more would make it too long to draw. */
        const val MAX_WIDGETS = 40
    }
}

/** Which way up the screen is: taller than wide, or not. A board keeps a layout for each. */
enum class Orientation { PORTRAIT, LANDSCAPE }

/**
 * One tile on a [Board]: [datapoint] over the last [days] days for the accounts in [scope], drawn as [chart].
 * A blank [title] shows the datapoint's own name. [aggregation] turns a series into one number for a stat; null
 * uses the datapoint's default. Where it sits, and how big it is, is the board's [Board.layouts]. Over a board's
 * background, [opacity] lets it show through the card and [frosted] blurs the part behind the card; the
 * background itself stays sharp.
 */
@Serializable
data class Widget(
    val id: String,
    val datapoint: Datapoint,
    val chart: WidgetChart = datapoint.charts.first(),
    val title: String = "",
    val scope: WidgetScope = WidgetScope(),
    val aggregation: Aggregation? = null,
    val days: Int = DEFAULT_DAYS,
    val opacity: Float = 1f,
    val frosted: Boolean = false,
) {
    val effectiveAggregation: Aggregation get() = aggregation ?: datapoint.defaultAggregation

    /** This widget with every choice made valid for its datapoint, so a stored widget can always be drawn. */
    fun normalized(): Widget =
        copy(
            chart = chart.takeIf { it in datapoint.charts } ?: datapoint.charts.first(),
            title = title.trim().take(MAX_TITLE_LENGTH),
            aggregation = aggregation?.takeIf { datapoint.shape == DatapointShape.SERIES },
            days = days.takeIf { it in DAY_RANGES } ?: DEFAULT_DAYS,
            opacity = opacity.coerceIn(MIN_OPACITY, 1f),
        )

    companion object {
        const val DEFAULT_DAYS = 14
        const val MAX_TITLE_LENGTH = 60
        val DAY_RANGES = listOf(7, 14, 30, 90)
        const val MIN_OPACITY = 0.2f
    }
}

/** Which accounts a widget reads: all of the profile's, one provider's, or one account's. */
@Serializable
data class WidgetScope(
    val providerId: String? = null,
    val accountId: String? = null,
)

/**
 * How a widget is drawn. A new one is [defaultSpan] of the grid's columns wide in landscape, twice that in
 * portrait, and [defaultHeight] rows tall either way, until the user resizes it.
 */
enum class WidgetChart(
    val defaultSpan: Int,
    val defaultHeight: Int,
) {
    /** One number, e.g. "42 deploys". */
    STAT(QUARTER, BoardGrid.MIN_HEIGHT),
    LINE(HALF, CHART_HEIGHT),
    BARS(HALF, CHART_HEIGHT),

    /** The things counted, each with its status; tall enough to show a handful. */
    LIST(HALF, LIST_HEIGHT),

    /** A row of day cells per monitor, days with downtime marked; only for [Datapoint.UPTIME]. */
    STRIP(HALF, CHART_HEIGHT),
    ;

    /** How big a new widget drawn this way is when the screen is [orientation]: columns wide, rows tall. */
    fun defaultSize(orientation: Orientation): Pair<Int, Int> =
        when (orientation) {
            Orientation.LANDSCAPE -> defaultSpan
            Orientation.PORTRAIT -> (defaultSpan * 2).coerceAtMost(BoardGrid.COLUMNS)
        } to defaultHeight
}

private const val QUARTER = BoardGrid.COLUMNS / 4
private const val HALF = BoardGrid.COLUMNS / 2

/** Rows a chart starts with: two of the old, taller rows, enough for its axis and a week of marks. */
private const val CHART_HEIGHT = 4

/** Rows a list starts with: enough to show a handful of items. */
private const val LIST_HEIGHT = 6

/** How a series becomes one number for a [WidgetChart.STAT]. */
enum class Aggregation { SUM, AVERAGE, LATEST, MIN, MAX }

enum class ValueUnit { COUNT, MILLISECONDS, PERCENT, MONEY }

/** A [DatapointShape.SERIES] is a value per day; a [DatapointShape.SET] is a set of resources, counted or listed. */
enum class DatapointShape { SERIES, SET }

/** What a widget can show: everything the app already collects, as a daily series or a set of resources. */
enum class Datapoint(
    val shape: DatapointShape,
    val unit: ValueUnit,
    val defaultAggregation: Aggregation = Aggregation.SUM,
) {
    DEPLOYS(DatapointShape.SERIES, ValueUnit.COUNT),
    FAILED_DEPLOYS(DatapointShape.SERIES, ValueUnit.COUNT),
    CI_RUNS(DatapointShape.SERIES, ValueUnit.COUNT),
    FAILED_CI_RUNS(DatapointShape.SERIES, ValueUnit.COUNT),
    RESPONSE_TIME(DatapointShape.SERIES, ValueUnit.MILLISECONDS, Aggregation.AVERAGE),
    UPTIME(DatapointShape.SERIES, ValueUnit.PERCENT, Aggregation.AVERAGE),
    DAILY_COST(DatapointShape.SERIES, ValueUnit.MONEY),
    SITES(DatapointShape.SET, ValueUnit.COUNT),
    FAILING_SITES(DatapointShape.SET, ValueUnit.COUNT),
    DOMAINS(DatapointShape.SET, ValueUnit.COUNT),
    EXPIRING_DOMAINS(DatapointShape.SET, ValueUnit.COUNT),
    SERVERS(DatapointShape.SET, ValueUnit.COUNT),
    WORKERS(DatapointShape.SET, ValueUnit.COUNT),
    MONITORS(DatapointShape.SET, ValueUnit.COUNT),
    MONITORS_DOWN(DatapointShape.SET, ValueUnit.COUNT),
    ;

    /** The charts this datapoint can be drawn as, the default first. */
    val charts: List<WidgetChart>
        get() =
            when (shape) {
                DatapointShape.SERIES if this == UPTIME ->
                    listOf(WidgetChart.LINE, WidgetChart.STRIP, WidgetChart.BARS, WidgetChart.STAT)
                DatapointShape.SERIES ->
                    if (unit == ValueUnit.COUNT || unit == ValueUnit.MONEY) {
                        listOf(WidgetChart.BARS, WidgetChart.LINE, WidgetChart.STAT)
                    } else {
                        listOf(WidgetChart.LINE, WidgetChart.BARS, WidgetChart.STAT)
                    }
                DatapointShape.SET -> listOf(WidgetChart.STAT, WidgetChart.LIST)
            }
}
