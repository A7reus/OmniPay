package com.jumergeconflict.omnipay.ui.screens.everyday

import androidx.compose.material.icons.rounded.Output
import androidx.compose.material.icons.rounded.Input
import androidx.compose.material.icons.rounded.Handshake
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.material3.RadioButton
import com.jumergeconflict.omnipay.ui.components.Keypad
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.foundation.selection.selectableGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.CreditScore
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Redeem
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.RequestQuote
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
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
import com.jumergeconflict.omnipay.data.Schedule
import com.jumergeconflict.omnipay.data.repo.ContactMatcher
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.security.Draft
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.DraftManager
import com.jumergeconflict.omnipay.security.DraftResult
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.security.PayResult
import com.jumergeconflict.omnipay.security.Recipient
import com.jumergeconflict.omnipay.ui.components.Avatar
import com.jumergeconflict.omnipay.ui.components.ConfirmCard
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.DoneText
import com.jumergeconflict.omnipay.ui.components.AskFirst
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.ListGroup
import com.jumergeconflict.omnipay.ui.components.ListRow
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PickChip
import com.jumergeconflict.omnipay.ui.components.PlainButton
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.components.SuccessCard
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
import java.time.LocalDate
import java.time.YearMonth

// ---- All services ----

private class Service(val screen: Screen, val icon: androidx.compose.ui.graphics.vector.ImageVector, val bn: String, val en: String)

