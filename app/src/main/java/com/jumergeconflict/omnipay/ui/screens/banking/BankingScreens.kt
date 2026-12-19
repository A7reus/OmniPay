package com.jumergeconflict.omnipay.ui.screens.banking

import androidx.compose.material.icons.rounded.Input
import androidx.compose.ui.semantics.paneTitle
import com.jumergeconflict.omnipay.ui.components.YesNo
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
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
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.BankLink
import com.jumergeconflict.omnipay.data.Banking
import com.jumergeconflict.omnipay.data.CashAgent
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.RemitPartner
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.data.repo.error
import com.jumergeconflict.omnipay.data.repo.standIn
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.net.Answer
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.security.PayResult
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.LabelValue
import com.jumergeconflict.omnipay.ui.components.ListGroup
import com.jumergeconflict.omnipay.ui.components.ListRow
import com.jumergeconflict.omnipay.ui.components.Loading
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.components.SuccessCard
import com.jumergeconflict.omnipay.ui.components.rememberAllowed
import com.jumergeconflict.omnipay.ui.components.rememberLocationAccess
import com.jumergeconflict.omnipay.ui.screens.everyday.Explainer
import com.jumergeconflict.omnipay.ui.screens.send.AmountStep
import com.jumergeconflict.omnipay.ui.screens.send.ConfirmStep
import com.jumergeconflict.omnipay.ui.screens.send.PayFlowState
import com.jumergeconflict.omnipay.ui.screens.send.PayStep
import com.jumergeconflict.omnipay.ui.screens.send.PaymentFlowViewModel
import com.jumergeconflict.omnipay.ui.screens.send.PickFlow
import com.jumergeconflict.omnipay.ui.screens.send.SuccessStep
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** "800 metres", "1.2 km", in the app's language. */
fun distance(metres: Double, lang: Lang): String =
    if (metres < 1_000) lang.pick("${BanglaFormat.toBangla("${(metres / 50).toInt() * 50 + 50}")} মিটার", "${(metres / 50).toInt() * 50 + 50} m")
    else BanglaFormat.digits("%.1f".format(java.util.Locale.ROOT, metres / 1_000), lang) + lang.pick(" কিমি", " km")

/** One agent in a few words: where, how far, and whether it is open. Read out as it is shown. */
fun describe(a: CashAgent, metres: Double?, lang: Lang): String = listOfNotNull(
    a.area(lang), metres?.let { distance(it, lang) },
    if (a.openNow) lang.pick("এখন খোলা", "open now") else lang.pick("এখন বন্ধ", "closed now"),
    a.hours(lang),
).joinToString(" · ")

/** The bank, the agents and the partners, asked for once. Null while it comes, [failed] when it couldn't. */
@Composable
private fun rememberBanking(c: AppContainer, attempt: Int): Pair<Banking?, Boolean> {
    val got by produceState<Pair<Banking?, Boolean>>(null to false, attempt) { value = c.banking.catalogue().let { it to (it == null) } }
    return got
}

/** Agents, nearest first once the phone's location is allowed. Looked at again when that changes. */
@Composable
private fun rememberAgents(c: AppContainer, attempt: Int): Pair<List<Pair<CashAgent, Double?>>?, Boolean> {
    val allowed = rememberAllowed { c.banking.locationAllowed() }
    val got by produceState<Pair<List<Pair<CashAgent, Double?>>?, Boolean>>(null to false, attempt, allowed) { value = c.banking.agents().let { it to (it == null) } }
    return got
}

@Composable
private fun TryAgain(onClick: () -> Unit) {
    ErrorText(Errors.NO_SERVER.text(LocalLang.current))
    PrimaryButton(tr("আবার চেষ্টা করুন", "Try again"), onClick)
}

/** A row that offers to allow the location, when it isn't. */
@Composable
private fun AllowLocation(c: AppContainer) {
    val allowed = rememberAllowed { c.banking.locationAllowed() }
    if (allowed) return
    val access = rememberLocationAccess(c)
    ListGroup(listOf { shapes ->
        ListRow(
            shapes, tr("কাছের এজেন্ট আগে দেখুন", "See the nearest agents first"), supporting = tr("ফোনের আনুমানিক অবস্থান লাগবে, যা ফোনেই থাকে", "Uses your phone's rough location, which stays on the phone"),
            leading = { IconBadge(Icons.Rounded.LocationOn, container = MaterialTheme.colorScheme.tertiaryContainer) }, onClickLabel = tr("অনুমতি দিন", "Allow"), onClick = access.touch,
        )
    })
}

