package com.jumergeconflict.omnipay.navigation

import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import com.jumergeconflict.omnipay.ui.components.open
import com.jumergeconflict.omnipay.ui.components.text
import com.jumergeconflict.omnipay.ui.theme.LocalReducedMotion
import com.jumergeconflict.omnipay.ui.components.hideMoney
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.data.repo.Session
import com.jumergeconflict.omnipay.security.BiometricResult
import com.jumergeconflict.omnipay.ui.components.LocalCameraPaused
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.rememberContactsAccess
import com.jumergeconflict.omnipay.ui.components.rememberNotificationsAccess
import com.jumergeconflict.omnipay.ui.components.rememberLocationAccess
import com.jumergeconflict.omnipay.notify.Alerts
import com.jumergeconflict.omnipay.ui.components.rememberMicAccess
import com.jumergeconflict.omnipay.ui.components.talkBackOn
import com.jumergeconflict.omnipay.ui.screens.assistant.AssistantSheet
import com.jumergeconflict.omnipay.ui.screens.assistant.AssistantViewModel
import com.jumergeconflict.omnipay.ui.screens.auth.AuthFlow
import com.jumergeconflict.omnipay.ui.screens.auth.NoSim
import com.jumergeconflict.omnipay.ui.screens.auth.SimCheck
import com.jumergeconflict.omnipay.ui.screens.auth.rememberSims
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.ui.screens.auth.VerifyScreen
import com.jumergeconflict.omnipay.ui.theme.OmniPayTheme
import com.jumergeconflict.omnipay.ui.theme.pageColor
import com.jumergeconflict.omnipay.voice.SpeechState
import com.jumergeconflict.omnipay.ui.screens.everyday.StatementPdf
import com.jumergeconflict.omnipay.data.Account
import com.jumergeconflict.omnipay.ui.components.Loading
import androidx.compose.ui.Alignment
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun OmniPayRoot(c: AppContainer) {
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val session by c.session.session.collectAsStateWithLifecycle()
    val locked by c.ui.locked.collectAsStateWithLifecycle()
    val request by c.verifier.request.collectAsStateWithLifecycle()
    val sims = rememberSims(c)
    // The demo account of debug builds has no number of its own.
    val simOk = session.let { it == null || !it.loggedIn || c.pretending || sims.holds(it.sim) }
    // Without the account's SIM the app closes, and opening it again takes the owner's face as well.
    LaunchedEffect(sims.present, simOk) { if (!sims.present || !simOk) c.ui.locked.value = true }
    LaunchedEffect(locked) { if (locked) { c.verifier.answer(BiometricResult.Cancelled); c.ui.moneyShown.value = false; c.ui.changingPin.value = false } }
    LaunchedEffect(settings.accessibilityMode) {
        if (!settings.accessibilityMode) {
            c.speechInput.stop()
            c.speechOutput.stop()
        }
    }
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        c.ui.events.collect {
            if (it is UiEvent.OpenPhone || it is UiEvent.Invite || it is UiEvent.ShareStatement) launch {
                delay(500) // the answer is on its way to the voice
                withTimeoutOrNull(12_000) { c.speechOutput.speaking.first { talking -> !talking } }
                when (it) {
                    is UiEvent.OpenPhone -> context.open(it.page)
                    is UiEvent.Invite -> context.text(it.phone, it.text)
                    is UiEvent.ShareStatement -> StatementPdf.share(context, it.statement, c.settings.current.language)
                    else -> Unit
                }
            }
        }
    }
    OmniPayTheme(settings) {
        Surface(Modifier.fillMaxSize(), color = pageColor) {
            // The assistant's ViewModel outlives the lock screen, so it can clear its session when the app locks.
            val assistant = viewModel { AssistantViewModel(c) }
            val s = session
            when {
                s == null -> Unit // still reading from disk
                !sims.present -> NoSim(c)
                !s.registered || !s.loggedIn -> AuthFlow(c, s.registered)
                !simOk -> AccountSim(c, s)
                locked -> Locked(c)
                // While OmniPay checks who is paying, hide what's behind it from TalkBack and let go of the camera.
                else -> CompositionLocalProvider(LocalCameraPaused provides (request != null)) {
                    Box(if (request != null) Modifier.clearAndSetSemantics {} else Modifier) { Unlocked(c, assistant) }
                }
            }
            request?.let { r ->
                key(r) { OwnerCheck(c, r.title, r.subtitle, r.approves, r.strong, { c.verifier.answer(BiometricResult.Cancelled) }, r.agentRequest) { c.verifier.answer(BiometricResult.Success) } }
            }
        }
    }
}

