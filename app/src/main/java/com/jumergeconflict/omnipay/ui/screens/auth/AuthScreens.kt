package com.jumergeconflict.omnipay.ui.screens.auth

import com.jumergeconflict.omnipay.ui.components.open
import com.jumergeconflict.omnipay.navigation.PhonePage
import com.jumergeconflict.omnipay.ui.theme.LocalReducedMotion
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import com.jumergeconflict.omnipay.ui.components.rememberTouch
import com.jumergeconflict.omnipay.ui.components.MicIcon
import com.jumergeconflict.omnipay.ui.components.RoundButton
import com.jumergeconflict.omnipay.ui.components.Loading
import com.jumergeconflict.omnipay.ui.components.ComfortSettings
import com.jumergeconflict.omnipay.ui.components.ACCESSIBILITY
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Accessibility
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.widthIn
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.BuildConfig
import com.jumergeconflict.omnipay.R
import com.jumergeconflict.omnipay.kyc.NidParser
import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.ui.components.ChatBubble
import com.jumergeconflict.omnipay.ui.components.Choice
import com.jumergeconflict.omnipay.ui.components.ControlRow
import com.jumergeconflict.omnipay.ui.components.DateField
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.ListGroup
import com.jumergeconflict.omnipay.ui.components.ListRow
import com.jumergeconflict.omnipay.ui.components.Mascot
import com.jumergeconflict.omnipay.ui.components.MicAccess
import com.jumergeconflict.omnipay.ui.components.MicFab
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PinPad
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.components.Toggle
import com.jumergeconflict.omnipay.ui.components.TopAndBottom
import com.jumergeconflict.omnipay.ui.components.rememberMicAccess
import com.jumergeconflict.omnipay.ui.components.talkBackOn
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.WordmarkStyle
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.util.PhoneOperator
import com.jumergeconflict.omnipay.voice.SpeechState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Everything before the home screen for someone who isn't logged in. */
@Composable
fun AuthFlow(c: AppContainer, registered: Boolean, vm: AuthViewModel = viewModel { AuthViewModel(c) }) {
    val s by vm.state.collectAsStateWithLifecycle()
    val lang = LocalLang.current
    val context = LocalContext.current
    val mic = rememberMicAccess(c)
    LaunchedEffect(Unit) {
        // Someone who uses TalkBack shouldn't have to find the switch for this.
        if (!registered && talkBackOn(context)) c.settings.update { it.copy(accessibilityMode = true) }
        vm.begin(registered)
    }
    LaunchedEffect(Unit) {
        c.ui.events.collect { event ->
            if (event is UiEvent.Speak) when {
                !c.settings.current.accessibilityMode && !event.asked -> Unit
                vm.state.value.verifying || vm.state.value.checkingSim -> Unit // those screens answer the key themselves
                vm.state.value.step == AuthStep.PIN -> c.say(c.settings.current.language.pick("PIN মুখে বলবেন না, কেউ শুনে ফেলতে পারে। কিপ্যাডে দিন।", "Don't say your PIN out loud, someone could hear it. Use the keypad."))
                vm.state.value.step != AuthStep.FACE -> if (c.settings.current.accessibilityMode) mic.spoken(true) { vm.listen() } else mic.touch { vm.listen() }
            }
        }
    }
    val canGoBack = s.step != AuthStep.WELCOME && !(s.step == AuthStep.LOGIN && registered)
    BackHandler(canGoBack && !s.verifying && !s.checkingSim) { vm.back(registered) }

    val title = s.step.title(lang)
    // Moving TalkBack to each new step is the pane title's job: the steps share one screen.
    Box(Modifier.fillMaxSize().semantics { paneTitle = title }) {
        if (s.checkingSim) SimCheck(c, s.phone, vm::onSim, vm::stopSim)
        else if (s.verifying) {
            val known by produceState<Boolean?>(null, s.phone) { value = vm.onThisPhone(s.phone) }
            known?.let { VerifyScreen(c, s.phone, tr("OmniPay-তে লগ ইন", "Log in to OmniPay"), BanglaFormat.digits(s.phone, lang), { vm.stopVerifying() }, it, onNoAccount = vm::stopVerifying, onOk = vm::onVerified) }
        } else when (s.step) {
            AuthStep.NID -> NidStep(c, vm)
            AuthStep.FACE -> FaceStep(c, AuthStep.FACE, { vm.back(registered) }, vm::onFaceDone)
            else -> FormStep(c, vm, s, mic, registered, canGoBack)
        }
    }
}