/** Agents to choose from ([onPick]), or to find on a map. */
@Composable
fun AgentList(agents: List<Pair<CashAgent, Double?>>, onPick: ((CashAgent) -> Unit)? = null) {
    val lang = LocalLang.current
    val context = LocalContext.current
    ListGroup(agents.map { (a, metres) ->
        { shapes ->
            ListRow(
                shapes, a.name(lang), supporting = describe(a, metres, lang) + " · " + BanglaFormat.digits(a.phone, lang),
                leading = { IconBadge(Icons.Rounded.Payments, container = if (a.openNow) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant) },
                onClickLabel = if (onPick != null) tr("বেছে নিন", "Choose") else tr("ম্যাপে দেখুন", "Show on a map"),
                onClick = { if (onPick != null) onPick(a) else context.showOnMap(a, lang) },
            )
        }
    })
}

/** The phone's own map app, at the shop. Nothing is sent from OmniPay. */
fun Context.showOnMap(a: CashAgent, lang: Lang) {
    val uri = "geo:${a.lat},${a.lng}?q=${a.lat},${a.lng}(${Uri.encode(a.name(lang))})".toUri()
    try { startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: ActivityNotFoundException) {}
}

/** The bank account and its balance, at the top of add money and transfer to bank. */
@Composable
private fun BankCard(bank: BankLink) {
    val lang = LocalLang.current
    OmniCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Text(bank.name(lang), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            LabelValue(tr("হিসাব", "Account"), bank.last(false, lang))
            LabelValue(tr("ডেবিট কার্ড", "Debit card"), bank.last(true, lang))
            LabelValue(tr("ব্যাংকে আছে", "In the bank"), BanglaFormat.money(bank.balance, lang))
        }
    }
}

@Composable
private fun amountSummary(state: PayFlowState, words: String, fallback: String): String = when (state.step) {
    PayStep.AMOUNT -> words
    PayStep.CONFIRM -> state.draft?.readBack(LocalLang.current).orEmpty()
    PayStep.SUCCESS -> state.success?.let { tr("সফল হয়েছে। নতুন ব্যালান্স ${BanglaFormat.money(it.newBalance, LocalLang.current)}।", "Success. Your new balance is ${BanglaFormat.money(it.newBalance, LocalLang.current)}.") }.orEmpty()
    PayStep.RECIPIENT -> fallback
}

