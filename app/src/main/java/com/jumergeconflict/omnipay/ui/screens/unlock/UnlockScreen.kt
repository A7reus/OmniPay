package com.jumergeconflict.omnipay.ui.screens.unlock

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withResumed
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.BuildConfig
import com.jumergeconflict.omnipay.security.BiometricResult
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.Mascot
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.screens.auth.cameraAllowed
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.WordmarkStyle
import com.jumergeconflict.omnipay.ui.theme.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun UnlockScreen(c: AppContainer) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lang = LocalLang.current
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val faceReady by c.faces.ready.collectAsStateWithLifecycle(false)
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notSet by remember { mutableStateOf(false) }

    suspend fun unlock() {
        if (busy) return
        busy = true
        error = null
        val l = c.settings.current.language
        when (val r = c.biometrics.authenticate(l.pick("OmniPay আনলক করুন", "Unlock OmniPay"), l.pick("ফিঙ্গারপ্রিন্ট, ফেস বা ফোনের PIN দিন", "Use your fingerprint, face or phone PIN"))) {
            BiometricResult.Success -> {
                c.ui.tryFace.value = false
                c.faces.forgive()
                c.welcomeBack()
            }
            BiometricResult.Cancelled -> Unit
            is BiometricResult.Failed -> {
                error = r.error.text(l)
                notSet = r.error == Errors.BIOMETRIC_NOT_SET
                c.say(r.error.text(l))
            }
        }
        busy = false
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) {
        delay(600) // let the splash and the settings settle
        lifecycle.withResumed { }
        unlock()
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        Mascot(160.dp)
        Spacer(Modifier.height(20.dp))
        Text("OmniPay", style = WordmarkStyle, color = MaterialTheme.colorScheme.primary)
        Text(
            lang.pick("কথা বলেই ব্যাংকিং, AI এজেন্টের সাথে", "Voice-first banking with an AI agent"),
            style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        ErrorText(error)
        if (notSet) {
            SecondaryButton(tr("ফোনের সিকিউরিটি সেটিংস", "Phone security settings"), { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) })
            Spacer(Modifier.height(12.dp))
        }
        PrimaryButton(tr("আনলক করুন", "Unlock"), { scope.launch { unlock() } }, loading = busy)
        if (faceReady && cameraAllowed(context)) {
            Spacer(Modifier.height(12.dp))
            SecondaryButton(tr("মুখ দেখিয়ে আনলক করুন", "Unlock with your face"), { c.ui.tryFace.value = true }, enabled = !busy)
        }
        if (BuildConfig.DEBUG) {
            Spacer(Modifier.height(12.dp))
            androidx.compose.material3.TextButton({ scope.launch { c.settings.update { it.copy(fakeBiometrics = !it.fakeBiometrics) } } }) {
                Text(if (settings.fakeBiometrics) "DEBUG: fake biometrics ON" else "DEBUG: fake biometrics OFF", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
