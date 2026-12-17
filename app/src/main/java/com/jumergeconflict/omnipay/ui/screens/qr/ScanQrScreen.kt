package com.jumergeconflict.omnipay.ui.screens.qr

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.ui.screens.auth.AskForCamera
import com.jumergeconflict.omnipay.ui.components.open
import com.jumergeconflict.omnipay.navigation.PhonePage
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.ui.components.CameraPreview
import com.jumergeconflict.omnipay.ui.components.Mascot
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.ScanFrame
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.cardColor
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.QrPayload
import kotlinx.coroutines.delay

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

    // Asked for by voice. Wait for the answer to finish, because leaving the app cuts it off.
    val asked by c.ui.pickQrImage.collectAsStateWithLifecycle()
    LaunchedEffect(asked) {
        if (!asked) return@LaunchedEffect
        delay(500)
        withTimeoutOrNull(8_000) { c.speechOutput.speaking.first { !it } }
        pick()
        c.ui.pickQrImage.value = false
    }

    ScreenSummary(c.ui, tr("QR স্ক্যান স্ক্রিন। ক্যামেরা QR কোডের দিকে ধরুন, নিজে থেকেই স্ক্যান হবে।", "Scan QR. Point the camera at a QR code and it scans by itself."))
    OmniScaffold(Screen.SCAN_QR.title(lang)) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (granted) {
                CameraPreview { frame -> scanner.process(frame.image).addOnSuccessListener { codes -> codes.firstOrNull()?.rawValue?.let(onCode) } }
                ScanFrame()
                Surface(Modifier.align(Alignment.TopCenter).padding(20.dp), shape = MaterialTheme.shapes.largeIncreased, color = cardColor) {
                    Text(
                        error ?: tr("OmniPay QR কোডটা ফ্রেমের ভেতরে ধরুন", "Hold an OmniPay QR code inside the frame"),
                        Modifier.padding(horizontal = 20.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center,
                    )
                }
                SecondaryButton(tr("গ্যালারি থেকে নিন", "Pick from gallery"), pick, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 28.dp, end = 112.dp), icon = Icons.Rounded.PhotoLibrary)
            } else {
                if (!denied && !asked) AskForCamera(c, tr("QR কোড স্ক্যান করতে ক্যামেরার পারমিশন লাগবে।", "Scanning a QR code needs the camera.")) { permission.launch(Manifest.permission.CAMERA) }
                Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    Mascot(144.dp)
                    Text(
                        error ?: tr("QR কোড স্ক্যান করতে ক্যামেরার পারমিশন লাগবে। কোনো ছবি সেভ করা হয় না।", "Scanning a QR code needs the camera. No pictures are saved."),
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
                    )
                    if (denied) PrimaryButton(tr("অ্যাপ সেটিংস খুলুন", "Open app settings"), {
                        context.open(PhonePage.PERMISSIONS)
                    }) else PrimaryButton(tr("ক্যামেরা চালু করুন", "Turn on the camera"), { permission.launch(Manifest.permission.CAMERA) })
                    SecondaryButton(tr("গ্যালারি থেকে নিন", "Pick from gallery"), pick, icon = Icons.Rounded.PhotoLibrary)
                }
            }
        }
    }
}
