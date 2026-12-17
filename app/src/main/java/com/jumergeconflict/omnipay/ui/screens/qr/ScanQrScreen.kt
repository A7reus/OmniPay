package com.jumergeconflict.omnipay.ui.screens.qr

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.ui.components.Mascot
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.QrPayload
import kotlinx.coroutines.delay
import java.util.concurrent.Executors

@Composable
fun ScanQrScreen(c: AppContainer, onScanned: () -> Unit) {
    val context = LocalContext.current
    val lang = LocalLang.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var denied by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; denied = !it }

    val onCode: (String) -> Unit = { raw ->
        if (!done) {
            if (QrPayload.parse(raw) != null) {
                done = true
                c.ui.scannedQr.value = raw
                onScanned()
            } else if (error == null) {
                error = Errors.INVALID_QR.text(lang)
                c.say(Errors.INVALID_QR.text(lang))
            }
        }
    }
    LaunchedEffect(error) { if (error != null) { delay(4000); error = null } }

    val scanner = remember { BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()) }
    DisposableEffect(Unit) { onDispose { scanner.close() } }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) runCatching { InputImage.fromFilePath(context, uri) }.onSuccess { image ->
            scanner.process(image)
                .addOnSuccessListener { codes -> onCode(codes.firstOrNull()?.rawValue.orEmpty()) }
                .addOnFailureListener { onCode("") }
        }.onFailure { onCode("") }
    }
    val pick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    ScreenSummary(c.ui, tr("QR স্ক্যান স্ক্রিন। ক্যামেরা QR কোডের দিকে ধরুন, নিজে থেকেই স্ক্যান হবে।", "Scan QR. Point the camera at a QR code and it scans by itself."))
    OmniScaffold(Screen.SCAN_QR.title(lang)) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (granted) {
                CameraPreview(scanner, onCode)
                ScanFrame()
                Surface(Modifier.align(Alignment.TopCenter).padding(20.dp), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    Text(
                        error ?: tr("OmniPay QR কোডটা ফ্রেমের ভেতরে ধরুন", "Hold an OmniPay QR code inside the frame"),
                        Modifier.padding(horizontal = 20.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center,
                    )
                }
                SecondaryButton(tr("গ্যালারি থেকে নিন", "Pick from gallery"), pick, Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 20.dp, end = 108.dp))
            } else {
                Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    Mascot(112.dp)
                    Text(
                        error ?: tr("QR কোড স্ক্যান করতে ক্যামেরার পারমিশন লাগবে। কোনো ছবি সেভ করা হয় না।", "Scanning a QR code needs the camera. No pictures are saved."),
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
                    )
                    if (denied) PrimaryButton(tr("অ্যাপ সেটিংস খুলুন", "Open app settings"), {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                    }) else PrimaryButton(tr("ক্যামেরা চালু করুন", "Turn on the camera"), { permission.launch(Manifest.permission.CAMERA) })
                    SecondaryButton(tr("গ্যালারি থেকে নিন", "Pick from gallery"), pick)
                }
            }
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraPreview(scanner: com.google.mlkit.vision.barcode.BarcodeScanner, onCode: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onCode)
    val view = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }

    DisposableEffect(owner) {
        val executor = Executors.newSingleThreadExecutor()
        val future = ProcessCameraProvider.getInstance(context)
        var disposed = false
        future.addListener({
            if (disposed) return@addListener
            runCatching { // no usable camera: the gallery button still works
                val preview = Preview.Builder().build().apply { surfaceProvider = view.surfaceProvider }
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(executor) { proxy ->
                    val image = proxy.image ?: return@setAnalyzer proxy.close()
                    scanner.process(InputImage.fromMediaImage(image, proxy.imageInfo.rotationDegrees))
                        .addOnSuccessListener { codes -> codes.firstOrNull()?.rawValue?.let { if (!disposed) latest(it) } }
                        .addOnCompleteListener { proxy.close() }
                }
                future.get().unbindAll()
                future.get().bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            disposed = true
            if (future.isDone) runCatching { future.get().unbindAll() }
            executor.shutdown()
        }
    }
    AndroidView({ view }, Modifier.fillMaxSize())
}

/** Dims everything except a rounded square. */
@Composable
private fun ScanFrame() {
    val border = MaterialTheme.colorScheme.primaryContainer
    Canvas(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
        val side = minOf(size.width, size.height) * 0.68f
        val topLeft = Offset((size.width - side) / 2, (size.height - side) / 2)
        val radius = CornerRadius(28.dp.toPx())
        drawRect(Color.Black.copy(alpha = 0.5f))
        drawRoundRect(Color.Transparent, topLeft, Size(side, side), radius, blendMode = BlendMode.Clear)
        drawRoundRect(border, topLeft, Size(side, side), radius, style = Stroke(4.dp.toPx()))
    }
}
