package dev.dache.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dache.app.navigation.Destination
import dev.dache.app.resources.Res
import dev.dache.app.resources.nearby_receiving
import dev.dache.app.resources.profile_default
import dev.dache.app.resources.share_copied
import dev.dache.app.resources.share_no_code
import dev.dache.app.resources.share_not_setup
import dev.dache.app.resources.share_save_failed
import dev.dache.app.resources.share_saved
import dev.dache.app.resources.share_unreadable
import dev.dache.app.sharing.ImportResult
import dev.dache.app.sharing.ImportTarget
import dev.dache.app.sharing.IncludeTokensDialog
import dev.dache.app.sharing.IncomingLinkDialog
import dev.dache.app.sharing.NearbyCard
import dev.dache.app.sharing.NearbySender
import dev.dache.app.sharing.NearbySending
import dev.dache.app.sharing.ProfileConfig
import dev.dache.app.sharing.ProfileConfigCodec
import dev.dache.app.sharing.ReceivedSetup
import dev.dache.app.sharing.SharedAccount
import dev.dache.app.sharing.SharingActions
import dev.dache.app.sharing.SharingScreen
import dev.dache.app.sharing.isNearbyLink
import dev.dache.app.sharing.nearbyHostOf
import dev.dache.app.sharing.receiveNearby
import dev.dache.app.sharing.rememberQrScanner
import dev.dache.app.sharing.rememberSetupFileOpener
import dev.dache.app.sharing.rememberSetupFileSaver
import dev.dache.app.sharing.uniqueName
import dev.dache.app.ui.components.rememberTextCopier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString

/**
 * The sharing page for the active profile. Its QR code and copied text leave out uploaded backgrounds, to stay
 * small; a saved file keeps them. Neither carries a token: only a nearby transfer can, when asked to.
 * [onConnect] opens the add-account form for an imported account that needs its token; [open] goes to other pages.
 */
@Composable
internal fun SharingPage(
    container: AppContainer,
    onOpenMenu: (() -> Unit)?,
    open: (Destination) -> Unit,
    onConnect: (SharedAccount) -> Unit,
    confirmWithLock: (suspend () -> Boolean)? = null,
) {
    val sharing = container.configSharing
    val scope = rememberCoroutineScope()
    val copier = rememberTextCopier()

    // A nearby link holds the key to what it sends.
    val linkCopier = rememberTextCopier(sensitive = true)
    var message by remember { mutableStateOf<String?>(null) }
    var includeTokens by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ImportResult?>(null) }
    val sender =
        remember {
            NearbySender(container.scope, payload = { tokens ->
                ProfileConfigCodec.toText(sharing.export(tokens)).encodeToByteArray()
            })
        }
    val sending by sender.state.collectAsState()
    // A code from the moment the page opens, and a new one after an import switches profiles; leaving ends it.
    LaunchedEffect(sender, result) {
        // An import switched profiles: its tokens weren't the ones the user agreed to send.
        if (result != null) includeTokens = false
        sender.start(includeTokens)
    }
    // Asking for tokens to go in, on a device that has no screen lock to ask for instead.
    var askingTokens by remember { mutableStateOf(false) }
    val sendTokens = {
        includeTokens = true
        // The code on screen must carry what the switch says.
        sender.start(true)
    }
    DisposableEffect(sender) { onDispose { sender.stop() } }
    // A setup that arrived, waiting for the user to say where it goes.
    var arrived by remember { mutableStateOf<Pair<ProfileConfig, ReceivedSetup>?>(null) }
    // Made again after an import, which switches to the new profile.
    val qrText by produceState<String?>(null, result) {
        value =
            withContext(Dispatchers.Default) {
                ProfileConfigCodec.toText(sharing.export(includeTokens = false).withoutImages())
            }
    }

    fun importText(text: String?) {
        scope.launch {
            if (text == null) {
                message = getString(Res.string.share_unreadable)
                return@launch
            }
            // Reaching the other device can take a few seconds.
            val parsed = readSetup(text.trim()) { message = getString(Res.string.nearby_receiving) }
            parsed.fold(
                onSuccess = {
                    message = null
                    arrived = it to receivedSetup(container, it)
                },
                onFailure = { message = it.message ?: getString(Res.string.share_not_setup) },
            )
        }
    }

    val saver =
        rememberSetupFileSaver { saved ->
            scope.launch { message = getString(if (saved) Res.string.share_saved else Res.string.share_save_failed) }
        }
    // Opening and saving files go to another app's screen; an errand keeps the app lock from closing this page
    // meanwhile. Scanning stays in the app.
    val errand = container.appLock::onErrand
    val opener = rememberSetupFileOpener(::importText)
    val scanner =
        rememberQrScanner { scanned ->
            if (scanned == null) scope.launch { message = getString(Res.string.share_no_code) } else importText(scanned)
        }

    if (askingTokens) {
        IncludeTokensDialog(
            onConfirm = {
                askingTokens = false
                sendTokens()
            },
            onCancel = { askingTokens = false },
        )
    }

    val incomingLink by container.incomingLinks.pending.collectAsStateWithLifecycle()
    incomingLink?.let { link ->
        IncomingLinkDialog(
            host = nearbyHostOf(link) ?: link,
            onReceive = {
                container.incomingLinks.clear()
                importText(link)
            },
            onCancel = container.incomingLinks::clear,
        )
    }

    SharingScreen(
        qrText = qrText,
        message = message,
        result = result,
        received = arrived?.second,
        onOpenMenu = onOpenMenu,
        nearby = {
            NearbyCard(
                sending = sending,
                includeTokens = includeTokens,
                onIncludeTokens = { on ->
                    scope.launch {
                        when (tokenSwitch(on, confirmWithLock)) {
                            TokenSwitch.OFF -> {
                                includeTokens = false
                                sender.start(false)
                            }
                            TokenSwitch.ON -> sendTokens()
                            TokenSwitch.ASK -> askingTokens = true
                            TokenSwitch.REFUSED -> Unit
                        }
                    }
                },
                onRestart = { sender.start(includeTokens) },
                onStop = sender::stop,
                onCopyLink = { (sending as? NearbySending.Waiting)?.link?.let(linkCopier::copy) },
            )
        },
        actions =
            object : SharingActions {
                override fun saveFile() {
                    scope.launch {
                        val config = sharing.export(includeTokens = false)
                        errand()
                        saver("dache-${config.name.ifBlank { "profile" }}.json", ProfileConfigCodec.toJson(config))
                    }
                }

                override fun copyText() {
                    qrText?.let { text ->
                        copier.copy(text)
                        scope.launch { message = getString(Res.string.share_copied) }
                    }
                }

                override fun scan() = scanner()

                override fun openFile() {
                    errand()
                    opener()
                }

                override fun importText(text: String) = importText(text as String?)

                override fun connect(account: SharedAccount) = onConnect(account)

                override fun openPlugins() = open(Destination.Plugins)

                override fun importReceived(target: ImportTarget) {
                    val config = arrived?.first ?: return
                    arrived = null
                    scope.launch {
                        runCatching { sharing.import(config, target) }
                            .onSuccess { result = it }
                            .onFailure { message = it.message ?: getString(Res.string.share_not_setup) }
                    }
                }

                override fun cancelReceived() {
                    arrived = null
                }

                override fun dismissResult() {
                    result = null
                }
            },
    )
}

