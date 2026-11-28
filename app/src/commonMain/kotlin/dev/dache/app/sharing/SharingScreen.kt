package dev.dache.app.sharing

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.dache.app.profiles.profileName
import dev.dache.app.resources.Res
import dev.dache.app.resources.share_connect
import dev.dache.app.resources.share_copy_text
import dev.dache.app.resources.share_done
import dev.dache.app.resources.share_export_body
import dev.dache.app.resources.share_export_title
import dev.dache.app.resources.share_import_body
import dev.dache.app.resources.share_import_text
import dev.dache.app.resources.share_import_title
import dev.dache.app.resources.share_imported
import dev.dache.app.resources.share_needs_token
import dev.dache.app.resources.share_open_file
import dev.dache.app.resources.share_open_plugins
import dev.dache.app.resources.share_paste_label
import dev.dache.app.resources.share_plugins_to_install
import dev.dache.app.resources.share_preparing
import dev.dache.app.resources.share_qr_description
import dev.dache.app.resources.share_qr_too_large
import dev.dache.app.resources.share_save_file
import dev.dache.app.resources.share_scan
import dev.dache.app.resources.share_title
import dev.dache.app.ui.components.DacheOutlinedButton
import dev.dache.app.ui.components.DacheTextButton
import dev.dache.app.ui.layout.PageScaffold
import org.jetbrains.compose.resources.stringResource

/** What the sharing page can do; each import makes a new profile. */
interface SharingActions {
    fun saveFile()

    fun copyText()

    fun scan()

    fun openFile()

    fun importText(text: String)

    /** Puts the setup that arrived where [target] says. */
    fun importReceived(target: ImportTarget)

    /** Drops the setup that arrived without importing it. */
    fun cancelReceived()

    /** Opens the add-account form for [account]'s provider, to enter its token. */
    fun connect(account: SharedAccount)

    fun openPlugins()

    fun dismissResult()
}

/**
 * Sharing the active profile's setup and importing someone else's. [qrText] is the setup as a QR code carries
 * it, null while it's made; [message] says how the last action went. [received] is a setup that arrived and waits
 * to be told where it goes; [result] is the last import's, shown until dismissed.
 */
@Composable
fun SharingScreen(
    qrText: String?,
    message: String?,
    result: ImportResult?,
    actions: SharingActions,
    onOpenMenu: (() -> Unit)?,
    nearby: (@Composable () -> Unit)? = null,
    received: ReceivedSetup? = null,
) {
    PageScaffold(
        title = stringResource(Res.string.share_title),
        isRefreshing = false,
        onRefresh = {},
        onOpenMenu = onOpenMenu,
    ) {
        Heading(stringResource(Res.string.share_export_title))
        ExportCard(qrText, actions)
        nearby?.invoke()
        Heading(stringResource(Res.string.share_import_title))
        ImportCard(actions)
        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
    received?.let { ImportChoiceDialog(it, actions::importReceived, actions::cancelReceived) }
    result?.let { ImportResultDialog(it, actions) }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExportCard(
    qrText: String?,
    actions: SharingActions,
) {
    Card {
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.share_export_body), style = MaterialTheme.typography.bodyMedium)
            val code = remember(qrText) { qrText?.let(::qrCodeOf) }
            when {
                qrText == null -> Text(stringResource(Res.string.share_preparing))
                code == null ->
                    Text(
                        stringResource(Res.string.share_qr_too_large),
                        style = MaterialTheme.typography.bodySmall,
                    )
                else -> QrImage(code, stringResource(Res.string.share_qr_description))
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DacheOutlinedButton(onClick = actions::saveFile) { Text(stringResource(Res.string.share_save_file)) }
                DacheOutlinedButton(onClick = actions::copyText, enabled = qrText != null) {
                    Text(stringResource(Res.string.share_copy_text))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImportCard(actions: SharingActions) {
    var text by remember { mutableStateOf("") }
    Card {
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.share_import_body), style = MaterialTheme.typography.bodyMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DacheOutlinedButton(onClick = actions::scan) { Text(stringResource(Res.string.share_scan)) }
                DacheOutlinedButton(onClick = actions::openFile) { Text(stringResource(Res.string.share_open_file)) }
            }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(Res.string.share_paste_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            DacheTextButton(onClick = { actions.importText(text) }, enabled = text.isNotBlank()) {
                Text(stringResource(Res.string.share_import_text))
            }
        }
    }
}

/** [code] drawn dark on white with the quiet zone scanners need, whatever the theme. */
@Composable
fun QrImage(
    code: QrCode,
    description: String,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(QR_SIZE).semantics { contentDescription = description }) {
        drawRect(Color.White)
        val cells = code.size + QUIET_ZONE * 2
        val cell = size.minDimension / cells
        for (y in 0 until code.size) {
            for (x in 0 until code.size) {
                if (code[x, y]) {
                    drawRect(
                        Color.Black,
                        topLeft = Offset((x + QUIET_ZONE) * cell, (y + QUIET_ZONE) * cell),
                        // A hair over a cell, so neighbouring cells meet without seams.
                        size = Size(cell + SEAM, cell + SEAM),
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportResultDialog(
    result: ImportResult,
    actions: SharingActions,
) {
    AlertDialog(
        onDismissRequest = actions::dismissResult,
        title = { Text(stringResource(Res.string.share_imported, profileName(result.profile))) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (result.needsToken.isNotEmpty()) {
                    Text(stringResource(Res.string.share_needs_token), style = MaterialTheme.typography.bodyMedium)
                    result.needsToken.forEach { account ->
                        DacheTextButton(onClick = { actions.connect(account) }) {
                            Text(stringResource(Res.string.share_connect, account.provider, account.displayName))
                        }
                    }
                }
                if (result.pluginsToInstall.isNotEmpty()) {
                    Text(
                        stringResource(Res.string.share_plugins_to_install, result.pluginsToInstall.joinToString(", ")),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    DacheTextButton(
                        onClick = actions::openPlugins,
                    ) { Text(stringResource(Res.string.share_open_plugins)) }
                }
            }
        },
        confirmButton = {
            DacheTextButton(
                onClick = actions::dismissResult,
            ) { Text(stringResource(Res.string.share_done)) }
        },
    )
}

private val QR_SIZE = 240.dp
private const val QUIET_ZONE = 4
private const val SEAM = 0.5f
