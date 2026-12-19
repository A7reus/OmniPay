package com.jumergeconflict.omnipay.ui.screens.send

import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.navigation.UiController
import com.jumergeconflict.omnipay.ui.components.BalanceLine
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.ui.components.PlainButton
import com.jumergeconflict.omnipay.data.TxnType
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.agent.PendingAction
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.Bill
import com.jumergeconflict.omnipay.data.Biller
import com.jumergeconflict.omnipay.data.CashAgent
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.MoneyRequest
import com.jumergeconflict.omnipay.data.Loan
import com.jumergeconflict.omnipay.data.Order
import com.jumergeconflict.omnipay.data.Savings
import com.jumergeconflict.omnipay.net.PlanAnswer
import com.jumergeconflict.omnipay.data.StoreItem
import com.jumergeconflict.omnipay.data.repo.error
import com.jumergeconflict.omnipay.net.OrderAnswer
import com.jumergeconflict.omnipay.data.Schedule
import com.jumergeconflict.omnipay.data.TxnStatus
import com.jumergeconflict.omnipay.security.Draft
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.DraftManager
import com.jumergeconflict.omnipay.security.DraftResult
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.security.PayResult
import com.jumergeconflict.omnipay.ui.components.ConfirmCard
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.DoneText
import com.jumergeconflict.omnipay.ui.components.Keypad
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.components.SuccessCard
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.PhoneNumber
import com.jumergeconflict.omnipay.util.PhoneOperator
import com.jumergeconflict.omnipay.util.QrPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PayStep { RECIPIENT, AMOUNT, CONFIRM, SUCCESS }

data class PayFlowState(
    val step: PayStep,
    val recipient: Contact? = null,
    /** Latin digits, e.g. "1250.50". */
    val amount: String = "",
    val draft: Draft? = null,
    val busy: Boolean = false,
    val error: AppError? = null,
    val success: PayResult.Success? = null,
    /** The bill found for the account typed in, before it is paid. */
    val bill: Bill? = null,
    /** Adding money: "account" or "card". */
    val source: String? = null,
    /** Cash out: the agent shop. */
    val agent: CashAgent? = null,
    /** A loan or an FDR: over how many months. */
    val months: Int? = null,
    /** "fdr" while an FDR's amount is typed in. */
    val savingsType: String? = null,
)

/** What the recipient and amount steps need. Paying and asking for money both use them. */
interface PickFlow {
    val state: StateFlow<PayFlowState>
    fun pick(contact: Contact)
    fun pickNumber(raw: String)
    fun setAmount(text: String)
    fun toConfirm()
}

/**
 * The manual send, recharge, QR, bill and request-paying flows. Same DraftManager, same rules as the voice flow.
 * [request]: pay what someone asked for, straight to the read-back.
 */
