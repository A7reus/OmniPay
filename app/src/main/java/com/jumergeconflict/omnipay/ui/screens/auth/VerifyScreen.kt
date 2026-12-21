package com.jumergeconflict.omnipay.ui.screens.auth

import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.navigation.PROVE_FIRST
import com.jumergeconflict.omnipay.ui.theme.LocalReducedMotion
import androidx.compose.material3.CircularProgressIndicator
import com.jumergeconflict.omnipay.ui.components.Loading
import android.Manifest
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.repo.BiometricMethod
import com.jumergeconflict.omnipay.kyc.FaceHint
import com.jumergeconflict.omnipay.kyc.LiveFace
import com.jumergeconflict.omnipay.security.Profile
import com.jumergeconflict.omnipay.security.Proof
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.security.Signed
import com.jumergeconflict.omnipay.security.Verdict
import com.jumergeconflict.omnipay.security.error
import com.jumergeconflict.omnipay.ui.components.CameraPreview
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.Mascot
import com.jumergeconflict.omnipay.ui.components.PinPad
import com.jumergeconflict.omnipay.ui.components.PlainButton
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.components.TopAndBottom
import com.jumergeconflict.omnipay.ui.components.talkBackOn
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.WordmarkStyle
import com.jumergeconflict.omnipay.ui.theme.pageColor
import com.jumergeconflict.omnipay.ui.theme.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The rules of proving who you are, without any UI: the face first, then the PIN, with the fingerprint always one tap away if it is set up.
 * The server decides each try. [known] is false when logging in to an account this phone hasn't seen.
 * [approves] is the payment this is for; for a large one, [strong] leaves out the face.
 * [agentRequest] is something an AI agent asked for: only a face or a fingerprint can approve that, never the PIN.
 */
