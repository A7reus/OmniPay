package com.jumergeconflict.omnipay.ui.screens.auth

import com.jumergeconflict.omnipay.security.OwnerActions
import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.navigation.PhonePage
import com.jumergeconflict.omnipay.data.repo.Contrast
import com.jumergeconflict.omnipay.data.repo.ColorVision
import com.jumergeconflict.omnipay.data.repo.AppSettings
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.agent.Affirmation
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.repo.Session
import com.jumergeconflict.omnipay.kyc.NidCard
import com.jumergeconflict.omnipay.kyc.NidParser
import com.jumergeconflict.omnipay.kyc.SpokenDigits
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.security.PinRules
import com.jumergeconflict.omnipay.security.Profile
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.security.Verdict
import com.jumergeconflict.omnipay.security.error
import com.jumergeconflict.omnipay.security.setUpFingerprint
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.util.PhoneNumber
import com.jumergeconflict.omnipay.voice.SpeechState
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AuthStep(val bn: String, val en: String) {
    WELCOME("OmniPay", "OmniPay"),
    LOGIN("লগ ইন", "Log in"),
    CONSENT("যা যা লাগবে", "What you need"),
    VOICE("ভয়েস অ্যাসিস্ট্যান্ট", "Voice assistant"),
    COMFORT("আপনার সুবিধা মতো", "Make it comfortable"),
    PHONE("মোবাইল নম্বর", "Mobile number"),
    NID("NID স্ক্যান", "Scan your NID"),
    DETAILS("তথ্য মিলিয়ে নিন", "Check your details"),
    FACE("ফেস স্ক্যান", "Face scan"),
    PIN("OmniPay PIN", "OmniPay PIN"),
    FINGERPRINT("ফিঙ্গারপ্রিন্ট", "Fingerprint");

    /** 1-based place in sign-up, or 0 outside it. */
    val number get() = (ordinal - CONSENT.ordinal + 1).coerceAtLeast(0)
    fun title(lang: Lang) = lang.pick(bn, en)

    companion object { val COUNT = FINGERPRINT.number }
}

enum class AuthField { PHONE, NAME, NID, BIRTH }

