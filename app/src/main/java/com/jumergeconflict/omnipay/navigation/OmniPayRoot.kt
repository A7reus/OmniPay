package com.jumergeconflict.omnipay.navigation

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.ui.components.rememberMicAccess
import com.jumergeconflict.omnipay.ui.screens.assistant.AssistantSheet
import com.jumergeconflict.omnipay.ui.screens.assistant.AssistantViewModel
import com.jumergeconflict.omnipay.ui.screens.auth.AuthFlow
import com.jumergeconflict.omnipay.ui.screens.auth.FaceLogin
import com.jumergeconflict.omnipay.ui.screens.auth.cameraAllowed
import com.jumergeconflict.omnipay.ui.screens.unlock.UnlockScreen
import com.jumergeconflict.omnipay.ui.theme.OmniPayTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map

@Composable
fun OmniPayRoot(c: AppContainer) {
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val session by c.session.session.collectAsStateWithLifecycle()
    val locked by c.ui.locked.collectAsStateWithLifecycle()
    val tryFace by c.ui.tryFace.collectAsStateWithLifecycle()
    val faceReady by remember { c.faces.ready.map<Boolean, Boolean?> { it } }.collectAsStateWithLifecycle(null)
    val context = LocalContext.current
    OmniPayTheme(settings) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            // The assistant's ViewModel outlives the lock screen, so it can clear its session when the app locks.
            val assistant = viewModel { AssistantViewModel(c) }
            val s = session
            when {
                s == null -> Unit // still reading from disk
                !s.registered || !s.loggedIn -> AuthFlow(c, s.registered)
                locked && tryFace && faceReady == null -> Unit
                locked && tryFace && faceReady == true && cameraAllowed(context) -> FaceLogin(c, { c.ui.tryFace.value = false; c.welcomeBack() }) { c.ui.tryFace.value = false }
                locked -> UnlockScreen(c)
                else -> Unlocked(c, assistant)
            }
        }
    }
}

@Composable
private fun Unlocked(c: AppContainer, assistant: AssistantViewModel) {
    val context = LocalContext.current
    val nav = rememberNavController()
    val state by assistant.state.collectAsStateWithLifecycle()
    val withMic = rememberMicAccess(c, onDenied = assistant::openWithKeyboard)
    val onMic = { withMic { assistant.onMic() } }
    SpokenScreenChanges(c)

    Box {
        // While the assistant covers the screen, hide what's behind it from TalkBack.
        Box(if (state.open) Modifier.clearAndSetSemantics {} else Modifier) { OmniNavGraph(c, nav, onMic) }
        AnimatedVisibility(state.open, enter = fadeIn() + slideInVertically { it / 6 }, exit = fadeOut() + slideOutVertically { it / 6 }) {
            AssistantSheet(assistant, onMic)
        }
    }
}

/** Accessibility mode: announce each new screen, unless TalkBack is already doing that or the assistant is talking. */
@Composable
private fun SpokenScreenChanges(c: AppContainer) {
    val context = LocalContext.current
    val screen by c.ui.currentScreen.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    LaunchedEffect(screen, settings.accessibilityMode) {
        if (!settings.accessibilityMode) return@LaunchedEffect
        delay(700)
        val talkBack = context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
        if (!talkBack && !c.speechOutput.speaking.value) c.say(c.ui.screenSummary.value)
    }
}
