package dev.dache.app.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import dev.dache.app.resources.Res
import dev.dache.app.resources.board_name_label
import dev.dache.app.resources.editor_board_section
import dev.dache.app.resources.editor_nothing_selected
import dev.dache.app.resources.widget_field_aggregation
import dev.dache.app.resources.widget_field_chart
import dev.dache.app.resources.widget_field_range
import dev.dache.app.resources.widget_field_scope
import dev.dache.app.resources.widget_field_title
import dev.dache.app.resources.widget_field_title_hint
import dev.dache.app.resources.widget_range_days
import dev.dache.app.resources.widget_remove
import dev.dache.app.resources.widget_scope_all
import dev.dache.app.resources.widget_scope_provider
import dev.dache.app.ui.components.DacheIconButton
import dev.dache.app.ui.theme.LocalChartColors
import dev.dache.core.boards.Aggregation
import dev.dache.core.boards.Board
import dev.dache.core.boards.DatapointShape
import dev.dache.core.boards.Widget
import dev.dache.core.boards.WidgetChart
import dev.dache.core.boards.WidgetScope
import dev.dache.core.dashboard.DashboardState
import org.jetbrains.compose.resources.stringResource

/**
 * The selected widget's settings, each a row of choices rather than a menu, so every option is in view. With
 * nothing selected it shows the board's name and icon, and how to get started. Its groups of settings sit side by
 * side as far as the width allows, so it works as a wide, short pane under the canvas as well as a narrow one.
 */
@Composable
fun WidgetProperties(
    state: BoardEditorState,
    dashboard: DashboardState,
    board: Board,
    actions: BoardActions,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val columns = ((maxWidth - PANE_PADDING * 2 + GROUP_GAP) / (GROUP_WIDTH + GROUP_GAP)).toInt().coerceAtLeast(1)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(PANE_PADDING),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val widget = state.selected
            if (widget == null) {
                BoardSection(board, actions, columns)
            } else {
                WidgetSection(widget, state, dashboard, columns, overBackground = board.background != null)
            }
        }
    }
}

/**
 * [groups] of settings in up to [columns] columns, filled in turn, each group kept together. One column stacks
 * them in order.
 */
@Composable
private fun Groups(
    columns: Int,
    groups: List<@Composable ColumnScope.() -> Unit>,
) {
    val used = columns.coerceIn(1, groups.size.coerceAtLeast(1))
    Row(horizontalArrangement = Arrangement.spacedBy(GROUP_GAP)) {
        for (column in 0 until used) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                groups.filterIndexed { index, _ -> index % used == column }.forEach { it() }
            }
        }
    }
}

@Composable
private fun BoardSection(
    board: Board,
    actions: BoardActions,
    columns: Int,
) {
    Text(stringResource(Res.string.editor_board_section), style = MaterialTheme.typography.titleSmall)
    Groups(
        columns,
        listOf(
            { BoardName(board, actions) },
            { BoardIconPicker(board.icon, onSelect = actions::setIcon) },
            {
                BackgroundPicker(
                    board.background,
                    onChange = actions::setBackground,
                    onUpload = actions::uploadBackground,
                )
            },
        ),
    )
}

