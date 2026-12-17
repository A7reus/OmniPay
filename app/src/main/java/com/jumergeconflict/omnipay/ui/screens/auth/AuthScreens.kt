package com.jumergeconflict.omnipay.ui.screens.auth

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.BuildConfig
import com.jumergeconflict.omnipay.kyc.NidParser
import com.jumergeconflict.omnipay.security.KeystoreFingerprint
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.ui.components.ChatBubble
import com.jumergeconflict.omnipay.ui.components.DateField
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.Mascot
import com.jumergeconflict.omnipay.ui.components.MicButton
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PinPad
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.components.TopAndBottom
import com.jumergeconflict.omnipay.ui.components.micAllowed
import com.jumergeconflict.omnipay.ui.components.rememberMicAccess
import com.jumergeconflict.omnipay.ui.screens.settings.Choice
import com.jumergeconflict.omnipay.ui.screens.settings.Toggle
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
    LaunchedEffect(Unit) { vm.begin(registered) }
    val canGoBack = s.step != AuthStep.WELCOME && !(s.step == AuthStep.LOGIN && registered)
    BackHandler(canGoBack && !s.verifying) { vm.back(registered) }

    val title = s.step.title(lang)
    // Moving TalkBack to each new step is the pane title's job: the steps share one screen.
    Box(Modifier.fillMaxSize().semantics { paneTitle = title }) {
        if (s.verifying) {
            val known by produceState<Boolean?>(null, s.phone) { value = vm.onThisPhone(s.phone) }
            known?.let { VerifyScreen(c, s.phone, tr("OmniPay-তে লগ ইন", "Log in to OmniPay"), BanglaFormat.digits(s.phone, lang), { vm.stopVerifying() }, it, vm::stopVerifying, vm::onVerified) }
        } else when (s.step) {
            AuthStep.NID -> NidStep(c, vm)
            AuthStep.FACE -> FaceStep(c, AuthStep.FACE, { vm.back(registered) }, vm::onFaceDone)
            else -> FormStep(c, vm, s, registered, canGoBack)
        }
    }
}