/** The SIM proved for the account isn't in the phone, or never was (an account from before 0.9.0). Only that SIM opens the app again. */
@Composable
private fun AccountSim(c: AppContainer, s: Session) {
    val account = cachedAccount(c)
    val scope = rememberCoroutineScope()
    account?.let { a ->
        key(a.phone) {
            SimCheck(
                c, a.phone, onDone = { sim -> scope.launch { c.session.save(c.session.current.copy(sim = sim)) } }, onCancel = null, missing = s.sim != null,
                other = tr("অন্য অ্যাকাউন্টে লগ ইন করুন", "Log in to another account") to { scope.launch { c.owner.logOut() } },
            )
        }
    }
}

/**
 * The account kept on the phone, which says whose face to look for. It is missing after an update that changed how it is kept, or
 * after the app's data was cleared: then the server says it, and if even the server can't, the owner logs in again with their number.
 */
@Composable
private fun cachedAccount(c: AppContainer): Account? {
    val account by c.account.account.collectAsStateWithLifecycle(null)
    LaunchedEffect(Unit) { if (c.account.cached() == null && !c.account.refresh(0) && c.account.cached() == null) c.session.logOut() }
    if (account == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Loading() }
    return account
}

/** Opening the app: finds the owner by their face, so they don't have to do anything. */
@Composable
private fun Locked(c: AppContainer) {
    if (!c.pretending) return OwnerCheck(c, null, "", null, false, null) { c.welcomeBack() }
    LaunchedEffect(Unit) { if (c.ui.tryFace.value) c.welcomeBack() }
    PrimaryButton("DEBUG: unlock", c::welcomeBack, Modifier.safeDrawingPadding().padding(24.dp))
}

@Composable
private fun OwnerCheck(c: AppContainer, title: String?, subtitle: String, approves: String?, strong: Boolean, onCancel: (() -> Unit)?, agentRequest: String? = null, onOk: () -> Unit) {
    val account = cachedAccount(c)
    val scope = rememberCoroutineScope()
    account?.let { a ->
        // The account was deleted on the server: start over.
        VerifyScreen(c, a.phone, title, subtitle, onCancel, approves = approves, strong = strong, agentRequest = agentRequest, onNoAccount = { e -> c.say(e.text(c.settings.current.language)); c.ui.locked.value = true; scope.launch { c.session.save(Session()) } }) { onOk() }
    }
}

@Composable
private fun Unlocked(c: AppContainer, assistant: AssistantViewModel) {
    val context = LocalContext.current
    val nav = rememberNavController()
    val state by assistant.state.collectAsStateWithLifecycle()
    val mic = rememberMicAccess(c, onDenied = assistant::openWithKeyboard)
    val onMic = { mic.touch { assistant.onMic() } }
    val contacts = rememberContactsAccess(c)
    val notifications = rememberNotificationsAccess(c) { c.say(c.settings.current.language.pick("নোটিফিকেশন চালু আছে।", "Notifications are on.")) }
    val location = rememberLocationAccess(c) {
        c.say(c.settings.current.language.pick("ঠিক আছে, এখন কাছের এজেন্ট আগে দেখাবো। শুনতে বলুন \"কাছের এজেন্ট\"।", "Done. The nearest agents now come first. To hear them, say \"nearest agent\"."))
    }
    LaunchedEffect(Unit) {
        c.ui.events.collect {
            if (it is UiEvent.AskContacts || it is UiEvent.AskNotifications || it is UiEvent.AskLocation) {
                launch {
                    delay(500) // the assistant's answer, which says why, is on its way to the voice
                    withTimeoutOrNull(12_000) { c.speechOutput.speaking.first { talking -> !talking } }
                    when (it) {
                        UiEvent.AskContacts -> contacts.spoken()
                        UiEvent.AskLocation -> location.spoken()
                        else -> notifications.spoken()
                    }
                }
                return@collect
            }
            // The check of who this is, and the face scan, use the key for themselves.
            if (it !is UiEvent.Speak || c.verifier.request.value != null || c.ui.currentScreen.value == Screen.FACE_SETUP) return@collect
            if (!c.settings.current.accessibilityMode && !it.asked) return@collect
            // TalkBack is still reading the new screen, and the mic would hear it.
            if (it.asked && !c.settings.current.accessibilityMode) mic.touch { assistant.onMic() }
            else if (it.asked || !talkBackOn(context)) mic.spoken(it.asked) { assistant.onMic() }
        }
    }
    SpokenScreenChanges(c)
    AgentRequestWatch(c, assistant)
    AskForNotificationsOnce(c, assistant) { notifications.touch() }
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val move = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()

    val still = LocalReducedMotion.current
    Box {
        // While the assistant covers the screen, hide what's behind it from TalkBack.
        Box(if (state.open) Modifier.clearAndSetSemantics {} else Modifier) { OmniNavGraph(c, nav, onMic) }
        AnimatedVisibility(state.open, enter = if (still) fadeIn(fade) else fadeIn(fade) + slideInVertically(move) { it / 4 }, exit = if (still) fadeOut(fade) else fadeOut(fade) + slideOutVertically(move) { it / 4 }) {
            AssistantSheet(assistant, onMic)
        }
    }
}