class PaymentFlowViewModel(
    private val c: AppContainer, private val kind: DraftKind, qr: QrPayload? = null, request: MoneyRequest? = null, schedule: Schedule? = null,
) : ViewModel(), PickFlow {
    private val _state = MutableStateFlow(PayFlowState(if (qr == null && request == null && schedule == null) PayStep.RECIPIENT else PayStep.AMOUNT))
    override val state = _state.asStateFlow()
    private val lang get() = c.settings.current.language

    init {
        viewModelScope.launch {
            // The user may say "হ্যাঁ" to the assistant instead of tapping Confirm.
            c.drafts.completed.collect { (id, result) ->
                if (id == state.value.draft?.id) _state.update { it.copy(step = PayStep.SUCCESS, success = result, busy = false, error = null) }
            }
        }
        if (schedule != null) viewModelScope.launch {
            _state.update { it.copy(recipient = Contact(schedule.phone, schedule.nameBn, schedule.nameEn, schedule.phone)) }
            prepare(schedule.amount, scheduleId = schedule.id, note = schedule.note)
        }
        if (request != null) viewModelScope.launch {
            _state.update { it.copy(recipient = Contact(request.phone, request.nameBn, request.nameEn, request.phone)) }
            prepare(request.amount, requestId = request.id)
        }
        if (qr?.orderId != null) viewModelScope.launch {
            // A shop's checkout: exactly that order, to its seller, for its amount.
            _state.update { it.copy(recipient = Contact(qr.to, qr.name, qr.name, qr.to), busy = true) }
            val found = c.store.find(qr.orderId!!)
            _state.update { it.copy(busy = false) }
            found.error()?.let { return@launch fail(it) }
            payOrder((found as OrderAnswer.Ok).order)
        } else if (qr != null) viewModelScope.launch {
            val known = c.contacts.find(qr.to).firstOrNull()
            val recipient = known ?: Contact(qr.to, qr.name, qr.name, qr.to)
            _state.update { it.copy(recipient = recipient) }
            if (qr.to == c.account.get().phone) return@launch fail(Errors.SELF_TRANSFER)
            if (qr.amount != null) prepare(qr.amount)
            else c.say(lang.pick("${BanglaFormat.ke(recipient.nameBn)} কত টাকা দেবেন?", "How much do you want to pay ${recipient.nameEn}?")) {
                // The assistant knows which code was scanned, so the answer can simply be said.
                if (c.settings.current.accessibilityMode && !c.ui.locked.value && state.value.step == PayStep.AMOUNT) c.ui.send(UiEvent.Speak(asked = false))
            }
        }
    }

    /** Any number can be paid. To one without OmniPay the money waits, and the read-back says so. */
    override fun pick(contact: Contact) {
        _state.update { it.copy(step = PayStep.AMOUNT, recipient = contact, error = null) }
    }

    override fun pickNumber(raw: String) {
        viewModelScope.launch {
            val phone = PhoneNumber.normalize(raw) ?: return@launch fail(Errors.INVALID_NUMBER)
            if (phone == c.account.get().phone) return@launch fail(Errors.SELF_TRANSFER)
            pick(c.contacts.find(phone).firstOrNull() ?: Contact(phone, phone, phone, phone))
        }
    }

    /** Money in from the owner's own bank account or card ([source]), or out to the account (null): the bank is the other side. */
    fun pickBank(source: String?) {
        val b = c.banking.bank() ?: return fail(Errors.NO_SERVER)
        _state.update { it.copy(step = PayStep.AMOUNT, recipient = Contact(b.phone, b.nameBn, b.nameEn, b.phone), source = source, error = null) }
    }

    /** Cash out at [agent]. Any other number isn't an agent, and the server would say so. */
    fun pickAgent(agent: CashAgent) {
        if (!agent.openNow) return fail(Errors.agentClosed(agent))
        _state.update { it.copy(step = PayStep.AMOUNT, recipient = Contact(agent.phone, agent.nameBn, agent.nameEn, agent.phone), agent = agent, error = null) }
    }

    /** A loan over [months]: the amount comes next, then the offer is asked for and read back. */
    fun pickLoan(months: Int) {
        val b = c.banking.bank() ?: return fail(Errors.NO_SERVER)
        _state.update { it.copy(step = PayStep.AMOUNT, recipient = Contact(b.phone, b.nameBn, b.nameEn, b.phone), months = months, error = null) }
    }

    /** An FDR for [months]: the amount comes next, then the plan is made and its deposit read back. */
    fun pickFdr(months: Int) {
        val b = c.banking.bank() ?: return fail(Errors.NO_SERVER)
        _state.update { it.copy(step = PayStep.AMOUNT, recipient = Contact(b.phone, b.nameBn, b.nameEn, b.phone), months = months, savingsType = "fdr", error = null) }
    }

    /** Pays [amount] towards the running loan, the next instalment or what settles it. */
    fun repay(loan: Loan, amount: Long) = toBank { prepare(amount, loan = loan, asKind = DraftKind.LOAN_REPAY) }

    /** The next DPS instalment. */
    fun deposit(plan: Savings) = toBank { prepare(plan.amount, savings = plan, asKind = DraftKind.SAVINGS) }

    /** Closes [plan]: what it pays back now comes to the wallet. */
    fun close(plan: Savings) = toBank { prepare(plan.payoutNow, savings = plan, asKind = DraftKind.SAVINGS_OUT) }

    /** A new DPS or FDR, then its first deposit, read back. */
    fun openSavings(type: String, amount: Long, months: Int) {
        if (state.value.busy) return
        toBank {
            _state.update { it.copy(busy = true, error = null) }
            val plan = c.credit.open(type, amount, months)
            _state.update { it.copy(busy = false) }
            plan.error()?.let { return@toBank fail(it) }
            prepare(amount, savings = (plan as PlanAnswer.Ok).plan, asKind = DraftKind.SAVINGS)
        }
    }

    private fun toBank(then: suspend () -> Unit) {
        val b = c.banking.bank() ?: return fail(Errors.NO_SERVER)
        _state.update { it.copy(recipient = Contact(b.phone, b.nameBn, b.nameEn, b.phone), error = null) }
        viewModelScope.launch { then() }
    }

    /** Finds last month's bill of [account]. Paying it is a separate step, after the user has seen and heard it. */
    fun lookUp(biller: Biller, account: String) {
        if (state.value.busy) return
        if (!Biller.validAccount(account)) return fail(AppError("INVALID_ACCOUNT", "${biller.numberBn} ৬ থেকে ১২ সংখ্যার হয়।", "A ${biller.numberEn.lowercase()} has 6 to 12 digits."))
        _state.update { it.copy(busy = true, error = null, bill = null) }
        viewModelScope.launch {
            val bill = c.account.bill(biller, account) ?: return@launch fail(Errors.NO_SERVER)
            if (bill.paid) return@launch fail(AppError("BILL_PAID", "এই হিসাবের ${bill.monthBn} মাসের বিল আগেই দেওয়া হয়েছে।", "The ${bill.monthEn} bill of this account is already paid."))
            // Straight to the read-back, which shows and says the bill: asking first to pay it, then to confirm, asked twice.
            _state.update { it.copy(busy = false, bill = bill) }
            payBill()
        }
    }

    /** Another biller or account was chosen. */
    fun forgetBill() = _state.update { it.copy(bill = null, error = null) }

    fun payBill() {
        val bill = state.value.bill ?: return
        _state.update { it.copy(recipient = Contact(bill.phone, bill.biller.bn, bill.biller.en, bill.phone)) }
        viewModelScope.launch { prepare(bill.amount, bill = bill) }
    }

    /** Orders [item] from the store, then reads back paying for it. Nothing is paid until it is confirmed. */
    fun buy(item: StoreItem, quantity: Int, input: String?) {
        if (state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val answer = c.store.order(item.id, quantity, input?.let { BanglaFormat.toLatin(it).filter(Char::isDigit) }?.ifEmpty { null })
            _state.update { it.copy(busy = false) }
            answer.error()?.let { return@launch fail(it) }
            payOrder((answer as OrderAnswer.Ok).order)
        }
    }

    private suspend fun payOrder(order: Order) {
        _state.update { it.copy(recipient = Contact(order.phone, order.sellerBn, order.sellerEn, order.phone)) }
        prepare(order.amount, order = order)
    }

    override fun setAmount(text: String) {
        if (text.isEmpty() || Regex("""\d{1,6}(\.\d{0,2})?""").matches(text)) _state.update { it.copy(amount = text.trimStart('0').let { t -> if (t.startsWith(".")) "0$t" else t }, error = null) }
    }

    override fun toConfirm() {
        val amount = BanglaFormat.parseAmount(state.value.amount) ?: return fail(Errors.INVALID_AMOUNT)
        val months = state.value.months
        if (kind == DraftKind.SAVINGS && months != null && state.value.savingsType == "fdr") return openSavings("fdr", amount, months)
        if (kind != DraftKind.LOAN || months == null) {
            viewModelScope.launch { prepare(amount) }
            return
        }
        // A loan is first offered for this amount and term, then read back with what it costs.
        if (state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val offer = c.credit.offer(amount, months)
            _state.update { it.copy(busy = false) }
            offer.error()?.let { return@launch fail(it) }
            prepare(amount, loan = (offer as PlanAnswer.Ok).plan)
        }
    }

    fun recharge(rawNumber: String, operator: PhoneOperator?, amountText: String) {
        val phone = PhoneNumber.normalize(rawNumber) ?: return fail(Errors.INVALID_NUMBER)
        val amount = BanglaFormat.parseAmount(amountText) ?: return fail(Errors.INVALID_AMOUNT)
        viewModelScope.launch {
            _state.update { it.copy(recipient = c.contacts.find(phone).firstOrNull() ?: Contact(phone, phone, phone, phone)) }
            prepare(amount, operator ?: PhoneOperator.detect(phone))
        }
    }

    private suspend fun prepare(
        amount: Long, operator: PhoneOperator? = null, requestId: String? = null, bill: Bill? = null, scheduleId: String? = null, note: String? = null, order: Order? = null,
        loan: Loan? = null, savings: Savings? = null, asKind: DraftKind? = null,
    ) {
        val r = state.value.recipient ?: return
        if (state.value.busy) return
        val step = state.value.step
        _state.update { it.copy(busy = true, error = null) } // the fraud check needs the network
        val kind = asKind ?: if (order != null) DraftKind.PURCHASE else kind
        val banked = kind == DraftKind.ADD_MONEY || kind == DraftKind.BANK
        when (val result = c.drafts.create(
            kind, r.nameBn, r.nameEn, r.phone, amount, note = bill?.account ?: note, operator = operator, requestId = requestId, bill = bill, scheduleId = scheduleId, order = order,
            bank = if (banked) c.banking.bank() else null, source = if (kind == DraftKind.ADD_MONEY) state.value.source else null, agent = state.value.agent.takeIf { kind == DraftKind.CASH_OUT },
            loan = loan, savings = savings,
        )) {
            is DraftResult.Rejected -> fail(result.error)
            is DraftResult.Ok -> {
                // The user went back while the check was running.
                if (state.value.step != step) { c.drafts.cancel(result.draft.id); return _state.update { it.copy(busy = false) } }
                c.pending.current.value = PendingAction.Pay(result.draft.id)
                _state.update { it.copy(step = PayStep.CONFIRM, draft = result.draft, error = null, busy = false) }
                c.say(result.draft.readBack(lang))
            }
        }
    }

    fun confirm() {
        val draft = state.value.draft ?: return
        c.speechOutput.stop()
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            // Goes through the same tool path as a spoken yes, so both are worded and recorded alike.
            val result = c.tools.confirmPayment(draft.id, userSaidYes = true)
            _state.update { it.copy(busy = false) }
            result.error?.let { fail(it) } ?: c.say(result.say.orEmpty())
        }
    }

    /** Returns false when there is no earlier step, so the screen itself should close. */
    fun back(): Boolean {
        val s = state.value
        s.draft?.let { if (s.step == PayStep.CONFIRM) c.tools.cancelPayment(it.id) }
        val previous = when {
            s.step == PayStep.CONFIRM && kind in setOf(DraftKind.RECHARGE, DraftKind.BILL, DraftKind.PURCHASE) -> PayStep.RECIPIENT
            s.step == PayStep.CONFIRM && kind in setOf(DraftKind.SEND, DraftKind.DONATION, DraftKind.ADD_MONEY, DraftKind.BANK, DraftKind.CASH_OUT, DraftKind.LOAN) -> PayStep.AMOUNT
            s.step == PayStep.AMOUNT && kind in setOf(DraftKind.SEND, DraftKind.DONATION, DraftKind.ADD_MONEY, DraftKind.CASH_OUT, DraftKind.LOAN) -> PayStep.RECIPIENT
            // Repaying, saving and closing start from the screen's own overview, which is the first step.
            s.step == PayStep.CONFIRM && s.savingsType == "fdr" -> PayStep.AMOUNT
            s.step == PayStep.AMOUNT && s.savingsType == "fdr" -> PayStep.RECIPIENT
            s.step == PayStep.CONFIRM && kind in setOf(DraftKind.LOAN_REPAY, DraftKind.SAVINGS, DraftKind.SAVINGS_OUT) -> PayStep.RECIPIENT
            else -> return false
        }
        _state.update { it.copy(step = previous, draft = null, error = null, savingsType = it.savingsType.takeUnless { previous == PayStep.RECIPIENT }) }
        return true
    }

    private fun fail(error: AppError) {
        _state.update { it.copy(error = error, busy = false) }
        c.say(error.text(lang))
    }

    override fun onCleared() {
        state.value.draft?.let { if (state.value.step == PayStep.CONFIRM) c.tools.cancelPayment(it.id) }
    }
}

