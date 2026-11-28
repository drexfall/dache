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
import dev.dache.app.plugins.ProviderChoiceGate
import dev.dache.app.plugins.ProviderPickerViewModel
import dev.dache.app.security.LockAuthenticator
import kotlinx.coroutines.flow.map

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

/** [content] once there are providers to use; on the first launch, the provider picker comes first. */
@Composable
internal fun ChooseProvidersFirst(
    container: AppContainer,
    content: @Composable () -> Unit,
) {
    // Null until read, so the main pages don't flash up before the picker.
    val needed by remember(container) { container.needsProviderChoice.map<Boolean, Boolean?> { it } }
        .collectAsStateWithLifecycle(null)
    when (needed) {
        null -> Unit
        else -> ProviderChoiceGate(needed == true, viewModel = { ProviderPickerViewModel(container.plugins) }, content)
    }
}