/** Every feature in one list, grouped, so nothing is hidden in a grid of icons. Each one can also be asked for by voice. */
@Composable
fun ServicesScreen(c: AppContainer, open: (Screen) -> Unit, onBack: () -> Unit) {
    val lang = LocalLang.current
    val groups = listOf(
        tr("টাকা পাঠানো আর চাওয়া", "Send and ask") to listOf(
            Service(Screen.SEND_MONEY, Icons.AutoMirrored.Rounded.Send, "যে কোনো নম্বরে", "To any number"),
            Service(Screen.GROUP_SEND, Icons.Rounded.Groups, "একসাথে ৭ জন পর্যন্ত", "Up to 7 people at once"),
            Service(Screen.REQUEST_MONEY, Icons.Rounded.RequestQuote, "কারো কাছে টাকা চান", "Ask someone for money"),
            Service(Screen.SCHEDULES, Icons.Rounded.EventRepeat, "প্রতি মাসে বা সপ্তাহে", "Every month or week"),
        ),
        tr("পেমেন্ট", "Pay") to listOf(
            Service(Screen.SCAN_QR, Icons.Rounded.QrCodeScanner, "দোকানে QR দিয়ে", "At a shop, by QR"),
            Service(Screen.BILL_PAYMENT, Icons.AutoMirrored.Rounded.ReceiptLong, "বিদ্যুৎ, গ্যাস, পানি, স্কুল, বিমা আরও", "Power, gas, water, school, insurance and more"),
            Service(Screen.MOBILE_RECHARGE, Icons.Rounded.PhoneAndroid, "যে কোনো নম্বরে", "Any number"),
            Service(Screen.MY_QR, Icons.Rounded.QrCode2, "টাকা নিতে আপনার QR", "Your QR, to be paid"),
        ),
        tr("ব্যাংক আর নগদ", "Bank and cash") to listOf(
            Service(Screen.ADD_MONEY, Icons.Rounded.AccountBalance, "ব্যাংক হিসাব বা কার্ড থেকে", "From your bank account or card"),
            Service(Screen.BANK_TRANSFER, Icons.Rounded.Output, "আপনার ব্যাংক হিসাবে", "To your bank account"),
            Service(Screen.CASH_OUT, Icons.Rounded.Payments, "এজেন্টের কাছ থেকে নগদ", "Cash from an agent"),
            Service(Screen.CASH_IN, Icons.Rounded.Input, "এজেন্টকে নগদ দিয়ে", "Hand cash to an agent"),
            Service(Screen.AGENTS, Icons.Rounded.LocationOn, "কাছের দোকান, খোলা কি না", "Nearby shops, and if they're open"),
            Service(Screen.REMITTANCE, Icons.Rounded.Public, "বিদেশ থেকে, ২.৫% প্রণোদনাসহ", "From abroad, with a 2.5% incentive"),
        ),
        tr("ক্রেডিট আর সঞ্চয়", "Credit and savings") to listOf(
            Service(Screen.CREDIT, Icons.Rounded.CreditScore, "স্কোর আর কেন", "Your score, and why"),
            Service(Screen.LOAN, Icons.Rounded.Handshake, "স্কোর অনুযায়ী, আগে শোধে কম সুদ", "By your score; less interest if repaid early"),
            Service(Screen.SAVINGS, Icons.Rounded.Savings, "ডিপিএস আর এফডিআর", "DPS and FDR"),
        ),
        tr("কেনাকাটা আর দান", "Shop and give") to listOf(
            Service(Screen.STORE, Icons.Rounded.ShoppingBag, "টিকিট, গেম, ভাউচার, প্যাক", "Tickets, games, vouchers, packs"),
            Service(Screen.PURCHASES, Icons.Rounded.ConfirmationNumber, "কেনা জিনিস আর তার কোড", "What you bought, and its codes"),
            Service(Screen.DONATE, Icons.Rounded.VolunteerActivism, "দাতব্য সংস্থায়", "To a charity"),
        ),
        tr("অ্যাকাউন্ট", "Account") to listOf(
            Service(Screen.OFFERS, Icons.Rounded.Redeem, "ক্যাশব্যাক", "Cashback"),
            Service(Screen.LIMITS, Icons.Rounded.Speed, "আজ আর এই মাসে কত বাকি", "What's left today and this month"),
            Service(Screen.STATEMENTS, Icons.Rounded.Description, "মাসের হিসাব PDF-এ", "A month's account as a PDF"),
            Service(Screen.AI_AGENT, Icons.Rounded.SmartToy, "Claude আর অন্য AI অ্যাপ", "Claude and other AI apps"),
        ),
    )
    ScreenSummary(c.ui, tr("সব সেবা। ", "All services. ") + groups.joinToString(" ") { (title, items) -> "$title: " + items.joinToString(", ") { it.screen.title(lang) } + "।" } +
        tr(" যেটা চান তার নাম বলুন।", " Say the name of the one you want."))
    OmniScaffold(Screen.SERVICES.title(lang), onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(24.dp)) {
            groups.forEach { (title, items) ->
                ListGroup(items.map { s ->
                    { shapes -> ListRow(shapes, s.screen.title(lang), supporting = lang.pick(s.bn, s.en), leading = { IconBadge(s.icon) }) { open(s.screen) } }
                }, title = title)
            }
        }
    }
}

// ---- Group send ----

enum class GroupStep { PICK, AMOUNT, CONFIRM, SUCCESS }

data class GroupState(
    val step: GroupStep = GroupStep.PICK,
    val picked: List<Contact> = emptyList(),
    /** Latin digits per phone, or one for everyone when [same]. */
    val amounts: Map<String, String> = emptyMap(),
    val same: Boolean = true,
    val sameAmount: String = "",
    val draft: Draft? = null,
    val success: PayResult.Success? = null,
    val busy: Boolean = false,
    val error: AppError? = null,
)

class GroupSendViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(GroupState())
    val state = _state.asStateFlow()
    private val lang get() = c.settings.current.language

    init {
        viewModelScope.launch {
            c.drafts.completed.collect { (id, result) ->
                if (id == state.value.draft?.id) _state.update { it.copy(step = GroupStep.SUCCESS, success = result, busy = false, error = null) }
            }
        }
    }

    fun toggle(p: Contact) {
        val on = state.value.picked.any { it.phone == p.phone }
        if (!on && state.value.picked.size >= DraftManager.MAX_GROUP) return fail(Errors.GROUP_SIZE)
        _state.update { s -> s.copy(picked = if (on) s.picked.filter { it.phone != p.phone } else s.picked + p, error = null) }
    }

    fun addNumber(raw: String) {
        viewModelScope.launch {
            val phone = PhoneNumber.normalize(raw) ?: return@launch fail(Errors.INVALID_NUMBER)
            if (phone == c.account.get().phone) return@launch fail(Errors.SELF_TRANSFER)
            if (state.value.picked.none { it.phone == phone }) toggle(c.contacts.find(phone).firstOrNull() ?: Contact(phone, phone, phone, phone))
        }
    }

    fun toAmounts() {
        if (state.value.picked.size < 2) return fail(Errors.GROUP_SIZE)
        _state.update { it.copy(step = GroupStep.AMOUNT, error = null) }
    }

    fun setSame(on: Boolean) = _state.update { it.copy(same = on, error = null) }
    fun setAmount(phone: String?, text: String) {
        if (text.isNotEmpty() && !Regex("""\d{1,6}(\.\d{0,2})?""").matches(text)) return
        _state.update { if (phone == null) it.copy(sameAmount = text, error = null) else it.copy(amounts = it.amounts + (phone to text), error = null) }
    }

    fun toConfirm() {
        val s = state.value
        if (s.busy) return
        val people = s.picked.map { p ->
            val amount = BanglaFormat.parseAmount(if (s.same) s.sameAmount else s.amounts[p.phone].orEmpty())?.takeIf { it > 0 } ?: return fail(Errors.INVALID_AMOUNT)
            Recipient(p.nameBn, p.nameEn, p.phone, amount)
        }
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            when (val r = c.drafts.createGroup(people)) {
                is DraftResult.Rejected -> fail(r.error)
                is DraftResult.Ok -> {
                    if (state.value.step != GroupStep.AMOUNT) { c.drafts.cancel(r.draft.id); return@launch _state.update { it.copy(busy = false) } }
                    c.pending.current.value = PendingAction.Pay(r.draft.id)
                    _state.update { it.copy(step = GroupStep.CONFIRM, draft = r.draft, busy = false) }
                    c.say(r.draft.readBack(lang))
                }
            }
        }
    }

    fun confirm() {
        val draft = state.value.draft ?: return
        c.speechOutput.stop()
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val result = c.tools.confirmPayment(draft.id, userSaidYes = true)
            _state.update { it.copy(busy = false) }
            result.error?.let { fail(it) } ?: c.say(result.say.orEmpty())
        }
    }

    /** False when there is no earlier step. */
    fun back(): Boolean {
        val s = state.value
        s.draft?.let { if (s.step == GroupStep.CONFIRM) c.tools.cancelPayment(it.id) }
        val previous = when (s.step) {
            GroupStep.CONFIRM -> GroupStep.AMOUNT
            GroupStep.AMOUNT -> GroupStep.PICK
            else -> return false
        }
        _state.update { it.copy(step = previous, draft = null, error = null) }
        return true
    }

    private fun fail(error: AppError) {
        _state.update { it.copy(error = error, busy = false) }
        c.say(error.text(lang))
    }
}

