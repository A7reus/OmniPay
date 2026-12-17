package com.jumergeconflict.omnipay.ui.screens.assistant

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.FilledIconButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.agent.AssistantCard
import com.jumergeconflict.omnipay.agent.PendingAction
import com.jumergeconflict.omnipay.ui.components.Avatar
import com.jumergeconflict.omnipay.ui.components.BalanceCard
import com.jumergeconflict.omnipay.ui.components.ChatBubble
import com.jumergeconflict.omnipay.ui.components.ConfirmCard
import com.jumergeconflict.omnipay.ui.components.Mascot
import com.jumergeconflict.omnipay.ui.components.MicButton
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.components.SuccessCard
import com.jumergeconflict.omnipay.ui.components.TxnRow
import com.jumergeconflict.omnipay.ui.components.Waveform
import com.jumergeconflict.omnipay.ui.screens.agents.AgentLogo
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.voice.SpeechState

/** Full-screen assistant. [onMic] goes through the permission check in OmniPayRoot. */
@Composable
fun AssistantSheet(vm: AssistantViewModel, onMic: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val speech by vm.speech.collectAsStateWithLifecycle()
    val speaking by vm.speaking.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val listening = speech as? SpeechState.Listening
    val lang = LocalLang.current
    BackHandler { vm.close() }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).systemBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Mascot(48.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(tr("OmniPay অ্যাসিস্ট্যান্ট", "OmniPay assistant"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                Text(
                    when {
                        listening != null -> tr("শুনছি…", "Listening…")
                        state.thinking -> tr("একটু দেখছি…", "One moment…")
                        speaking -> tr("বলছি…", "Speaking…")
                        else -> tr("কথা বলেই ব্যাংকিং", "Banking by voice")
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(vm::close, Modifier.size(48.dp)) { Icon(Icons.Rounded.Close, tr("অ্যাসিস্ট্যান্ট বন্ধ করুন", "Close assistant")) }
        }

        val list = rememberLazyListState()
        val partial = listening?.partial.orEmpty()
        val count = state.items.size + (if (partial.isNotEmpty()) 1 else 0)
        LaunchedEffect(count, partial) { if (count > 0) list.animateScrollToItem(count - 1, Int.MAX_VALUE / 2) }
        // Keep the newest message visible when the keyboard opens or closes.
        LaunchedEffect(count) {
            snapshotFlow { list.layoutInfo.viewportSize.height }.collect { if (count > 0) list.scrollToItem(count - 1, Int.MAX_VALUE / 2) }
        }
        if (count == 0) {
            Welcome(Modifier.weight(1f)) { vm.submit(it) }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(state.items, key = { it.id }) { item ->
                    when (item) {
                        is ChatItem.User -> ChatBubble(BanglaFormat.digits(item.text, lang), fromUser = true)
                        is ChatItem.Bot -> ChatBubble(item.text, fromUser = false)
                        is ChatItem.Card -> CardView(item.card, pending, state.thinking) { action, yes -> vm.resolve(action, yes) }
                    }
                }
                if (partial.isNotEmpty()) item(key = "partial") { ChatBubble("$partial…", fromUser = true) }
            }
        }
        if (state.thinking) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 24.dp))
        state.voiceError?.let { VoiceErrorActions(it.code, vm) }

        AnimatedContent(state.textMode, label = "input") { textMode ->
            if (textMode) TextInputBar(enabled = !state.thinking, onSend = vm::submit, onMic = { vm.setTextMode(false); onMic() })
            else VoiceBar(listening, onMic) { vm.setTextMode(true) }
        }
    }
}

@Composable
private fun Welcome(modifier: Modifier, onTry: (String) -> Unit) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Mascot(132.dp)
        Text(tr("কী করতে চান, বলুন", "Tell me what you need"), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        listOf(
            tr("আমার ব্যালান্স কত?", "What's my balance?"),
            tr("আমার লাস্ট ট্রানজেকশনগুলো দেখাও", "Show my last transactions"),
            tr("রহিমকে ৫০০ টাকা পাঠাও", "Send 500 taka to Rahim"),
        ).forEach { SecondaryButton(it, { onTry(it) }) }
    }
}

@Composable
private fun VoiceBar(listening: SpeechState.Listening?, onMic: () -> Unit, onKeyboard: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(48.dp).fillMaxWidth(0.8f), contentAlignment = Alignment.Center) {
            if (listening != null) Waveform(listening.rms, Modifier.fillMaxSize())
            else Text(tr("মাইক চেপে কথা বলুন", "Tap the mic and speak"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            MicButton(onMic, listening = listening != null, level = listening?.rms ?: 0f)
            IconButton(onKeyboard, Modifier.align(Alignment.CenterEnd).size(56.dp)) { Icon(Icons.Rounded.Keyboard, tr("লিখে বলুন", "Type instead")) }
        }
    }
}

