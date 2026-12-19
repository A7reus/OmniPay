package com.jumergeconflict.omnipay.ui.screens.requests

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RequestQuote
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.agent.PendingAction
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.MoneyRequest
import com.jumergeconflict.omnipay.data.RequestStatus
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.DraftManager
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.ui.components.Avatar
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.DoneText
import com.jumergeconflict.omnipay.ui.components.AskFirst
import com.jumergeconflict.omnipay.ui.components.LabelValue
import com.jumergeconflict.omnipay.ui.components.ListGroup
import com.jumergeconflict.omnipay.ui.components.ListRow
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PlainButton
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.components.SuccessCheck
import com.jumergeconflict.omnipay.ui.components.YesNo
import com.jumergeconflict.omnipay.ui.components.rememberContactsAccess
import com.jumergeconflict.omnipay.ui.screens.send.AmountStep
import com.jumergeconflict.omnipay.ui.screens.send.ConfirmStep
import com.jumergeconflict.omnipay.ui.screens.send.PayFlowState
import com.jumergeconflict.omnipay.ui.screens.send.PayStep
import com.jumergeconflict.omnipay.ui.screens.send.PaymentFlowViewModel
import com.jumergeconflict.omnipay.ui.screens.send.PickFlow
import com.jumergeconflict.omnipay.ui.screens.send.RecipientStep
import com.jumergeconflict.omnipay.ui.screens.send.SuccessStep
import com.jumergeconflict.omnipay.ui.screens.send.flowSummary
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.PhoneNumber
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Asking someone for money, by hand. The words and the yes are the assistant's own (ToolExecutor), so a spoken yes works here too. */
class AskFlowViewModel(private val c: AppContainer) : ViewModel(), PickFlow {
    private val _state = MutableStateFlow(PayFlowState(PayStep.RECIPIENT))
    override val state = _state.asStateFlow()
    val note = MutableStateFlow("")
    private val lang get() = c.settings.current.language

    init {
        viewModelScope.launch {
            c.tools.asked.collect { a -> if (a == action()) _state.update { it.copy(step = PayStep.SUCCESS, busy = false, error = null) } }
        }
    }

    /** What is asked, as it stands. Null before the amount is chosen. */
    fun action(): PendingAction.AskMoney? {
        val s = state.value
        val r = s.recipient ?: return null
        val amount = BanglaFormat.parseAmount(s.amount) ?: return null
        return PendingAction.AskMoney(r.phone, r.nameBn, r.nameEn, amount, note.value.trim().take(80).ifEmpty { null })
    }

    /** Only an OmniPay account can be asked. Saying so now is kinder than after the amount is typed. */
    override fun pick(contact: Contact) {
        if (contact.onOmniPay == false) return fail(Errors.NOT_ON_OMNIPAY)
        _state.update { it.copy(step = PayStep.AMOUNT, recipient = contact, error = null) }
    }

    override fun pickNumber(raw: String) {
        viewModelScope.launch {
            val phone = PhoneNumber.normalize(raw) ?: return@launch fail(Errors.INVALID_NUMBER)
            if (phone == c.account.get().phone) return@launch fail(OWN)
            val known = c.contacts.find(phone).firstOrNull()
            pick((known ?: Contact(phone, phone, phone, phone)).copy(onOmniPay = known?.onOmniPay ?: c.contacts.hasOmniPay(phone)))
        }
    }

    override fun setAmount(text: String) {
        if (text.isEmpty() || Regex("""\d{1,6}(\.\d{0,2})?""").matches(text)) _state.update { it.copy(amount = text.trimStart('0').let { t -> if (t.startsWith(".")) "0$t" else t }, error = null) }
    }

    override fun toConfirm() {
        val amount = BanglaFormat.parseAmount(state.value.amount)?.takeIf { it > 0 } ?: return fail(Errors.INVALID_AMOUNT)
        if (amount > DraftManager.MAX_TXN) return fail(Errors.LIMIT_EXCEEDED)
        _state.update { it.copy(step = PayStep.CONFIRM, error = null) }
        ask()
    }