/** Money in from the owner's sample bank account or debit card. Read back and confirmed like a payment, since it is the owner's money too. */
@Composable
fun AddMoneyScreen(c: AppContainer, onBack: () -> Unit, onDone: () -> Unit) {
    val vm = viewModel { PaymentFlowViewModel(c, DraftKind.ADD_MONEY) }
    val state by vm.state.collectAsStateWithLifecycle()
    val bank by c.banking.bank.collectAsStateWithLifecycle(c.banking.bank())
    val lang = LocalLang.current
    LaunchedEffect(Unit) { c.account.refresh(0) }
    val back = { if (!vm.back()) onBack() }
    BackHandler { back() }
    val b = bank
    ScreenSummary(
        c.ui, amountSummary(
            state, tr("কত টাকা আনবেন, লিখুন। ব্যাংকে আছে ${BanglaFormat.money(b?.balance ?: 0, lang)}।", "Enter how much to add. The bank has ${BanglaFormat.money(b?.balance ?: 0, lang)}."),
            if (b == null) tr("অ্যাড মানি খুলছে।", "Opening add money.") else tr("অ্যাড মানি। ", "Add money. ") + "${b.name(lang)}: ${b.source(false, lang)}, ${b.source(true, lang)}। " +
                tr("কোথা থেকে আনবেন, বেছে নিন। মুখে বলতেও পারেন, যেমন, \"ব্যাংক থেকে ৫০০০ টাকা অ্যাড মানি করো\"।", "Choose where from. You can also say, for example, \"add 5000 taka from my bank\"."),
        ),
    )
    OmniScaffold(Screen.ADD_MONEY.title(lang), onBack = back) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
            when (state.step) {
                PayStep.CONFIRM -> ConfirmStep(state, vm) { back() }
                PayStep.SUCCESS -> SuccessStep(state, c, onDone)
                PayStep.AMOUNT -> AmountStep(
                    state, vm, null, c.ui, note = b?.let { tr("ব্যাংকে আছে ", "In the bank: ") + BanglaFormat.money(it.balance, lang) },
                    subtitle = b?.source(state.source == "card", lang),
                )
                PayStep.RECIPIENT -> Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
                    if (b == null) Loading(Modifier.align(Alignment.CenterHorizontally).padding(32.dp))
                    else {
                        Explainer(tr("ব্যাংকটা নমুনা, আসল নয়। টাকা ডেমো।", "The bank is a sample, not a real one. The money is demo money."))
                        BankCard(b)
                        ListGroup(listOf(
                            { shapes -> ListRow(shapes, tr("ব্যাংক হিসাব থেকে", "From the bank account"), supporting = b.source(false, lang), leading = { IconBadge(Icons.Rounded.AccountBalance) }, onClickLabel = tr("বেছে নিন", "Choose")) { vm.pickBank("account") } },
                            { shapes -> ListRow(shapes, tr("ডেবিট কার্ড থেকে", "From the debit card"), supporting = b.source(true, lang), leading = { IconBadge(Icons.Rounded.CreditCard) }, onClickLabel = tr("বেছে নিন", "Choose")) { vm.pickBank("card") } },
                        ), title = tr("কোথা থেকে", "From"))
                        ErrorText(state.error?.text(lang))
                    }
                }
            }
        }
    }
}

/** From the wallet to the owner's own sample bank account. */
@Composable
fun BankTransferScreen(c: AppContainer, onBack: () -> Unit, onDone: () -> Unit) {
    val vm = viewModel { PaymentFlowViewModel(c, DraftKind.BANK) }
    val state by vm.state.collectAsStateWithLifecycle()
    val bank by c.banking.bank.collectAsStateWithLifecycle(c.banking.bank())
    val account by c.account.account.collectAsStateWithLifecycle(null)
    val lang = LocalLang.current
    LaunchedEffect(Unit) { c.account.refresh(0) }
    LaunchedEffect(bank != null) { if (bank != null && state.step == PayStep.RECIPIENT) vm.pickBank(null) }
    val back = { if (!vm.back()) onBack() }
    BackHandler { back() }
    val b = bank
    ScreenSummary(
        c.ui, amountSummary(
            state,
            tr("ব্যাংকে পাঠান। ", "Transfer to bank. ") + (b?.let { "${it.name(lang)}, ${it.source(false, lang)}। " } ?: "") +
                tr("কত টাকা পাঠাবেন, লিখুন। মুখে বলতেও পারেন, যেমন, \"ব্যাংকে ২০০০ টাকা পাঠাও\"।", "Enter how much to send. You can also say, for example, \"send 2000 taka to my bank\"."),
            tr("ব্যাংকে পাঠান খুলছে।", "Opening transfer to bank."),
        ),
    )
    OmniScaffold(Screen.BANK_TRANSFER.title(lang), onBack = back) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
            when (state.step) {
                PayStep.CONFIRM -> ConfirmStep(state, vm) { back() }
                PayStep.SUCCESS -> SuccessStep(state, c, onDone)
                PayStep.AMOUNT -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    b?.let { Column(Modifier.padding(horizontal = 16.dp)) { BankCard(it) } }
                    AmountStep(state, vm, account?.balance, c.ui, subtitle = b?.source(false, lang))
                }
                PayStep.RECIPIENT -> Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(16.dp)) {
                    Loading(Modifier.align(Alignment.CenterHorizontally).padding(32.dp))
                    ErrorText(state.error?.text(lang))
                }
            }
        }
    }
}

