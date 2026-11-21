package dev.dache.app.navigation

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.dache.app.ui.layout.FormFactor
import dev.dache.app.ui.layout.LocalOverBackground
import kotlinx.coroutines.launch

/**
 * The page with the sidebar beside it on wide screens, in a drawer on narrow ones, or on its own when
 * [fullScreen]. Back closes an open drawer before it leaves the page. On a wide screen the sidebar's button
 * narrows it to a rail of icons and back; in a drawer, the button closes the drawer.
 */
@Composable
fun NavigationFrame(
    fullScreen: Boolean,
    formFactor: FormFactor,
    stackState: MutableState<BackStack>,
    backRequests: BackRequests?,
    sidebar: @Composable (onPicked: () -> Unit, collapsed: Boolean, onToggleCollapsed: () -> Unit) -> Unit,
    page: @Composable (onOpenMenu: (() -> Unit)?) -> Unit,
) {
    when {
        fullScreen -> {
            BackNavigation(stackState, backRequests, closeDrawer = null)
            page(null)
        }
        formFactor == FormFactor.EXPANDED -> {
            var collapsed by rememberSaveable { mutableStateOf(false) }
            BackNavigation(stackState, backRequests, closeDrawer = null)
            PermanentNavigationDrawer(
                drawerContent = {
                    val width by animateDpAsState(if (collapsed) SIDEBAR_RAIL_WIDTH else SIDEBAR_WIDTH)
                    // Over a board's background the sidebar is see-through, like the page beside it.
                    val over = LocalOverBackground.current
                    val sheet = if (over) Color.Transparent else DrawerDefaults.standardContainerColor
                    PermanentDrawerSheet(Modifier.width(width), drawerContainerColor = sheet) {
                        sidebar({}, collapsed, { collapsed = !collapsed })
                    }
                },
            ) { page(null) }
        }
        else -> {
            val drawerState = rememberDrawerState(DrawerValue.Closed)
            val scope = rememberCoroutineScope()
            val closeDrawer: (() -> Unit)? =
                if (drawerState.isOpen) ({ scope.launch { drawerState.close() } }) else null
            BackNavigation(stackState, backRequests, closeDrawer)
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet {
                        val close = {
                            scope.launch { drawerState.close() }
                            Unit
                        }
                        sidebar(close, false, close)
                    }
                },
            ) { page { scope.launch { drawerState.open() } } }
        }
    }
}

private val SIDEBAR_WIDTH = 280.dp