    fun setNote(text: String) { note.value = text.take(80); if (state.value.step == PayStep.CONFIRM) c.pending.current.value = action() }

    /** Says the question, and makes a spoken yes answer it. */
    private fun ask() {
        val a = action() ?: return
        c.pending.current.value = a
        c.say(c.tools.askQuestion(a))
    }

    fun confirm() {
        val a = action() ?: return
        if (state.value.busy) return
        c.speechOutput.stop()
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val r = c.tools.sendAsk(a)
            r.error?.let { fail(it) } ?: run { _state.update { it.copy(busy = false) }; c.say(r.say.orEmpty()) }
        }
    }

    /** False when there is no earlier step. */
    fun back(): Boolean {
        val s = state.value
        action()?.let { c.pending.clear(it) }
        val previous = when (s.step) {
            PayStep.CONFIRM -> PayStep.AMOUNT
            PayStep.AMOUNT -> PayStep.RECIPIENT
            else -> return false
        }
        _state.update { it.copy(step = previous, error = null) }
        return true
    }

    private fun fail(error: AppError) {
        _state.update { it.copy(error = error, busy = false) }
        c.say(error.text(lang))
    }

    override fun onCleared() { action()?.let { c.pending.clear(it) } }

    private companion object {
        val OWN = AppError("OWN_NUMBER", "নিজের কাছে টাকা চাওয়া যায় না।", "You can't ask yourself for money.")
    }
}

private sealed interface Mode {
    data object List : Mode
    data object Ask : Mode
    data class Pay(val request: MoneyRequest) : Mode
}

@Composable
fun RequestMoneyScreen(c: AppContainer, onBack: () -> Unit, onHome: () -> Unit) {
    val lang = LocalLang.current
    var mode by remember { mutableStateOf<Mode>(Mode.List) }
    val all by c.asks.all.collectAsStateWithLifecycle(emptyList())
    val waiting by c.asks.waiting.collectAsStateWithLifecycle(emptyList())
    LaunchedEffect(Unit) { c.account.refresh(0) }

    when (val m = mode) {
        Mode.List -> {
            BackHandler { onBack() }
            Requests(c, waiting, all.filter { !it.incoming }, onAsk = { mode = Mode.Ask }, onPay = { mode = Mode.Pay(it) }, onBack = onBack)
        }
        Mode.Ask -> AskFlow(c) { mode = Mode.List }
        is Mode.Pay -> PayRequest(c, m.request, onHome) { mode = Mode.List }
    }
}