@Composable
private fun BoardName(
    board: Board,
    actions: BoardActions,
) {
    // The field keeps what's typed. Following the saved name would put back an older one while a save is under
    // way, or the trimmed one, eating what was typed meanwhile.
    var name by remember(board.id) { mutableStateOf(board.name) }
    OutlinedTextField(
        value = name,
        onValueChange = {
            name = it.take(Board.MAX_NAME_LENGTH)
            if (name.isNotBlank() && name.trim() != board.name) actions.rename(name)
        },
        label = { Text(stringResource(Res.string.board_name_label)) },
        leadingIcon = { BoardIconImage(board.icon) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        stringResource(Res.string.editor_nothing_selected),
        style = MaterialTheme.typography.bodySmall,
        color = LocalChartColors.current.secondaryText,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WidgetSection(
    widget: Widget,
    state: BoardEditorState,
    dashboard: DashboardState,
    columns: Int,
    overBackground: Boolean,
) {
    val title = widget.displayTitle()
    val change = { next: Widget -> state.update(next) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            // With a title of its own, say what the widget shows; otherwise the title already does.
            if (widget.title.isNotBlank()) {
                Text(
                    stringResource(widget.datapoint.label),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalChartColors.current.secondaryText,
                )
            }
        }
        DacheIconButton(onClick = { state.remove(widget.id) }) {
            Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.widget_remove, title))
        }
    }
    val placement = state.layout[widget.id]
    Groups(
        columns,
        listOfNotNull(
            { WhatItShows(widget, change) },
            { AccountsField(widget, dashboard, change) },
            placement?.let { { LayoutFields(widget.id, title, it, state) } },
            // Only over a background is there anything to show through or frost.
            if (overBackground) ({ GlassFields(widget, change) }) else null,
        ),
    )
}

/** The widget's title, chart, range and how a stat sums up its series. */
@Composable
private fun WhatItShows(
    widget: Widget,
    change: (Widget) -> Unit,
) {
    // What's typed, as typed: the widget keeps its title trimmed, which would eat a space before the next word.
    var title by remember(widget.id) { mutableStateOf(widget.title) }
    OutlinedTextField(
        value = title,
        onValueChange = {
            title = it.take(Widget.MAX_TITLE_LENGTH)
            change(widget.copy(title = title))
        },
        label = { Text(stringResource(Res.string.widget_field_title)) },
        placeholder = {
            Text(
                stringResource(Res.string.widget_field_title_hint, stringResource(widget.datapoint.label)),
            )
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Field(stringResource(Res.string.widget_field_chart)) {
        Chips(widget.datapoint.charts, widget.chart, { stringResource(it.label) }) {
            // A widget the user hasn't resized takes the new chart's own size.
            change(widget.copy(chart = it))
        }
    }
    if (widget.datapoint.shape == DatapointShape.SERIES) {
        Field(stringResource(Res.string.widget_field_range)) {
            Chips(Widget.DAY_RANGES, widget.days, { stringResource(Res.string.widget_range_days, it) }) {
                change(widget.copy(days = it))
            }
        }
    }
    if (widget.datapoint.shape == DatapointShape.SERIES && widget.chart == WidgetChart.STAT) {
        Field(stringResource(Res.string.widget_field_aggregation)) {
            Chips(Aggregation.entries, widget.effectiveAggregation, { stringResource(it.label) }) {
                change(widget.copy(aggregation = it))
            }
        }
    }
}

@Composable
private fun AccountsField(
    widget: Widget,
    dashboard: DashboardState,
    change: (Widget) -> Unit,
) {
    Field(stringResource(Res.string.widget_field_scope)) {
        val scopes = scopeOptions(dashboard)
        Chips(scopes.map { it.first }, widget.scope, { scope -> scopes.first { it.first == scope }.second }) {
            change(widget.copy(scope = it))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
        }
    }
}

@Composable
internal fun Field(
    label: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        content()
    }
}

/** Every account together, each provider's accounts, then each account on its own. */
@Composable
private fun scopeOptions(state: DashboardState): List<Pair<WidgetScope, String>> {
    val all = listOf(WidgetScope() to stringResource(Res.string.widget_scope_all))
    val providers =
        state.accounts
            .map { it.providerId }
            .distinct()
            .sortedBy { it.displayName.lowercase() }
            .map { WidgetScope(providerId = it.id) to stringResource(Res.string.widget_scope_provider, it.displayName) }
    val accounts =
        state.accounts
            .sortedBy { "${it.providerId.displayName} ${it.displayName}".lowercase() }
            .map { WidgetScope(accountId = it.id) to "${it.providerId.displayName} · ${it.displayName}" }
    return all + providers + accounts
}

private val PANE_PADDING = 16.dp
private val GROUP_GAP = 24.dp

/** How wide a group of settings needs to be; the pane fits as many side by side as this allows. */
private val GROUP_WIDTH = 280.dp
