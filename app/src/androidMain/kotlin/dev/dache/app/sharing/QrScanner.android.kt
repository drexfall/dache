package dev.dache.app.sharing

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.dache.app.resources.Res
import dev.dache.app.resources.scan_allow
import dev.dache.app.resources.scan_camera_denied
import dev.dache.app.resources.scan_camera_needed
import dev.dache.app.resources.scan_close
import dev.dache.app.resources.scan_hint
import dev.dache.app.resources.scan_no_camera
import dev.dache.app.resources.scan_open_settings
import dev.dache.app.ui.components.DacheButton
import dev.dache.app.ui.components.DacheIconButton
import org.jetbrains.compose.resources.stringResource
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Scans in the app: a full-screen camera view that reads frames with ZXing and closes on the first code. The camera
 * permission is asked for when Scan is tapped; the app never leaves for another app's scanner, so the app lock
 * doesn't come down in between.
 */
@Composable
actual fun rememberQrScanner(onScanned: (String?) -> Unit): () -> Unit {
    val callback = rememberUpdatedState(onScanned)
    var open by rememberSaveable { mutableStateOf(false) }
    if (open) {
        QrScannerDialog(
            onDismiss = { open = false },
            onScanned = {
                open = false
                callback.value(it)
            },
        )
    }
    return remember { { open = true } }
}

private enum class CameraAccess { ASKING, GRANTED, DENIED, UNAVAILABLE }

@Composable
private fun QrScannerDialog(
    onDismiss: () -> Unit,
    onScanned: (String) -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
            val context = LocalContext.current
            var access by remember {
                mutableStateOf(if (context.hasCameraPermission()) CameraAccess.GRANTED else CameraAccess.ASKING)
            }
            val permission =
                rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                    access = if (granted) CameraAccess.GRANTED else CameraAccess.DENIED
                }
            LaunchedEffect(Unit) { if (access == CameraAccess.ASKING) permission.launch(Manifest.permission.CAMERA) }
            // Back from Settings with the camera allowed.
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                if (access == CameraAccess.DENIED && context.hasCameraPermission()) access = CameraAccess.GRANTED
            }
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                when (access) {
                    CameraAccess.GRANTED -> {
                        CameraView(
                            onScanned = onScanned,
                            onUnavailable = { access = CameraAccess.UNAVAILABLE },
                            modifier = Modifier.fillMaxSize(),
                        )
                        Message(stringResource(Res.string.scan_hint), Modifier.align(Alignment.BottomCenter))
                    }
                    CameraAccess.ASKING ->
                        Message(
                            stringResource(Res.string.scan_camera_needed),
                            Modifier.align(Alignment.Center),
                        )
                    CameraAccess.DENIED -> Denied(context, onAllow = { permission.launch(Manifest.permission.CAMERA) })
                    CameraAccess.UNAVAILABLE ->
                        Message(
                            stringResource(Res.string.scan_no_camera),
                            Modifier.align(Alignment.Center),
                        )
                }
                DacheIconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(Res.string.scan_close))
                }
            }
        }
    }
}

@Composable
private fun Message(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
        modifier = modifier.padding(24.dp),
    )
}

/** Asks again while Android still lets it; after "Don't ask again", only Settings can turn the camera on. */
@Composable
private fun Denied(
    context: Context,
    onAllow: () -> Unit,
) {
    val canAsk = context.findActivity()?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (canAsk) {
            Message(stringResource(Res.string.scan_camera_needed))
            DacheButton(onClick = onAllow) { Text(stringResource(Res.string.scan_allow)) }
        } else {
            Message(stringResource(Res.string.scan_camera_denied))
            DacheButton(onClick = { context.openAppSettings() }) { Text(stringResource(Res.string.scan_open_settings)) }
        }
    }
}

/** The camera's preview, with each frame read for a QR code; [onScanned] gets the first one, on the main thread. */
@Composable
private fun CameraView(
    onScanned: (String) -> Unit,
    onUnavailable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val onCode = rememberUpdatedState(onScanned)
    val onNoCamera = rememberUpdatedState(onUnavailable)
    // TextureView-backed, which draws reliably inside a dialog's window.
    val previewView =
        remember {
            PreviewView(context).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }
        }
    DisposableEffect(lifecycleOwner) {
        val main = ContextCompat.getMainExecutor(context)
        val frames = Executors.newSingleThreadExecutor()
        val found = AtomicBoolean(false)
        var disposed = false
        var provider: ProcessCameraProvider? = null
        val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
        // Dense codes need the detail: up to 1080p, dropping frames the reader can't keep up with.
        val analysis =
            ImageAnalysis
                .Builder()
                .setResolutionSelector(
                    ResolutionSelector
                        .Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(ANALYSIS_WIDTH, ANALYSIS_HEIGHT),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                            ),
                        ).build(),
                ).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
        val reader = FrameReader()
        analysis.setAnalyzer(frames) { image ->
            val text = image.use(reader::read)
            if (text != null && found.compareAndSet(false, true)) main.execute { if (!disposed) onCode.value(text) }
        }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (disposed) return@addListener
            @Suppress("TooGenericExceptionCaught", "SwallowedException")
            try {
                val cameras = future.get()
                val selector =
                    listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
                        .firstOrNull(cameras::hasCamera)
                if (selector == null) {
                    onNoCamera.value()
                } else {
                    cameras.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                    provider = cameras
                }
            } catch (e: Exception) {
                // No camera service, the camera taken by another app, or a camera that won't open.
                onNoCamera.value()
            }
        }, main)
        onDispose {
            disposed = true
            provider?.unbind(preview, analysis)
            analysis.clearAnalyzer()
            frames.shutdown()
        }
    }
    AndroidView(factory = { previewView }, modifier = modifier)
}

/** Reads a frame's brightness plane, which is all a QR code needs, reusing one buffer across frames. */
private class FrameReader {
    private var buffer = ByteArray(0)

    fun read(image: ImageProxy): String? {
        val plane = image.planes[0]
        val width = image.width
        val height = image.height
        if (buffer.size != width * height) buffer = ByteArray(width * height)
        val data = plane.buffer
        // Rows can be padded past the image's width; copy each without its padding.
        for (row in 0 until height) {
            data.position(row * plane.rowStride)
            data.get(buffer, row * width, width)
        }
        return readQrLuminance(buffer, width, height)
    }
}

private fun Context.hasCameraPermission() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun Context.openAppSettings() {
    startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

private const val ANALYSIS_WIDTH = 1920
private const val ANALYSIS_HEIGHT = 1080