/** Cash from an agent: choose the shop, the amount, then hear the charge and the total before saying yes. */
@Composable
fun CashOutScreen(c: AppContainer, onBack: () -> Unit, open: (Screen) -> Unit) {
    val vm = viewModel { PaymentFlowViewModel(c, DraftKind.CASH_OUT) }
    val state by vm.state.collectAsStateWithLifecycle()
    val account by c.account.account.collectAsStateWithLifecycle(null)
    val lang = LocalLang.current
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val (banking, _) = rememberBanking(c, attempt)
    val (agents, failed) = rememberAgents(c, attempt)
    val back = { if (!vm.back()) onBack() }
    BackHandler { back() }
    val typed = BanglaFormat.parseAmount(state.amount)
    val fee = typed?.let { banking?.fee(it) }
    val rate = banking?.let { BanglaFormat.digits("%.1f%%".format(java.util.Locale.ROOT, it.cashOutFeePermille / 10.0), lang) }.orEmpty()
    ScreenSummary(
        c.ui, amountSummary(
            state, tr("কত টাকা ক্যাশ আউট করবেন, লিখুন। চার্জ $rate।", "Enter how much to cash out. The charge is $rate."),
            tr("ক্যাশ আউট। চার্জ $rate। কোন এজেন্টের কাছ থেকে নেবেন, বেছে নিন। ", "Cash out. The charge is $rate. Choose the agent. ") +
                agents.orEmpty().take(3).joinToString(" ") { (a, m) -> "${a.name(lang)}, ${describe(a, m, lang)}।" } +
                tr(" মুখে বলতেও পারেন, যেমন, \"কাছের এজেন্ট থেকে ১০০০ টাকা ক্যাশ আউট করো\"।", " You can also say, for example, \"cash out 1000 taka at the nearest agent\"."),
        ),
    )
    OmniScaffold(Screen.CASH_OUT.title(lang), onBack = back) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
            when (state.step) {
                PayStep.CONFIRM -> ConfirmStep(state, vm) { back() }
                PayStep.SUCCESS -> SuccessStep(state, c) { open(Screen.HOME) }
                PayStep.AMOUNT -> AmountStep(
                    state, vm, account?.balance, c.ui,
                    note = if (fee != null && typed != null) tr("চার্জ ${BanglaFormat.money(fee, lang)}, মোট কাটা যাবে ${BanglaFormat.money(typed + fee, lang)}", "Charge ${BanglaFormat.money(fee, lang)}, ${BanglaFormat.money(typed + fee, lang)} in all")
                    else tr("চার্জ $rate", "The charge is $rate"),
                )
                PayStep.RECIPIENT -> Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
                    when {
                        agents == null && failed -> TryAgain { attempt++ }
                        agents == null -> Loading(Modifier.align(Alignment.CenterHorizontally).padding(32.dp))
                        else -> {
                            Explainer(tr("এজেন্টরা নমুনা দোকান, আসল নয়। টাকা ডেমো। চার্জ $rate।", "The agents are sample shops, not real ones. The money is demo money. The charge is $rate."))
                            AllowLocation(c)
                            AgentList(agents) { vm.pickAgent(it) }
                            ErrorText(state.error?.text(lang))
                        }
                    }
                }
            }
        }
    }
}

/** Cash in is the agent's side: the owner hands over cash and the agent sends it. In this demo the owner asks a sample agent. */
class CashInViewModel(private val c: AppContainer) : ViewModel(), PickFlow {
    private val _state = MutableStateFlow(PayFlowState(PayStep.RECIPIENT))
    override val state = _state.asStateFlow()
    private val lang get() = c.settings.current.language
    private var agent: CashAgent? = null

    fun pickAgent(a: CashAgent) {
        if (!a.openNow) return fail(Errors.agentClosed(a))
        agent = a; pick(Contact(a.phone, a.nameBn, a.nameEn, a.phone))
    }
    override fun pick(contact: Contact) = _state.update { it.copy(step = PayStep.AMOUNT, recipient = contact, error = null) }
    override fun pickNumber(raw: String) = Unit
    override fun setAmount(text: String) {
        if (text.isEmpty() || Regex("""\d{1,6}(\.\d{0,2})?""").matches(text)) _state.update { it.copy(amount = text.trimStart('0').let { t -> if (t.startsWith(".")) "0$t" else t }, error = null) }
    }

