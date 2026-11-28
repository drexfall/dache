package dev.dache.app.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.dache.app.resources.Res
import dev.dache.app.resources.action_retry
import dev.dache.app.resources.providers_body
import dev.dache.app.resources.providers_continue
import dev.dache.app.resources.providers_install_failed
import dev.dache.app.resources.providers_installing
import dev.dache.app.resources.providers_loading
import dev.dache.app.resources.providers_title
import dev.dache.app.resources.providers_unreachable_body
import dev.dache.app.resources.providers_unreachable_title
import dev.dache.app.ui.components.DacheButton
import dev.dache.app.ui.components.EmptyState
import dev.dache.plugin.api.IndexEntry
import dev.dache.plugin.registry.PluginManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Where picking the first providers stands. */
sealed interface ProviderPick {
    /** Reading the registry's index. */
    data object Loading : ProviderPick

    /** The registry couldn't be reached or didn't verify; the app has nothing to use until it can be. */
    data class Unreachable(
        val reason: String?,
    ) : ProviderPick

    /** The registry's plugins to choose from, [selected] by id. [failed] says the last install didn't go through. */
    data class Choosing(
        val entries: List<IndexEntry>,
        val selected: Set<String> = emptySet(),
        val installing: Boolean = false,
        val failed: Boolean = false,
    ) : ProviderPick
}

/**
 * The first launch's choice of providers. The app ships no plugins, so it reads the signed registry's index, and
 * installs the plugins the user picks; until then there is nothing to show.
 */
class ProviderPickerViewModel(
    private val plugins: PluginManager,
) : ViewModel() {
    private val current = MutableStateFlow<ProviderPick>(ProviderPick.Loading)
    val state: StateFlow<ProviderPick> = current.asStateFlow()

    init {
        load()
    }

    /** Reads the registry again, as on first showing or after it couldn't be reached. */
    fun load() {
        current.value = ProviderPick.Loading
        viewModelScope.launch {
            current.value =
                plugins.checkRegistry().fold(
                    onSuccess = { index -> ProviderPick.Choosing(index.plugins.sortedBy { it.name.lowercase() }) },
                    onFailure = { ProviderPick.Unreachable(it.message) },
                )
        }
    }

    fun toggle(id: String) {
        current.update { state ->
            if (state !is ProviderPick.Choosing || state.installing) return@update state
            state.copy(selected = if (id in state.selected) state.selected - id else state.selected + id)
        }
    }

    /** Installs the picked plugins; once they're in, the app leaves this screen by itself. */
    fun install() {
        val choosing = current.value as? ProviderPick.Choosing ?: return
        if (choosing.selected.isEmpty() || choosing.installing) return
        current.value = choosing.copy(installing = true, failed = false)
        viewModelScope.launch {
            plugins.installFromRegistry(choosing.selected).onFailure {
                current.value = choosing.copy(installing = false, failed = true)
            }
        }
    }
}

/**
 * Picks the providers the user works with, from the registry, on the app's first launch. Each is a plugin; more
 * can be added, and these removed, from Plugins later.
 */
@Composable
fun ProviderPickerScreen(
    state: ProviderPick,
    onToggle: (String) -> Unit,
    onContinue: () -> Unit,
    onRetry: () -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    stringResource(Res.string.providers_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Text(stringResource(Res.string.providers_body), style = MaterialTheme.typography.bodyMedium)
                when (state) {
                    ProviderPick.Loading -> Waiting(stringResource(Res.string.providers_loading))
                    is ProviderPick.Unreachable ->
                        EmptyState(
                            icon = Icons.Filled.Warning,
                            title = stringResource(Res.string.providers_unreachable_title),
                            body = stringResource(Res.string.providers_unreachable_body),
                        ) { DacheButton(onClick = onRetry) { Text(stringResource(Res.string.action_retry)) } }
                    is ProviderPick.Choosing -> Choices(state, onToggle, onContinue)
                }
            }
        }
    }
}

@Composable
private fun Choices(
    state: ProviderPick.Choosing,
    onToggle: (String) -> Unit,
    onContinue: () -> Unit,
) {
    Card {
        Column {
            state.entries.forEach { entry ->
                val checked = entry.id in state.selected
                ListItem(
                    modifier =
                        Modifier.toggleable(
                            value = checked,
                            enabled = !state.installing,
                            role = Role.Checkbox,
                            onValueChange = { onToggle(entry.id) },
                        ),
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = null,
                            enabled = !state.installing,
                        )
                    },
                    headlineContent = { Text(entry.name) },
                    supportingContent = {
                        Text(
                            listOfNotNull(
                                entry.publisher,
                                entry.capabilities.joinToString { capabilityLabel(it) }.ifEmpty { null },
                            ).joinToString(" · "),
                        )
                    },
                )
            }
        }
    }
    if (state.failed) {
        Text(
            stringResource(Res.string.providers_install_failed),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (state.installing) {
        Waiting(stringResource(Res.string.providers_installing))
    } else {
        DacheButton(onClick = onContinue, enabled = state.selected.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(Res.string.providers_continue, state.selected.size))
        }
    }
}

@Composable
private fun Waiting(label: String) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator()
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * [content], once the user has providers to use: on the first launch, the picker comes first. [needed] says
 * whether it still has to, and [viewModel] runs the picker.
 */
@Composable
fun ProviderChoiceGate(
    needed: Boolean,
    viewModel: () -> ProviderPickerViewModel,
    content: @Composable () -> Unit,
) {
    if (!needed) {
        content()
        return
    }
    val picker =
        androidx.lifecycle.viewmodel.compose
            .viewModel { viewModel() }
    val state by picker.state.collectAsStateWithLifecycle()
    ProviderPickerScreen(state, picker::toggle, picker::install, picker::load)
}