@Composable
fun ConfirmStep(state: PayFlowState, vm: PaymentFlowViewModel, onBack: () -> Unit) {
    val draft = state.draft ?: return
    val title = tr("সব ঠিক আছে তো?", "Does this look right?")
    Column(Modifier.padding(16.dp).semantics { paneTitle = title }, Arrangement.spacedBy(16.dp)) {
        Text(tr("সব ঠিক আছে তো?", "Does this look right?"), style = MaterialTheme.typography.headlineSmallEmphasized)
        ConfirmCard(draft, enabled = !state.busy, loading = state.busy, onConfirm = vm::confirm, onCancel = onBack)
        ErrorText(state.error?.text(LocalLang.current))
        Text(
            if (draft.risk.strong) tr("এটা বড় অঙ্কের টাকা, তাই কনফার্ম করার পর ফিঙ্গারপ্রিন্ট বা PIN লাগবে।", "This is a large amount, so you'll need your fingerprint or PIN after confirming.")
            else tr("কনফার্ম করার পর মুখ, ফিঙ্গারপ্রিন্ট বা PIN দিয়ে ভেরিফাই করতে হবে।", "You'll verify with your face, fingerprint or PIN after confirming."),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun SuccessStep(state: PayFlowState, c: AppContainer, onDone: () -> Unit) {
    val success = state.success ?: return
    val title = tr("সম্পন্ন", "Done")
    Column(Modifier.padding(16.dp).semantics { paneTitle = title }, Arrangement.spacedBy(16.dp)) {
        SuccessCard(success.txn, success.newBalance, more = success.more, missed = success.missed.map { it.first.payee(LocalLang.current) }, fee = state.draft?.risk?.fee ?: 0)
        PrimaryButton(tr("হোমে যান", "Go home"), onDone)
        // They don't know yet that money is waiting for them. The owner tells them from their own phone.
        if (success.txn.status == TxnStatus.HELD) SecondaryButton(tr("মেসেজ দিয়ে ওনাকে জানান", "Tell them by SMS"), { c.ui.send(UiEvent.Invite(success.txn.phone, c.tools.inviteText(success.txn))) })
        // Someone paid once may well be paid again: one tap puts them first next time.
        val t = success.txn
        val contacts by c.contacts.contacts.collectAsStateWithLifecycle(emptyList())
        val scope = rememberCoroutineScope()
        var favourite by remember { mutableStateOf<com.jumergeconflict.omnipay.agent.ToolResult?>(null) }
        if (t.type == TxnType.SENT && success.more.isEmpty() && contacts.none { it.favourite && it.phone == t.phone }) {
            PlainButton(tr("প্রিয় তালিকায় রাখুন", "Add to favourites"), {
                scope.launch { c.tools.everyday.favourite(Contact(t.phone, t.nameBn, t.nameEn, t.phone), true).also { favourite = it; c.say(it.say.orEmpty()) } }
            }, Modifier.fillMaxWidth())
        }
        favourite?.let { r -> if (r.ok) DoneText(r.say) else ErrorText(r.say) } // shown too, for anyone who doesn't hear it
    }
}

@Composable
fun AmountStep(state: PayFlowState, vm: PickFlow, balance: Long?, ui: UiController, next: String = tr("পরের ধাপ", "Next"), note: String? = null, subtitle: String? = null,
               most: Long? = DraftManager.MAX_TXN) { // null when [note] already says the most, as a loan's own limit does
    val lang = LocalLang.current
    val title = tr("টাকার পরিমাণ", "Amount")
    // TalkBack says the new pane's title when a flow moves on to it, as a new screen would.
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).semantics { paneTitle = title }, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        state.recipient?.let {
            Text(BanglaFormat.digits(it.name(lang), lang), style = MaterialTheme.typography.titleLarge)
            (subtitle ?: BanglaFormat.digits(it.phone, lang).takeIf { _ -> it.name(lang) != it.phone })?.let { line -> Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        val shown = state.amount.ifEmpty { "0" }.let { a ->
            BanglaFormat.digits(BanglaFormat.group(a.substringBefore(".").toLong()) + (if ("." in a) "." + a.substringAfter(".") else ""), lang)
        }
        Text("৳$shown", maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 20.sp, maxFontSize = MaterialTheme.typography.displayMediumEmphasized.fontSize), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.displayMediumEmphasized.copy(lineHeight = 1.3.em), color = MaterialTheme.colorScheme.primary)
        balance?.let { BalanceLine(it) }
        note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
        Keypad(state.amount, vm::setAmount)
        PrimaryButton(next, vm::toConfirm, enabled = state.amount.isNotEmpty(), loading = state.busy)
        ErrorText(state.error?.text(lang)) // below the keys, so they don't move under the finger when it appears
        most?.let { Text(tr("একবারে সর্বোচ্চ ${BanglaFormat.money(it, lang)}", "At most ${BanglaFormat.money(it, lang)} at a time"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
