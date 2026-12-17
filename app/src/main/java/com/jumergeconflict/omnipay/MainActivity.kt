package com.jumergeconflict.omnipay

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.jumergeconflict.omnipay.navigation.OmniPayRoot

class MainActivity : AppCompatActivity() { // BiometricPrompt needs a FragmentActivity
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as OmniPayApp
        app.fingerprint.attach(this)
        setContent { OmniPayRoot(app.container) }
    }

    override fun onStart() {
        super.onStart()
        val app = application as OmniPayApp
        app.wakeServer()
        if (app.container.ui.locked.value) app.container.ui.tryFace.value = true
    }

    override fun onStop() {
        super.onStop()
        // Never keep the mic or the voice running in the background.
        val container = (application as OmniPayApp).container
        container.speechInput.stop()
        container.speechOutput.stop()
    }
}