data class AuthState(
    val step: AuthStep = AuthStep.WELCOME,
    val phone: String = "",
    val name: String = "",
    val nid: String = "",
    /** Always like "05/03/1998". */
    val birth: String = "",
    val nidScanned: Boolean = false,
    /** The digits on the PIN pad, and the PIN chosen a moment ago, which has to be entered twice. */
    val pin: String = "",
    val chosenPin: String? = null,
    /** Checking that this number's owner is here, instead of showing the login form. */
    val verifying: Boolean = false,
    /** Checking that this number's SIM is in the phone, before anything else happens with it. */
    val checkingSim: Boolean = false,
    /** The SIM shown to have [phone]'s number. */
    val sim: Int? = null,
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
 * Sign-up and login. The NID is read on the phone; the account, with its face and PIN, is on the server, so it works on any phone.
 * The same steps work by touch, by keyboard and by voice ([onSpoken]), except the PIN, which is never spoken.
 */
class AuthViewModel(private val c: AppContainer, private val today: () -> LocalDate = { LocalDate.now(BanglaFormat.DHAKA) }) : ViewModel() {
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
        if (registered) viewModelScope.launch {
            val known = c.account.cached()?.phone ?: return@launch // the phone no longer knows whose it was: the number is typed
            _state.update { it.copy(phone = known) }
            if (c.ui.tryFace.value) logIn() // no number to type on a phone that knows them
        }
    }

    fun go(step: AuthStep) {
        c.speechInput.stop()
        _state.update { it.copy(step = step, error = null, heard = "", pin = "", chosenPin = null) }
    }

    /** False when there is nowhere to go back to. */
    fun back(registered: Boolean): Boolean {
        val s = state.value
        if (s.busy) return true
        if (s.checkingSim) { stopSim(); return true }
        val previous = when (s.step) {
            AuthStep.WELCOME -> return false
            AuthStep.LOGIN -> if (registered) return false else AuthStep.WELCOME
            AuthStep.FINGERPRINT -> return true // the account is open now, so there is nothing to go back to
            AuthStep.COMFORT -> if (c.settings.current.accessibilityMode) AuthStep.CONSENT else AuthStep.VOICE
            AuthStep.CONSENT -> if (registered) AuthStep.LOGIN else AuthStep.WELCOME
            else -> AuthStep.entries[s.step.ordinal - 1]
        }
        go(previous)
        return true
    }

    fun setBirth(day: LocalDate) = set(AuthField.BIRTH, day.written())
    val latestBirth: LocalDate get() = today()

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
        if (state.value.busy || state.value.step == AuthStep.PIN) return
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
            AuthStep.WELCOME -> go(AuthStep.CONSENT)
            // Someone who asked for the voice guide has already answered this.
            AuthStep.CONSENT -> go(if (c.settings.current.accessibilityMode) AuthStep.COMFORT else AuthStep.VOICE)
            AuthStep.VOICE -> useVoice(true)
            AuthStep.COMFORT -> go(AuthStep.PHONE)
            AuthStep.PHONE -> checkNumber()
            AuthStep.DETAILS -> {
                if (s.name.count(Char::isLetter) < 2) return fail(NO_NAME)
                NidParser.check(s.nid, s.birth, today())?.let { return fail(it) }
                go(AuthStep.FACE)
            }
            AuthStep.LOGIN -> logIn()
            AuthStep.FINGERPRINT -> addFingerprint()
            AuthStep.NID, AuthStep.FACE, AuthStep.PIN -> Unit // only the camera and the PIN pad move these on
        }
    }

    /** The answer to "do you want the voice assistant?". No keeps the app quiet; holding volume-up brings the voice back. */
    fun useVoice(on: Boolean) {
        if (state.value.step != AuthStep.VOICE) return
        viewModelScope.launch {
            if (!on) c.say(lang.pick("ঠিক আছে, আমি চুপ থাকব। আবার দরকার হলে ভলিউম বাড়ানোর বোতাম চেপে ধরুন।", "Okay, I'll stay quiet. If you need me again, hold the volume-up button."))
            c.settings.update { it.copy(voiceAssistant = on) }
            go(AuthStep.COMFORT)
        }
    }

    fun onNid(card: NidCard) {
        if (state.value.step != AuthStep.NID) return
        _state.update {
            it.copy(
                name = card.name ?: "", nid = card.number.orEmpty(), nidScanned = true,
                birth = card.birth?.written().orEmpty(),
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
        go(AuthStep.PIN)
    }

    fun onPin(digits: String) = _state.update { it.copy(pin = digits, error = null) }

    /** All five digits are in. */
    fun onPinFull(pin: String) {
        val s = state.value
        when {
            s.step != AuthStep.PIN || s.busy -> Unit
            s.chosenPin == null && PinRules.tooEasy(pin) -> again(AuthStep.PIN, PinRules.TOO_EASY)
            s.chosenPin == null -> _state.update { it.copy(pin = "", chosenPin = pin, error = null, heard = "", turn = it.turn + 1) }
            s.chosenPin != pin -> again(AuthStep.PIN, PinRules.DIFFERENT)
            else -> signUp(pin)
        }
    }

    /** Goes to [step] and says why, together with what to do there. */
    private fun again(step: AuthStep, why: AppError) {
        go(step)
        _state.update { it.copy(error = why, heard = why.text(lang) + " ", turn = it.turn + 1) }
    }

    private fun checkNumber() = whileBusy {
        val phone = PhoneNumber.normalize(state.value.phone) ?: return@whileBusy fail(Errors.INVALID_NUMBER)
        _state.update { it.copy(phone = phone) }
        when (c.identity.exists(phone)) {
            null -> fail(checkNotNull(Verdict.Unreachable.error()))
            true -> again(AuthStep.LOGIN, checkNotNull(Verdict.Exists.error()))
            false -> withSim(phone) { go(AuthStep.NID) }
        }
    }

    private fun logIn() = whileBusy {
        val phone = PhoneNumber.normalize(state.value.phone) ?: return@whileBusy fail(Errors.INVALID_NUMBER)
        when (c.identity.exists(phone)) {
            null -> fail(checkNotNull(Verdict.Unreachable.error()))
            false -> fail(checkNotNull(Verdict.NoAccount.error()))
            true -> withSim(phone) {
                c.ui.tryFace.value = true // they asked to come in
                _state.update { it.copy(phone = phone, verifying = true, error = null) }
            }
        }
    }

    private var afterSim: (() -> Unit)? = null

    /**
     * Nothing happens with a number whose SIM isn't in this phone. The SIM already shown for this account is enough again, and so is
     * Android saying a SIM has the number. Otherwise the SIM screen proves it, then [then] carries on.
     */
    private suspend fun withSim(phone: String, then: () -> Unit) {
        val known = c.session.current.sim.takeIf { onThisPhone(phone) && c.sims.view().holds(it) }
        val sim = known ?: c.simProof.quick(phone)
        if (sim != null) { _state.update { it.copy(phone = phone, sim = sim) }; return then() }
        afterSim = then
        _state.update { it.copy(phone = phone, checkingSim = true, error = null) }
    }

    /** The SIM screen has shown that [sim] has the number. */
    fun onSim(sim: Int) {
        if (!state.value.checkingSim) return
        val then = afterSim ?: return
        afterSim = null
        _state.update { it.copy(checkingSim = false, sim = sim) }
        then()
    }

    fun stopSim() { afterSim = null; _state.update { it.copy(checkingSim = false) } }

    suspend fun onThisPhone(phone: String) = c.session.current.registered && c.account.cached()?.phone == phone

    fun stopVerifying(error: AppError? = null) {
        _state.update { it.copy(verifying = false, error = null) }
        if (error != null) fail(error)
    }

    /** The server has recognised the owner. */
    fun onVerified(profile: Profile) {
        val s = state.value
        if (!s.verifying) return
        viewModelScope.launch {
            val known = onThisPhone(s.phone)
            val error = c.account.open()
            // There is nothing to show yet for an account this phone hasn't seen. A known one opens with what was last loaded.
            if (error != null && !known) return@launch stopVerifying(error)
            if (!known) c.orchestrator.reset()
            enter(Session(registered = true, loggedIn = true, nidLast4 = profile.nidLast4, nidScanned = c.session.current.nidScanned, face = profile.face, fingerprint = profile.fingerprint, sim = s.sim))
        }
    }

    private fun signUp(pin: String) = whileBusy {
        val owner = face ?: return@whileBusy go(AuthStep.FACE)
        val s = state.value
        if (s.sim == null) return@whileBusy go(AuthStep.PHONE) // never without the SIM
        val last4 = checkNotNull(NidParser.normalizeNumber(s.nid)).takeLast(4)
        when (val v = c.identity.signUp(s.phone, s.name.trim(), last4, pin, owner)) {
            is Verdict.Ok -> {
                // Only now is an account already on this phone replaced. If that fails the account exists all the same, so logging in is enough.
                c.account.open()?.let { face = null; return@whileBusy again(AuthStep.LOGIN, it) }
                c.orchestrator.reset()
                // Not logged in yet: if the app closes during the next step, the account is there to log in to.
                c.session.save(Session(registered = true, loggedIn = false, nidLast4 = last4, nidScanned = s.nidScanned, face = true, sim = s.sim))
                face = null
                if (c.fingerprint.state() == SensorState.NONE) finish()
                else { go(AuthStep.FINGERPRINT); _state.update { it.copy(nid = "", birth = "") } }
            }
            Verdict.Exists -> again(AuthStep.LOGIN, checkNotNull(v.error()))
            else -> { _state.update { it.copy(pin = "") }; fail(checkNotNull(v.error())) } // the second entry can simply be repeated
        }
    }

    private fun addFingerprint() {
        if (c.fingerprint.state() != SensorState.READY) { c.ui.send(UiEvent.OpenPhone(PhonePage.FINGERPRINT)); return fail(OwnerActions.ADD_A_FINGER) }
        whileBusy {
            val error = setUpFingerprint(c.identity, c.fingerprint, lang)
            if (error != null) return@whileBusy fail(error)
            c.session.save(c.session.current.copy(fingerprint = true))
            finish()
        }
    }

    fun skipFingerprint() { if (state.value.step == AuthStep.FINGERPRINT && !state.value.busy) viewModelScope.launch { finish() } }

    private suspend fun finish() = enter(c.session.current.copy(loggedIn = true))

    /** Debug builds only: an account without an NID, which the server makes for this install alone. */
    fun openDemo() = whileBusy {
        c.account.openDemo()?.let { return@whileBusy fail(it) }
        c.orchestrator.reset()
        enter(Session(registered = true, loggedIn = true))
    }

    private suspend fun enter(session: Session) {
        c.speechInput.stop()
        val name = c.account.get().name(lang)
        c.ui.locked.value = false // before the session, so the unlock screen doesn't flash past
        c.session.save(session)
        begun = false
        face = null
        c.ui.tryFace.value = true // for payments
        _state.value = AuthState() // don't keep the NID number or the PIN in memory
        c.greet("স্বাগতম, $name।", "Welcome, $name.")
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
            step == AuthStep.PIN || state.value.verifying || state.value.checkingSim -> Unit // a PIN is never taken from speech; the other two screens listen for themselves
            field != null -> fill(field, text)
            said("ভয়েস গাইড", "ভয়েজ গাইড", "অ্যাক্সেসিবিলিটি", "দেখতে পাই না", "দেখতে পারি না", "অন্ধ", "voice guid", "accessibility", "can't see", "cannot see", "blind") -> guideByVoice()
            said("লিখব", "মুখে বলব", "type", "say it") && step == AuthStep.NID -> typeNid()
            said("ইংরেজি", "ইংলিশ", "english") -> language(Lang.EN)
            said("বাংলা", "bangla", "bengali") -> language(Lang.BN)
            said("পেছনে", "পিছনে", "ফিরে যা", "ফিরে চল", "আগের ধাপ", "go back", "previous", "back up") -> back(c.session.current.registered)
            said("আবার বল", "কী বললে", "কি বললে", "বুঝিনি", "বুঝতে পারিনি", "repeat", "say again", "again please", "pardon", "what did you say", "didn't hear", "didn't get") -> _state.update { it.copy(heard = "", error = null, turn = it.turn + 1) }
            said("নতুন অ্যাকাউন্ট", "নতুন একাউন্ট", "অ্যাকাউন্ট খুল", "একাউন্ট খুল", "new account", "sign up", "register") && step in setOf(AuthStep.WELCOME, AuthStep.LOGIN) -> go(AuthStep.CONSENT)
            said("লগ ইন", "লগইন", "log in", "login") && step == AuthStep.WELCOME -> go(AuthStep.LOGIN)
            said("মুখ", "ফেস", "face") && step == AuthStep.LOGIN -> next()
            said("পরে", "later", "skip") && step == AuthStep.FINGERPRINT -> skipFingerprint()
            step == AuthStep.COMFORT -> comfort(words)
            step == AuthStep.VOICE && Affirmation.isYes(text) -> useVoice(true)
            step == AuthStep.VOICE && Affirmation.isNo(text) -> useVoice(false)
            step == AuthStep.DETAILS && said("স্ক্যান", "scan") -> go(AuthStep.NID)
            // Everything is filled in, so naming one means that it is wrong. Emptying it makes the prompt ask for it again.
            step == AuthStep.DETAILS && firstMissing() == null && wrongField(words) != null -> { set(checkNotNull(wrongField(words)), ""); _state.update { it.copy(turn = it.turn + 1) } }
            Affirmation.isYes(text) -> next()
            Affirmation.isNo(text) -> if (step == AuthStep.FINGERPRINT) skipFingerprint() else back(c.session.current.registered)
            step == AuthStep.PHONE || step == AuthStep.LOGIN -> fill(AuthField.PHONE, text)
            step == AuthStep.DETAILS -> fill(firstMissing() ?: return fail(NOT_UNDERSTOOD), text)
            else -> fail(NOT_UNDERSTOOD)
        }
    }

    /** Contrast, movement and colours. Anything that means "carry on" moves to the next step. */
    private fun comfort(words: String) {
        fun said(vararg options: String) = options.any { it in words }
        val on = !said("বন্ধ", "লাগবে না", "turn off", "switch off")
        val vision = heardVision(words)
        when {
            said("মাঝারি", "মিডিয়াম", "medium") -> comfort({ it.copy(contrast = Contrast.MEDIUM) }, "মাঝারি কনট্রাস্ট চালু", "Medium contrast is on")
            said("কনট্রাস্ট", "কন্ট্রাস্ট", "contrast") -> comfort({ it.copy(contrast = if (on) Contrast.HIGH else Contrast.STANDARD) }, if (on) "হাই কনট্রাস্ট চালু" else "হাই কনট্রাস্ট বন্ধ", if (on) "High contrast is on" else "High contrast is off")
            said("নড়াচড়া", "অ্যানিমেশন", "motion", "animation", "movement") -> comfort({ it.copy(reducedMotion = on) }, if (on) "নড়াচড়া কম" else "নড়াচড়া আগের মতো", if (on) "Reduced motion is on" else "Reduced motion is off")
            vision != null -> comfort({ it.copy(colorVision = vision) }, vision.bn, vision.en)
            said("পরে", "নেক্সট", "এগিয়ে", "শেষ", "next", "skip", "continue", "done", "that's all", "nothing else", "move on") || Affirmation.isYes(words) || Affirmation.isNo(words) -> next()
            else -> fail(NOT_A_COMFORT)
        }
    }

    private fun comfort(change: (AppSettings) -> AppSettings, bn: String, en: String) {
        viewModelScope.launch {
            c.settings.update(change)
            _state.update { it.copy(heard = lang.pick("$bn। ", "$en. "), error = null, turn = it.turn + 1) }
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

    private fun wrongField(words: String): AuthField? {
        fun said(vararg options: String) = options.any { it in words }
        return when {
            said("জন্ম", "তারিখ", "birth", "date") -> AuthField.BIRTH
            said("nid", "এনআইডি", "আইডি", "নম্বর", "number") -> AuthField.NID
            said("নাম", "name") -> AuthField.NAME
            else -> null
        }
    }

    private fun fill(field: AuthField, text: String) {
        val value = when (field) {
            AuthField.PHONE -> PhoneNumber.normalize(SpokenDigits.from(text)) ?: return fail(Errors.INVALID_NUMBER)
            AuthField.NID -> NidParser.normalizeNumber(SpokenDigits.from(text)) ?: return fail(NidParser.BAD_NUMBER)
            AuthField.BIRTH -> NidParser.parseDate(text)?.written() ?: return fail(NidParser.BAD_DATE)
            AuthField.NAME -> text.trim()
        }
        set(field, value)
        // The NID number isn't read out in full, because someone nearby could hear it.
        val shown = if (field == AuthField.NID) lang.pick("NID-র শেষ চার সংখ্যা ${BanglaFormat.toBangla(value.takeLast(4)).toList().joinToString(" ")}", "NID ending in ${value.takeLast(4).toList().joinToString(" ")}")
            else if (field == AuthField.BIRTH) BanglaFormat.date(checkNotNull(NidParser.parseDate(value)), lang) else BanglaFormat.digits(value, lang)
        _state.update { it.copy(heard = lang.pick("পেয়েছি: $shown। ", "I heard: $shown. "), turn = it.turn + 1) }
    }

    /** Accessibility mode, for someone who can't see the switch for it. */
    private fun guideByVoice() {
        viewModelScope.launch {
            c.settings.update { it.copy(accessibilityMode = true) }
            _state.update { it.copy(heard = lang.pick("ভয়েস গাইড চালু হয়েছে। এখন থেকে প্রতিবার আমার কথা শেষ হলে মাইক নিজে থেকেই চালু হবে। ", "Voice guide is on. From now on the mic opens by itself whenever I finish talking. "), error = null, turn = it.turn + 1) }
        }
    }

    private fun language(l: Lang) { viewModelScope.launch { c.settings.update { it.copy(language = l, voiceLanguage = l) } } }

    private fun fail(error: AppError) {
        _state.update { it.copy(error = error) }
        c.say(error.text(lang))
    }

    private companion object {
        val NOT_A_COMFORT = AppError("NOT_UNDERSTOOD", "বুঝতে পারিনি। “কনট্রাস্ট”, “কম নড়াচড়া”, একটা রঙের নাম, বা “পরের ধাপ” বলতে পারেন।", "I didn't get that. You can say “contrast”, “less motion”, a colour, or “next”.")
        val NO_NAME = AppError("NO_NAME", "আপনার নাম দিন।", "Please give your name.")
        val NOT_UNDERSTOOD = AppError("NOT_UNDERSTOOD", "বুঝতে পারিনি। “হ্যাঁ”, “পেছনে” বা “আবার বলো” বলতে পারেন।", "I didn't get that. You can say “yes”, “go back” or “repeat”.")
    }
}

/** The colours someone says they have trouble with. Whole words for English, because "coloured" has "red" in it. */
internal fun heardVision(words: String): ColorVision? {
    val english = words.split(Regex("[^a-z]+")).toSet()
    fun said(vararg options: String) = options.any { if (it.first() in 'a'..'z' && ' ' !in it) it in english else it in words }
    return when {
        "achromat" in words || said("অ্যাক্রোমা") || said("কোনো রং", "কোন রং", "রং দেখি না", "রং দেখতে পাই না", "রঙ দেখি না", "সাদা কালো", "সাদা-কালো", "no colo", "any colo", "black and white", "grey", "gray") -> ColorVision.NONE
        said("সব রং", "সব রঙ", "all colo", "every colo", "normal", "স্বাভাবিক") -> ColorVision.STANDARD
        // Mixing up red and green is most often green weakness.
        said("সবুজ", "ডিউটেরা", "ডিউটারা", "green") || "deuter" in words -> ColorVision.DEUTAN
        said("লাল", "প্রোটান", "red") || "protan" in words -> ColorVision.PROTAN
        said("নীল", "হলুদ", "ট্রাইটান", "ট্রিটান", "blue", "yellow") || "tritan" in words -> ColorVision.TRITAN
        else -> null
    }
}

/** The form kept in [AuthState.birth]. */
private fun LocalDate.written() = "%02d/%02d/%d".format(java.util.Locale.ROOT, dayOfMonth, monthValue, year)
