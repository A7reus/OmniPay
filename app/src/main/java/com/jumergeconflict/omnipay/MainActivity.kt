package com.jumergeconflict.omnipay

import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.jumergeconflict.omnipay.navigation.OmniPayRoot
import com.jumergeconflict.omnipay.util.QrPayload

class MainActivity : AppCompatActivity() { // BiometricPrompt needs a FragmentActivity
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as OmniPayApp
        app.fingerprint.attach(this)
        setContent { OmniPayRoot(app.container) }
        if (savedInstanceState == null) opened(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        opened(intent)
    }

    /** A "Pay with OmniPay" link. It is only remembered here; paying it needs the app open, a read-back and the owner's yes, like a scanned QR. */
    private fun opened(intent: Intent?) {
        val link = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: return
        if (QrPayload.parse(link) != null) (application as OmniPayApp).container.ui.openedLink.value = link
    }

    /**
     * Holding volume-up turns on the mic, anywhere in the app: the one button everybody can find without looking.
     * A short press still changes the volume, which therefore happens when the key is let go.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP) return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) event.startTracking()
        return true
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP) return super.onKeyLongPress(keyCode, event)
        window.decorView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        (application as OmniPayApp).container.volumeKeyHeld()
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP) return super.onKeyUp(keyCode, event)
        if (event.isTracking && !event.isCanceled) {
            getSystemService(AudioManager::class.java).adjustSuggestedStreamVolume(AudioManager.ADJUST_RAISE, volumeControlStream, AudioManager.FLAG_SHOW_UI)
        }
        return true
    }

    override fun onStart() {
        super.onStart()
        val app = application as OmniPayApp
        app.wakeServer()
        app.container.cameBack(SystemClock.elapsedRealtime())
    }

    override fun onStop() {
        super.onStop()
        // Never keep the mic or the voice running in the background.
        val container = (application as OmniPayApp).container
        container.speechInput.stop()
        container.speechOutput.stop()
        if (!isChangingConfigurations) container.left(SystemClock.elapsedRealtime())
    }
}
