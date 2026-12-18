package com.jumergeconflict.omnipay.navigation

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import com.jumergeconflict.omnipay.ui.components.open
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
import com.jumergeconflict.omnipay.ui.components.rememberMicAccess
import com.jumergeconflict.omnipay.ui.components.talkBackOn
import com.jumergeconflict.omnipay.ui.screens.assistant.AssistantSheet
import com.jumergeconflict.omnipay.ui.screens.assistant.AssistantViewModel
import com.jumergeconflict.omnipay.ui.screens.auth.AuthFlow
import com.jumergeconflict.omnipay.ui.screens.auth.VerifyScreen
import com.jumergeconflict.omnipay.ui.theme.OmniPayTheme
import com.jumergeconflict.omnipay.ui.theme.pageColor
import com.jumergeconflict.omnipay.voice.SpeechState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun OmniPayRoot(c: AppContainer) {
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val session by c.session.session.collectAsStateWithLifecycle()
    val locked by c.ui.locked.collectAsStateWithLifecycle()
    val request by c.verifier.request.collectAsStateWithLifecycle()
    LaunchedEffect(locked) { if (locked) { c.verifier.answer(BiometricResult.Cancelled); c.ui.moneyShown.value = false; c.ui.changingPin.value = false } }
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        c.ui.events.collect {
            if (it is UiEvent.OpenPhone) launch {
                delay(500) // the answer is on its way to the voice
                withTimeoutOrNull(12_000) { c.speechOutput.speaking.first { talking -> !talking } }
                context.open(it.page)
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
                !s.registered || !s.loggedIn -> AuthFlow(c, s.registered)
                locked -> Locked(c)
                // While OmniPay checks who is paying, hide what's behind it from TalkBack and let go of the camera.
                else -> CompositionLocalProvider(LocalCameraPaused provides (request != null)) {
                    Box(if (request != null) Modifier.clearAndSetSemantics {} else Modifier) { Unlocked(c, assistant) }
                }
            }
            request?.let { r ->
                key(r) { OwnerCheck(c, r.title, r.subtitle, r.approves, r.strong, { c.verifier.answer(BiometricResult.Cancelled) }) { c.verifier.answer(BiometricResult.Success) } }
            }
        }
    }
}

/** Opening the app: finds the owner by their face, so they don't have to do anything. */
@Composable
private fun Locked(c: AppContainer) {
    if (!c.pretending) return OwnerCheck(c, null, "", null, false, null) { c.welcomeBack() }
    LaunchedEffect(Unit) { if (c.ui.tryFace.value) c.welcomeBack() }
    PrimaryButton("DEBUG: unlock", c::welcomeBack, Modifier.safeDrawingPadding().padding(24.dp))
}

@Composable
private fun OwnerCheck(c: AppContainer, title: String?, subtitle: String, approves: String?, strong: Boolean, onCancel: (() -> Unit)?, onOk: () -> Unit) {
    val account by c.account.account.collectAsStateWithLifecycle(null)
    val scope = rememberCoroutineScope()
    account?.let { a ->
        // The account was deleted on the server: start over.
        VerifyScreen(c, a.phone, title, subtitle, onCancel, approves = approves, strong = strong, onNoAccount = { e -> c.say(e.text(c.settings.current.language)); c.ui.locked.value = true; scope.launch { c.session.save(Session()) } }) { onOk() }
    }
}

@Composable
private fun Unlocked(c: AppContainer, assistant: AssistantViewModel) {
    val context = LocalContext.current
    val nav = rememberNavController()
    val state by assistant.state.collectAsStateWithLifecycle()
    val mic = rememberMicAccess(c, onDenied = assistant::openWithKeyboard)
    val onMic = { mic.touch { assistant.onMic() } }
    LaunchedEffect(Unit) {
        c.ui.events.collect {
            // The check of who this is, and the face scan, use the key for themselves.
            if (it !is UiEvent.Speak || c.verifier.request.value != null || c.ui.currentScreen.value == Screen.FACE_SETUP) return@collect
            // TalkBack is still reading the new screen, and the mic would hear it.
            if (it.asked || !talkBackOn(context)) mic.spoken(it.asked) { assistant.onMic() }
        }
    }
    SpokenScreenChanges(c)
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
