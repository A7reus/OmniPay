package com.jumergeconflict.omnipay.voice

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

interface SpeechOutput {
    val speaking: StateFlow<Boolean>
    /** Interrupts anything being spoken. [onDone] runs on the main thread, but not if this is interrupted. */
    fun speak(text: String, rate: Float = 1f, onDone: () -> Unit = {})
    fun stop()
}

/** Native Android TTS: bn-BD, then bn-IN, then English. Call from the main thread. */
class AndroidSpeechOutput(context: Context) : SpeechOutput {
    private val _speaking = MutableStateFlow(false)
    override val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private var ready: Boolean? = null
    private var queued: (() -> Unit)? = null
    private var current: Pair<String, () -> Unit>? = null
    private var counter = 0

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        main.post {
            ready = status == TextToSpeech.SUCCESS
            queued?.invoke()
            queued = null
        }
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit
            override fun onDone(id: String?) = finished(id)
            @Deprecated("Deprecated in Java") override fun onError(id: String?) = finished(id)
            override fun onError(id: String?, errorCode: Int) = finished(id)
        })
    }

    override fun speak(text: String, rate: Float, onDone: () -> Unit) {
        stop()
        if (text.isBlank()) return onDone()
        _speaking.value = true
        val id = "u${++counter}"
        current = id to onDone
        when (ready) {
            null -> queued = { say(id, text, rate) }
            else -> say(id, text, rate)
        }
    }

    private fun say(id: String, text: String, rate: Float) {
        val lang = if (text.any { it in 'ঀ'..'৿' }) Lang.BN else Lang.EN
        if (ready != true || !setLanguage(lang)) return finished(id)
        tts.setSpeechRate(rate)
        if (tts.speak(BanglaFormat.spoken(text, lang), TextToSpeech.QUEUE_FLUSH, Bundle(), id) != TextToSpeech.SUCCESS) finished(id)
    }

    private fun setLanguage(lang: Lang): Boolean {
        val candidates = if (lang == Lang.BN) listOf("bn-BD", "bn-IN", "en-US") else listOf("en-US")
        return candidates.any { tts.setLanguage(Locale.forLanguageTag(it)) >= TextToSpeech.LANG_AVAILABLE }
    }

    override fun stop() {
        current = null
        queued = null
        if (ready == true) tts.stop()
        _speaking.value = false
    }

    private fun finished(id: String?) {
        main.post {
            val (active, callback) = current ?: return@post
            if (active != id) return@post
            current = null
            _speaking.value = false
            callback()
        }
    }
}