@Composable
private fun Requests(c: AppContainer, waiting: List<MoneyRequest>, mine: List<MoneyRequest>, onAsk: () -> Unit, onPay: (MoneyRequest) -> Unit, onBack: () -> Unit) {
    val lang = LocalLang.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // Declining or taking back a request can't be undone, and the other person is told: asked first.
    var declining by remember { mutableStateOf<MoneyRequest?>(null) }
    var withdrawing by remember { mutableStateOf<MoneyRequest?>(null) }
    fun run(block: suspend () -> com.jumergeconflict.omnipay.agent.ToolResult) {
        if (busy) return
        busy = true
        scope.launch { val r = block(); busy = false; error = r.error?.text(lang); done = r.say.takeIf { r.ok }; c.say(r.say.orEmpty()) }
    }

    ScreenSummary(
        c.ui,
        tr("টাকার অনুরোধের স্ক্রিন। ", "Request money. ") + when {
            waiting.isEmpty() -> tr("কেউ আপনার কাছে টাকা চায়নি। ", "Nobody is asking you for money. ")
            else -> waiting.joinToString(" ") { c.tools.describeAsk(it) } + " "
        } + tr("কারো কাছে টাকা চাইতে বলুন, যেমন, \"রহিমের কাছে ৫০০ টাকা চাও\"।", "To ask someone, say for example, \"ask Rahim for 500 taka\"."),
    )
    OmniScaffold(Screen.REQUEST_MONEY.title(lang), onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(16.dp)) {
            PrimaryButton(tr("কারো কাছে টাকা চান", "Ask someone for money"), onAsk, icon = Icons.Rounded.RequestQuote)
            ErrorText(error)
            DoneText(done)
            Text(tr("আপনার কাছে চেয়েছেন", "Asking you"), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.primary)
            if (waiting.isEmpty()) Text(tr("কেউ এখন আপনার কাছে টাকা চায়নি।", "Nobody is asking you for money right now."), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            waiting.forEach { r ->
                OmniCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(BanglaFormat.digits(r.name(lang), lang), style = MaterialTheme.typography.titleMedium)
                        Text(BanglaFormat.money(r.amount, lang), style = MaterialTheme.typography.displaySmallEmphasized, color = MaterialTheme.colorScheme.primary)
                        r.note?.let { Text(it, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center) }
                        Text(
                            listOf(BanglaFormat.digits(r.phone, lang), BanglaFormat.dateTime(r.createdAt, lang)).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    // Pay on its own, and Decline well away from it, so one can't be pressed for the other.
                    PrimaryButton(tr("দিন", "Pay"), { onPay(r) }, enabled = !busy)
                    PlainButton(tr("নাকচ করুন", "Decline"), { declining = r }, Modifier.fillMaxWidth().padding(top = 8.dp), enabled = !busy)
                }
            }
            if (mine.isNotEmpty()) ListGroup(mine.map { r ->
                { shapes ->
                    val open = r.status == RequestStatus.PENDING
                    ListRow(
                        shapes, BanglaFormat.digits(r.name(lang), lang),
                        supporting = listOfNotNull(BanglaFormat.money(r.amount, lang), lang.pick(r.status.bn, r.status.en), r.note).joinToString(" · "),
                        leading = { Avatar(r.name(lang)) },
                        trailing = if (open) ({ PlainButton(tr("বাতিল", "Cancel"), { withdrawing = r }, enabled = !busy) }) else null,
                    )
                }
            }, title = tr("আপনি চেয়েছেন", "You asked"))
        }
    }
    declining?.let { r ->
        AskFirst(
            tr("${BanglaFormat.digits(r.nameBn, lang)}-এর অনুরোধ নাকচ করবেন?", "Decline ${r.nameEn}'s request?"),
            tr("${BanglaFormat.money(r.amount, lang)} দেওয়া হবে না, আর ওনাকে জানানো হবে। এটা আর ফেরানো যাবে না।", "${BanglaFormat.money(r.amount, lang)} won't be paid, and they'll be told. This can't be undone."),
            tr("নাকচ করুন", "Decline"), { run { c.tools.declineAsk(r) } }, { declining = null },
        )
    }
    withdrawing?.let { r ->
        AskFirst(
            tr("অনুরোধটা বাতিল করবেন?", "Take back your request?"),
            tr("${BanglaFormat.digits(r.nameBn, lang)}-এর কাছে চাওয়া ${BanglaFormat.money(r.amount, lang)} আর চাওয়া থাকবে না।", "${r.nameEn} will no longer be asked for ${BanglaFormat.money(r.amount, lang)}."),
            tr("বাতিল করুন", "Take it back"), { run { c.tools.withdrawAsk(r) } }, { withdrawing = null },
        )
    }
}