class VerifyModel(
    private val c: AppContainer, private val phone: String, private val known: Boolean, private val approves: String? = null, val strong: Boolean = false,
    private val onOk: (Profile) -> Unit, private val onNoAccount: (AppError) -> Unit, private val agentRequest: String? = null,
) {
    val pinAllowed get() = agentRequest == null
    /** Strong for a large payment, or for changing how the account is proved. */
    val forPayment get() = approves != null
    enum class Way { FACE, PIN }

    private val session get() = c.session.current
    val canFinger get() = known && session.fingerprint && c.fingerprint.state() == SensorState.READY
    /** On a new phone nobody knows yet whether the account has a face, so it is tried. */
    private val canFace get() = !strong && (!known || session.face)

    var way by mutableStateOf(if (canFace && c.ui.tryFace.value && !fingerFirst) Way.FACE else Way.PIN)
        private set
    /** Go straight to the fingerprint prompt, for people who chose that. */
    val fingerFirst get() = canFinger && (strong || c.settings.current.biometricMethod == BiometricMethod.FINGERPRINT)
    var error by mutableStateOf<AppError?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var pin by mutableStateOf("")
    private var refusals = 0

    fun tryFace() { error = null; refusals = 0; way = Way.FACE }
    val offerFace get() = canFace

    fun usePin(why: AppError? = null) { pin = ""; error = if (pinAllowed) why else why?.let(::withoutPin); way = Way.PIN }

    /** An AI agent's request can't fall back to the PIN, so say what can be tried instead. */
    private fun withoutPin(why: AppError): AppError {
        val finger = why.code.startsWith("FINGER")
        val face = offerFace
        val (bn, en) = when {
            finger && face -> "মুখ দেখিয়ে চেষ্টা করুন।" to "Try your face instead."
            !finger && canFinger -> "আবার মুখ দেখান, অথবা ফিঙ্গারপ্রিন্ট দিন।" to "Try your face again, or use your fingerprint."
            !finger && face -> "আবার মুখ দেখান।" to "Try your face again."
            else -> "অনুরোধটা বাতিল করুন, অথবা OmniPay থেকে নিজেই করুন।" to "Cancel it, or do it yourself in OmniPay."
        }
        return why.copy(bn = why.bn.substringBefore('।') + "। " + bn, en = why.en.substringBefore(". ").removeSuffix(".") + ". " + en)
    }

    suspend fun face(frames: List<FloatArray>) {
        if (busy || way != Way.FACE) return
        busy = true
        val verdict = c.identity.verify(phone, Proof.Face(frames), approves, agentRequest)
        busy = false
        when (verdict) {
            is Verdict.Wrong -> if (++refusals >= MAX_REFUSALS) usePin(NOT_YOU)
            Verdict.Off -> usePin(FACE_OFF)
            else -> finish(verdict)
        }
    }

    suspend fun pin(value: String) {
        if (busy) return
        busy = true; error = null
        val verdict = c.identity.verify(phone, Proof.Pin(value), approves, agentRequest)
        busy = false; pin = ""
        finish(verdict)
    }

    suspend fun fingerprint(title: String, subtitle: String, cancel: String) {
        if (busy) return
        busy = true; error = null
        val challenge = c.identity.challenge()
        val signed = challenge?.let { c.fingerprint.sign(it, title, subtitle, cancel) }
        val verdict = (signed as? Signed.Ok)?.let { c.identity.verify(phone, Proof.Fingerprint(it.signature), approves, agentRequest) }
        busy = false
        when {
            challenge == null -> usePin(Verdict.Unreachable.error())
            signed == Signed.Cancelled -> Unit
            signed == Signed.Blocked -> usePin(FINGER_BLOCKED)
            signed == Signed.KeyLost || verdict == Verdict.Off -> { c.session.save(session.copy(fingerprint = false)); usePin(FINGER_LOST) }
            verdict != null -> finish(verdict)
        }
    }

    private suspend fun finish(v: Verdict) {
        when (v) {
            is Verdict.Ok -> { if (known) c.session.save(session.copy(face = v.profile.face, fingerprint = v.profile.fingerprint)); onOk(v.profile) }
            Verdict.NoAccount -> onNoAccount(checkNotNull(v.error()))
            else -> usePin(v.error())
        }
    }

    companion object {
        private const val MAX_REFUSALS = 3
        val NOBODY = AppError("FACE_NOT_SEEN", "মুখ দেখা যায়নি। PIN দিন, অথবা আবার মুখ দেখান।", "I couldn't see your face. Enter your PIN, or try your face again.")
        val STILL = AppError("FACE_STILL", "মুখ দেখেছি, কিন্তু চোখ বন্ধ করা বা মাথা ঘোরানো দেখিনি। PIN দিন, অথবা আবার মুখ দেখান।", "I saw a face, but no blink or turn of the head. Enter your PIN, or try your face again.")
        val NO_CAMERA = AppError("NO_CAMERA", "ক্যামেরার পারমিশন নেই, তাই মুখ দেখা যাচ্ছে না। PIN দিন।", "The camera isn't allowed, so I can't see your face. Enter your PIN.")
        private val NOT_YOU = AppError("FACE_NOT_MATCHED", "মুখ মেলেনি। PIN দিন, অথবা ভালো আলোতে আবার চেষ্টা করুন।", "Your face didn't match. Enter your PIN, or try again in better light.")
        private val FACE_OFF = AppError("FACE_OFF", "মুখ দিয়ে খোলা এখন বন্ধ আছে। PIN দিলে আবার চালু হবে, যদি সেট করা থাকে।", "Your face can't be used right now. If you've set it up, it works again after you enter your PIN.")
        private val FINGER_BLOCKED = AppError("FINGER_BLOCKED", "ফিঙ্গারপ্রিন্ট কাজ করছে না। PIN দিন।", "The fingerprint isn't working. Enter your PIN.")
        private val FINGER_LOST = AppError("FINGER_LOST", "ফোনের ফিঙ্গারপ্রিন্ট বদলেছে, তাই এটা বন্ধ করা হয়েছে। PIN দিন, পরে আপনার অ্যাকাউন্ট থেকে আবার চালু করুন।", "This phone's fingerprints changed, so it was turned off. Enter your PIN, then turn it on again in your account.")
    }
}

/**
 * One screen for opening the app, logging in and approving payments. When the face is recognised straight away, nothing has to be touched.
 * [title] is null when opening the app: then it looks like a splash screen, not a lock. [onCancel] is null when there is nowhere to go back to.
 */