@Composable
private fun FormStep(c: AppContainer, vm: AuthViewModel, s: AuthState, mic: MicAccess, registered: Boolean, canGoBack: Boolean) {
    val lang = LocalLang.current
    val context = LocalContext.current
    val speech by vm.speech.collectAsStateWithLifecycle()
    val listening = speech as? SpeechState.Listening
    val withMic = mic.touch
    var sensor by remember { mutableStateOf(c.fingerprint.state()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { sensor = c.fingerprint.state() } // a finger may just have been added in the phone's settings
    val prompt = prompt(s, sensor)

    val settings by c.settings.settings.collectAsStateWithLifecycle()
    // Spoken guidance and automatic listening are part of accessibility mode, including on the first screen.
    LaunchedEffect(s.step, s.turn, lang, settings.accessibilityMode) {
        if (!settings.accessibilityMode) return@LaunchedEffect
        delay(600)
        if (s.busy || talkBackOn(context)) return@LaunchedEffect
        c.say(s.heard + prompt) {
            val now = vm.state.value
            if (c.settings.current.accessibilityMode && now.step == s.step && !now.busy && s.step != AuthStep.PIN && vm.speech.value !is SpeechState.Listening) mic.spoken(false) { vm.listen() }
        }
    }

    Box(Modifier.fillMaxSize().imePadding()) {
        OmniScaffold(if (s.step == AuthStep.WELCOME) "" else s.step.title(lang), onBack = if (canGoBack && s.step != AuthStep.FINGERPRINT) ({ vm.back(registered) }) else null) { padding ->
            if (s.step == AuthStep.PIN) TopAndBottom(Modifier.padding(padding), top = {
                LanguageChoice(c)
                StepProgress(s.step)
                Text(prompt, style = MaterialTheme.typography.titleLargeEmphasized, textAlign = TextAlign.Center)
                ErrorText(s.error?.text(lang))
                if (s.busy) Loading()
            }) { PinPad(s.pin, vm::onPin, vm::onPinFull, enabled = !s.busy) }
            else Column(
                Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 128.dp),
                Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally,
            ) {
                LanguageChoice(c)
                StepProgress(s.step)
                key(s.step) {
                    when (s.step) {
                        AuthStep.WELCOME -> {
                            Image(
                                painter = painterResource(R.drawable.omnipay_welcome_hero),
                                contentDescription = tr("স্মার্টফোন ব্যবহার করছেন একজন", "A person using a smartphone"),
                                modifier = Modifier.size(width = 288.dp, height = 192.dp),
                            )
                            Text("OmniPay", style = WordmarkStyle, color = MaterialTheme.colorScheme.primary)
                            Text(tr("সহজ ব্যাংকিং, AI এজেন্টের সাথে", "Easy banking, with an AI agent"), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                            PrimaryButton(tr("নতুন অ্যাকাউন্ট খুলুন", "Open a new account"), vm::next, enabled = !s.busy)
                            SecondaryButton(tr("লগ ইন করুন", "Log in"), { vm.go(AuthStep.LOGIN) }, enabled = !s.busy)
                            Accessibility(c)
                        }
                        AuthStep.CONSENT -> {
                            ListGroup(listOf(
                                { shapes -> ListRow(shapes, tr("আপনার লাগবে", "You'll need"), supporting = tr("বাংলাদেশের NID কার্ড, আর মোবাইল নম্বর, যার SIM এই ফোনে আছে। OmniPay শুধু সেই SIM থাকা ফোনেই চলে। বয়স অন্তত ১৮ হতে হবে।", "A Bangladeshi NID card, and a mobile number whose SIM is in this phone. OmniPay only works on a phone with that SIM. You must be 18 or older."), leading = { IconBadge(Icons.Rounded.Badge) }) },
                                { shapes -> ListRow(shapes, tr("আপনার তথ্য", "Your information"), supporting = tr("NID আর মুখ ফোনেই পড়া হয়। কোনো ছবি সেভ করা বা পাঠানো হয় না। OmniPay সার্ভারে যায় আপনার নাম, মোবাইল নম্বর, NID নম্বরের শেষ ৪ সংখ্যা, আর মুখ চেনার কিছু সংখ্যা ও PIN, দুটোই সুরক্ষিত অবস্থায়। তাই যেকোনো ফোন থেকে লগ ইন করতে পারবেন। আঙুলের ছাপ ফোনের বাইরে যায় না। আপনার ব্যালান্স আর লেনদেনও সার্ভারে থাকে, আর প্রতারণা ঠেকাতে মিলিয়ে দেখা হয়। অনুমতি দিলে ফোনের কন্টাক্টের নম্বরগুলো সার্ভারে মিলিয়ে দেখা হয় কার OmniPay আছে; সেগুলো রাখা হয় না। আপনার অ্যাকাউন্ট থেকে সব মুছতে পারবেন। সহকারীকে যা বলেন, আর উত্তর দিতে অ্যাকাউন্টের যেটুকু তথ্য লাগে, তা আমাদের সার্ভার হয়ে Google-এর AI-তে যায়, Google ব্যস্ত থাকলে Groq-এর AI-তে। নোটিফিকেশন চালু করলে সেগুলো Google-এর Firebase হয়ে আসে। SIM যাচাই করতে ফোন নিজের নম্বর না বললে, এই ফোন থেকে আপনার নম্বরে একটা মেসেজ যায়, যার খরচ অপারেটর কাটতে পারে।", "Your NID and face are read on this phone. No picture is saved or sent. OmniPay's server keeps your name, mobile number, the last 4 digits of your NID number, and protected forms of your PIN and of the numbers that describe your face, so you can log in on any phone. Your fingerprint never leaves the phone. Your balance and payments are kept on the server too, and checked for fraud. If you allow it, the numbers in your phone's contacts are checked on the server to see who has OmniPay; they aren't kept. You can delete your account in the app. What you ask the assistant, and the account details it needs to answer, go through our server to Google's AI, or to Groq's when Google's is busy. Notifications, if you turn them on, come through Google's Firebase. To check your SIM, if the phone doesn't say its number, it sends one message to your number, which your operator may charge for."), leading = { IconBadge(Icons.Rounded.Lock) }) },
                                { shapes -> ListRow(shapes, tr("এটা ডেমো", "This is a demo"), supporting = tr("সরকারি ডাটাবেসের সাথে NID মেলানো হয় না, আর অ্যাকাউন্টের টাকা আসল নয়।", "The NID isn't checked against the government database, and the money isn't real."), leading = { IconBadge(Icons.Rounded.Science) }) },
                            ))
                            PrimaryButton(tr("রাজি আছি, শুরু করুন", "I agree, start"), vm::next)
                        }
                        AuthStep.VOICE -> {
                            IconBadge(Icons.Rounded.Accessibility, container = MaterialTheme.colorScheme.primaryContainer, size = 128.dp, shape = MaterialShapes.Cookie9Sided.toShape())
                            Text(tr("স্ক্রিন পড়ে শোনা ও নিজে থেকে মাইক খোলা শুধু অ্যাক্সেসিবিলিটি মোডে চালু হয়।", "Spoken guidance and automatic listening are part of accessibility mode."), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                            PrimaryButton(tr("অ্যাক্সেসিবিলিটি চালু করুন", "Turn on accessibility"), { vm.useVoice(true) })
                            SecondaryButton(tr("এখন নয়", "Not now"), { vm.useVoice(false) })
                        }
                        AuthStep.COMFORT -> {
                            val settings by c.settings.settings.collectAsStateWithLifecycle()
                            val scope = rememberCoroutineScope()
                            Text(tr("যা লাগবে বেছে নিন। সব পরে সেটিংস থেকে বদলানো যায়।", "Choose what helps you. You can change all of it later in Settings."), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                            ComfortSettings(settings) { change -> scope.launch { c.settings.update(change) } }
                            PrimaryButton(tr("পরের ধাপ", "Next"), vm::next)
                        }
                        AuthStep.PHONE, AuthStep.LOGIN -> {
                            Field(vm, s, AuthField.PHONE, tr("মোবাইল নম্বর", "Mobile number"), KeyboardType.Phone, withMic, onDone = vm::next)
                            PhoneOperator.detect(s.phone)?.let { Text(lang.pick(it.bn, it.en), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            ErrorText(s.error?.text(lang))
                            PrimaryButton(if (s.step == AuthStep.LOGIN) tr("লগ ইন করুন", "Log in") else tr("পরের ধাপ", "Next"), vm::next, loading = s.busy)
                            if (s.step == AuthStep.LOGIN) {
                                SecondaryButton(tr("নতুন অ্যাকাউন্ট খুলুন", "Open a new account"), { vm.go(AuthStep.CONSENT) }, enabled = !s.busy)
                                if (registered) Text(tr("অন্য অ্যাকাউন্টে ঢুকলে আগেরটা এই ফোন থেকে সরে যাবে। সার্ভারে সেটা আগের মতোই থাকবে।", "Using another account takes the current one off this phone. It stays as it is on the server."), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                            }
                        }
                        AuthStep.DETAILS -> {
                            Field(vm, s, AuthField.NAME, tr("নাম", "Name"), KeyboardType.Text, withMic)
                            Field(vm, s, AuthField.NID, tr("NID নম্বর", "NID number"), KeyboardType.Number, withMic)
                            DateField(tr("জন্মতারিখ", "Date of birth"), NidParser.parseDate(s.birth), vm.latestBirth, vm::setBirth, { withMic { vm.listen(AuthField.BIRTH) } })
                            ErrorText(s.error?.text(lang))
                            PrimaryButton(tr("সব ঠিক আছে", "It's all correct"), vm::next)
                            SecondaryButton(tr("আবার স্ক্যান করুন", "Scan again"), { vm.go(AuthStep.NID) })
                        }
                        AuthStep.FINGERPRINT -> {
                            IconBadge(Icons.Rounded.Fingerprint, container = MaterialTheme.colorScheme.primaryContainer, size = 160.dp, shape = MaterialShapes.Cookie9Sided.toShape())
                            Text(prompt, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                            ErrorText(s.error?.text(lang))
                            if (sensor == SensorState.READY) PrimaryButton(tr("ফিঙ্গারপ্রিন্ট যোগ করুন", "Add fingerprint"), vm::next, loading = s.busy)
                            else PrimaryButton(tr("ফোনে আঙুলের ছাপ যোগ করুন", "Add a finger to the phone"), { context.open(PhonePage.FINGERPRINT) })
                            SecondaryButton(tr("পরে করব", "Do it later"), vm::skipFingerprint, enabled = !s.busy)
                        }
                        AuthStep.NID, AuthStep.FACE, AuthStep.PIN -> Unit // these have their own layouts
                    }
                }
                if (s.step == AuthStep.WELCOME || s.step == AuthStep.CONSENT) ErrorText(s.error?.text(lang))
                if (BuildConfig.DEBUG && s.step in setOf(AuthStep.WELCOME, AuthStep.LOGIN)) DebugTools(vm)
            }
        }
        if (s.step != AuthStep.PIN) Column(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(8.dp), Alignment.End) {
            listening?.partial?.takeIf { it.isNotBlank() }?.let { ChatBubble(it, fromUser = true) }
            MicFab({ withMic { vm.listen() } }, expanded = s.step == AuthStep.WELCOME && listening == null, listening = listening != null)
        }
    }
}

@Composable
private fun prompt(s: AuthState, sensor: SensorState): String {
    val lang = LocalLang.current
    return when (s.step) {
        AuthStep.WELCOME -> tr("OmniPay-তে স্বাগতম। যেকোনো সময় ভলিউম বাড়ানোর বোতাম চেপে ধরে আমার সাথে কথা বলতে পারেন। চোখে দেখতে অসুবিধা হলে বলুন, ভয়েস গাইড। নতুন অ্যাকাউন্ট খুলবেন, নাকি লগ ইন করবেন?", "Welcome to OmniPay. You can talk to me at any time by holding the volume-up button. If you have trouble seeing, say voice guide. Do you want to open a new account or log in?")
        AuthStep.LOGIN -> if (s.phone.isEmpty()) tr("যে মোবাইল নম্বর দিয়ে অ্যাকাউন্ট খুলেছেন, সেটা বলুন বা লিখুন।", "Say or type the mobile number you opened your account with.") else tr("ঠিক থাকলে হ্যাঁ বলুন।", "Say yes if that's right.")
        AuthStep.CONSENT -> tr("আপনার লাগবে বাংলাদেশের NID কার্ড আর মোবাইল নম্বর, যার SIM এই ফোনে আছে। NID আর মুখের কোনো ছবি সেভ করা বা পাঠানো হয় না। আমাদের সার্ভারে থাকে আপনার নাম, নম্বর, NID-র শেষ চার সংখ্যা, আর সুরক্ষিত অবস্থায় মুখ চেনার কিছু সংখ্যা আর PIN। আঙুলের ছাপ ফোনের বাইরে যায় না। আপনার ব্যালান্স আর লেনদেনও সার্ভারে থাকে, আর প্রতারণা ঠেকাতে মিলিয়ে দেখা হয়। অনুমতি দিলে কন্টাক্টের নম্বর মিলিয়ে দেখা হয় কার OmniPay আছে, রাখা হয় না। সহকারীকে যা বলেন, আর উত্তর দিতে যে তথ্য লাগে, তা Google-এর AI-তে যায়, Google ব্যস্ত থাকলে Groq-এর AI-তে। রাজি থাকলে হ্যাঁ বলুন।", "You'll need a Bangladeshi NID card, and a mobile number whose SIM is in this phone. No picture of your NID or face is saved or sent. Our server keeps your name, your number, the last four digits of your NID, and protected forms of your PIN and of the numbers that describe your face. Your fingerprint never leaves the phone. Your balance and payments are kept on our server too, and checked for fraud. If you allow it, your contacts' numbers are checked to see who has OmniPay, and aren't kept. What you ask the assistant, and the details it needs to answer, go to Google's AI, or to Groq's when Google's is busy. Say yes if you agree.")
        AuthStep.VOICE -> tr(
            "অ্যাক্সেসিবিলিটি মোডে বড় লেখা, বেশি বৈপরীত্য ও কথায় নির্দেশনা থাকবে।",
            "Accessibility mode adds larger text, higher contrast and spoken guidance.",
        )
        AuthStep.COMFORT -> if (s.heard.isNotEmpty()) tr("আর কিছু? না হলে বলুন, পরের ধাপ।", "Anything else? If not, say next.")
            else tr("অ্যাপটা আপনার সুবিধা মতো করে নিন। বলতে পারেন হাই কনট্রাস্ট, বা কম নড়াচড়া। রং চিনতে অসুবিধা হলে বলুন লাল, সবুজ, নীল, বা কোনো রং দেখি না। কিছু না লাগলে বলুন, পরের ধাপ।", "Make the app comfortable for you. You can say high contrast, or less motion. If some colours are hard to see, say red, green, blue, or no colours. If you don't need anything, say next.")
        AuthStep.PHONE -> if (s.phone.isEmpty()) tr("আপনার মোবাইল নম্বর বলুন বা লিখুন।", "Say or type your mobile number.") else tr("ঠিক থাকলে হ্যাঁ বলুন।", "Say yes if that's right.")
        AuthStep.DETAILS -> when {
            s.name.isBlank() -> tr("আপনার নাম বলুন বা লিখুন।", "Say or type your name.")
            s.nid.isBlank() -> tr("আপনার NID নম্বর বলুন বা লিখুন।", "Say or type your NID number.")
            s.birth.isBlank() -> tr("আপনার জন্মতারিখ বলুন, বা ক্যালেন্ডার থেকে বেছে নিন।", "Say your date of birth, or choose it from the calendar.")
            else -> {
                val last4 = BanglaFormat.digits(s.nid.filter(Char::isLetterOrDigit).takeLast(4), lang).toList().joinToString(" ")
                val birth = NidParser.parseDate(s.birth)?.let { BanglaFormat.date(it, lang) } ?: s.birth
                tr("নাম ${s.name}। NID-র শেষ চার সংখ্যা $last4। জন্মতারিখ $birth। সব ঠিক থাকলে হ্যাঁ বলুন। কিছু ভুল থাকলে বলুন কোনটা: নাম, NID নম্বর, না জন্মতারিখ।", "Name: ${s.name}. NID ending in $last4. Date of birth: $birth. Say yes if it's all correct. If something is wrong, say which: name, NID number, or date of birth.")
            }
        }
        AuthStep.PIN -> if (s.chosenPin == null) tr("৫ সংখ্যার একটা OmniPay PIN বানান। মুখ বা ফিঙ্গারপ্রিন্ট কাজ না করলে এটা লাগবে। PIN মুখে বলবেন না, কাউকে জানাবেন না।", "Make a 5-digit OmniPay PIN. You'll need it when your face or fingerprint doesn't work. Don't say it out loud or tell anyone.")
            else tr("একই PIN আবার দিন।", "Enter the same PIN again.")
        AuthStep.FINGERPRINT ->
            if (sensor == SensorState.READY) tr("অ্যাকাউন্ট খোলা হয়েছে। এখন ফিঙ্গারপ্রিন্ট যোগ করতে পারেন, মুখ চেনা না গেলে কাজে লাগবে। যোগ করতে হ্যাঁ বলুন, না চাইলে বলুন পরে।", "Your account is open. You can add your fingerprint now, for when your face can't be recognised. Say yes to add it, or say later.")
            else tr("অ্যাকাউন্ট খোলা হয়েছে। ফিঙ্গারপ্রিন্ট দিয়েও খুলতে চাইলে আগে এই ফোনে আঙুলের ছাপ যোগ করুন, তারপর ফিরে আসুন। না চাইলে বলুন পরে।", "Your account is open. To use your fingerprint too, first add a finger to this phone, then come back. Or say later.")
        AuthStep.NID, AuthStep.FACE -> "" // the camera screens speak for themselves
    }
}

/** The settings that decide whether someone can use the rest of sign-up come first. */
@Composable
private fun Accessibility(c: AppContainer) {
    val scope = rememberCoroutineScope()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    ListGroup(listOfNotNull(
        { shapes -> Toggle(shapes, tr("অ্যাক্সেসিবিলিটি মোড", "Accessibility mode"), ACCESSIBILITY.let { tr(it.first, it.second) }, settings.accessibilityMode, Icons.Rounded.Accessibility) { on -> scope.launch { c.settings.update { it.copy(accessibilityMode = on) } } } },
        { shapes -> ListRow(shapes, tr("ভলিউম বোতাম দিয়ে কথা বলুন", "Talk with volume-up"), supporting = tr("ভলিউম বাড়ানোর বোতাম চেপে ধরে আমার সাথে কথা বলুন।", "Hold volume-up to talk to me."), leading = { IconBadge(Icons.AutoMirrored.Rounded.VolumeUp) }) },
    ))
}

@Composable
private fun LanguageChoice(c: AppContainer) {
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Choice(
            listOf(Lang.BN to "বাংলা", Lang.EN to "English"),
            settings.language,
            Modifier.widthIn(max = 220.dp),
        ) { language -> scope.launch { c.settings.update { it.copy(language = language, voiceLanguage = language) } } }
    }
}

@Composable
fun StepProgress(step: AuthStep, modifier: Modifier = Modifier) {
    if (step.number == 0) return
    val lang = LocalLang.current
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Text(BanglaFormat.digits(tr("ধাপ ${step.number}/${AuthStep.COUNT}", "Step ${step.number} of ${AuthStep.COUNT}"), lang), style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.primary)
        val done by animateFloatAsState(step.number / AuthStep.COUNT.toFloat(), MaterialTheme.motionScheme.slowSpatialSpec(), label = "progress")
        val bar = Modifier.fillMaxWidth().clearAndSetSemantics { }
        if (LocalReducedMotion.current) LinearProgressIndicator({ done.coerceIn(0f, 1f) }, bar) else LinearWavyProgressIndicator({ done.coerceIn(0f, 1f) }, bar)
    }
}

@Composable
private fun Field(vm: AuthViewModel, s: AuthState, field: AuthField, label: String, type: KeyboardType, withMic: (() -> Unit) -> Unit, onDone: (() -> Unit)? = null) {
    OutlinedTextField(
        s[field], { vm.set(field, it) }, Modifier.fillMaxWidth(), shape = OutlinedTextFieldDefaults.roundedShape, singleLine = true, enabled = !s.busy,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = if (onDone == null) ImeAction.Next else ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        trailingIcon = { RoundButton(MicIcon, tr("$label মুখে বলুন", "Say your ${label.lowercase()}"), { withMic { vm.listen(field) } }) },
    )
}

@Composable
private fun DebugTools(vm: AuthViewModel) {
    Spacer(Modifier.height(8.dp))
    TextButton(vm::openDemo, ButtonDefaults.shapes(), interactionSource = rememberTouch()) { Text("DEBUG: open the demo account, no NID", style = MaterialTheme.typography.labelSmall) }
}

/** Speaks camera guidance. Waits for the last hint to finish, ignores flicker, and repeats while nothing changes. TalkBack reads the same text from the screen. */
@Composable
internal fun SpokenHint(c: AppContainer, text: String, wait: Long = 500) {
    val context = LocalContext.current
    LaunchedEffect(text) {
        if (!c.settings.current.accessibilityMode) return@LaunchedEffect
        if (talkBackOn(context)) return@LaunchedEffect
        delay(wait)
        withTimeoutOrNull(3_000) { c.speechOutput.speaking.first { !it } }
        while (true) { if (c.speechInput.state.value !is SpeechState.Listening) c.say(text); delay(8_000) }
    }
}