@Composable
private fun FormStep(c: AppContainer, vm: AuthViewModel, s: AuthState, registered: Boolean, canGoBack: Boolean) {
    val lang = LocalLang.current
    val context = LocalContext.current
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val speech by vm.speech.collectAsStateWithLifecycle()
    val listening = speech as? SpeechState.Listening
    val withMic = rememberMicAccess(c)
    var sensor by remember { mutableStateOf(c.fingerprint.state()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { sensor = c.fingerprint.state() } // a finger may just have been added in the phone's settings
    val prompt = prompt(s, sensor)

    // Say each step out loud. In accessibility mode the mic then opens by itself, like the assistant's does.
    LaunchedEffect(s.step, s.turn, lang) {
        delay(600)
        if (s.busy || talkBackOn(context)) return@LaunchedEffect
        c.say(s.heard + prompt) {
            if (c.settings.current.accessibilityMode && vm.state.value.step == s.step && vm.speech.value !is SpeechState.Listening && micAllowed(context)) vm.listen()
        }
    }

    Box(Modifier.fillMaxSize().imePadding()) {
        OmniScaffold(if (s.step == AuthStep.WELCOME) "" else s.step.title(lang), if (canGoBack && s.step != AuthStep.FINGERPRINT) ({ vm.back(registered) }) else null) { padding ->
            if (s.step == AuthStep.PIN) TopAndBottom(Modifier.padding(padding), top = {
                StepProgress(s.step)
                Text(prompt, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                ErrorText(s.error?.text(lang))
                if (s.busy) CircularProgressIndicator()
            }) { PinPad(s.pin, vm::onPin, vm::onPinFull, enabled = !s.busy) }
            else Column(
                Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 112.dp),
                Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally,
            ) {
                StepProgress(s.step)
                key(s.step) {
                    when (s.step) {
                        AuthStep.WELCOME -> {
                            Mascot(128.dp)
                            Text("OmniPay", style = WordmarkStyle, color = MaterialTheme.colorScheme.primary)
                            Text(tr("কথা বলেই ব্যাংকিং, AI এজেন্টের সাথে", "Voice-first banking with an AI agent"), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                            Accessibility(c)
                            PrimaryButton(tr("নতুন অ্যাকাউন্ট খুলুন", "Open a new account"), vm::next, enabled = !s.busy)
                            SecondaryButton(tr("লগ ইন করুন", "Log in"), { vm.go(AuthStep.LOGIN) }, enabled = !s.busy)
                        }
                        AuthStep.CONSENT -> {
                            Info(tr("আপনার লাগবে", "You'll need"), tr("বাংলাদেশের NID কার্ড, আর মোবাইল নম্বর। বয়স অন্তত ১৮ হতে হবে।", "A Bangladeshi NID card and a mobile number. You must be 18 or older."))
                            Info(tr("আপনার তথ্য", "Your information"), tr("NID আর মুখ ফোনেই পড়া হয়। কোনো ছবি সেভ করা বা পাঠানো হয় না। OmniPay সার্ভারে যায় আপনার নাম, মোবাইল নম্বর, NID নম্বরের শেষ ৪ সংখ্যা, আর মুখ চেনার কিছু সংখ্যা ও PIN, দুটোই সুরক্ষিত অবস্থায়। তাই যেকোনো ফোন থেকে লগ ইন করতে পারবেন। আঙুলের ছাপ ফোনের বাইরে যায় না। সেটিংস থেকে সব মুছতে পারবেন। প্রতারণা ঠেকাতে লেনদেনের তথ্যও সার্ভারে যায়। সহকারীকে যা বলেন, আর উত্তর দিতে অ্যাকাউন্টের যেটুকু তথ্য লাগে, তা আমাদের সার্ভার হয়ে Google-এর AI-তে যায়।", "Your NID and face are read on this phone. No picture is saved or sent. OmniPay's server keeps your name, mobile number, the last 4 digits of your NID number, and protected forms of your PIN and of the numbers that describe your face, so you can log in on any phone. Your fingerprint never leaves the phone. You can delete all of this in Settings. To catch fraud, payment details go to the server too. What you ask the assistant, and the account details it needs to answer, go through our server to Google's AI."))
                            Info(tr("এটা ডেমো", "This is a demo"), tr("সরকারি ডাটাবেসের সাথে NID মেলানো হয় না, আর অ্যাকাউন্টের টাকা আসল নয়।", "The NID isn't checked against the government database, and the money isn't real."))
                            PrimaryButton(tr("রাজি আছি, শুরু করুন", "I agree, start"), vm::next)
                        }
                        AuthStep.PHONE, AuthStep.LOGIN -> {
                            Field(vm, s, AuthField.PHONE, tr("মোবাইল নম্বর", "Mobile number"), KeyboardType.Phone, withMic, onDone = vm::next)
                            PhoneOperator.detect(s.phone)?.let { Text(lang.pick(it.bn, it.en), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            ErrorText(s.error?.text(lang))
                            PrimaryButton(if (s.step == AuthStep.LOGIN) tr("লগ ইন করুন", "Log in") else tr("পরের ধাপ", "Next"), vm::next, loading = s.busy)
                            if (s.step == AuthStep.LOGIN) {
                                SecondaryButton(tr("নতুন অ্যাকাউন্ট খুলুন", "Open a new account"), { vm.go(AuthStep.CONSENT) }, enabled = !s.busy)
                                if (registered) Text(tr("অন্য অ্যাকাউন্টে ঢুকলে এই ফোনে থাকা আগের অ্যাকাউন্টের লেনদেনের তালিকা মুছে যাবে।", "Using another account removes the current one's list of transactions from this phone."), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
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
                            Icon(Icons.Rounded.Fingerprint, null, Modifier.size(128.dp), MaterialTheme.colorScheme.primary)
                            Text(prompt, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                            ErrorText(s.error?.text(lang))
                            if (sensor == SensorState.READY) PrimaryButton(tr("ফিঙ্গারপ্রিন্ট যোগ করুন", "Add fingerprint"), vm::next, loading = s.busy)
                            else PrimaryButton(tr("ফোনে আঙুলের ছাপ যোগ করুন", "Add a finger to the phone"), { context.openFingerprintSettings() })
                            SecondaryButton(tr("পরে করব", "Do it later"), vm::skipFingerprint, enabled = !s.busy)
                        }
                        AuthStep.NID, AuthStep.FACE, AuthStep.PIN -> Unit // these have their own layouts
                    }
                }
                if (s.step == AuthStep.WELCOME || s.step == AuthStep.CONSENT) ErrorText(s.error?.text(lang))
                if (BuildConfig.DEBUG && s.step in setOf(AuthStep.WELCOME, AuthStep.LOGIN)) DebugTools(c, vm, settings.fakeBiometrics)
            }
        }
        if (s.step != AuthStep.PIN) Column(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(8.dp), Alignment.End) {
            listening?.partial?.takeIf { it.isNotBlank() }?.let { ChatBubble(it, fromUser = true) }
            MicButton({ withMic { vm.listen() } }, size = 64.dp, listening = listening != null, level = listening?.rms ?: 0f)
        }
    }
}

@Composable
private fun prompt(s: AuthState, sensor: SensorState): String {
    val lang = LocalLang.current
    return when (s.step) {
        AuthStep.WELCOME -> tr("OmniPay-তে স্বাগতম। নতুন অ্যাকাউন্ট খুলবেন, নাকি লগ ইন করবেন? মাইক চেপে বলতে পারেন।", "Welcome to OmniPay. Do you want to open a new account or log in? You can tap the mic and say it.")
        AuthStep.LOGIN -> if (s.phone.isEmpty()) tr("যে মোবাইল নম্বর দিয়ে অ্যাকাউন্ট খুলেছেন, সেটা বলুন বা লিখুন।", "Say or type the mobile number you opened your account with.") else tr("ঠিক থাকলে হ্যাঁ বলুন।", "Say yes if that's right.")
        AuthStep.CONSENT -> tr("আপনার লাগবে বাংলাদেশের NID কার্ড আর মোবাইল নম্বর। NID আর মুখের কোনো ছবি সেভ করা বা পাঠানো হয় না। আমাদের সার্ভারে থাকে আপনার নাম, নম্বর, NID-র শেষ চার সংখ্যা, আর সুরক্ষিত অবস্থায় মুখ চেনার কিছু সংখ্যা আর PIN। আঙুলের ছাপ ফোনের বাইরে যায় না। প্রতারণা ঠেকাতে লেনদেনের তথ্যও সার্ভারে যায়। সহকারীকে যা বলেন, আর উত্তর দিতে যে তথ্য লাগে, তা Google-এর AI-তে যায়। রাজি থাকলে হ্যাঁ বলুন।", "You'll need a Bangladeshi NID card and a mobile number. No picture of your NID or face is saved or sent. Our server keeps your name, your number, the last four digits of your NID, and protected forms of your PIN and of the numbers that describe your face. Your fingerprint never leaves the phone. To catch fraud, payment details go to our server too. What you ask the assistant, and the details it needs to answer, go to Google's AI. Say yes if you agree.")
        AuthStep.PHONE -> if (s.phone.isEmpty()) tr("আপনার মোবাইল নম্বর বলুন বা লিখুন।", "Say or type your mobile number.") else tr("ঠিক থাকলে হ্যাঁ বলুন।", "Say yes if that's right.")
        AuthStep.DETAILS -> when {
            s.name.isBlank() -> tr("আপনার নাম বলুন বা লিখুন।", "Say or type your name.")
            s.nid.isBlank() -> tr("আপনার NID নম্বর বলুন বা লিখুন।", "Say or type your NID number.")
            s.birth.isBlank() -> tr("আপনার জন্মতারিখ বলুন, বা ক্যালেন্ডার থেকে বেছে নিন।", "Say your date of birth, or choose it from the calendar.")
            else -> {
                val last4 = BanglaFormat.digits(s.nid.filter(Char::isLetterOrDigit).takeLast(4), lang).toList().joinToString(" ")
                val birth = NidParser.parseDate(s.birth)?.let { BanglaFormat.date(it, lang) } ?: s.birth
                tr("নাম ${s.name}। NID-র শেষ চার সংখ্যা $last4। জন্মতারিখ $birth। সব ঠিক থাকলে হ্যাঁ বলুন।", "Name: ${s.name}. NID ending in $last4. Date of birth: $birth. Say yes if it's all correct.")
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
    OmniCard(Modifier.fillMaxWidth()) {
        Choice(listOf(Lang.BN to "বাংলা", Lang.EN to "English"), settings.language) { l -> scope.launch { c.settings.update { it.copy(language = l, voiceLanguage = l) } } }
        Toggle(tr("অ্যাক্সেসিবিলিটি মোড", "Accessibility mode"), tr("বড় লেখা, হাই কনট্রাস্ট, বেশি ভয়েস গাইড", "Larger text, high contrast, more voice guidance"), settings.accessibilityMode) { on -> scope.launch { c.settings.update { it.copy(accessibilityMode = on) } } }
    }
}

@Composable
fun StepProgress(step: AuthStep, modifier: Modifier = Modifier) {
    if (step.number == 0) return
    val lang = LocalLang.current
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Text(BanglaFormat.digits(tr("ধাপ ${step.number}/${AuthStep.COUNT}", "Step ${step.number} of ${AuthStep.COUNT}"), lang), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        LinearProgressIndicator({ step.number / AuthStep.COUNT.toFloat() }, Modifier.fillMaxWidth().height(8.dp).clearAndSetSemantics { })
    }
}

@Composable
private fun ColumnScope.Info(title: String, body: String) = OmniCard(Modifier.fillMaxWidth()) {
    Column(Modifier.semantics(mergeDescendants = true) { }) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(body, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Field(vm: AuthViewModel, s: AuthState, field: AuthField, label: String, type: KeyboardType, withMic: (() -> Unit) -> Unit, onDone: (() -> Unit)? = null) {
    OutlinedTextField(
        s[field], { vm.set(field, it) }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, singleLine = true, enabled = !s.busy,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = if (onDone == null) ImeAction.Next else ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        trailingIcon = { IconButton({ withMic { vm.listen(field) } }) { Icon(Icons.Rounded.Mic, tr("$label মুখে বলুন", "Say your ${label.lowercase()}")) } },
    )
}

/** The phone's own screen for adding a finger. Some phones don't have it, so the general settings are the way round. */
internal fun android.content.Context.openFingerprintSettings() {
    try { startActivity(KeystoreFingerprint.settings()) } catch (_: ActivityNotFoundException) { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
}

@Composable
private fun DebugTools(c: AppContainer, vm: AuthViewModel, fake: Boolean) {
    val scope = rememberCoroutineScope()
    Spacer(Modifier.height(8.dp))
    TextButton(vm::openDemo) { Text("DEBUG: open the demo account, no NID", style = MaterialTheme.typography.labelSmall) }
    TextButton({ scope.launch { c.settings.update { it.copy(fakeBiometrics = !it.fakeBiometrics) } } }) {
        Text("DEBUG: fake biometrics ${if (fake) "ON" else "OFF"}", style = MaterialTheme.typography.labelSmall)
    }
}

internal fun talkBackOn(context: android.content.Context) =
    context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true

/** Speaks camera guidance. Waits for the last hint to finish, ignores flicker, and repeats while nothing changes. TalkBack reads the same text from the screen. */
@Composable
internal fun SpokenHint(c: AppContainer, text: String, wait: Long = 500) {
    val context = LocalContext.current
    LaunchedEffect(text) {
        if (talkBackOn(context)) return@LaunchedEffect
        delay(wait)
        withTimeoutOrNull(3_000) { c.speechOutput.speaking.first { !it } }
        while (true) { c.say(text); delay(8_000) }
    }
}
