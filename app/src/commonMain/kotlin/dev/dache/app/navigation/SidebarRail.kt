package dev.dache.app.navigation

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import dev.dache.app.boards.BoardIconImage
import dev.dache.app.profiles.ProfileActions
import dev.dache.app.profiles.ProfileSwitcher
import dev.dache.app.resources.Res
import dev.dache.app.resources.nav_expand
import dev.dache.app.resources.nav_problems
import dev.dache.app.resources.nav_refresh_failed
import dev.dache.app.ui.components.ContextMenuArea
import dev.dache.app.ui.components.DacheIconButton
import dev.dache.core.boards.Board
import dev.dache.core.dashboard.DashboardState
import dev.dache.core.dashboard.DashboardSummary
import dev.dache.core.model.Profiles
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

/** How wide the collapsed sidebar is: room for one icon with its badge. */
val SIDEBAR_RAIL_WIDTH = 80.dp

/**
 * The collapsed sidebar: the same boards, accounts and profile as icons, each named on hover and to screen
 * readers, with its problem count as a badge. A right click offers the same menu as the full sidebar.
 * [onExpand] widens it again.
 */
@Composable
internal fun SidebarRail(
    state: DashboardState,
    current: Destination,
    onSelect: (Destination) -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    profiles: Profiles = Profiles(),
    profileActions: ProfileActions = ProfileActions.None,
    boards: List<Board> = emptyList(),
    onEditProfile: () -> Unit = {},
    onShareProfile: () -> Unit = {},
    onOpenPreferences: () -> Unit = {},
) {
    Column(
        modifier.fillMaxHeight().width(SIDEBAR_RAIL_WIDTH).padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DacheIconButton(onClick = onExpand, modifier = Modifier.padding(bottom = 12.dp)) {
            Icon(Icons.Filled.Menu, contentDescription = stringResource(Res.string.nav_expand))
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            boards.forEachIndexed { index, board ->
                val destination = Destination.Board(board.id)
                val home = index == 0
                ContextMenuArea(boardMenu(board, onSelect)) { menuActions ->
                    RailItem(
                        label = board.name,
                        selected = current == destination || (home && current == Destination.Home),
                        onClick = { onSelect(destination) },
                        problems = if (home) state.summary.problemCount else 0,
                        modifier = menuActions,
                    ) { BoardIconImage(board.icon) }
                }
            }
            if (state.accounts.isNotEmpty()) HorizontalDivider(Modifier.width(32.dp).padding(vertical = 8.dp))
            val now = Clock.System.now()
            state.accounts.forEach { account ->
                val result = state.results.firstOrNull { it.account.id == account.id }
                val problems = result?.snapshot?.let { DashboardSummary.from(listOf(it), now).problemCount } ?: 0
                ContextMenuArea(accountMenu(account, onSelect)) { menuActions ->
                    RailItem(
                        label = "${account.providerId.displayName} · ${account.displayName}",
                        // An account's pages and resources light up their account, as in the full sidebar.
                        selected = current.accountId == account.id,
                        onClick = { onSelect(Destination.Account(account.id)) },
                        problems = problems,
                        failed = result?.error != null,
                        modifier = menuActions,
                    ) { ProviderAvatar(account.providerId, accountId = account.id) }
                }
            }
        }
        ProfileSwitcher(
            profiles = profiles,
            accountCount = state.accounts.size,
            actions = profileActions,
            onEditProfile = onEditProfile,
            onShareProfile = onShareProfile,
            onOpenPreferences = onOpenPreferences,
            compact = true,
        )
    }
}

/** One icon in the rail, named by [label] on hover and to screen readers, with a problem badge. */
@Composable
private fun RailItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    problems: Int,
    modifier: Modifier = Modifier,
    failed: Boolean = false,
    icon: @Composable () -> Unit,
) {
    val failedLabel = stringResource(Res.string.nav_refresh_failed)
    val problemsLabel = stringResource(Res.string.nav_problems, problems)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box {
        NavigationRailItem(
            selected = selected,
            onClick = onClick,
            interactionSource = interaction,
            modifier =
                modifier.semantics {
                    contentDescription =
                        when {
                            failed -> "$label, $failedLabel"
                            problems > 0 -> "$label, $problemsLabel"
                            else -> label
                        }
                },
            icon = {
                BadgedBox(
                    badge = {
                        when {
                            failed -> Badge(containerColor = MaterialTheme.colorScheme.error)
                            problems > 0 ->
                                Badge {
                                    Text(problems.toString(), modifier = Modifier.clearAndSetSemantics { })
                                }
                        }
                    },
                ) { icon() }
            },
        )
        // The name beside the icon while the pointer rests on it; screen readers get it from the description.
        if (hovered) {
            Popup(popupPositionProvider = BesideAnchor) {
                Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).clearAndSetSemantics { },
                    )
                }
            }
        }
    }
}

/** Places a popup just right of its anchor, centred on it vertically. */
private object BesideAnchor : PopupPositionProvider {
    private const val GAP = 8

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset =
        IntOffset(
            x = anchorBounds.right + GAP,
            y = anchorBounds.top + (anchorBounds.height - popupContentSize.height) / 2,
        )
}
