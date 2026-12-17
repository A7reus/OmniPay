package com.jumergeconflict.omnipay.data.repo

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.jumergeconflict.omnipay.util.Lang
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class Contrast { STANDARD, MEDIUM, HIGH }
enum class BiometricMethod(val key: String, val bn: String, val en: String) {
    FINGERPRINT("fingerprint", "ফিঙ্গারপ্রিন্ট", "Fingerprint"),
    FACE("face", "মুখ", "Face"),
}

data class AppSettings(
    val language: Lang = Lang.BN,
    val voiceLanguage: Lang = Lang.BN,
    val speechRate: Float = 1f,
    val contrast: Contrast = Contrast.STANDARD,
    val accessibilityMode: Boolean = false,
    /** Tried first. The PIN is always there as the last resort. */
    val biometricMethod: BiometricMethod = BiometricMethod.FACE,
    /** Debug builds only; ignored in release. */
    val fakeBiometrics: Boolean = false,
) {
    val effectiveContrast get() = if (accessibilityMode) Contrast.HIGH else contrast
}

class SettingsRepo(private val store: DataStore<Preferences>, scope: CoroutineScope) {
    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()
    val current get() = _settings.value

    init {
        scope.launch { store.data.collect { _settings.value = read(it) } }
    }

    /** Suspends until the change is stored and visible in [settings]. */
    suspend fun update(change: (AppSettings) -> AppSettings) {
        val prefs = store.edit { p ->
            val s = change(read(p))
            p[LANGUAGE] = s.language.code
            p[VOICE] = s.voiceLanguage.code
            p[RATE] = s.speechRate.coerceIn(0.5f, 2f)
            p[CONTRAST] = s.contrast.name
            p[ACCESSIBILITY] = s.accessibilityMode
            p[METHOD] = s.biometricMethod.key
            p[FAKE_BIO] = s.fakeBiometrics
        }
        _settings.value = read(prefs)
    }

    private fun read(p: Preferences) = AppSettings(
        language = Lang.from(p[LANGUAGE]),
        voiceLanguage = Lang.from(p[VOICE]),
        speechRate = p[RATE] ?: 1f,
        contrast = Contrast.entries.firstOrNull { it.name == p[CONTRAST] } ?: Contrast.STANDARD,
        accessibilityMode = p[ACCESSIBILITY] ?: false,
        biometricMethod = BiometricMethod.entries.firstOrNull { it.key == p[METHOD] } ?: BiometricMethod.FACE,
        fakeBiometrics = p[FAKE_BIO] ?: false,
    )

    private companion object {
        val LANGUAGE = stringPreferencesKey("language")
        val VOICE = stringPreferencesKey("voice_language")
        val RATE = floatPreferencesKey("speech_rate")
        val CONTRAST = stringPreferencesKey("contrast")
        val ACCESSIBILITY = booleanPreferencesKey("accessibility_mode")
        val METHOD = stringPreferencesKey("verify_first")
        val FAKE_BIO = booleanPreferencesKey("fake_biometrics")
    }
}
