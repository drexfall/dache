package dev.dache.app.sharing

import androidx.compose.runtime.Composable

/** A QR code's [size] × [size] modules, row by row; true is dark. */
class QrCode(
    val size: Int,
    private val modules: BooleanArray,
) {
    operator fun get(
        x: Int,
        y: Int,
    ): Boolean = modules[y * size + x]
}

/** [text] as a QR code, or null when it's too long for one. */
expect fun qrCodeOf(text: String): QrCode?

/**
 * Returns a function that asks for a setup file and passes its text to [onOpened], or null when it can't be read
 * or is larger than [ProfileConfigCodec.MAX_SETUP_BYTES]. Nothing is called when the user cancels.
 */
@Composable
expect fun rememberSetupFileOpener(onOpened: (String?) -> Unit): () -> Unit

/**
 * Returns a function that asks where to save a setup, suggesting a file name, and writes the text there.
 * [onSaved] says whether it was written; nothing is called when the user cancels.
 */
@Composable
expect fun rememberSetupFileSaver(onSaved: (Boolean) -> Unit): (fileName: String, text: String) -> Unit

/**
 * Returns a function that scans a QR code, with the camera where the device has a scanner, otherwise from a
 * picture of one, and passes what it says to [onScanned], or null when no code could be read. Nothing is called
 * when the user cancels.
 */
@Composable
expect fun rememberQrScanner(onScanned: (String?) -> Unit): () -> Unit
