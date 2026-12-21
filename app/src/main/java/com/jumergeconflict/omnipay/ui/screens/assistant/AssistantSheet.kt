package com.jumergeconflict.omnipay.ui.screens.assistant

import com.jumergeconflict.omnipay.ui.components.open
import com.jumergeconflict.omnipay.navigation.PhonePage
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import com.jumergeconflict.omnipay.ui.screens.everyday.LimitList
import com.jumergeconflict.omnipay.ui.screens.everyday.OfferList
import com.jumergeconflict.omnipay.ui.screens.store.CharityList
import com.jumergeconflict.omnipay.ui.screens.store.PurchaseList
import com.jumergeconflict.omnipay.ui.screens.store.StoreItemList
import com.jumergeconflict.omnipay.ui.screens.everyday.ScheduleList
import com.jumergeconflict.omnipay.ui.theme.LocalReducedMotion
import com.jumergeconflict.omnipay.ui.components.rememberTouch
import com.jumergeconflict.omnipay.ui.components.Loading
import com.jumergeconflict.omnipay.ui.components.MicIcon
import com.jumergeconflict.omnipay.ui.components.TonalRoundButton
import com.jumergeconflict.omnipay.ui.components.RoundButton
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.agent.AssistantCard
import com.jumergeconflict.omnipay.agent.PendingAction
import com.jumergeconflict.omnipay.navigation.OmniPayRoot
import com.jumergeconflict.omnipay.ui.components.Avatar
import com.jumergeconflict.omnipay.ui.components.BalanceCard
import com.jumergeconflict.omnipay.ui.components.BigMic
import com.jumergeconflict.omnipay.ui.components.ChatBubble
import com.jumergeconflict.omnipay.ui.components.ConfirmCard
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.ListGroup
import com.jumergeconflict.omnipay.ui.components.ListRow
import com.jumergeconflict.omnipay.ui.components.Mascot
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.PlainButton
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.components.SuccessCard
import com.jumergeconflict.omnipay.ui.components.TxnRow
import com.jumergeconflict.omnipay.ui.components.Waveform
import com.jumergeconflict.omnipay.ui.components.YesNo
import com.jumergeconflict.omnipay.ui.screens.agents.AgentBadge
import com.jumergeconflict.omnipay.ui.screens.agents.AgentRequestCard
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.pageColor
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
    val settings by vm.settings.collectAsStateWithLifecycle()
    val listening = speech as? SpeechState.Listening
    val lang = LocalLang.current
    BackHandler { vm.close() }

    val status = when {
        listening != null -> tr("শুনছি…", "Listening…")
        state.thinking -> tr("একটু দেখছি…", "One moment…")
        speaking -> tr("বলছি…", "Speaking…")
        else -> tr("অ্যাসিস্ট্যান্ট", "Assistant")
    }
    Column(Modifier.fillMaxSize().background(pageColor).systemBarsPadding().imePadding()) {
        TopAppBar(
            { Text(tr("OmniPay অ্যাসিস্ট্যান্ট", "OmniPay assistant"), Modifier.semantics { heading() }) }, { Text(status) },
            navigationIcon = { Mascot(48.dp, Modifier.padding(start = 4.dp)) },
            actions = { RoundButton(Icons.Rounded.Close, tr("অ্যাসিস্ট্যান্ট বন্ধ করুন", "Close assistant"), vm::close) },
            colors = TopAppBarDefaults.topAppBarColors(pageColor), windowInsets = WindowInsets(0),
        )

        val list = rememberLazyListState()
        val still = LocalReducedMotion.current
        val partial = listening?.partial.orEmpty()
        val count = state.items.size + (if (partial.isNotEmpty()) 1 else 0) + (if (state.thinking) 1 else 0)
        LaunchedEffect(count, partial) { if (count > 0) { if (still) list.scrollToItem(count - 1, Int.MAX_VALUE / 2) else list.animateScrollToItem(count - 1, Int.MAX_VALUE / 2) } }
        // Keep the newest message visible when the keyboard opens or closes.
        LaunchedEffect(count) {
            snapshotFlow { list.layoutInfo.viewportSize.height }.collect { if (count > 0) list.scrollToItem(count - 1, Int.MAX_VALUE / 2) }
        }
        if (count == 0) {
            Welcome(Modifier.weight(1f)) { vm.submit(it) }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(state.items, key = { it.id }) { item ->
                    when (item) {
                        is ChatItem.User -> ChatBubble(BanglaFormat.digits(item.text, lang), fromUser = true)
                        is ChatItem.Bot -> ChatBubble(item.text, fromUser = false)
                        is ChatItem.Card -> CardView(item.card, pending, state.thinking) { action, yes -> vm.resolve(action, yes) }
                    }
                }
                if (partial.isNotEmpty()) item(key = "partial") { ChatBubble("$partial…", fromUser = true) }
                if (state.thinking) item(key = "thinking") { if (still) Loading(Modifier.clearAndSetSemantics { }) else ContainedLoadingIndicator(Modifier.clearAndSetSemantics { }) } // the bar above says so in words
            }
        }
        state.voiceError?.let { VoiceErrorActions(it.code, vm) }

        val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        val move = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        AnimatedContent(state.textMode, transitionSpec = { (if (still) fadeIn(fade) else fadeIn(fade) + scaleIn(move, 0.92f)) togetherWith fadeOut(fade) }, label = "input") { textMode ->
            if (textMode) TextInputBar(enabled = !state.thinking, onSend = vm::submit, onMic = { vm.setTextMode(false); onMic() })
            else VoiceBar(listening, onMic, settings.accessibilityMode) { vm.setTextMode(true) }
        }
    }
}