/**
 * While the app is open, asks the server every few seconds whether a connected AI app is waiting for an answer, and puts
 * each new request to the owner in the assistant. Nothing is approved here: that takes the owner's yes, then their face
 * or fingerprint.
 */
@Composable
private fun AgentRequestWatch(c: AppContainer, assistant: AssistantViewModel) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) {
        if (c.pretending) return@LaunchedEffect // the demo account has no face or fingerprint to approve with
        val seen = mutableSetOf<String>()
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                if (c.agents.poll()) {
                    val waiting = c.agents.requests().sortedBy { it.createdAt }
                    seen.retainAll(waiting.map { it.id }.toSet())
                    // One at a time, oldest first. Busy with something else (a payment, another question): next round.
                    waiting.firstOrNull { it.id !in seen }?.let { r ->
                        val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                        if (assistant.agentWaiting(r.id, canListen = mic && !talkBackOn(context))) { seen += r.id; Alerts.cancel(context, r.id) }
                    }
                }
                delay(AGENT_POLL_MS)
            }
        }
    }
}

private const val AGENT_POLL_MS = 4_000L

/**
 * Android 13 and later show no notifications until the owner allows them. Asked once, at a quiet moment after unlocking:
 * nothing being said, heard or checked. Later the Settings page, the AI agents page or "allow notifications" ask again.
 */
@Composable
private fun AskForNotificationsOnce(c: AppContainer, assistant: AssistantViewModel, ask: () -> Unit) {
    LaunchedEffect(Unit) {
        if (c.notificationsAllowed()) return@LaunchedEffect
        delay(4_000)
        while (assistant.state.value.open || c.speechOutput.speaking.value || c.speechInput.state.value is SpeechState.Listening || c.verifier.request.value != null) delay(1_000)
        if (!c.notificationsAllowed() && c.settings.firstTime("notifications")) ask()
    }
}

/** Only the big balance card on Home hides its amount. */
private val SHOWS_MONEY = setOf(Screen.HOME)

/** Accessibility mode: announce each new screen, unless TalkBack is already doing that or the assistant is talking. */
@Composable
private fun SpokenScreenChanges(c: AppContainer) {
    val context = LocalContext.current
    val screen by c.ui.currentScreen.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    LaunchedEffect(screen, settings.accessibilityMode) {
        if (!settings.accessibilityMode) return@LaunchedEffect
        delay(700)
        if (!talkBackOn(context) && c.speechInput.state.value !is SpeechState.Listening && !c.speechOutput.speaking.value) {
            // Nobody asked for the amounts, and someone nearby could hear them.
            val hide = screen in SHOWS_MONEY && !c.ui.moneyShown.value
            c.say(c.ui.screenSummary.value.let { if (hide) hideMoney(it, settings.language.pick("লুকানো আছে", "hidden")) else it })
        }
    }
}