    /** Read back first, as every other flow does, so a slip on the keys is heard before the agent is asked. */
    override fun toConfirm() {
        val a = agent ?: return
        val amount = BanglaFormat.parseAmount(state.value.amount) ?: return fail(Errors.INVALID_AMOUNT)
        _state.update { it.copy(step = PayStep.CONFIRM, error = null) }
        c.say(lang.pick("${a.nameBn} থেকে ${BanglaFormat.money(amount, lang)} ক্যাশ ইন করবেন? ঠিক থাকলে কনফার্ম চাপুন।",
            "Cash in ${BanglaFormat.money(amount, lang)} at ${a.nameEn}? If that's right, tap Confirm."))
    }

    fun confirm() {
        val a = agent ?: return
        val amount = BanglaFormat.parseAmount(state.value.amount) ?: return fail(Errors.INVALID_AMOUNT)
        if (state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val answer = c.banking.cashIn(a.phone, amount)
            answer.error()?.let { return@launch fail(it) }
            val ok = answer as Answer.Ok
            val txn = ok.paid ?: standIn(TxnType.CASH_IN, a.nameBn, a.nameEn, a.phone, amount) // the money arrived, whatever the receipt said
            _state.update { it.copy(busy = false, step = PayStep.SUCCESS, success = PayResult.Success(txn, ok.now.account.balance)) }
            c.say(lang.pick("${a.nameBn} থেকে ${BanglaFormat.money(amount, lang)} ক্যাশ ইন হয়েছে। এখন ব্যালান্স ${BanglaFormat.money(ok.now.account.balance, lang)}।",
                "${BanglaFormat.money(amount, lang)} cashed in at ${a.nameEn}. Your balance is now ${BanglaFormat.money(ok.now.account.balance, lang)}."))
        }
    }

    fun back(): Boolean {
        val to = when (state.value.step) { PayStep.CONFIRM -> PayStep.AMOUNT; PayStep.AMOUNT -> PayStep.RECIPIENT; else -> return false }
        if (state.value.busy) return true
        _state.update { it.copy(step = to, error = null) }
        return true
    }

    private fun fail(error: AppError) {
        _state.update { it.copy(error = error, busy = false) }
        c.say(error.text(lang))
    }
}