@Composable
fun GroupSendScreen(c: AppContainer, onBack: () -> Unit, onHome: () -> Unit) {
    val vm = viewModel { GroupSendViewModel(c) }
    val state by vm.state.collectAsStateWithLifecycle()
    val contacts by c.contacts.contacts.collectAsStateWithLifecycle(emptyList())
    val lang = LocalLang.current
    val back = { if (!vm.back()) onBack() }
    BackHandler { back() }
    val access = rememberContactsAccess(c)
    var allowed by remember { mutableStateOf(c.contacts.allowed()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = c.contacts.allowed() }
    LaunchedEffect(allowed) { c.contacts.sync(if (allowed) 60_000 else 0) }
    val names = state.picked.joinToString(", ") { it.name(lang) }
    ScreenSummary(c.ui, when (state.step) {
        GroupStep.PICK -> tr("একসাথে কয়েকজনকে টাকা পাঠান। ২ থেকে ৭ জন বেছে নিন। মুখে বলতেও পারেন, যেমন, \"রহিম, করিম আর সুমিকে ৫০০ টাকা করে পাঠাও\"। ", "Group send. Choose 2 to 7 people. You can also say, for example, \"send 500 taka each to Rahim, Karim and Sumi\". ") +
            if (state.picked.isEmpty()) "" else tr("বেছেছেন: $names।", "Chosen: $names.")
        GroupStep.AMOUNT -> tr("$names। সবাইকে কত টাকা করে দেবেন, লিখুন।", "$names. Enter how much each of them gets.")
        GroupStep.CONFIRM -> state.draft?.readBack(lang).orEmpty()
        GroupStep.SUCCESS -> tr("সফল হয়েছে।", "Done.")
    })
    OmniScaffold(Screen.GROUP_SEND.title(lang), onBack = back) { padding ->
        Column(Modifier.padding(padding)) {
            when (state.step) {
                GroupStep.PICK -> GroupPick(contacts, state, vm, if (allowed) null else access.touch)
                GroupStep.AMOUNT -> Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(16.dp)) {
                    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PickChip(tr("সবাইকে সমান", "Same for everyone"), state.same, { vm.setSame(true) })
                        PickChip(tr("আলাদা আলাদা", "Different amounts"), !state.same, { vm.setSame(false) })
                    }
                    // One keypad, as in every other flow. With different amounts, it fills in whoever is chosen above it.
                    var editing by rememberSaveable { mutableStateOf<String?>(null) }
                    val current = state.picked.firstOrNull { it.phone == editing } ?: state.picked.firstOrNull()
                    if (!state.same) ListGroup(state.picked.map { p ->
                        { shapes ->
                            val on = p.phone == current?.phone
                            ListRow(
                                shapes, BanglaFormat.digits(p.name(lang), lang), Modifier.semantics { role = Role.RadioButton; selected = on },
                                supporting = state.amounts[p.phone]?.takeIf { it.isNotEmpty() }?.let { "৳" + BanglaFormat.digits(it, lang) } ?: tr("এখনও দেননি", "Not set yet"),
                                leading = { Avatar(p.name(lang)) }, trailing = { RadioButton(on, null) },
                                onClickLabel = tr("পরিমাণ লিখুন", "enter the amount"),
                            ) { editing = p.phone }
                        }
                    })
                    val value = if (state.same) state.sameAmount else current?.let { state.amounts[it.phone] }.orEmpty()
                    Text(
                        if (state.same) tr("প্রত্যেককে কত", "Amount each") else current?.let { tr("${BanglaFormat.ke(it.nameBn)} কত", "Amount for ${it.nameEn}") }.orEmpty(),
                        Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center,
                    )
                    Text(
                        "৳" + BanglaFormat.digits(value.ifEmpty { "0" }, lang), Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.displaySmallEmphasized, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center,
                    )
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Keypad(value, { vm.setAmount(if (state.same) null else current?.phone, it.trimStart('0').let { t -> if (t.startsWith(".")) "0$t" else t }) })
                    }
                    ErrorText(state.error?.text(lang))
                    PrimaryButton(tr("পরের ধাপ", "Next"), vm::toConfirm, loading = state.busy)
                }
                GroupStep.CONFIRM -> Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(16.dp)) {
                    state.draft?.let { ConfirmCard(it, enabled = !state.busy, loading = state.busy, onConfirm = vm::confirm, onCancel = { back() }) }
                    ErrorText(state.error?.text(lang))
                }
                GroupStep.SUCCESS -> Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(16.dp)) {
                    state.success?.let { s -> SuccessCard(s.txn, s.newBalance, more = s.more, missed = s.missed.map { it.first.payee(lang) }) }
                    PrimaryButton(tr("হোমে যান", "Go home"), onHome)
                }
            }
        }
    }
}

