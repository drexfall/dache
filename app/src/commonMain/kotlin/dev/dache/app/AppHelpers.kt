package dev.dache.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dache.app.navigation.BackStack
import dev.dache.app.navigation.Destination
import dev.dache.app.navigation.current
import dev.dache.app.navigation.push
import dev.dache.app.security.LockAuthenticator

/** Asks for the device lock before something that hands over the user's access; null where there's no lock. */
@Composable
internal fun rememberLockConfirm(
    container: AppContainer,
    lockAuthenticator: LockAuthenticator?,
): (suspend () -> Boolean)? =
    remember(lockAuthenticator) {
        lockAuthenticator?.takeIf { it.isAvailable() }?.let { lock ->
            suspend { container.appLock.confirm(lock::authenticate) }
        }
    }

/** A nearby link opened from outside goes to the sharing page, which asks before receiving it. */
@Composable
internal fun OpenSharingForIncomingLinks(
    container: AppContainer,
    stackState: MutableState<BackStack>,
) {
    val incomingLink by container.incomingLinks.pending.collectAsStateWithLifecycle()
    LaunchedEffect(incomingLink) {
        val stack = stackState.value
        if (incomingLink != null && stack.current != Destination.ShareProfile) {
            stackState.value = stack.push(Destination.ShareProfile)
        }
    }
}