@Composable
fun CashInScreen(c: AppContainer, onBack: () -> Unit, open: (Screen) -> Unit) {
    val vm = viewModel { CashInViewModel(c) }
    val state by vm.state.collectAsStateWithLifecycle()
    val account by c.account.account.collectAsStateWithLifecycle(null)
    val lang = LocalLang.current
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val (banking, _) = rememberBanking(c, attempt)
    val (agents, failed) = rememberAgents(c, attempt)
    val back = { if (!vm.back()) onBack() }
    BackHandler { back() }
    val least = banking?.let { BanglaFormat.money(it.cashInMin, lang) }.orEmpty()
    ScreenSummary(
        c.ui, when (state.step) {
            PayStep.AMOUNT -> tr("কত টাকা ক্যাশ ইন করবেন, লিখুন। কমপক্ষে $least।", "Enter how much to cash in. At least $least.")
            PayStep.CONFIRM -> state.recipient?.let { r -> BanglaFormat.parseAmount(state.amount)?.let { a ->
                tr("${r.nameBn} থেকে ${BanglaFormat.money(a, lang)} ক্যাশ ইন। ঠিক থাকলে কনফার্ম চাপুন।", "Cash in ${BanglaFormat.money(a, lang)} at ${r.nameEn}. If that's right, tap Confirm.") } }.orEmpty()
            PayStep.SUCCESS -> state.success?.let { tr("ক্যাশ ইন হয়েছে। নতুন ব্যালান্স ${BanglaFormat.money(it.newBalance, lang)}।", "Cashed in. Your new balance is ${BanglaFormat.money(it.newBalance, lang)}.") }.orEmpty()
            else -> tr("ক্যাশ ইন। এজেন্টকে নগদ দিলে তিনি আপনার OmniPay-তে পাঠান। এখানে নমুনা এজেন্ট বেছে নিয়ে নিজেই চাইতে পারেন। ", "Cash in. You hand cash to an agent, who sends it to your OmniPay. Here you can choose a sample agent and ask yourself. ") +
                agents.orEmpty().take(3).joinToString(" ") { (a, m) -> "${a.name(lang)}, ${describe(a, m, lang)}।" }
        },
    )
    OmniScaffold(Screen.CASH_IN.title(lang), onBack = back) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
            when (state.step) {
                PayStep.SUCCESS -> Column(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp)) {
                    state.success?.let { SuccessCard(it.txn, it.newBalance) }
                    PrimaryButton(tr("হোমে যান", "Go home"), { open(Screen.HOME) })
                }
                PayStep.AMOUNT -> AmountStep(state, vm, account?.balance, c.ui, note = tr("কমপক্ষে $least", "At least $least"))
                PayStep.CONFIRM -> {
                    val title = tr("সব ঠিক আছে তো?", "Does this look right?")
                    Column(Modifier.padding(16.dp).semantics { paneTitle = title }, Arrangement.spacedBy(16.dp)) {
                        Text(title, style = MaterialTheme.typography.headlineSmallEmphasized)
                        OmniCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(tr("ক্যাশ ইন", "Cash in"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(BanglaFormat.money(BanglaFormat.parseAmount(state.amount) ?: 0, lang), style = MaterialTheme.typography.displaySmallEmphasized, color = MaterialTheme.colorScheme.primary)
                            }
                            Spacer(Modifier.height(8.dp))
                            state.recipient?.let { LabelValue(tr("এজেন্ট", "Agent"), BanglaFormat.digits(it.name(lang), lang)) }
                            Spacer(Modifier.height(16.dp))
                            YesNo(tr("কনফার্ম", "Confirm"), vm::confirm, tr("বাতিল", "Cancel"), { back() }, enabled = !state.busy, loading = state.busy)
                        }
                        ErrorText(state.error?.text(lang))
                    }
                }
                PayStep.RECIPIENT -> Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
                    when {
                        agents == null && failed -> TryAgain { attempt++ }
                        agents == null -> Loading(Modifier.align(Alignment.CenterHorizontally).padding(32.dp))
                        else -> {
                            Explainer(tr("আসলে এজেন্টকে নগদ দিলে তিনি পাঠান। এই ডেমোতে নমুনা এজেন্টকে নিজেই বলতে পারেন। টাকা ডেমো।", "Really, you hand an agent cash and they send it. In this demo you can ask a sample agent yourself. The money is demo money."))
                            AllowLocation(c)
                            AgentList(agents) { vm.pickAgent(it) }
                            ErrorText(state.error?.text(lang))
                        }
                    }
                }
            }
        }
    }
}

/** Every sample agent, nearest first when the location is allowed, with the way there on the phone's map. */
@Composable
fun AgentsScreen(c: AppContainer, onBack: () -> Unit, open: (Screen) -> Unit) {
    val lang = LocalLang.current
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val (agents, failed) = rememberAgents(c, attempt)
    ScreenSummary(
        c.ui, tr("কাছের এজেন্ট। ", "Nearby agents. ") + (agents?.take(3)?.joinToString(" ") { (a, m) -> "${a.name(lang)}, ${describe(a, m, lang)}।" } ?: "") +
            tr(" ম্যাপে দেখতে এজেন্টের নাম চাপুন।", " Tap an agent to see it on a map."),
    )
    OmniScaffold(Screen.AGENTS.title(lang), onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(16.dp)) {
            when {
                agents == null && failed -> TryAgain { attempt++ }
                agents == null -> Loading(Modifier.align(Alignment.CenterHorizontally).padding(32.dp))
                else -> {
                    Explainer(tr("নমুনা দোকান, আসল নয়। ম্যাপে দেখতে চাপুন।", "Sample shops, not real ones. Tap one to see it on a map."))
                    AllowLocation(c)
                    AgentList(agents)
                    SecondaryButton(tr("ক্যাশ আউট", "Cash out"), { open(Screen.CASH_OUT) }, icon = Icons.Rounded.Payments)
                    SecondaryButton(tr("ক্যাশ ইন", "Cash in"), { open(Screen.CASH_IN) }, icon = Icons.Rounded.Input)
                }
            }
        }
    }
}