@Composable
private fun Welcome(modifier: Modifier, onTry: (String) -> Unit) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Mascot(168.dp)
        Text(tr("কী করতে চান, বলুন", "Tell me what you need"), style = MaterialTheme.typography.headlineMediumEmphasized, textAlign = TextAlign.Center)
        listOf(
            tr("আমার ব্যালান্স কত?", "What's my balance?"),
            tr("আমার লাস্ট ট্রানজেকশনগুলো দেখাও", "Show my last transactions"),
            tr("রহিমকে ৫০০ টাকা পাঠাও", "Send 500 taka to Rahim"),
        ).forEach { SecondaryButton(it, { onTry(it) }) }
    }
}

@Composable
private fun VoiceBar(listening: SpeechState.Listening?, onMic: () -> Unit, accessibilityMode: Boolean, onKeyboard: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.heightIn(min = 48.dp).fillMaxWidth(0.9f), contentAlignment = Alignment.Center) {
            if (listening != null) Waveform(listening.rms, Modifier.fillMaxWidth().height(48.dp))
            else Text(
                if (accessibilityMode) tr("মাইকে চাপুন, বা ভলিউম বাড়ানোর বোতাম চেপে ধরুন", "Tap the mic, or hold the volume-up button")
                else tr("মাইকে চাপুন, কথা বলুন", "Tap the mic to speak"),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            BigMic(onMic, listening != null, listening?.rms ?: 0f)
            TonalRoundButton(onKeyboard, Modifier.align(Alignment.CenterEnd)) { Icon(Icons.Rounded.Keyboard, tr("লিখে বলুন", "Type instead")) }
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
        TonalRoundButton(onMic) { Icon(MicIcon, tr("মাইকে বলুন", "Use the mic")) }
        OutlinedTextField(
            text, { text = it }, Modifier.weight(1f).focusRequester(focus), shape = OutlinedTextFieldDefaults.roundedShape, singleLine = true,
            placeholder = { Text(tr("এখানে লিখুন", "Type here")) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
        )
        FilledIconButton({ send() }, IconButtonDefaults.shapes(), Modifier.size(56.dp), enabled = enabled && text.isNotBlank(), interactionSource = rememberTouch()) { Icon(Icons.AutoMirrored.Rounded.Send, tr("পাঠান", "Send")) }
    }
}

/** A way forward for the two voice errors the user can fix. */
@Composable
private fun VoiceErrorActions(code: String, vm: AssistantViewModel) {
    val context = LocalContext.current
    val lang = LocalLang.current
    val error = vm.state.collectAsStateWithLifecycle().value.voiceError ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ErrorText(error.text(lang))
        if (code == "LANGUAGE_MISSING" || code == "NOT_AVAILABLE") Row {
            PlainButton(tr("ভয়েস সেটিংস", "Voice settings"), { context.open(PhonePage.VOICE) })
            if (code == "LANGUAGE_MISSING") PlainButton(tr("ইংরেজিতে বলুন", "Speak English"), vm::speakEnglish)
        }
    }
}

