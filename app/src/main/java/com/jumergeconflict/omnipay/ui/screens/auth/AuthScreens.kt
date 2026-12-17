package com.jumergeconflict.omnipay.ui.screens.auth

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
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
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.BuildConfig
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.ui.components.ChatBubble
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.Mascot
import com.jumergeconflict.omnipay.ui.components.MicButton
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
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
    BackHandler(canGoBack || s.faceLogin) { if (s.faceLogin) vm.faceLogin(false) else vm.back(registered) }

    val title = s.step.title(lang)
    // Moving TalkBack to each new step is the pane title's job: the steps share one screen.
    Box(Modifier.fillMaxSize().semantics { paneTitle = title }) {
        if (s.faceLogin) FaceLogin(c, vm::onRecognised) { vm.faceLogin(false) }
        else when (s.step) {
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
    val faceReady by c.faces.ready.collectAsStateWithLifecycle(false)
    val canUseFace = registered && faceReady && cameraAllowed(context)
    val prompt = prompt(s) + if (s.step == AuthStep.LOGIN && canUseFace && s.phone.isEmpty()) tr(" অথবা “মুখ” বলে মুখ দেখিয়ে লগ ইন করুন।", " Or say “face” to log in with your face.") else ""

    // Say each step out loud. In accessibility mode the mic then opens by itself, like the assistant's does.
    LaunchedEffect(s.step, s.turn, lang) {
        delay(600)
        if (s.busy || talkBackOn(context)) return@LaunchedEffect
        c.say(s.heard + prompt) {
            if (c.settings.current.accessibilityMode && vm.state.value.step == s.step && vm.speech.value !is SpeechState.Listening && micAllowed(context)) vm.listen()
        }
    }

    Box(Modifier.fillMaxSize().imePadding()) {
        OmniScaffold(if (s.step == AuthStep.WELCOME) "" else s.step.title(lang), if (canGoBack) ({ vm.back(registered) }) else null) { padding ->
            Column(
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
                            Info(tr("আপনার লাগবে", "You'll need"), tr("বাংলাদেশের NID কার্ড, মোবাইল নম্বর, আর লক চালু করা এই ফোন। বয়স অন্তত ১৮ হতে হবে।", "A Bangladeshi NID card, a mobile number, and this phone with its screen lock on. You must be 18 or older."))
                            Info(tr("আপনার তথ্য", "Your information"), tr("NID আর মুখ এই ফোনেই দেখা হয়। কোনো ছবি সেভ করা বা পাঠানো হয় না। NID নম্বরের শুধু শেষ ৪ সংখ্যা, আর মুখ চেনার কিছু এনক্রিপ্ট করা সংখ্যা ফোনে থাকে, যাতে মুখ দেখিয়ে লগ ইন করতে পারেন। সেটিংস থেকে তা মুছতে পারবেন। প্রতারণা ঠেকাতে আপনার মোবাইল নম্বর আর লেনদেনের তথ্য OmniPay সার্ভারে যায়। সহকারীকে যা বলেন, আর উত্তর দিতে অ্যাকাউন্টের যেটুকু তথ্য লাগে, তা আমাদের সার্ভার হয়ে Google-এর AI-তে যায়।", "Your NID and face are read on this phone. No picture is saved or sent. The phone keeps the last 4 digits of the NID number, and an encrypted description of your face so you can log in with it. You can delete that in Settings. To catch fraud, your mobile number and payment details go to OmniPay's server. What you ask the assistant, and the account details it needs to answer, go through our server to Google's AI."))
                            Info(tr("এটা ডেমো", "This is a demo"), tr("সরকারি ডাটাবেসের সাথে NID মেলানো হয় না, আর অ্যাকাউন্টের টাকা আসল নয়।", "The NID isn't checked against the government database, and the money isn't real."))
                            PrimaryButton(tr("রাজি আছি, শুরু করুন", "I agree, start"), vm::next)
                        }
                        AuthStep.PHONE, AuthStep.LOGIN -> {
                            Field(vm, s, AuthField.PHONE, tr("মোবাইল নম্বর", "Mobile number"), KeyboardType.Phone, withMic, onDone = vm::next)
                            PhoneOperator.detect(s.phone)?.let { Text(lang.pick(it.bn, it.en), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            ErrorText(s.error?.text(lang))
                            SecuritySettings(s)
                            PrimaryButton(if (s.step == AuthStep.LOGIN) tr("লগ ইন করুন", "Log in") else tr("পরের ধাপ", "Next"), vm::next, loading = s.busy)
                            if (s.step == AuthStep.LOGIN) {
                                if (canUseFace) SecondaryButton(tr("মুখ দেখিয়ে লগ ইন করুন", "Log in with your face"), { vm.faceLogin(true) }, enabled = !s.busy)
                                SecondaryButton(tr("নতুন অ্যাকাউন্ট খুলুন", "Open a new account"), { vm.go(AuthStep.CONSENT) }, enabled = !s.busy)
                                if (registered) Text(tr("নতুন অ্যাকাউন্ট চালু হলে এই ফোনের আগের অ্যাকাউন্ট মুছে যাবে।", "Activating a new account removes the one already on this phone."), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                            }
                        }
                        AuthStep.DETAILS -> {
                            Field(vm, s, AuthField.NAME, tr("নাম", "Name"), KeyboardType.Text, withMic)
                            Field(vm, s, AuthField.NID, tr("NID নম্বর", "NID number"), KeyboardType.Number, withMic)
                            Field(vm, s, AuthField.BIRTH, tr("জন্মতারিখ (দিন/মাস/বছর)", "Date of birth (day/month/year)"), KeyboardType.Text, withMic, onDone = vm::next)
                            ErrorText(s.error?.text(lang))
                            PrimaryButton(tr("সব ঠিক আছে", "It's all correct"), vm::next)
                            SecondaryButton(tr("আবার স্ক্যান করুন", "Scan again"), { vm.go(AuthStep.NID) })
                        }
                        else -> {
                            Mascot(128.dp)
                            Text(s.name, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                            Text(BanglaFormat.digits(s.phone, lang), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(prompt, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                            ErrorText(s.error?.text(lang))
                            SecuritySettings(s)
                            PrimaryButton(tr("অ্যাকাউন্ট চালু করুন", "Activate account"), vm::next, loading = s.busy)
                        }
                    }
                }
                if (s.step == AuthStep.WELCOME || s.step == AuthStep.CONSENT) ErrorText(s.error?.text(lang))
                if (BuildConfig.DEBUG && s.step in setOf(AuthStep.WELCOME, AuthStep.LOGIN)) DebugTools(c, vm, settings.fakeBiometrics)
            }
        }
        Column(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(8.dp), Alignment.End) {
            listening?.partial?.takeIf { it.isNotBlank() }?.let { ChatBubble(it, fromUser = true) }
            MicButton({ withMic { vm.listen() } }, size = 64.dp, listening = listening != null, level = listening?.rms ?: 0f)
        }
    }
}

@Composable
private fun prompt(s: AuthState): String {
    val lang = LocalLang.current
    return when (s.step) {
        AuthStep.WELCOME -> tr("OmniPay-তে স্বাগতম। নতুন অ্যাকাউন্ট খুলবেন, নাকি লগ ইন করবেন? মাইক চেপে বলতে পারেন।", "Welcome to OmniPay. Do you want to open a new account or log in? You can tap the mic and say it.")
        AuthStep.LOGIN -> if (s.phone.isEmpty()) tr("যে মোবাইল নম্বর দিয়ে অ্যাকাউন্ট খুলেছেন, সেটা বলুন বা লিখুন।", "Say or type the mobile number you opened your account with.") else tr("ঠিক থাকলে হ্যাঁ বলুন।", "Say yes if that's right.")
        AuthStep.CONSENT -> tr("আপনার লাগবে বাংলাদেশের NID কার্ড, মোবাইল নম্বর, আর লক চালু করা এই ফোন। NID আর মুখের কোনো ছবি সেভ করা বা পাঠানো হয় না। মুখ দেখিয়ে লগ ইন করার জন্য মুখ চেনার তথ্য এনক্রিপ্ট করে শুধু এই ফোনে থাকে। প্রতারণা ঠেকাতে মোবাইল নম্বর আর লেনদেনের তথ্য সার্ভারে যায়। সহকারীকে যা বলেন, আর উত্তর দিতে যে তথ্য লাগে, তা Google-এর AI-তে যায়। রাজি থাকলে হ্যাঁ বলুন।", "You'll need a Bangladeshi NID card, a mobile number, and this phone with its screen lock on. No picture of your NID or face is saved or sent. So you can log in with your face, an encrypted description of it stays on this phone only. To catch fraud, your mobile number and payment details go to our server. What you ask the assistant, and the details it needs to answer, go to Google's AI. Say yes if you agree.")
        AuthStep.PHONE -> if (s.phone.isEmpty()) tr("আপনার মোবাইল নম্বর বলুন বা লিখুন।", "Say or type your mobile number.") else tr("ঠিক থাকলে হ্যাঁ বলুন।", "Say yes if that's right.")
        AuthStep.DETAILS -> when {
            s.name.isBlank() -> tr("আপনার নাম বলুন বা লিখুন।", "Say or type your name.")
            s.nid.isBlank() -> tr("আপনার NID নম্বর বলুন বা লিখুন।", "Say or type your NID number.")
            s.birth.isBlank() -> tr("আপনার জন্মতারিখ বলুন বা লিখুন।", "Say or type your date of birth.")
            else -> {
                val last4 = BanglaFormat.digits(s.nid.filter(Char::isLetterOrDigit).takeLast(4), lang).toList().joinToString(" ")
                val birth = BanglaFormat.digits(s.birth.replace('/', ' '), lang)
                tr("নাম ${s.name}। NID-র শেষ চার সংখ্যা $last4। জন্মতারিখ $birth। সব ঠিক থাকলে হ্যাঁ বলুন।", "Name: ${s.name}. NID ending in $last4. Date of birth: $birth. Say yes if it's all correct.")
            }
        }
        else -> tr("শেষ ধাপ। এরপর অ্যাপ খুললেই মুখ দেখে আপনাকে চিনবে। না চিনলে, আর টাকা পাঠাতে, এই ফোনের ফিঙ্গারপ্রিন্ট, ফেস বা PIN লাগবে। আলাদা কোনো PIN মনে রাখতে হবে না। চালু করতে হ্যাঁ বলুন।", "Last step. From now on the app recognises your face when you open it. If it can't, and whenever you pay, use this phone's fingerprint, face or PIN. There's no extra PIN to remember. Say yes to activate.")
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

@Composable
private fun SecuritySettings(s: AuthState) {
    val context = LocalContext.current
    if (s.error == Errors.BIOMETRIC_NOT_SET) SecondaryButton(tr("ফোনের সিকিউরিটি সেটিংস", "Phone security settings"), { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) })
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
