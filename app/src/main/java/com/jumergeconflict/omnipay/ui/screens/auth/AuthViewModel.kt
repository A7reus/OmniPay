package com.jumergeconflict.omnipay.ui.screens.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.agent.Affirmation
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.repo.Session
import com.jumergeconflict.omnipay.kyc.NidCard
import com.jumergeconflict.omnipay.kyc.NidParser
import com.jumergeconflict.omnipay.kyc.SpokenDigits
import com.jumergeconflict.omnipay.security.BiometricResult
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.util.PhoneNumber
import com.jumergeconflict.omnipay.voice.SpeechState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

enum class AuthStep(val bn: String, val en: String) {
    WELCOME("OmniPay", "OmniPay"),
    LOGIN("লগ ইন", "Log in"),
    CONSENT("যা যা লাগবে", "What you need"),
    PHONE("মোবাইল নম্বর", "Mobile number"),
    NID("NID স্ক্যান", "Scan your NID"),
    DETAILS("তথ্য মিলিয়ে নিন", "Check your details"),
    FACE("ফেস স্ক্যান", "Face scan"),
    ACTIVATE("অ্যাকাউন্ট চালু করুন", "Activate your account");

    /** 1-based place in sign-up, or 0 outside it. */
    val number get() = (ordinal - CONSENT.ordinal + 1).coerceAtLeast(0)
    fun title(lang: Lang) = lang.pick(bn, en)

    companion object { val COUNT = ACTIVATE.number }
}

enum class AuthField { PHONE, NAME, NID, BIRTH }

data class AuthState(
    val step: AuthStep = AuthStep.WELCOME,
    val phone: String = "",
    val name: String = "",
    val nid: String = "",
    /** As typed, e.g. "05/03/1998". */
    val birth: String = "",
    val nidScanned: Boolean = false,
    /** Looking for the owner's face instead of showing the login form. */
    val faceLogin: Boolean = false,
    val busy: Boolean = false,
    val error: AppError? = null,
    /** Added to the spoken prompt, to read back what was just heard. */
    val heard: String = "",
    /** Goes up when the prompt should be spoken again on the same step. */
    val turn: Int = 0,
) {
    operator fun get(f: AuthField) = when (f) { AuthField.PHONE -> phone; AuthField.NAME -> name; AuthField.NID -> nid; AuthField.BIRTH -> birth }
}

/**
 * Sign-up and login. Everything is checked on the phone. There is no PIN or OTP to remember: the phone's own lock proves who is holding it.
 * The same steps work by touch, by keyboard and by voice ([onSpoken]).
 */
class AuthViewModel(private val c: AppContainer, private val today: () -> LocalDate = LocalDate::now) : ViewModel() {
    private val _state = MutableStateFlow(AuthState())
    val state = _state.asStateFlow()
    val speech = c.speechInput.state
    private var target: AuthField? = null
    private var face: FloatArray? = null
    private val lang get() = c.settings.current.language

    init {
        viewModelScope.launch {
            speech.drop(1).collect {
                if (!c.ui.locked.value) return@collect
                when (it) {
                    is SpeechState.Result -> onSpoken(it.text)
                    is SpeechState.Error -> fail(it.error)
                    else -> Unit
                }
            }
        }
    }

    private var begun = false

    /** Called whenever these screens appear. Progress survives the activity being recreated. */
    fun begin(registered: Boolean) {
        if (begun) return
        begun = true
        _state.value = AuthState(if (registered) AuthStep.LOGIN else AuthStep.WELCOME)
    }

    fun go(step: AuthStep) {
        c.speechInput.stop()
        _state.update { it.copy(step = step, error = null, heard = "") }
    }

    /** False when there is nowhere to go back to. */
    fun back(registered: Boolean): Boolean {
        val s = state.value
        if (s.busy) return true
        val previous = when (s.step) {
            AuthStep.WELCOME -> return false
            AuthStep.LOGIN -> if (registered) return false else AuthStep.WELCOME
            AuthStep.CONSENT -> if (registered) AuthStep.LOGIN else AuthStep.WELCOME
            else -> AuthStep.entries[s.step.ordinal - 1]
        }
        go(previous)
        return true
    }

    fun set(field: AuthField, value: String) = _state.update {
        when (field) {
            AuthField.PHONE -> it.copy(phone = value.take(17))
            AuthField.NAME -> it.copy(name = value.take(48))
            AuthField.NID -> it.copy(nid = value.take(22))
            AuthField.BIRTH -> it.copy(birth = value.take(24))
        }.copy(error = null, heard = "")
    }