@Composable
fun VerifyScreen(
    c: AppContainer, phone: String, title: String?, subtitle: String, onCancel: (() -> Unit)?, known: Boolean = true, approves: String? = null, strong: Boolean = false,
    agentRequest: String? = null, onNoAccount: (AppError) -> Unit = {}, onOk: (Profile) -> Unit,
) {
    val ok by rememberUpdatedState(onOk)
    val none by rememberUpdatedState(onNoAccount)
    val scope = rememberCoroutineScope()
    val m = remember(phone) { VerifyModel(c, phone, known, approves, strong, { ok(it) }, { none(it) }, agentRequest) }
    val heading = title ?: tr("OmniPay খুলুন", "Open OmniPay")
    val usePin = tr("PIN দিন", "Use PIN")
    val context = LocalContext.current
    fun finger() { scope.launch { m.fingerprint(heading, subtitle, usePin) } }

    BackHandler(onCancel != null) { onCancel?.invoke() }
    LaunchedEffect(m) { if (m.fingerFirst && c.ui.tryFace.value) finger() }
    // The volume key can't open the mic here, or someone might say their PIN out loud. It tries again instead, so nobody has to find a button.
    LaunchedEffect(m) {
        c.ui.events.collect {
            if (!c.settings.current.accessibilityMode || it !is UiEvent.Speak || !it.asked || m.busy) return@collect
            if (m.way == VerifyModel.Way.PIN && m.offerFace) m.tryFace()
            else if (m.way == VerifyModel.Way.PIN && m.canFinger) finger()
            else c.say(c.settings.current.language.pick(PROVE_FIRST.first, PROVE_FIRST.second))
        }
    }
    var left by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { left = true }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (left && m.way == VerifyModel.Way.PIN && m.offerFace && !m.fingerFirst && !m.busy) m.tryFace(); left = false } // coming back to the app looks for the owner again

    Surface(Modifier.fillMaxSize().semantics { paneTitle = heading }, color = pageColor) {
        TopAndBottom(Modifier.systemBarsPadding(), top = {
            if (title == null) Text("OmniPay", style = WordmarkStyle, color = MaterialTheme.colorScheme.primary)
            else {
                Text(title, style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center)
                if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
            }
            when (m.way) {
                VerifyModel.Way.FACE -> LookForOwner(c, m)
                VerifyModel.Way.PIN -> {
                    Mascot(96.dp)
                    val ask = when {
                        !m.pinAllowed && !m.offerFace && !m.canFinger -> tr("AI এজেন্টের অনুরোধে শুধু মুখ বা ফিঙ্গারপ্রিন্ট চলে, PIN নয়। ${if (m.strong) "এই অঙ্কের জন্য ফিঙ্গারপ্রিন্ট লাগবে, যা এই ফোনে চালু নেই।" else "এগুলোর কোনোটা এখন চালু নেই।"} অনুরোধটা বাতিল করুন, অথবা OmniPay থেকে নিজেই করুন", "An AI agent's request can only be approved with your face or fingerprint, never the PIN. ${if (m.strong) "This amount needs your fingerprint, which isn't set up on this phone." else "Neither is available right now."} Cancel it, or do it yourself in OmniPay")
                        !m.pinAllowed -> tr("AI এজেন্টের অনুরোধ, তাই মুখ বা ফিঙ্গারপ্রিন্ট দিয়েই অনুমতি দিতে হবে", "This is an AI agent's request, so approve it with your face or fingerprint")
                        m.strong && m.forPayment -> tr("বড় অঙ্কের টাকা, তাই আপনার ৫ সংখ্যার OmniPay PIN দিন", "This is a large amount, so enter your 5-digit OmniPay PIN")
                        m.strong -> tr("এটা বদলাতে মুখ যথেষ্ট নয়। আপনার ৫ সংখ্যার OmniPay PIN দিন", "A face isn't enough to change this. Enter your 5-digit OmniPay PIN")
                        else -> tr("আপনার ৫ সংখ্যার OmniPay PIN দিন", "Enter your 5-digit OmniPay PIN")
                    }
                    val why = m.error?.text(LocalLang.current)
                    val key = if (!c.settings.current.accessibilityMode) null else if (m.offerFace) tr("মুখ আবার দেখাতে ভলিউম বাড়ানোর বোতাম চেপে ধরুন।", "To try your face again, hold the volume-up button.") else if (m.canFinger) tr("ফিঙ্গারপ্রিন্ট দিতে ভলিউম বাড়ানোর বোতাম চেপে ধরুন।", "To use your fingerprint, hold the volume-up button.") else null
                    LaunchedEffect(why, ask, m.busy) { if (!m.busy && !talkBackOn(context)) { delay(400); c.say(listOfNotNull(why, "$ask।".takeIf { why == null || "PIN" !in why }, key).joinToString(" ")) } }
                    ErrorText(why)
                    Text(ask, style = MaterialTheme.typography.titleLargeEmphasized, textAlign = TextAlign.Center)
                    if (m.busy) Loading()
                }
            }
        }) {
            if (m.way == VerifyModel.Way.PIN && m.pinAllowed) PinPad(m.pin, { m.pin = it }, { scope.launch { m.pin(it) } }, enabled = !m.busy)
            if (m.way == VerifyModel.Way.PIN && m.offerFace) SecondaryButton(tr("মুখ দেখান", "Use your face"), { m.tryFace() }, enabled = !m.busy, icon = Icons.Rounded.Face)
            if (m.canFinger) SecondaryButton(tr("ফিঙ্গারপ্রিন্ট দিন", "Use your fingerprint"), { finger() }, enabled = !m.busy, icon = Icons.Rounded.Fingerprint)
            if (m.way == VerifyModel.Way.FACE && m.pinAllowed) SecondaryButton(usePin, { m.usePin() }, icon = Icons.Rounded.Pin)
            if (onCancel != null) PlainButton(tr("বাতিল", "Cancel"), onCancel)
        }
    }
}