@Composable
private fun GroupPick(contacts: List<Contact>, state: GroupState, vm: GroupSendViewModel, askForContacts: (() -> Unit)?) {
    val lang = LocalLang.current
    var query by rememberSaveable { mutableStateOf("") }
    val isNumber = query.isNotBlank() && BanglaFormat.toLatin(query).all { it.isDigit() || it in "+- " }
    val shown = (if (query.isBlank() || isNumber) contacts else ContactMatcher.find(query, contacts)).sortedByDescending { it.favourite }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth(), shape = OutlinedTextFieldDefaults.roundedShape, singleLine = true,
            label = { Text(tr("নাম বা মোবাইল নম্বর", "Name or mobile number")) },
        )
        if (isNumber) SecondaryButton(tr("এই নম্বর যোগ করুন", "Add this number"), { vm.addNumber(query); query = "" }, icon = Icons.Rounded.Add)
        askForContacts?.let { PlainButton(tr("ফোনের কন্টাক্ট দেখান", "Show my phone's contacts"), it) }
        ErrorText(state.error?.text(lang))
        PrimaryButton(
            tr("${BanglaFormat.toBangla("${state.picked.size}")} জনকে পাঠান", "Send to ${state.picked.size} people"), vm::toAmounts, enabled = state.picked.size >= 2,
        )
        // Numbers typed in, who aren't among the contacts.
        val extra = state.picked.filter { p -> shown.none { it.phone == p.phone } }
        ListGroup((extra + shown).map { p ->
            { shapes ->
                val on = state.picked.any { it.phone == p.phone }
                ListRow(
                    shapes, BanglaFormat.digits(p.name(lang), lang), Modifier.semantics { role = Role.Checkbox; toggleableState = ToggleableState(on) },
                    supporting = BanglaFormat.digits(p.phone, lang),
                    leading = { Avatar(p.name(lang)) },
                    trailing = { Checkbox(on, null) },
                    onClickLabel = if (on) tr("বাদ দিন", "remove") else tr("বেছে নিন", "choose"),
                ) { vm.toggle(p) }
            }
        })
    }
}

// ---- Repeating payments ----

/** Sets one up: whom, how much, then how often. */
class ScheduleFormViewModel(private val c: AppContainer) : ViewModel(), PickFlow {
    private val _state = MutableStateFlow(PayFlowState(PayStep.RECIPIENT))
    override val state = _state.asStateFlow()
    val monthly = MutableStateFlow(true)
    val day = MutableStateFlow(LocalDate.now(BanglaFormat.DHAKA).dayOfMonth.coerceAtMost(28))
    private val lang get() = c.settings.current.language

    override fun pick(contact: Contact) = _state.update { it.copy(step = PayStep.AMOUNT, recipient = contact, error = null) }
    override fun pickNumber(raw: String) {
        viewModelScope.launch {
            val phone = PhoneNumber.normalize(raw) ?: return@launch fail(Errors.INVALID_NUMBER)
            if (phone == c.account.get().phone) return@launch fail(Errors.SELF_TRANSFER)
            pick(c.contacts.find(phone).firstOrNull() ?: Contact(phone, phone, phone, phone))
        }
    }
    override fun setAmount(text: String) {
        if (text.isEmpty() || Regex("""\d{1,6}(\.\d{0,2})?""").matches(text)) _state.update { it.copy(amount = text.trimStart('0'), error = null) }
    }
    override fun toConfirm() {
        val amount = BanglaFormat.parseAmount(state.value.amount)?.takeIf { it > 0 } ?: return fail(Errors.INVALID_AMOUNT)
        if (amount > DraftManager.MAX_TXN) return fail(Errors.LIMIT_EXCEEDED)
        _state.update { it.copy(step = PayStep.CONFIRM, error = null) }
    }

    fun setMonthly(on: Boolean) { monthly.value = on; day.value = if (on) LocalDate.now(BanglaFormat.DHAKA).dayOfMonth.coerceAtMost(28) else LocalDate.now(BanglaFormat.DHAKA).dayOfWeek.value - 1 }

    fun action(): PendingAction.CreateSchedule? {
        val s = state.value
        val r = s.recipient ?: return null
        return PendingAction.CreateSchedule(r.phone, r.nameBn, r.nameEn, BanglaFormat.parseAmount(s.amount) ?: return null, null, monthly.value, day.value)
    }

    fun create(onDone: () -> Unit) {
        val a = action() ?: return
        if (state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val r = c.tools.everyday.answerSchedule(a, true)
            _state.update { it.copy(busy = false, error = r.error) }
            c.say(r.say.orEmpty())
            if (r.error == null) onDone()
        }
    }