    /** [field] is null for the main mic button, which works out what was meant from the step. */
    fun listen(field: AuthField? = null) {
        if (speech.value is SpeechState.Listening) return c.speechInput.stop()
        if (state.value.busy) return
        c.speechOutput.stop()
        target = field
        _state.update { it.copy(error = null) }
        c.speechInput.start(c.settings.current.voiceLanguage)
    }

    /** The main button of the current step. */
    fun next() {
        val s = state.value
        if (s.busy) return
        when (s.step) {
            AuthStep.WELCOME, AuthStep.CONSENT -> go(if (s.step == AuthStep.WELCOME) AuthStep.CONSENT else AuthStep.PHONE)
            AuthStep.PHONE -> {
                val phone = PhoneNumber.normalize(s.phone) ?: return fail(Errors.INVALID_NUMBER)
                _state.update { it.copy(phone = phone) }
                go(AuthStep.NID)
            }
            AuthStep.DETAILS -> {
                if (s.name.count(Char::isLetter) < 2) return fail(NO_NAME)
                NidParser.check(s.nid, s.birth, today())?.let { return fail(it) }
                go(AuthStep.FACE)
            }
            AuthStep.LOGIN -> logIn()
            AuthStep.ACTIVATE -> activate()
            AuthStep.NID, AuthStep.FACE -> Unit // only the camera moves these on
        }
    }

    fun onNid(card: NidCard) {
        if (state.value.step != AuthStep.NID) return
        _state.update {
            it.copy(
                name = card.name ?: "", nid = card.number.orEmpty(), nidScanned = true,
                birth = card.birth?.let { d -> "%02d/%02d/%d".format(java.util.Locale.ROOT, d.dayOfMonth, d.monthValue, d.year) } ?: "",
            )
        }
        go(AuthStep.DETAILS)
    }

    fun typeNid() {
        _state.update { it.copy(nidScanned = false) }
        go(AuthStep.DETAILS)
    }

    fun onFaceDone(owner: FloatArray) {
        if (state.value.step != AuthStep.FACE) return
        face = owner
        go(AuthStep.ACTIVATE)
    }

    fun faceLogin(on: Boolean) {
        c.speechInput.stop()
        c.speechOutput.stop()
        _state.update { it.copy(faceLogin = on, error = null) }
    }

    /** The owner's face was recognised on the login screen. There is one account per phone, so no number is needed. */
    fun onRecognised() { if (state.value.faceLogin && c.session.current.registered) viewModelScope.launch { enter(c.session.current.copy(loggedIn = true)) } }

    private fun logIn() = whileBusy {
        val phone = PhoneNumber.normalize(state.value.phone) ?: return@whileBusy fail(Errors.INVALID_NUMBER)
        if (!c.session.current.registered || phone != c.account.get().phone) return@whileBusy fail(NO_ACCOUNT)
        if (verify(lang.pick("OmniPay-তে লগ ইন করুন", "Log in to OmniPay"))) enter(c.session.current.copy(loggedIn = true))
    }

    private fun activate() = whileBusy {
        val owner = face ?: return@whileBusy go(AuthStep.FACE)
        if (!verify(lang.pick("অ্যাকাউন্ট চালু করুন", "Activate your account"))) return@whileBusy
        val s = state.value
        // Only now is an account already on this phone replaced.
        c.account.openFor(s.name.trim(), s.phone)
        c.faces.save(owner)
        c.orchestrator.reset()
        enter(Session(registered = true, loggedIn = true, nidLast4 = checkNotNull(NidParser.normalizeNumber(s.nid)).takeLast(4), nidScanned = s.nidScanned))
    }

    /** Debug builds only: the sample user, without an NID. */
    fun openDemo() = whileBusy {
        if (!verify(lang.pick("ডেমো অ্যাকাউন্ট খুলুন", "Open the demo account"))) return@whileBusy
        c.account.resetDemo(keepOwner = false)
        c.faces.clear()
        enter(Session(registered = true, loggedIn = true))
    }

    private suspend fun verify(title: String): Boolean = when (val r = c.biometrics.authenticate(title, lang.pick("ফিঙ্গারপ্রিন্ট, ফেস বা ফোনের PIN দিন", "Use your fingerprint, face or phone PIN"))) {
        BiometricResult.Success -> { c.faces.forgive(); true }
        BiometricResult.Cancelled -> false
        is BiometricResult.Failed -> { fail(r.error); false }
    }

    private suspend fun enter(session: Session) {
        c.speechInput.stop()
        val name = c.account.get().name(lang)
        c.ui.locked.value = false // before the session, so the unlock screen doesn't flash past
        c.session.save(session)
        begun = false
        face = null
        c.ui.tryFace.value = false
        _state.value = AuthState() // don't keep the NID number in memory
        c.say(lang.pick("স্বাগতম, $name। মাইক চেপে বলুন, কী করতে চান।", "Welcome, $name. Tap the mic and tell me what you need."))
    }

