package dev.dache.app.preferences

import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import dev.dache.app.actions.WriteLogCard
import dev.dache.app.resources.Res
import dev.dache.app.resources.pref_confirm_links
import dev.dache.app.resources.pref_confirm_links_body
import dev.dache.app.resources.preferences_title
import dev.dache.app.ui.components.OpenInNewIcon
import dev.dache.app.ui.layout.PageScaffold
import dev.dache.core.actions.WriteLogEntry
import org.jetbrains.compose.resources.stringResource

/**
 * What applies on this device whichever profile is active: asking before links open, the platform's security
 * settings ([securityCard], e.g. the app lock), and the writes Dache has sent ([writeLog], newest first).
 */
@Composable
fun PreferencesScreen(
    confirmExternalLinks: Boolean,
    onConfirmExternalLinksChange: (Boolean) -> Unit,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onOpenMenu: (() -> Unit)?,
    securityCard: (@Composable () -> Unit)? = null,
    writeLog: List<WriteLogEntry> = emptyList(),
) {
    PageScaffold(
        title = stringResource(Res.string.preferences_title),
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        onOpenMenu = onOpenMenu,
    ) {
        ConfirmLinksCard(confirmExternalLinks, onConfirmExternalLinksChange)
        securityCard?.invoke()
        WriteLogCard(writeLog)
    }
}

/** Lets the user turn the "leave the app?" prompt back on after choosing "Don't ask again". */
@Composable
private fun ConfirmLinksCard(
    confirmExternalLinks: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Card {
        ListItem(
            modifier = Modifier.toggleable(value = confirmExternalLinks, role = Role.Switch, onValueChange = onChange),
            headlineContent = { Text(stringResource(Res.string.pref_confirm_links)) },
            supportingContent = { Text(stringResource(Res.string.pref_confirm_links_body)) },
            leadingContent = { Icon(OpenInNewIcon, contentDescription = null) },
            trailingContent = { Switch(checked = confirmExternalLinks, onCheckedChange = null) },
        )
    }
}