@Composable
private fun TextInputBar(enabled: Boolean, onSend: (String) -> Unit, onMic: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val keyboard = LocalSoftwareKeyboardController.current
    // Hide the keyboard so the answer and its card are visible.
    val send = { if (enabled && text.isNotBlank()) { onSend(text); text = ""; keyboard?.hide() } }
    Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        IconButton(onMic, Modifier.size(52.dp)) { Icon(Icons.Rounded.Mic, tr("মাইকে বলুন", "Use the mic")) }
        OutlinedTextField(
            text, { text = it }, Modifier.weight(1f).focusRequester(focus), shape = CircleShape, singleLine = true,
            placeholder = { Text(tr("এখানে লিখুন", "Type here")) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
        )
        FilledIconButton({ send() }, Modifier.size(52.dp), enabled = enabled && text.isNotBlank()) { Icon(Icons.AutoMirrored.Rounded.Send, tr("পাঠান", "Send")) }
    }
}

/** A way forward for the two voice errors the user can fix. */
@Composable
private fun VoiceErrorActions(code: String, vm: AssistantViewModel) {
    val context = LocalContext.current
    val lang = LocalLang.current
    val error = vm.state.collectAsStateWithLifecycle().value.voiceError ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(error.text(lang), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        if (code == "LANGUAGE_MISSING" || code == "NOT_AVAILABLE") Row {
            TextButton({
                try { context.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
                catch (_: ActivityNotFoundException) { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
            }) { Text(tr("ভয়েস সেটিংস", "Voice settings")) }
            if (code == "LANGUAGE_MISSING") TextButton(vm::speakEnglish) { Text(tr("ইংরেজিতে বলুন", "Speak English")) }
        }
    }
}

@Composable
private fun CardView(card: AssistantCard, pending: PendingAction?, busy: Boolean, onResolve: (PendingAction, Boolean) -> Unit) {
    val lang = LocalLang.current
    val noPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)
    when (card) {
        is AssistantCard.Balance -> BalanceCard(card.amount)
        is AssistantCard.Transactions -> OmniCard(Modifier.fillMaxWidth(), padding = noPadding) { card.items.take(6).forEach { TxnRow(it) } }
        is AssistantCard.Contacts -> OmniCard(Modifier.fillMaxWidth(), padding = noPadding) {
            card.items.forEach { c ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Avatar(c.name(lang))
                    Column {
                        Text(c.name(lang), style = MaterialTheme.typography.titleSmall)
                        Text(BanglaFormat.digits(c.phone, lang), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        is AssistantCard.Confirm -> {
            val action = PendingAction.Pay(card.draft.id)
            val active = pending == action
            ConfirmCard(card.draft, enabled = active, loading = active && busy, onConfirm = { onResolve(action, true) }, onCancel = { onResolve(action, false) })
        }
        is AssistantCard.Success -> SuccessCard(card.txn, card.newBalance)
        is AssistantCard.Consent -> {
            val action = PendingAction.ConnectAgent(card.agent)
            val active = pending == action
            OmniCard(Modifier.fillMaxWidth()) {
                Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    AgentLogo(card.agent)
                    Column {
                        Text(tr("${card.agent.label} কানেক্ট করবেন?", "Connect ${card.agent.label}?"), style = MaterialTheme.typography.titleMedium)
                        Text(tr("ব্যালান্স ও লেনদেন দেখতে পারবে", "Can see your balance and transactions"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SecondaryButton(tr("না", "No"), { onResolve(action, false) }, Modifier.weight(1f), active && !busy)
                    PrimaryButton(tr("পারমিশন দিন", "Allow"), { onResolve(action, true) }, Modifier.weight(1f), active, active && busy)
                }
            }
        }
        is AssistantCard.Report -> {
            val active = pending == card.action
            OmniCard(Modifier.fillMaxWidth()) {
                Text(tr("প্রতারণার অভিযোগ", "Report fraud"), style = MaterialTheme.typography.titleMedium)
                Text(
                    listOf(lang.pick(card.action.nameBn, card.action.nameEn), card.action.phone).distinct().joinToString(" · ") { BanglaFormat.digits(it, lang) },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SecondaryButton(tr("না", "No"), { onResolve(card.action, false) }, Modifier.weight(1f), active && !busy)
                    PrimaryButton(tr("অভিযোগ করুন", "Report"), { onResolve(card.action, true) }, Modifier.weight(1f), active, active && busy)
                }
            }
        }
        is AssistantCard.Agents -> OmniCard(Modifier.fillMaxWidth()) {
            card.items.forEach { a ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    AgentLogo(a.agent)
                    Text(a.agent.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (a.connected) tr("কানেক্টেড", "Connected") else tr("কানেক্ট করা নেই", "Not connected"), style = MaterialTheme.typography.labelMedium,
                        color = if (a.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        is AssistantCard.Notices -> OmniCard(Modifier.fillMaxWidth()) {
            card.items.forEach { Text("• " + lang.pick(it.bodyBn, it.bodyEn), Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
