package com.jumergeconflict.omnipay.ui.screens.qr

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.ui.components.EmptyState
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.Loading
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.screens.send.AmountStep
import com.jumergeconflict.omnipay.ui.screens.send.ConfirmStep
import com.jumergeconflict.omnipay.ui.screens.send.PayStep
import com.jumergeconflict.omnipay.ui.screens.send.PaymentFlowViewModel
import com.jumergeconflict.omnipay.ui.screens.send.SuccessStep
import com.jumergeconflict.omnipay.ui.screens.send.flowSummary
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.QrPayload

fun qrBitmap(text: String): Bitmap {
    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2)
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
    val bitmap = createBitmap(matrix.width, matrix.height)
    for (x in 0 until matrix.width) for (y in 0 until matrix.height) {
        bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
    return bitmap
}

@Composable
fun MyQrScreen(c: AppContainer, onBack: () -> Unit) {
    val lang = LocalLang.current
    val account by c.account.account.collectAsStateWithLifecycle(null)
    ScreenSummary(c.ui, tr("আমার QR স্ক্রিন। অন্য কেউ এই কোড স্ক্যান করে আপনাকে টাকা দিতে পারবে।", "My QR. Others can scan this code to pay you."))
    OmniScaffold(Screen.MY_QR.title(lang), onBack) { padding ->
        val a = account ?: return@OmniScaffold
        Column(Modifier.padding(padding).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            OmniCard(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.extraLargeIncreased) {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                    val bitmap = remember(a.phone, a.nameBn) { qrBitmap(QrPayload(a.phone, a.nameBn).encode()).asImageBitmap() }
                    // A QR code needs a white background in dark mode too.
                    Image(
                        bitmap, tr("আপনার পেমেন্ট QR কোড", "Your payment QR code"), filterQuality = FilterQuality.None,
                        modifier = Modifier.size(264.dp).clip(MaterialTheme.shapes.largeIncreased).background(Color.White).padding(8.dp),
                    )
                    Text(a.name(lang), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.headlineSmallEmphasized)
                    Text(BanglaFormat.digits(a.phone, lang), style = MaterialTheme.typography.titleMedium)
                }
            }
            Text(tr("টাকা নিতে এই কোডটা দেখান", "Show this code to get paid"), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        }
    }
}

/** After a scan: the pre-filled payment, using the same flow as Send money. */
@Composable
fun QrPayScreen(c: AppContainer, onBack: () -> Unit, onDone: () -> Unit) {
    val payload = remember { c.ui.scannedQr.value?.let { QrPayload.parse(it) } }
    val lang = LocalLang.current
    if (payload == null) {
        OmniScaffold(Screen.QR_PAY.title(lang), onBack) { EmptyState(Errors.INVALID_QR.text(lang)) }
        return
    }
    val vm = viewModel { PaymentFlowViewModel(c, DraftKind.QR_PAYMENT, payload) }
    val state by vm.state.collectAsStateWithLifecycle()
    val account by c.account.account.collectAsStateWithLifecycle(null)
    val back = { vm.back(); onBack() }
    BackHandler { back() }
    ScreenSummary(c.ui, flowSummary(state, ""))
    OmniScaffold(Screen.QR_PAY.title(lang), back) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
            when (state.step) {
                PayStep.CONFIRM -> ConfirmStep(state, vm) { back() }
                PayStep.SUCCESS -> SuccessStep(state, c, onDone)
                // A shop's order has its own amount: while it is looked up, or if it can't be paid, nothing can be typed in.
                else -> if (payload.orderId != null) Column(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp)) {
                    if (state.busy || state.error == null) Loading(Modifier.align(Alignment.CenterHorizontally).padding(32.dp))
                    ErrorText(state.error?.text(lang))
                    if (state.error != null) PrimaryButton(tr("ফিরে যান", "Go back"), { back() })
                } else AmountStep(state, vm, account?.balance, c.ui)
            }
        }
    }
}
