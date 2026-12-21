package com.jumergeconflict.omnipay.ui.screens.auth

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NoSim
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.SimCardAlert
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.BuildConfig
import com.jumergeconflict.omnipay.agent.Affirmation
import com.jumergeconflict.omnipay.navigation.PhonePage
import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.security.SimProof
import com.jumergeconflict.omnipay.security.SimView
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.Loading
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PlainButton
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.components.activity
import com.jumergeconflict.omnipay.ui.components.open
import com.jumergeconflict.omnipay.ui.components.rememberMicAccess
import com.jumergeconflict.omnipay.ui.components.talkBackOn
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.voice.SpeechState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** The SIMs in the phone, looked at again every two seconds while OmniPay is on screen, so taking one out is noticed at once. */
@Composable
fun rememberSims(c: AppContainer): SimView {
    var view by remember { mutableStateOf(c.sims.view()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { view = c.sims.view(); delay(2_000) }
        }
    }
    return view
}

/** Without a working SIM nothing in OmniPay opens, not even sign-up. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NoSim(c: AppContainer) {
    val title = tr("SIM কার্ড নেই", "No SIM card")
    val text = tr(
        "OmniPay শুধু SIM কার্ড থাকা ফোনে চলে। আপনার OmniPay নম্বরের SIM ফোনে দিন। SIM দেওয়া থাকলে দেখুন, এয়ারপ্লেন মোড বন্ধ কি না।",
        "OmniPay only works with a SIM card in the phone. Put in the SIM for your OmniPay number. If it's already in, check that airplane mode is off.",
    )
    val context = LocalContext.current
    LaunchedEffect(text) { if (!talkBackOn(context)) c.say(text) }
    LaunchedEffect(Unit) { c.ui.events.collect { if (it is UiEvent.Speak && c.settings.current.accessibilityMode) c.say(text) } }
    OmniScaffold(title) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().semantics { paneTitle = title }.padding(24.dp), Arrangement.spacedBy(24.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            IconBadge(Icons.Rounded.NoSim, container = MaterialTheme.colorScheme.errorContainer, size = 128.dp, shape = MaterialShapes.Cookie9Sided.toShape())
            Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        }
    }
}

private enum class SimStep { LOOK, MESSAGE, SENDING, NOT_SENT, NOT_ARRIVED }

/**
 * Shows that the SIM for [phone] is in this phone, then calls [onDone] with it. First by asking Android, which costs nothing, then, if
 * the SIM doesn't say its number, by a message from this phone to [phone] that only comes back if that SIM is here.
 * [missing]: the account's SIM was here before and has gone. [other] is a second way out, like logging in to another account.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SimCheck(c: AppContainer, phone: String, onDone: (Int) -> Unit, onCancel: (() -> Unit)?, missing: Boolean = false, other: Pair<String, () -> Unit>? = null) {
    val context = LocalContext.current
    val lang = LocalLang.current
    val scope = rememberCoroutineScope()
    val done by rememberUpdatedState(onDone)
    var step by rememberSaveable { mutableStateOf(SimStep.LOOK) }
    var refused by rememberSaveable { mutableStateOf(false) }
    var turn by remember { mutableIntStateOf(0) }
    val number = BanglaFormat.digits(phone, lang)

    fun lookAgain() {
        if (c.sims.networks() == null) { step = SimStep.LOOK; return }
        c.simProof.quick(phone)?.let { return done(it) }
        if (step == SimStep.LOOK) step = SimStep.MESSAGE
    }
    fun send() {
        step = SimStep.SENDING
        scope.launch {
            step = when (val r = c.simProof.byMessage(phone)) {
                is SimProof.Result.Ok -> return@launch done(r.sim)
                SimProof.Result.NotAllowed -> SimStep.MESSAGE
                SimProof.Result.NotSent -> SimStep.NOT_SENT
                SimProof.Result.NotArrived -> SimStep.NOT_ARRIVED
            }
            turn++
        }
    }
    LaunchedEffect(Unit) { lookAgain() }

    val phonePermissions = arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS)
    val smsPermissions = arrayOf(Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS)
    val askPhone = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got ->
        if (got.values.all { it }) lookAgain() else { refused = true; turn++ }
    }
    val askSms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got ->
        if (got.values.all { it }) send() else { refused = true; turn++ }
    }
    // Once refused, Android stops asking, so only OmniPay's permission page can allow it.
    fun mustUseSettings(permissions: Array<String>) = refused && context.activity()?.let { a -> permissions.none { ActivityCompat.shouldShowRequestPermissionRationale(a, it) } } != false
    fun granted(permissions: Array<String>) = permissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    val settingsNow = tr("আগে অনুমতি দেননি, তাই ফোন আর জিজ্ঞেস করবে না। OmniPay-র পারমিশন পেজ খুলছি।", "You said no before, so the phone won't ask again. Opening OmniPay's permission page.")
    val where = tr("এখন ফোন অনুমতি চাইবে। স্ক্রিনের ঠিক মাঝখানের একটু নিচে চাপ দিলেই অনুমতি দেওয়া হবে।", "Your phone will ask now. Tap just below the middle of the screen to allow it.")
    /** The main button. [spoken]: asked by voice, so where to tap is said first. */
    fun primary(spoken: Boolean = false) {
        val permissions = if (step == SimStep.LOOK) phonePermissions else smsPermissions
        val launcher = if (step == SimStep.LOOK) askPhone else askSms
        when {
            step == SimStep.SENDING -> Unit
            granted(permissions) -> if (step == SimStep.LOOK) lookAgain() else send()
            mustUseSettings(permissions) -> c.say(settingsNow) { context.open(PhonePage.PERMISSIONS) }
            spoken && !talkBackOn(context) -> c.say(where) { launcher.launch(permissions) }
            else -> launcher.launch(permissions)
        }
    }
    // Back from the permission page.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { if (step == SimStep.LOOK && c.sims.networks() != null) lookAgain(); onPauseOrDispose {} }

    val title = tr("আপনার SIM", "Your SIM")
    val intro = if (missing) tr("$number নম্বরের SIM এই ফোনে নেই, তাই OmniPay বন্ধ থাকবে। SIM আবার দিলেই খুলবে। ", "The SIM for $number isn't in this phone, so OmniPay stays closed. It opens again once the SIM is back. ") else ""
    val text = when (step) {
        SimStep.LOOK -> intro + tr(
            "OmniPay শুধু সেই ফোনে চলে যেখানে $number নম্বরের SIM আছে। দেখার জন্য ফোনের SIM আর নম্বর দেখার অনুমতি দিন। ফোন এটাকে বলে কল করা ও পরিচালনার অনুমতি, তবে OmniPay কোনো কল করে না, আর SIM-এর তথ্য ফোনের বাইরে যায় না।",
            "OmniPay only works on a phone with the SIM for $number in it. To check, allow it to see this phone's SIM cards and their numbers. Your phone calls this making and managing phone calls, but OmniPay makes no calls, and nothing about the SIM leaves the phone.",
        )
        SimStep.MESSAGE -> intro + tr(
            "এই ফোন নিজের নম্বর বলে না, তাই এই ফোন থেকে $number নম্বরে একটা যাচাইয়ের মেসেজ যাবে। সেটা এই ফোনে ফিরে এলে বোঝা যাবে, SIM এখানেই আছে। মেসেজটা আপনার ইনবক্সে দেখাবে না, তবে অপারেটর একটা SMS-এর খরচ কাটতে পারে। ফোন SMS পাঠানো ও দেখার অনুমতি চাইবে; OmniPay শুধু এই মেসেজটাই পাঠায় আর দেখে, আপনার কোনো মেসেজ পড়ে না। পাঠাতে চাইলে হ্যাঁ বলুন।",
            "This phone doesn't say its own number, so it will send a check message to $number. If it comes back to this phone, the SIM is here. It won't show up in your messages, but your operator may charge for one SMS. Your phone will ask to let OmniPay send and view SMS: it only sends and looks for this check, and reads none of your messages. Say yes to send it.",
        )
        SimStep.SENDING -> tr("যাচাই করা হচ্ছে। এক মিনিট পর্যন্ত লাগতে পারে।", "Checking. This can take up to a minute.")
        SimStep.NOT_SENT -> tr("মেসেজ পাঠানো যায়নি। নেটওয়ার্ক আছে কি না, আর SIM দিয়ে SMS পাঠানো যায় কি না দেখে আবার চেষ্টা করুন।", "The check couldn't be sent. Make sure there's signal and the SIM can send texts, then try again.")
        SimStep.NOT_ARRIVED -> tr("মেসেজটা ফিরে আসেনি, তাই $number নম্বরের SIM এই ফোনে নেই মনে হচ্ছে। SIM দিয়ে আবার চেষ্টা করুন।", "The check didn't come back, so the SIM for $number doesn't seem to be in this phone. Put it in and try again.")
    }
    val button = when (step) {
        SimStep.LOOK -> tr("অনুমতি দিন", "Allow")
        SimStep.MESSAGE -> tr("যাচাইয়ের মেসেজ পাঠান", "Send the check")
        else -> tr("আবার চেষ্টা করুন", "Try again")
    }

    // Spoken, then in accessibility mode the mic opens by itself. Yes is the main button; no goes back.
    val mic = rememberMicAccess(c)
    var listening by remember { mutableStateOf(false) }
    fun listen() { listening = true; c.speechInput.start(c.settings.current.voiceLanguage) }
    LaunchedEffect(step, turn, lang) {
        delay(600)
        if (talkBackOn(context)) return@LaunchedEffect
        c.say(text) { if (c.settings.current.accessibilityMode && step != SimStep.SENDING) mic.spoken(false) { listen() } }
    }
    LaunchedEffect(Unit) { c.ui.events.collect { if (it is UiEvent.Speak && c.settings.current.accessibilityMode) mic.spoken(true) { listen() } } }
    LaunchedEffect(Unit) {
        c.speechInput.state.drop(1).collect {
            if (it !is SpeechState.Result || !listening) return@collect
            listening = false
            when {
                Affirmation.isYes(it.text) -> primary(spoken = true)
                Affirmation.isNo(it.text) && onCancel != null -> onCancel()
                else -> turn++
            }
        }
    }
    BackHandler(onCancel != null) { onCancel?.invoke() }

    OmniScaffold(title, onBack = onCancel) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().semantics { paneTitle = title }.verticalScroll(rememberScrollState()).padding(24.dp),
            Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
        ) {
            val icon = if (step == SimStep.NOT_ARRIVED || step == SimStep.NOT_SENT || missing) Icons.Rounded.SimCardAlert else Icons.Rounded.SimCard
            IconBadge(icon, container = MaterialTheme.colorScheme.primaryContainer, size = 128.dp, shape = MaterialShapes.Cookie9Sided.toShape())
            Text(number, style = MaterialTheme.typography.headlineSmallEmphasized)
            Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            if (step == SimStep.SENDING) Loading()
            else PrimaryButton(button, { primary() })
            other?.let { (label, action) -> SecondaryButton(label, action, enabled = step != SimStep.SENDING) }
            if (BuildConfig.DEBUG) PlainButton("DEBUG: trust this SIM", { done(SimProof.TRUSTED) })
        }
    }
}