    fun back(): Boolean {
        val previous = when (state.value.step) {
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
}

private sealed interface ScheduleMode {
    data object List : ScheduleMode
    data object New : ScheduleMode
    data class Pay(val schedule: Schedule) : ScheduleMode
}

@Composable
fun SchedulesScreen(c: AppContainer, onBack: () -> Unit, onHome: () -> Unit) {
    var mode by remember { mutableStateOf<ScheduleMode>(ScheduleMode.List) }
    LaunchedEffect(Unit) { c.account.refresh(0) }
    when (val m = mode) {
        ScheduleMode.List -> { BackHandler { onBack() }; ScheduleHome(c, { mode = ScheduleMode.New }, { mode = ScheduleMode.Pay(it) }, onBack) }
        ScheduleMode.New -> NewSchedule(c) { mode = ScheduleMode.List }
        is ScheduleMode.Pay -> {
            val vm = viewModel(key = m.schedule.id + m.schedule.nextDue) { PaymentFlowViewModel(c, DraftKind.SEND, schedule = m.schedule) }
            val state by vm.state.collectAsStateWithLifecycle()
            val back = { vm.back(); mode = ScheduleMode.List }
            BackHandler { back() }
            ScreenSummary(c.ui, flowSummary(state, ""))
            OmniScaffold(tr("নিয়মিত পেমেন্ট দিন", "Pay a repeating payment"), onBack = back) { padding ->
                Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
                    when (state.step) {
                        PayStep.CONFIRM -> ConfirmStep(state, vm) { back() }
                        PayStep.SUCCESS -> SuccessStep(state, c, onHome)
                        else -> Column(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp)) {
                            if (state.busy) Text(tr("নিরাপত্তা যাচাই হচ্ছে…", "Checking it's safe…"), style = MaterialTheme.typography.bodyLarge)
                            ErrorText(state.error?.text(LocalLang.current))
                            if (state.error != null) SecondaryButton(tr("ফিরে যান", "Go back"), { back() })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleHome(c: AppContainer, onNew: () -> Unit, onPay: (Schedule) -> Unit, onBack: () -> Unit) {
    val extras by c.everyday.extras.collectAsStateWithLifecycle()
    val all = extras.schedules
    val scope = rememberCoroutineScope()
    val lang = LocalLang.current
    var done by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var stopping by remember { mutableStateOf<Schedule?>(null) }
    /** Shows and says what happened, which is not always what was asked. */
    fun after(e: AppError?, ok: String) { error = e?.text(lang); done = ok.takeIf { e == null }; c.say(e?.text(lang) ?: ok) }
    ScreenSummary(c.ui, tr("নিয়মিত পেমেন্ট। ", "Repeating payments. ") + all.joinToString(" ") { c.tools.everyday.describe(it) } +
        tr(" টাকা নিজে থেকে যায় না: দিন এলে OmniPay জিজ্ঞেস করে, আপনি হ্যাঁ বলে ভেরিফাই করলে যায়।", " Nothing pays by itself: when one is due, OmniPay asks, and it goes when you say yes and verify."))
    OmniScaffold(Screen.SCHEDULES.title(LocalLang.current), onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(16.dp)) {
            PrimaryButton(tr("নতুন নিয়মিত পেমেন্ট", "New repeating payment"), onNew, icon = Icons.Rounded.Add)
            ErrorText(error)
            DoneText(done)
            Explainer(tr("ভাড়া, বাবা-মায়ের হাতখরচ বা কিস্তির মতো পেমেন্ট। দিন এলে OmniPay মনে করিয়ে দেবে আর জিজ্ঞেস করবে; টাকা নিজে থেকে যাবে না।",
                "For rent, a parent's allowance or an instalment. When the day comes OmniPay reminds you and asks; nothing pays by itself."))
            all.filter { it.due }.forEach { s ->
                OmniCard(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.tertiaryContainer) {
                    Text(c.tools.everyday.describe(s), style = MaterialTheme.typography.titleMedium)
                    YesNo(tr("এখন দিন", "Pay now"), { onPay(s) }, tr("এবার বাদ", "Skip this one"), {
                        scope.launch { after(c.everyday.skip(s.id), lang.pick("${BanglaFormat.ke(s.nameBn)} এবারের পেমেন্টটা বাদ দিয়েছি।", "Skipped this one to ${s.nameEn}.")) }
                    }, Modifier.padding(top = 12.dp))
                }
            }
            if (all.isNotEmpty()) ScheduleList(all, tr("সব নিয়মিত পেমেন্ট", "All repeating payments")) { s ->
                PlainButton(tr("বন্ধ", "Stop"), { stopping = s })
            }
        }
    }
    // Stopping can't be undone: it would have to be set up again.
    stopping?.let { s ->
        AskFirst(
            tr("নিয়মিত পেমেন্ট বন্ধ করবেন?", "Stop this repeating payment?"), c.tools.everyday.describe(s) + " " + tr("আবার চাইলে নতুন করে রাখতে হবে।", "To have it again, you'd set it up anew."),
            tr("বন্ধ করুন", "Stop it"), { scope.launch { after(c.everyday.stop(s.id), lang.pick("${BanglaFormat.ke(s.nameBn)} নিয়মিত পেমেন্ট বন্ধ করেছি।", "Stopped the repeating payment to ${s.nameEn}.")) } }, { stopping = null },
        )
    }
}

@Composable
private fun NewSchedule(c: AppContainer, onDone: () -> Unit) {
    val vm = viewModel { ScheduleFormViewModel(c) }
    val state by vm.state.collectAsStateWithLifecycle()
    val monthly by vm.monthly.collectAsStateWithLifecycle()
    val day by vm.day.collectAsStateWithLifecycle()
    val contacts by c.contacts.contacts.collectAsStateWithLifecycle(emptyList())
    val lang = LocalLang.current
    val back = { if (!vm.back()) onDone() }
    BackHandler { back() }
    val access = rememberContactsAccess(c)
    ScreenSummary(c.ui, when (state.step) {
        PayStep.RECIPIENT -> tr("কাকে নিয়মিত টাকা দেবেন, বেছে নিন।", "Choose whom to pay regularly.")
        PayStep.AMOUNT -> tr("প্রতিবার কত টাকা, লিখুন।", "Enter how much each time.")
        else -> vm.action()?.let { c.tools.everyday.scheduleQuestion(it) }.orEmpty()
    })
    OmniScaffold(tr("নতুন নিয়মিত পেমেন্ট", "New repeating payment"), onBack = back) { padding ->
        Column(Modifier.padding(padding)) {
            when (state.step) {
                PayStep.RECIPIENT -> RecipientStep(contacts, state, vm, if (c.contacts.allowed()) null else access.touch, toNumber = tr("এই নম্বর", "This number"))
                PayStep.AMOUNT -> Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) { AmountStep(state, vm, null, c.ui) }
                else -> Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(16.dp)) {
                    Text(tr("কত দিন পর পর", "How often"), style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.primary)
                    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PickChip(tr("প্রতি মাসে", "Every month"), monthly, { vm.setMonthly(true) })
                        PickChip(tr("প্রতি সপ্তাহে", "Every week"), !monthly, { vm.setMonthly(false) })
                    }
                    Text(if (monthly) tr("মাসের কোন তারিখে", "Which day of the month") else tr("কোন দিন", "Which day"), style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.primary)
                    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (monthly) (1..28).forEach { d -> PickChip(BanglaFormat.digits("$d", lang), day == d, { vm.day.value = d }) }
                        else Schedule.WEEKDAYS.forEachIndexed { i, (bn, en) -> PickChip(lang.pick(bn, en), day == i, { vm.day.value = i }) }
                    }
                    vm.action()?.let { Text(c.tools.everyday.scheduleQuestion(it), style = MaterialTheme.typography.bodyLarge) }
                    ErrorText(state.error?.text(lang))
                    YesNo(tr("রাখুন", "Set up"), { vm.create(onDone) }, tr("বাতিল", "Cancel"), onDone, loading = state.busy)
                }
            }
        }
    }
}

// ---- Limits, offers and statements ----

@Composable
fun LimitsScreen(c: AppContainer, onBack: () -> Unit) {
    val extras by c.everyday.extras.collectAsStateWithLifecycle()
    val lang = LocalLang.current
    LaunchedEffect(Unit) { c.account.refresh(0) }
    ScreenSummary(c.ui, tr("লিমিট। ", "Limits. ") + extras.limits.joinToString(" ") { l ->
        lang.pick("${l.nameBn}: আজ আর ${BanglaFormat.money(l.dayLeft, lang)}, এই মাসে আর ${BanglaFormat.money(l.monthLeft, lang)}।", "${l.nameEn}: ${BanglaFormat.money(l.dayLeft, lang)} left today, ${BanglaFormat.money(l.monthLeft, lang)} this month.")
    })
    OmniScaffold(Screen.LIMITS.title(lang), onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(16.dp)) {
            Explainer(tr("প্রতিদিন আর প্রতি মাসে কত টাকা পাঠানো, পেমেন্ট বা রিচার্জ করা যায়। দিন আর মাস বাংলাদেশের সময়ে।", "How much you can send, pay and recharge each day and month, in Bangladesh time."))
            LimitList(extras.limits)
        }
    }
}

@Composable
fun OffersScreen(c: AppContainer, onBack: () -> Unit) {
    val extras by c.everyday.extras.collectAsStateWithLifecycle()
    val lang = LocalLang.current
    LaunchedEffect(Unit) { c.account.refresh(0) }
    ScreenSummary(c.ui, tr("অফার। ", "Offers. ") + extras.offers.joinToString(" ") { it.text(lang) } + tr(" ক্যাশব্যাক নিজে থেকেই আসে, কিছু করতে হয় না।", " Cashback comes by itself; there's nothing to do."))
    OmniScaffold(Screen.OFFERS.title(lang), onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(16.dp)) {
            Explainer(tr("ক্যাশব্যাক পেমেন্টের সাথে সাথেই ব্যালান্সে আসে। কোনো কোড লাগে না। টাকাটা ডেমো, আসল নয়।", "Cashback reaches your balance right after the payment. No code needed. It's demo money, not real."))
            OfferList(extras.offers)
        }
    }
}