/** The camera part. Asks for the camera if it isn't allowed, for example after "Only this time". */
@Composable
private fun LookForOwner(c: AppContainer, m: VerifyModel) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(cameraAllowed(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) allowed = true else m.usePin(VerifyModel.NO_CAMERA) }
    LaunchedEffect(Unit) { if (!allowed) permission.launch(Manifest.permission.CAMERA) }
    if (!allowed) return Mascot(200.dp)

    val scope = rememberCoroutineScope()
    val reader = rememberFaceReader()
    val live = remember { LiveFace() }
    var running by remember { mutableStateOf(false) } // the camera has started
    var seen by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf(LiveFace.Step.LOOKING) }
    var nobody by remember { mutableStateOf(false) }
    var turned by remember { mutableStateOf(false) }
    var dark by remember { mutableStateOf(false) }
    LightTheFace(dark)

    fun giveUp(why: String, error: AppError) { if (m.way == VerifyModel.Way.FACE) { Log.i("VerifyScreen", "Face not used: $why"); m.usePin(error) } }
    // The clock starts with the first picture, because some cameras and the first face search take seconds to start.
    LaunchedEffect(running) {
        if (!running) { delay(START_MS); return@LaunchedEffect giveUp("the camera didn't start", VerifyModel.NOBODY) }
        delay(NOBODY_MS)
        if (!seen) return@LaunchedEffect giveUp("nobody seen", VerifyModel.NOBODY)
        delay(TOTAL_MS - NOBODY_MS)
        while (m.busy) delay(100)
        giveUp("no answer in time, last step $step", if (step == LiveFace.Step.NEEDS_MOVEMENT) VerifyModel.STILL else VerifyModel.NOBODY)
    }

    Box(contentAlignment = Alignment.Center) {
        if (LocalReducedMotion.current) CircularProgressIndicator({ 1f }, Modifier.size(288.dp).clearAndSetSemantics { }) else CircularWavyProgressIndicator(Modifier.size(288.dp).clearAndSetSemantics { })
        Box(Modifier.size(248.dp).clip(CircleShape)) { CameraPreview(front = true, round = true, onUnavailable = { giveUp("no camera", VerifyModel.NO_CAMERA) }) { frame ->
            if (frame.brightness < 60) dark = true
            reader.read(frame).addOnSuccessListener { s ->
                running = true
                nobody = s.faces.isEmpty()
                turned = s.faces.isNotEmpty() && s.description == null
                if (!nobody) seen = true
                if (m.busy) return@addOnSuccessListener
                step = live.onFrame(s.faces, s.description)
                if (step == LiveFace.Step.READY) {
                    val frames = live.frames
                    live.restart()
                    scope.launch { m.face(frames) }
                }
            }
        } }
    }
    val lang = LocalLang.current
    val now = when {
        m.busy || !running -> null
        step == LiveFace.Step.NEEDS_MOVEMENT -> tr("চোখ একটু বন্ধ করে খুলুন, বা মাথা একটু ঘোরান।", "Close your eyes for a moment, or turn your head a little.")
        nobody -> FaceHint.NO_FACE.text(lang)
        turned -> FaceHint.STRAIGHT.text(lang)
        else -> null
    }
    // One bad frame in between shouldn't flash a message.
    var hint by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(now) { delay(if (now == null) 0 else 700); hint = now }
    hint?.let { SpokenHint(c, it) }
    Text(
        hint ?: tr("আপনাকে চিনছি…", "Recognising you…"), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.titleLargeEmphasized, textAlign = TextAlign.Center,
    )
}

private const val START_MS = 10_000L
private const val NOBODY_MS = 8_000L
private const val TOTAL_MS = 30_000L
