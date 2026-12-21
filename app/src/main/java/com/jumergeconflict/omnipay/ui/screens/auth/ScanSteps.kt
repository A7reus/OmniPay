package com.jumergeconflict.omnipay.ui.screens.auth

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.rememberUpdatedState
import com.jumergeconflict.omnipay.ui.components.talkBackOn
import com.jumergeconflict.omnipay.ui.components.open
import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.navigation.PhonePage
import android.Manifest
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.BuildConfig
import com.jumergeconflict.omnipay.agent.ToolExecutor
import com.jumergeconflict.omnipay.kyc.FaceGuide
import com.jumergeconflict.omnipay.kyc.FaceHint
import com.jumergeconflict.omnipay.kyc.NidCard
import com.jumergeconflict.omnipay.kyc.NidParser
import com.jumergeconflict.omnipay.ui.components.CameraPreview
import com.jumergeconflict.omnipay.ui.components.Mascot
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.ScanFrame
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.cardColor
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import kotlinx.coroutines.delay

/** Reads the card by itself: there is no shutter button to find. */
@Composable
fun NidStep(c: AppContainer, vm: AuthViewModel) {
    val lang = LocalLang.current
    val context = LocalContext.current
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val view = LocalView.current
    val reader = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    DisposableEffect(Unit) { onDispose { reader.close() } }

    val find = tr("NID কার্ডের সামনের দিক ক্যামেরার সামনে ধরুন, এক বিঘত দূরে।", "Hold the front of your NID card about 20 centimetres from the camera.")
    val wrongCard = tr("লেখা দেখা যাচ্ছে, কিন্তু এটা বাংলাদেশের NID-র সামনের দিক মনে হচ্ছে না। কার্ডটা উল্টে দেখুন।", "I can see writing, but it doesn't look like the front of a Bangladeshi NID. Try turning the card over.")
    val steady = tr("কার্ড পেয়েছি। স্থির রাখুন।", "I can see the card. Hold it still.")
    val whole = tr("পুরো কার্ডটা ক্যামেরায় আনুন, আর একটু কাছে ধরুন।", "Get the whole card in the picture, and hold it a little closer.")
    val dark = tr("আলো কম, তাই ফ্ল্যাশ চালু করেছি। কার্ডটা ধরে রাখুন।", "It's dark, so I've turned on the flash. Keep holding the card.")
    var hint by remember(lang) { mutableStateOf(find) }
    var torch by remember { mutableStateOf(false) }
    var last by remember { mutableStateOf<NidCard?>(null) }
    var waited by remember { mutableIntStateOf(0) }
    var unreadable by remember { mutableIntStateOf(0) }
    var long by remember { mutableStateOf(false) } // holding a card up is hard without seeing it, so offer the other way
    LaunchedEffect(Unit) { delay(20_000); long = true }
    val orSay = tr("কার্ড ধরতে অসুবিধা হলে, ভলিউম বাড়ানোর বোতাম চেপে ধরে বলুন “মুখে বলব”।", "If holding the card is hard, hold the volume-up button and say “say it instead”.")

    fun accept(card: NidCard) {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        vm.onNid(card)
    }
    fun read(text: String) {
        if (!NidParser.isCard(text)) {
            last = null
            hint = if (text.count(Char::isLetterOrDigit) > 60) wrongCard else if (torch) dark else find
            return
        }
        val card = NidParser.parse(text)
        // Two frames must agree on the number, which weeds out misread digits. After a while, settle for what can be read.
        if (card.number != null && card.number == last?.number && (waited > 6 || card.name != null && card.birth != null)) return accept(card)
        if (card.number != null) { waited++; unreadable = 0 } else unreadable++
        last = card
        hint = if (unreadable > 10) whole else steady
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) runCatching { InputImage.fromFilePath(context, uri) }.onSuccess { image ->
            reader.process(image).addOnSuccessListener { t -> if (NidParser.isCard(t.text)) accept(NidParser.parse(t.text)) else hint = wrongCard }
        }
    }

    CameraStep(
        c, AuthStep.NID.title(lang), AuthStep.NID, { vm.back(c.session.current.registered) }, if (settings.accessibilityMode && long && hint == find) "$hint $orSay" else hint,
        why = tr("NID কার্ড পড়তে ক্যামেরার পারমিশন লাগবে। “অ্যাপ ব্যবহার করার সময়” বেছে নিন। কোনো ছবি সেভ করা হয় না।", "Reading your NID card needs the camera. Choose “While using the app”. No picture is saved."),
        actions = {
            SecondaryButton(tr("স্ক্যান না করে লিখব বা বলব", "Type or say it instead"), vm::typeNid)
            if (BuildConfig.DEBUG) SecondaryButton("DEBUG: pick a picture", { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
        },
    ) { onUnavailable ->
        CameraPreview(torch = torch, sharp = true, onUnavailable = onUnavailable) { frame ->
            if (frame.brightness < 35) torch = true
            reader.process(frame.image).addOnSuccessListener { read(it.text) }
        }
        ScanFrame(width = 0.9f, aspect = 1.586f) // a bank-card-sized window
    }
}

@Composable
fun FaceStep(c: AppContainer, step: AuthStep?, onBack: () -> Unit, onDone: (FloatArray) -> Unit) {
    val lang = LocalLang.current
    val view = LocalView.current
    val reader = rememberFaceReader()
    val guide = remember { FaceGuide() }
    var hint by remember { mutableStateOf(FaceHint.NO_FACE) }
    var progress by remember { mutableFloatStateOf(0f) }
    var asking by remember { mutableStateOf(false) }
    var dark by remember { mutableStateOf(false) }
    LightTheFace(dark)
    LaunchedEffect(progress) { if (progress > 0f) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
    LaunchedEffect(hint) { if (hint == FaceHint.DONE) { delay(600); guide.owner?.let(onDone) } }

    fun swap() { guide.swap(); guide.asking?.let { hint = FaceHint.of(it) } }
    val key = tr("এটা না পারলে ভলিউম বাড়ানোর বোতাম চেপে ধরুন, অন্য কিছু দেব।", "If you can't do this one, hold the volume-up button for another.")
    CameraStep(
        c, AuthStep.FACE.title(lang), step, onBack, hint.text(lang), spoken = if (asking && c.settings.current.accessibilityMode) "${hint.text(lang)} $key" else hint.text(lang), onKey = { if (asking) swap() },
        why = tr("মুখ দেখতে ক্যামেরার পারমিশন লাগবে। “অ্যাপ ব্যবহার করার সময়” বেছে নিন, তাহলে পরে অ্যাপ খুললেই আপনাকে চিনবে। কোনো ছবি সেভ করা হয় না।", "Seeing your face needs the camera. Choose “While using the app”, so you are recognised whenever you open it. No picture is saved."),
        actions = {
            if (asking) SecondaryButton(tr("এটা পারছি না, অন্য কিছু দিন", "I can't do this one, give me another"), ::swap)
        },
    ) { onUnavailable ->
        CameraPreview(front = true, onUnavailable = onUnavailable) { frame ->
            if (frame.brightness < 60) dark = true
            reader.read(frame).addOnSuccessListener { s ->
                hint = guide.onFrame(s.faces, s.description)
                progress = guide.progress
                asking = guide.asking != null
            }
        }
        ScanFrame(width = 0.72f, aspect = 0.78f, oval = true, progress = progress)
    }
}

/** Shared frame of both scans: permission, camera, and one large hint that TalkBack can read. In accessibility mode it is also spoken. */
@Composable
private fun CameraStep(c: AppContainer, title: String, step: AuthStep?, onBack: () -> Unit, hint: String, why: String, actions: @Composable () -> Unit, spoken: String = hint, onKey: (() -> Unit)? = null, camera: @Composable (onUnavailable: () -> Unit) -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(cameraAllowed(context)) }
    var denied by remember { mutableStateOf(false) }
    var missing by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; denied = !it }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = cameraAllowed(context) } // back from the phone's settings
    val noCamera = tr("ক্যামেরা চালু করা যাচ্ছে না। হটলাইন ${BanglaFormat.toBangla(ToolExecutor.HOTLINE)} নম্বরে সাহায্য পাবেন।", "The camera won't start. Call ${ToolExecutor.HOTLINE} for help.")

    val press by rememberUpdatedState {
        if (granted) onKey?.invoke() else if (onKey != null) { if (denied) context.open(PhonePage.PERMISSIONS) else permission.launch(Manifest.permission.CAMERA) }
    }
    LaunchedEffect(Unit) { c.ui.events.collect { if (c.settings.current.accessibilityMode && it is UiEvent.Speak && it.asked) press() } }

    OmniScaffold(title, onBack) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (granted && !missing) {
                SpokenHint(c, spoken)
                camera { missing = true }
                Surface(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(16.dp), shape = MaterialTheme.shapes.extraLarge, color = cardColor) {
                    Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                        if (step != null) StepProgress(step)
                        Text(hint, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleLargeEmphasized, textAlign = TextAlign.Center)
                    }
                }
                Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(12.dp)) { actions() }
            } else {
                val text = if (missing) noCamera else why
                if (missing || denied) SpokenHint(c, text) else AskForCamera(c, text) { permission.launch(Manifest.permission.CAMERA) }
                Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    Mascot(160.dp)
                    Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
                    if (!missing) {
                        if (denied) PrimaryButton(tr("অ্যাপ সেটিংস খুলুন", "Open app settings"), { context.open(PhonePage.PERMISSIONS) })
                        else PrimaryButton(tr("ক্যামেরা চালু করুন", "Turn on the camera"), { permission.launch(Manifest.permission.CAMERA) })
                    }
                    if (step == AuthStep.NID) actions()
                }
            }
        }
    }
}

/** In accessibility mode the phone's question comes up by itself after [why] is read out, so nobody has to find the button for it. */
@Composable
internal fun AskForCamera(c: AppContainer, why: String, ask: () -> Unit) {
    if (!c.settings.settings.collectAsStateWithLifecycle().value.accessibilityMode) return SpokenHint(c, why)
    val context = LocalContext.current
    val where = tr("এখন ফোন অনুমতি চাইবে। স্ক্রিনের ঠিক মাঝখানের একটু নিচে চাপ দিলেই অনুমতি দেওয়া হবে।", "Your phone will ask now. Tap just below the middle of the screen to allow it.")
    LaunchedEffect(Unit) {
        if (!talkBackOn(context)) {
            delay(600)
            c.say("$why $where")
            withTimeoutOrNull(20_000) { c.speechOutput.speaking.first { !it } }
        }
        ask()
    }
}