/** Picks a month; the PDF is made and offered to save or share (see StatementPdf). */
@Composable
fun StatementsScreen(c: AppContainer, onBack: () -> Unit) {
    val lang = LocalLang.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<YearMonth?>(null) }
    var said by remember { mutableStateOf<String?>(null) }
    val months = remember { (0..11).map { YearMonth.now(BanglaFormat.DHAKA).minusMonths(it.toLong()) } }
    ScreenSummary(c.ui, tr("স্টেটমেন্ট। একটা মাস বেছে নিন, PDF বানিয়ে শেয়ার করার জায়গা খুলবে। মুখে বলতে পারেন, যেমন, \"গত মাসের স্টেটমেন্ট দাও\"।", "Statements. Choose a month to get a PDF to save or share. You can also say, for example, \"give me last month's statement\"."))
    OmniScaffold(Screen.STATEMENTS.title(lang), onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(16.dp)) {
            said?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            ListGroup(months.map { m ->
                { shapes ->
                    val name = BanglaFormat.date(m.atDay(1), lang).substringAfter(" ")
                    ListRow(shapes, name, supporting = if (busy == m) tr("বানানো হচ্ছে…", "Making it…") else tr("PDF", "PDF"), leading = { IconBadge(Icons.Rounded.Description) }) {
                        if (busy != null) return@ListRow
                        busy = m
                        scope.launch { val r = c.tools.everyday.statement(m.toString()); said = r.say; c.say(r.say.orEmpty()); busy = null }
                    }
                }
            }, title = tr("মাস", "Month"))
        }
    }
}

/** For a word or two outside a composable, in the language of the moment. */
private fun tr(bn: String, en: String, c: AppContainer) = c.settings.current.language.pick(bn, en)
