package com.jumergeconflict.omnipay.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.ui.screens.assistant.AssistantSheet
import com.jumergeconflict.omnipay.ui.screens.assistant.AssistantViewModel
import com.jumergeconflict.omnipay.ui.screens.unlock.UnlockScreen
import com.jumergeconflict.omnipay.ui.theme.OmniPayTheme
import com.jumergeconflict.omnipay.ui.theme.tr
import kotlinx.coroutines.delay

@Composable
fun OmniPayRoot(c: AppContainer) {
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val locked by c.ui.locked.collectAsStateWithLifecycle()
    OmniPayTheme(settings) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            // The assistant's ViewModel outlives the lock screen, so it can clear its session when the app locks.
            val assistant = viewModel { AssistantViewModel(c) }
            if (locked) UnlockScreen(c) else Unlocked(c, assistant)
        }
    }
}

@Composable
private fun Unlocked(c: AppContainer, assistant: AssistantViewModel) {
    val context = LocalContext.current
    val nav = rememberNavController()
    val state by assistant.state.collectAsStateWithLifecycle()
    var explainMic by remember { mutableStateOf(false) }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) assistant.onMic() else assistant.openWithKeyboard()
    }
    val onMic = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) assistant.onMic()
        else explainMic = true
    }
    val micReason = tr(
        "আপনার কথা শুনে কাজ করার জন্য OmniPay-র মাইক ব্যবহারের পারমিশন লাগবে। শুধু আপনি মাইক চালু করলেই শোনা হবে।",
        "OmniPay needs the microphone to hear your commands. It only listens when you turn the mic on.",
    )
    if (explainMic) {
        LaunchedEffect(Unit) { c.say(micReason) }
        AlertDialog(
            onDismissRequest = { explainMic = false },
            title = { Text(tr("মাইকের পারমিশন", "Microphone permission")) },
            text = { Text(micReason) },
            confirmButton = { TextButton({ explainMic = false; micPermission.launch(Manifest.permission.RECORD_AUDIO) }) { Text(tr("ঠিক আছে", "Continue")) } },
            dismissButton = { TextButton({ explainMic = false; assistant.openWithKeyboard() }) { Text(tr("লিখব", "I'll type")) } },
        )
    }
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
