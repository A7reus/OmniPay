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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class Contrast { STANDARD, MEDIUM, HIGH }
enum class BiometricMethod(val key: String, val bn: String, val en: String) {
    FINGERPRINT("fingerprint", "ফিঙ্গারপ্রিন্ট", "Fingerprint"),
    FACE("face", "মুখ", "Face"),
}

/** Which colours someone can tell apart. Each has its own scheme, see tools/generate_color_vision.py. */
enum class ColorVision(val key: String, val bn: String, val en: String, val hintBn: String, val hintEn: String) {
    STANDARD("standard", "সব রং চিনি", "I see all colours", "OmniPay-র নিজের রং", "OmniPay's own colours"),
    PROTAN("red_weak", "লাল কম দেখি", "Red-weak", "প্রোটানোপিয়া: লাল গাঢ় লাগে, সবুজের সাথে মিশে যায়", "Protanopia: red looks dark and mixes with green"),
    DEUTAN("green_weak", "সবুজ কম দেখি", "Green-weak", "ডিউটেরানোপিয়া: লাল আর সবুজ একই রকম লাগে", "Deuteranopia: red and green look alike"),
    TRITAN("blue_weak", "নীল কম দেখি", "Blue-weak", "ট্রাইটানোপিয়া: নীল-সবুজ আর হলুদ-গোলাপি একই রকম লাগে", "Tritanopia: blue and green, or yellow and pink, look alike"),
    NONE("no_colour", "কোনো রং দেখি না", "I don't see colours", "অ্যাক্রোমাটোপসিয়া: শুধু হালকা আর গাঢ় দিয়ে আলাদা করা", "Achromatopsia: told apart by light and dark alone");

    companion object { fun fromKey(key: String?) = entries.firstOrNull { it.key == key } }
}

data class AppSettings(
    val language: Lang = Lang.BN,
    val voiceLanguage: Lang = Lang.BN,
    val speechRate: Float = 1f,
    val contrast: Contrast = Contrast.STANDARD,
    val accessibilityMode: Boolean = false,
    /** Legacy mirror of accessibility mode. Spoken guidance cannot be enabled separately. */
    val voiceAssistant: Boolean = false,
    /** The phone's own "remove animations" does the same. */
    val reducedMotion: Boolean = false,
    val colorVision: ColorVision = ColorVision.STANDARD,
    /** Tried first. The PIN is always there as the last resort. */
    val biometricMethod: BiometricMethod = BiometricMethod.FACE,
) {
    val effectiveContrast get() = if (accessibilityMode) Contrast.HIGH else contrast
    /** All automatic speech and listening belong to accessibility mode. */
    val speaks get() = accessibilityMode
}

class SettingsRepo(private val store: DataStore<Preferences>, scope: CoroutineScope) {
    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()
    val current get() = _settings.value

    init {
        scope.launch { store.data.collect { _settings.value = read(it) } }
    }

    /** True the first time it is asked about [what], and never again. */
    suspend fun firstTime(what: String): Boolean {
        var first = false
        store.edit { val key = booleanPreferencesKey("once_$what"); first = it[key] != true; it[key] = true }
        return first
    }

    /** What is stored, even before [settings] has caught up (a push can wake the app with nothing else running). */
    suspend fun load(): AppSettings = read(store.data.first())

    /** Suspends until the change is stored and visible in [settings]. */
    suspend fun update(change: (AppSettings) -> AppSettings) {
        val prefs = store.edit { p ->
            val s = change(read(p))
            p[LANGUAGE] = s.language.code
            p[VOICE] = s.voiceLanguage.code
            p[RATE] = s.speechRate.coerceIn(0.5f, 2f)
            p[CONTRAST] = s.contrast.name
            p[ACCESSIBILITY] = s.accessibilityMode
            // Keep the old preference in sync for upgrades; it can no longer enable speech by itself.
            p[VOICE_ASSISTANT] = s.accessibilityMode
            p[REDUCED_MOTION] = s.reducedMotion
            p[COLOR_VISION] = s.colorVision.key
            p[METHOD] = s.biometricMethod.key
        }
        _settings.value = read(prefs)
    }

    private fun read(p: Preferences) = AppSettings(
        language = Lang.from(p[LANGUAGE]),
        voiceLanguage = Lang.from(p[VOICE]),
        speechRate = p[RATE] ?: 1f,
        contrast = Contrast.entries.firstOrNull { it.name == p[CONTRAST] } ?: Contrast.STANDARD,
        accessibilityMode = p[ACCESSIBILITY] ?: false,
        voiceAssistant = p[ACCESSIBILITY] ?: false,
        reducedMotion = p[REDUCED_MOTION] ?: false,
        colorVision = ColorVision.fromKey(p[COLOR_VISION]) ?: ColorVision.STANDARD,
        biometricMethod = BiometricMethod.entries.firstOrNull { it.key == p[METHOD] } ?: BiometricMethod.FACE,
    )

    private companion object {
        val LANGUAGE = stringPreferencesKey("language")
        val VOICE = stringPreferencesKey("voice_language")
        val RATE = floatPreferencesKey("speech_rate")
        val CONTRAST = stringPreferencesKey("contrast")
        val ACCESSIBILITY = booleanPreferencesKey("accessibility_mode")
        val VOICE_ASSISTANT = booleanPreferencesKey("voice_assistant")
        val REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
        val COLOR_VISION = stringPreferencesKey("color_vision")
        val METHOD = stringPreferencesKey("verify_first")
    }
}