@Composable
private fun AskFlow(c: AppContainer, onDone: () -> Unit) {
    val vm = viewModel { AskFlowViewModel(c) }
    val state by vm.state.collectAsStateWithLifecycle()
    val note by vm.note.collectAsStateWithLifecycle()
    val contacts by c.contacts.contacts.collectAsStateWithLifecycle(emptyList())
    val lang = LocalLang.current
    val back = { if (!vm.back()) onDone() }
    BackHandler { back() }
    val access = rememberContactsAccess(c)
    var allowed by remember { mutableStateOf(c.contacts.allowed()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = c.contacts.allowed() }
    LaunchedEffect(allowed) { c.contacts.sync(if (allowed) 60_000 else 0) }

    ScreenSummary(
        c.ui, when (state.step) {
            PayStep.RECIPIENT -> tr("কার কাছে টাকা চাইবেন, নাম বা নম্বর দিন। শুধু OmniPay অ্যাকাউন্টের কাছে চাওয়া যায়।", "Who do you want to ask? Choose a contact or enter a number. Only OmniPay accounts can be asked.")
            PayStep.AMOUNT -> tr("${state.recipient?.nameBn.orEmpty()}-এর কাছে কত টাকা চাইবেন, লিখুন।", "Enter how much to ask ${state.recipient?.nameEn.orEmpty()} for.")
            PayStep.CONFIRM -> vm.action()?.let { c.tools.askQuestion(it) }.orEmpty()
            PayStep.SUCCESS -> tr("চাওয়া হয়েছে।", "Asked.")
        },
    )
    OmniScaffold(tr("টাকা চান", "Ask for money"), onBack = back) { padding ->
        Column(Modifier.padding(padding)) {
            when (state.step) {
                PayStep.RECIPIENT -> RecipientStep(contacts, state, vm, if (allowed) null else access.touch, toNumber = tr("এই নম্বরের কাছে চান", "Ask this number"))
                PayStep.AMOUNT -> Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) { AmountStep(state, vm, null, c.ui) }
                PayStep.CONFIRM -> Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(16.dp)) {
                    val a = vm.action()
                    OmniCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(tr("টাকা চাওয়া", "Request money"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(BanglaFormat.money(a?.amount ?: 0, lang), style = MaterialTheme.typography.displaySmallEmphasized, color = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.height(8.dp))
                        state.recipient?.let { r ->
                            if (r.name(lang) != r.phone) LabelValue(tr("যার কাছে", "From"), r.name(lang))
                            LabelValue(tr("নম্বর", "Number"), BanglaFormat.digits(r.phone, lang))
                        }
                        OutlinedTextField(
                            note, vm::setNote, Modifier.fillMaxWidth().padding(top = 8.dp), shape = OutlinedTextFieldDefaults.roundedShape, singleLine = true,
                            label = { Text(tr("কী জন্য (না দিলেও চলবে)", "What for (optional)")) },
                        )
                        Spacer(Modifier.height(16.dp))
                        YesNo(tr("চান", "Ask"), vm::confirm, tr("বাতিল", "Cancel"), { back() }, enabled = !state.busy, loading = state.busy)
                    }
                    ErrorText(state.error?.text(lang))
                    Text(tr("টাকা যাবে না, শুধু অনুরোধ যাবে। উনি OmniPay-তে দেখে দিতে বা নাকচ করতে পারবেন।", "No money moves: they see the request in OmniPay and can pay or decline it."),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                PayStep.SUCCESS -> Column(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                    SuccessCheck(112.dp, Modifier.padding(vertical = 8.dp))
                    Text(tr("চাওয়া হয়েছে", "Request sent"), style = MaterialTheme.typography.titleLargeEmphasized, color = MaterialTheme.colorScheme.primary)
                    PrimaryButton(tr("ঠিক আছে", "Done"), onDone)
                }
            }
        }
    }
}

/** Pays what someone asked for. Straight to the read-back: the amount and the receiver are theirs and can't be changed. */
@Composable
private fun PayRequest(c: AppContainer, request: MoneyRequest, onHome: () -> Unit, onDone: () -> Unit) {
    val vm = viewModel(key = request.id) { PaymentFlowViewModel(c, DraftKind.SEND, request = request) }
    val state by vm.state.collectAsStateWithLifecycle()
    val lang = LocalLang.current
    val back = { vm.back(); onDone() }
    BackHandler { back() }
    ScreenSummary(c.ui, flowSummary(state, ""))
    OmniScaffold(tr("অনুরোধের টাকা দিন", "Pay a request"), onBack = back) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
            when (state.step) {
                PayStep.CONFIRM -> ConfirmStep(state, vm) { back() }
                PayStep.SUCCESS -> SuccessStep(state, c, onHome)
                else -> Column(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp)) {
                    if (state.busy) Text(tr("নিরাপত্তা যাচাই হচ্ছে…", "Checking it's safe…"), style = MaterialTheme.typography.bodyLarge)
                    ErrorText(state.error?.text(lang))
                    if (state.error != null) SecondaryButton(tr("ফিরে যান", "Go back"), { back() })
                }
            }
        }
    }
}