    private fun whileBusy(block: suspend () -> Unit) {
        if (state.value.busy) return
        c.speechInput.stop()
        c.speechOutput.stop()
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch { try { block() } finally { _state.update { it.copy(busy = false) } } }
    }

    /** Rules, not the language model: nothing said here leaves the phone's own speech service. */
    fun onSpoken(text: String) {
        val field = target
        target = null
        val words = text.lowercase()
        fun said(vararg options: String) = options.any { it in words }
        val step = state.value.step
        when {
            field != null -> fill(field, text)
            said("ইংরেজি", "ইংলিশ", "english") -> language(Lang.EN)
            said("বাংলা", "bangla", "bengali") -> language(Lang.BN)
            said("পেছনে", "পিছনে", "ফিরে যা", "go back") -> back(c.session.current.registered)
            said("আবার বল", "কী বললে", "repeat", "say again") -> _state.update { it.copy(heard = "", error = null, turn = it.turn + 1) }
            said("নতুন অ্যাকাউন্ট", "নতুন একাউন্ট", "অ্যাকাউন্ট খুল", "একাউন্ট খুল", "new account", "sign up", "register") && step in setOf(AuthStep.WELCOME, AuthStep.LOGIN) -> go(AuthStep.CONSENT)
            said("লগ ইন", "লগইন", "log in", "login") && step == AuthStep.WELCOME -> go(AuthStep.LOGIN)
            said("মুখ", "ফেস", "face") && step == AuthStep.LOGIN -> viewModelScope.launch { if (c.session.current.registered && c.faces.ready.first()) faceLogin(true) else fail(NOT_UNDERSTOOD) }
            Affirmation.isYes(text) -> next()
            Affirmation.isNo(text) -> back(c.session.current.registered)
            step == AuthStep.PHONE || step == AuthStep.LOGIN -> fill(AuthField.PHONE, text)
            step == AuthStep.DETAILS -> fill(firstMissing() ?: return fail(NOT_UNDERSTOOD), text)
            else -> fail(NOT_UNDERSTOOD)
        }
    }

    private fun firstMissing(): AuthField? {
        val s = state.value
        return when {
            s.name.isBlank() -> AuthField.NAME
            NidParser.normalizeNumber(s.nid) == null -> AuthField.NID
            NidParser.parseDate(s.birth) == null -> AuthField.BIRTH
            else -> null
        }
    }

    private fun fill(field: AuthField, text: String) {
        val value = when (field) {
            AuthField.PHONE -> PhoneNumber.normalize(SpokenDigits.from(text)) ?: return fail(Errors.INVALID_NUMBER)
            AuthField.NID -> NidParser.normalizeNumber(SpokenDigits.from(text)) ?: return fail(NidParser.BAD_NUMBER)
            AuthField.BIRTH -> NidParser.parseDate(text)?.let { "%02d/%02d/%d".format(java.util.Locale.ROOT, it.dayOfMonth, it.monthValue, it.year) } ?: return fail(NidParser.BAD_DATE)
            AuthField.NAME -> text.trim()
        }
        set(field, value)
        // The NID number isn't read out in full, because someone nearby could hear it.
        val shown = if (field == AuthField.NID) lang.pick("NID-র শেষ চার সংখ্যা ${BanglaFormat.toBangla(value.takeLast(4)).toList().joinToString(" ")}", "NID ending in ${value.takeLast(4).toList().joinToString(" ")}") else BanglaFormat.digits(value, lang)
        _state.update { it.copy(heard = lang.pick("পেয়েছি: $shown। ", "I heard: $shown. "), turn = it.turn + 1) }
    }

    private fun language(l: Lang) { viewModelScope.launch { c.settings.update { it.copy(language = l, voiceLanguage = l) } } }

    private fun fail(error: AppError) {
        _state.update { it.copy(error = error) }
        c.say(error.text(lang))
    }

    private companion object {
        val NO_ACCOUNT = AppError("NO_ACCOUNT", "এই ফোনে এই নম্বরের কোনো অ্যাকাউন্ট নেই। নম্বর মিলিয়ে দেখুন, অথবা নতুন অ্যাকাউন্ট খুলুন।", "There's no account for this number on this phone. Check the number, or open a new account.")
        val NO_NAME = AppError("NO_NAME", "আপনার নাম দিন।", "Please give your name.")
        val NOT_UNDERSTOOD = AppError("NOT_UNDERSTOOD", "বুঝতে পারিনি। “হ্যাঁ”, “পেছনে” বা “আবার বলো” বলতে পারেন।", "I didn't get that. You can say “yes”, “go back” or “repeat”.")
    }
}