@Composable
private fun CardView(card: AssistantCard, pending: PendingAction?, busy: Boolean, onResolve: (PendingAction, Boolean) -> Unit) {
    val lang = LocalLang.current
    when (card) {
        is AssistantCard.Balance -> BalanceCard(card.amount)
        is AssistantCard.Transactions -> ListGroup(card.items.take(6).map { t -> { shapes -> TxnRow(t, shapes) } })
        is AssistantCard.Contacts -> ListGroup(card.items.map { p -> { shapes -> ListRow(shapes, p.name(lang), supporting = BanglaFormat.digits(p.phone, lang), leading = { Avatar(p.name(lang)) }) } })
        is AssistantCard.Confirm -> {
            val action = PendingAction.Pay(card.draft.id)
            val active = pending == action
            ConfirmCard(card.draft, enabled = active, loading = active && busy, onConfirm = { onResolve(action, true) }, onCancel = { onResolve(action, false) })
        }
        is AssistantCard.Success -> SuccessCard(card.txn, card.newBalance, more = card.more, missed = card.missed)
        is AssistantCard.AgentAsk -> {
            val action = PendingAction.ApproveAgent(card.request.id)
            val active = pending == action
            AgentRequestCard(card.request, card.text, enabled = active, loading = active && busy) { onResolve(action, it) }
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
                YesNo(tr("অভিযোগ করুন", "Report"), { onResolve(card.action, true) }, tr("না", "No"), { onResolve(card.action, false) }, enabled = active, loading = active && busy)
            }
        }
        is AssistantCard.Ask -> {
            val active = pending == card.action
            OmniCard(Modifier.fillMaxWidth()) {
                Text(card.title, style = MaterialTheme.typography.titleMedium)
                Text(card.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                YesNo(card.yes, { onResolve(card.action, true) }, tr("না", "No"), { onResolve(card.action, false) }, enabled = active, loading = active && busy)
            }
        }
        is AssistantCard.Agents -> ListGroup(card.items.map { a ->
            { shapes -> ListRow(shapes, a.name, supporting = a.scopes.joinToString(", ") { lang.pick(it.bn, it.en) }, leading = { AgentBadge() }) }
        })
        is AssistantCard.MoneyRequests -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // The oldest one asking the owner can be paid from here; "yes" says the same.
            val action = (pending as? PendingAction.PayRequest)?.takeIf { p -> card.items.any { it.id == p.id } }
            ListGroup(card.items.map { r ->
                { shapes ->
                    ListRow(
                        shapes, BanglaFormat.digits(r.name(lang), lang),
                        supporting = listOfNotNull(
                            BanglaFormat.money(r.amount, lang),
                            if (r.incoming) tr("আপনার কাছে চেয়েছেন", "asking you") else lang.pick(r.status.bn, r.status.en),
                            r.note,
                        ).joinToString(" · "),
                        leading = { Avatar(r.name(lang)) },
                    )
                }
            })
            if (action != null) YesNo(tr("দিন", "Pay"), { onResolve(action, true) }, tr("এখন না", "Not now"), { onResolve(action, false) }, enabled = true, loading = busy)
        }
        is AssistantCard.Notices -> ListGroup(card.items.map { n ->
            { shapes -> ListRow(shapes, lang.pick(n.titleBn, n.titleEn), supporting = lang.pick(n.bodyBn, n.bodyEn), leading = { IconBadge(Icons.Rounded.Notifications) }) }
        })
        is AssistantCard.Schedules -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // The first one that is due can be paid from here; "yes" says the same.
            val action = (pending as? PendingAction.PaySchedule)?.takeIf { p -> card.items.any { it.id == p.id } }
            ScheduleList(card.items)
            if (action != null) YesNo(tr("দিন", "Pay"), { onResolve(action, true) }, tr("এখন না", "Not now"), { onResolve(action, false) }, enabled = true, loading = busy)
        }
        is AssistantCard.Limits -> LimitList(card.items)
        is AssistantCard.Offers -> OfferList(card.items)
        is AssistantCard.Store -> StoreItemList(card.items)
        is AssistantCard.Purchases -> PurchaseList(card.items.take(5))
        is AssistantCard.Charities -> CharityList(card.items)
        is AssistantCard.CashAgents -> com.jumergeconflict.omnipay.ui.screens.banking.AgentList(card.items)
    }
}
