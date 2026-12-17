package com.jumergeconflict.omnipay.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.util.Lang
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface SpeechState {
    data object Idle : SpeechState
    /** [rms] is 0..1, for the waveform. */
    data class Listening(val partial: String = "", val rms: Float = 0f) : SpeechState
    data class Result(val text: String) : SpeechState
    data class Error(val error: AppError) : SpeechState
}

interface SpeechInput {
    val state: StateFlow<SpeechState>
    fun start(lang: Lang)
    fun stop()
    fun destroy()
}

/** Native Android speech-to-text. Must be used from the main thread (a SpeechRecognizer requirement). */
class AndroidSpeechInput(private val context: Context) : SpeechInput {
    private val _state = MutableStateFlow<SpeechState>(SpeechState.Idle)
    override val state: StateFlow<SpeechState> = _state.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    /**
     * Kept between turns. Destroying one and creating the next straight away races with Android
     * unbinding the speech service, and the new session then fails.
     */
    private var recognizer: SpeechRecognizer? = null
    /** Bumped on every start/stop so late callbacks from an old session are ignored. */
    private var session = 0

    override fun start(lang: Lang) = start(lang, if (lang == Lang.BN) listOf("bn-BD", "bn-IN") else listOf("en-US"))

    private fun start(lang: Lang, locales: List<String>, canRetry: Boolean = true) {
        cancelActive()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _state.value = SpeechState.Error(NOT_AVAILABLE)
            return
        }
        val id = ++session
        _state.value = SpeechState.Listening()
        val locale = locales.first()
        val active = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        active.apply {
            setRecognitionListener(Listener(id, lang, locales, canRetry))
            startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, locale)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName),
            )
        }
    }

    override fun stop() {
        cancelActive()
        session++
        _state.value = SpeechState.Idle
    }

    override fun destroy() {
        stop()
        release()
    }

    private fun cancelActive() {
        if (_state.value is SpeechState.Listening) recognizer?.cancel()
    }

    private fun release() {
        recognizer?.destroy()
        recognizer = null
    }

    /** The speech service dropped us. Reconnect once, after it has had time to shut down. */
    private fun reconnect(lang: Lang, locales: List<String>) {
        release()
        val id = ++session
        _state.value = SpeechState.Listening()
        main.postDelayed({ if (id == session) start(lang, locales, canRetry = false) }, RECONNECT_MS)
    }

    private inner class Listener(val id: Int, val lang: Lang, val locales: List<String>, val canRetry: Boolean) : RecognitionListener {
        private val active get() = id == session
        private val listening get() = _state.value as? SpeechState.Listening ?: SpeechState.Listening()

        override fun onRmsChanged(rmsdB: Float) {
            // Typical range is about -2..10 dB.
            if (active) _state.value = listening.copy(rms = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        }

        override fun onPartialResults(results: Bundle?) {
            val text = results.text()
            if (active && text.isNotBlank()) _state.value = listening.copy(partial = text)
        }

        override fun onResults(results: Bundle?) {
            if (!active) return
            session++
            val text = results.text().ifBlank { listening.partial }
            _state.value = if (text.isBlank()) SpeechState.Error(NO_MATCH) else SpeechState.Result(text)
        }

        override fun onError(error: Int) {
            if (!active) return
            session++
            val languageMissing =
                error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
            when {
                languageMissing && locales.size > 1 -> start(lang, locales.drop(1))
                canRetry && error in DROPPED -> reconnect(lang, locales)
                else -> _state.value = SpeechState.Error(map(error))
            }
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        private fun Bundle?.text() =
            this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
    }

    companion object {
        private const val RECONNECT_MS = 400L
        private val DROPPED = setOf(
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_CLIENT,
        )

        val NO_MATCH = AppError("NO_MATCH", "বুঝতে পারিনি, আবার বলুন।", "I didn't catch that. Please say it again.")
        val NO_SPEECH = AppError("NO_SPEECH", "কিছু শুনতে পাইনি। ভলিউম বাড়ানোর বোতাম চেপে ধরে আবার বলুন।", "I didn't hear anything. Hold the volume-up button and try again.")
        val NETWORK = AppError("NETWORK", "ইন্টারনেট কানেকশনে সমস্যা। একটু পরে আবার বলুন, অথবা লিখে দিন।", "There's a connection problem. Try again, or type instead.")
        val AUDIO = AppError("AUDIO", "মাইক ব্যবহার করা যাচ্ছে না। অন্য কোনো অ্যাপ মাইক ব্যবহার করছে কি না দেখুন।", "The microphone isn't available. Another app may be using it.")
        val PERMISSION = AppError("PERMISSION", "কথা শুনতে মাইকের পারমিশন লাগবে।", "I need microphone permission to hear you.")
        val BUSY = AppError("BUSY", "একটু অপেক্ষা করে আবার বলুন।", "Please wait a moment, then try again.")
        val SERVER = AppError("SERVER", "ভয়েস সার্ভিসে সমস্যা হয়েছে। আবার চেষ্টা করুন।", "The voice service had a problem. Please try again.")
        val NOT_AVAILABLE = AppError(
            "NOT_AVAILABLE",
            "এই ফোনে ভয়েস সার্ভিস নেই। Google অ্যাপ ইনস্টল বা আপডেট করুন, অথবা লিখে দিন।",
            "This phone has no speech service. Install or update the Google app, or type instead.",
        )
        val LANGUAGE_MISSING = AppError(
            "LANGUAGE_MISSING",
            "এই ফোনে বাংলা ভয়েস ইনস্টল করা নেই। ফোনের সেটিংসে Google ভয়েস টাইপিং থেকে বাংলা ভাষা ডাউনলোড করুন, অথবা ইংরেজিতে বলুন।",
            "This voice language isn't installed. Add it under Google voice typing in your phone's settings, or speak English.",
        )

        private fun map(code: Int): AppError = when (code) {
            SpeechRecognizer.ERROR_NO_MATCH -> NO_MATCH
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> NO_SPEECH
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> NETWORK
            SpeechRecognizer.ERROR_AUDIO -> AUDIO
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> PERMISSION
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_TOO_MANY_REQUESTS, SpeechRecognizer.ERROR_CLIENT -> BUSY
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> LANGUAGE_MISSING
            else -> SERVER
        }
    }
}
