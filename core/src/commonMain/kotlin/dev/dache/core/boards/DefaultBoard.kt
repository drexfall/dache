package dev.dache.core.boards

/**
 * The board every profile starts with, laid out like the overview it replaced: the four problem counters, then
 * activity charts, then the resources behind them. [newId] names each widget.
 */
fun defaultBoard(
    id: String,
    name: String,
    profileId: String,
    newId: () -> String,
): Board {
    // Landscape sizes: the problem counters four to a row, then charts and lists two to a row.
    val counter = WidgetChart.STAT.defaultSpan to WidgetChart.STAT.defaultHeight
    val chart = WidgetChart.LINE.defaultSpan to WidgetChart.LINE.defaultHeight
    val tall = WidgetChart.LIST.defaultSpan to WidgetChart.LIST.defaultHeight
    val narrowTall = WidgetChart.STAT.defaultSpan to WidgetChart.LIST.defaultHeight
    val sized =
        listOf(
            Triple(Datapoint.FAILING_SITES, Datapoint.FAILING_SITES.charts.first(), counter),
            Triple(Datapoint.MONITORS_DOWN, Datapoint.MONITORS_DOWN.charts.first(), counter),
            Triple(Datapoint.EXPIRING_DOMAINS, Datapoint.EXPIRING_DOMAINS.charts.first(), counter),
            Triple(Datapoint.FAILED_CI_RUNS, WidgetChart.STAT, counter),
            Triple(Datapoint.DEPLOYS, Datapoint.DEPLOYS.charts.first(), chart),
            Triple(Datapoint.CI_RUNS, Datapoint.CI_RUNS.charts.first(), chart),
            Triple(Datapoint.RESPONSE_TIME, Datapoint.RESPONSE_TIME.charts.first(), tall),
            Triple(Datapoint.UPTIME, WidgetChart.STRIP, tall),
            Triple(Datapoint.SITES, WidgetChart.LIST, tall),
            Triple(Datapoint.MONITORS, WidgetChart.LIST, tall),
            Triple(Datapoint.SERVERS, WidgetChart.LIST, narrowTall),
            Triple(Datapoint.WORKERS, WidgetChart.LIST, narrowTall),
            Triple(Datapoint.DOMAINS, WidgetChart.LIST, tall),
        ).map { (datapoint, chart, size) -> Widget(newId(), datapoint, chart).normalized() to size }
    val landscape = LinkedHashMap<String, Placement>()
    for ((widget, size) in sized) landscape[widget.id] = BoardGrid.firstFree(landscape.values, size.first, size.second)

    return Board(
        id = id,
        name = name,
        profileId = profileId,
        icon = BoardIcon.ofSymbol(BoardIcon.HOME),
        widgets = sized.map { it.first },
        layouts = mapOf(Orientation.LANDSCAPE to landscape),
    )
}