/** [config] with this device's profiles to choose from, and the name a new profile for it would get here. */
private suspend fun receivedSetup(
    container: AppContainer,
    config: ProfileConfig,
): ReceivedSetup {
    val default = getString(Res.string.profile_default)
    val profiles =
        container.accountRepository.profiles
            .first()
            .all
    val name = config.name.ifBlank { default }
    return ReceivedSetup(name, uniqueName(name, profiles.map { it.name.ifBlank { default } }.toSet()), profiles)
}

/** What turning the include-tokens switch [on] or off comes to. */
internal enum class TokenSwitch { OFF, ON, ASK, REFUSED }

/**
 * Off at once; on only past the device lock, through [confirmWithLock], since whoever scans the code can act as
 * the user with them. Without a lock to ask for, the user is asked in the app instead.
 */
internal suspend fun tokenSwitch(
    on: Boolean,
    confirmWithLock: (suspend () -> Boolean)?,
): TokenSwitch =
    when {
        !on -> TokenSwitch.OFF
        confirmWithLock == null -> TokenSwitch.ASK
        confirmWithLock() -> TokenSwitch.ON
        else -> TokenSwitch.REFUSED
    }

/**
 * The setup in [text]: a nearby link to fetch, after [onReceiving], a file's JSON, or a code's text. Only a nearby
 * transfer, which the user started on both devices, may bring tokens; a file or a code anyone could have made
 * loses any it has, so its accounts wait for the user's own.
 */
private suspend fun readSetup(
    text: String,
    onReceiving: suspend () -> Unit,
): Result<ProfileConfig> =
    when {
        isNearbyLink(text) -> {
            onReceiving()
            receiveNearby(text).mapCatching { bytes ->
                withContext(Dispatchers.Default) { ProfileConfigCodec.fromText(bytes.decodeToString()).getOrThrow() }
            }
        }
        text.startsWith("{") -> withContext(Dispatchers.Default) { ProfileConfigCodec.fromJson(text) }.withoutTokens()
        else -> withContext(Dispatchers.Default) { ProfileConfigCodec.fromText(text) }.withoutTokens()
    }

private fun Result<ProfileConfig>.withoutTokens(): Result<ProfileConfig> = map { it.withoutTokens() }