/** Sample money transfer companies abroad, their rates, and a sample remittance once a day with the government's incentive on top. */
@Composable
fun RemittanceScreen(c: AppContainer, onBack: () -> Unit, onDone: () -> Unit) {
    val lang = LocalLang.current
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val (banking, failed) = rememberBanking(c, attempt)
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<AppError?>(null) }
    var arrived by remember { mutableStateOf<PayResult.Success?>(null) }
    val scope = rememberCoroutineScope()
    val percent = banking?.let { BanglaFormat.digits("%.1f%%".format(java.util.Locale.ROOT, it.incentivePermille / 10.0), lang) }.orEmpty()
    fun get(p: RemitPartner) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            val answer = c.banking.remittance(p.key)
            busy = false
            answer.error()?.let { error = it; c.say(it.text(lang)); return@launch }
            val ok = answer as Answer.Ok
            val txn = ok.paid ?: return@launch
            arrived = PayResult.Success(txn, ok.now.account.balance)
            c.say(lang.pick(
                "${p.cityBn} থেকে ${BanglaFormat.money(p.sample, lang)} এসেছে, সাথে $percent প্রণোদনা ${BanglaFormat.money(p.incentive, lang)}। এখন ব্যালান্স ${BanglaFormat.money(ok.now.account.balance, lang)}।",
                "${BanglaFormat.money(p.sample, lang)} arrived from ${p.cityEn}, plus a $percent incentive of ${BanglaFormat.money(p.incentive, lang)}. Your balance is now ${BanglaFormat.money(ok.now.account.balance, lang)}.",
            ))
        }
    }
    ScreenSummary(
        c.ui, arrived?.let { tr("রেমিট্যান্স এসেছে। নতুন ব্যালান্স ${BanglaFormat.money(it.newBalance, lang)}।", "The remittance arrived. Your new balance is ${BanglaFormat.money(it.newBalance, lang)}.") }
            ?: (tr("রেমিট্যান্স। বিদেশ থেকে আসা টাকায় সরকার $percent প্রণোদনা দেয়। ", "Remittance. Money sent home from abroad gets a $percent government incentive. ") +
                banking?.partners.orEmpty().joinToString(" ") { p -> "${p.name(lang)}, ${p.city(lang)}: ${rate(p, lang)}।" } +
                tr(" দিনে একবার নমুনা রেমিট্যান্স আনা যায়।", " A sample remittance can arrive once a day.")),
    )
    OmniScaffold(Screen.REMITTANCE.title(lang), onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(16.dp)) {
            val done = arrived
            when {
                done != null -> {
                    SuccessCard(done.txn, done.newBalance)
                    PrimaryButton(tr("হোমে যান", "Go home"), onDone)
                }
                banking == null && failed -> TryAgain { attempt++ }
                banking == null -> Loading(Modifier.align(Alignment.CenterHorizontally).padding(32.dp))
                else -> {
                    Explainer(tr(
                        "বিদেশে থাকা কেউ এই কোম্পানিগুলোর মাধ্যমে আপনার OmniPay নম্বরে টাকা পাঠাতে পারেন। কোম্পানি, হার আর প্রেরক নমুনা; টাকা ডেমো। সাথে $percent সরকারি প্রণোদনা।",
                        "Someone abroad can send money to your OmniPay number through these companies. The companies, rates and senders are samples; the money is demo money. A $percent government incentive comes on top.",
                    ))
                    banking.partners.forEach { p ->
                        OmniCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                                Text(p.name(lang), style = MaterialTheme.typography.titleMedium)
                                Text(p.city(lang), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(8.dp))
                                LabelValue(tr("হার", "Rate"), rate(p, lang))
                                LabelValue(tr("নমুনা", "Sample"), "${p.currency} ${BanglaFormat.digits("${p.sampleAmount}", lang)} = ${BanglaFormat.money(p.sample, lang)}")
                                LabelValue(tr("প্রণোদনা", "Incentive"), BanglaFormat.money(p.incentive, lang))
                            }
                            Spacer(Modifier.height(12.dp))
                            SecondaryButton(tr("নমুনা রেমিট্যান্স আনুন", "Get a sample remittance"), { get(p) }, Modifier.fillMaxWidth(), enabled = !busy, icon = Icons.Rounded.Public)
                        }
                    }
                    ErrorText(error?.text(lang))
                    Text(tr("দিনে একবার।", "Once a day."), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** "1 AED = ৳33.10". */
fun rate(p: RemitPartner, lang: Lang) = BanglaFormat.digits("1 ${p.currency} = ৳${"%.2f".format(java.util.Locale.ROOT, p.rate)}", lang)
