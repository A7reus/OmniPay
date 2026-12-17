package com.jumergeconflict.omnipay.ui.screens.send

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.agent.PendingAction
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.security.Draft
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.DraftManager
import com.jumergeconflict.omnipay.security.DraftResult
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.security.PayResult
import com.jumergeconflict.omnipay.ui.components.ConfirmCard
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.SuccessCard
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.PhoneNumber
import com.jumergeconflict.omnipay.util.PhoneOperator
import com.jumergeconflict.omnipay.util.QrPayload
import kotlinx.coroutines.flow.MutableStateFlow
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
)

/** The manual send, recharge and QR flows. Same DraftManager, same rules as the voice flow. */
class PaymentFlowViewModel(private val c: AppContainer, private val kind: DraftKind, qr: QrPayload? = null) : ViewModel() {
    private val _state = MutableStateFlow(PayFlowState(if (qr == null) PayStep.RECIPIENT else PayStep.AMOUNT))
    val state = _state.asStateFlow()
    private val lang get() = c.settings.current.language

    init {
        viewModelScope.launch {
            // The user may say "হ্যাঁ" to the assistant instead of tapping Confirm.
            c.drafts.completed.collect { (id, result) ->
                if (id == state.value.draft?.id) _state.update { it.copy(step = PayStep.SUCCESS, success = result, busy = false, error = null) }
            }
        }
        if (qr != null) viewModelScope.launch {
            val known = c.contacts.find(qr.to).firstOrNull()
            val recipient = known ?: Contact(qr.to, qr.name, qr.name, qr.to)
            _state.update { it.copy(recipient = recipient) }
            if (qr.to == c.account.get().phone) return@launch fail(Errors.SELF_TRANSFER)
            if (qr.amount != null) prepare(qr.amount)
            else c.say(lang.pick("${BanglaFormat.ke(recipient.nameBn)} কত টাকা দেবেন?", "How much do you want to pay ${recipient.nameEn}?"))
        }
    }

    fun pick(contact: Contact) = _state.update { it.copy(step = PayStep.AMOUNT, recipient = contact, error = null) }

    fun pickNumber(raw: String) {
        viewModelScope.launch {
            val phone = PhoneNumber.normalize(raw) ?: return@launch fail(Errors.INVALID_NUMBER)
            if (phone == c.account.get().phone) return@launch fail(Errors.SELF_TRANSFER)
            pick(c.contacts.find(phone).firstOrNull() ?: Contact(phone, phone, phone, phone))
        }
    }

    fun setAmount(text: String) {
        if (text.isEmpty() || Regex("""\d{1,6}(\.\d{0,2})?""").matches(text)) _state.update { it.copy(amount = text.trimStart('0').let { t -> if (t.startsWith(".")) "0$t" else t }, error = null) }
    }

    fun toConfirm() {
        val amount = BanglaFormat.parseAmount(state.value.amount) ?: return fail(Errors.INVALID_AMOUNT)
        viewModelScope.launch { prepare(amount) }
    }

    fun recharge(rawNumber: String, operator: PhoneOperator?, amountText: String) {
        val phone = PhoneNumber.normalize(rawNumber) ?: return fail(Errors.INVALID_NUMBER)
        val amount = BanglaFormat.parseAmount(amountText) ?: return fail(Errors.INVALID_AMOUNT)
        viewModelScope.launch {
            _state.update { it.copy(recipient = c.contacts.find(phone).firstOrNull() ?: Contact(phone, phone, phone, phone)) }
            prepare(amount, operator ?: PhoneOperator.detect(phone))
        }
    }

    private suspend fun prepare(amount: Long, operator: PhoneOperator? = null) {
        val r = state.value.recipient ?: return
        if (state.value.busy) return
        val step = state.value.step
        _state.update { it.copy(busy = true, error = null) } // the fraud check needs the network
        when (val result = c.drafts.create(kind, r.nameBn, r.nameEn, r.phone, amount, operator = operator)) {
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
            s.step == PayStep.CONFIRM && kind == DraftKind.RECHARGE -> PayStep.RECIPIENT
            s.step == PayStep.CONFIRM && kind == DraftKind.SEND -> PayStep.AMOUNT
            s.step == PayStep.AMOUNT && kind == DraftKind.SEND -> PayStep.RECIPIENT
            else -> return false
        }
        _state.update { it.copy(step = previous, draft = null, error = null) }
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
    Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp)) {
        Text(tr("সব ঠিক আছে তো?", "Does this look right?"), style = MaterialTheme.typography.headlineSmall)
        ConfirmCard(draft, enabled = !state.busy, loading = state.busy, onConfirm = vm::confirm, onCancel = onBack)
        ErrorText(state.error?.text(LocalLang.current))
        Text(
            tr("কনফার্ম করার পর ফিঙ্গারপ্রিন্ট বা ফেস ভেরিফাই করতে হবে।", "You'll verify with your fingerprint or face after confirming."),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun SuccessStep(state: PayFlowState, onDone: () -> Unit) {
    val success = state.success ?: return
    Column(Modifier.padding(20.dp), Arrangement.spacedBy(20.dp)) {
        SuccessCard(success.txn, success.newBalance)
        PrimaryButton(tr("হোমে যান", "Go home"), onDone)
    }
}

@Composable
fun AmountStep(state: PayFlowState, vm: PaymentFlowViewModel, balance: Long?) {
    val lang = LocalLang.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        state.recipient?.let {
            Text(BanglaFormat.digits(it.name(lang), lang), style = MaterialTheme.typography.titleLarge)
            if (it.name(lang) != it.phone) Text(BanglaFormat.digits(it.phone, lang), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val shown = state.amount.ifEmpty { "0" }.let { a ->
            BanglaFormat.digits(BanglaFormat.group(a.substringBefore(".").toLong()) + (if ("." in a) "." + a.substringAfter(".") else ""), lang)
        }
        Text("৳$shown", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
        balance?.let { Text(tr("ব্যালান্স ${BanglaFormat.money(it, lang)}", "Balance ${BanglaFormat.money(it, lang)}"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        ErrorText(state.error?.text(lang))
        Keypad(state.amount, vm::setAmount)
        PrimaryButton(tr("পরের ধাপ", "Next"), vm::toConfirm, enabled = state.amount.isNotEmpty(), loading = state.busy)
        Text(tr("একবারে সর্বোচ্চ ${BanglaFormat.money(DraftManager.MAX_TXN, lang)}", "At most ${BanglaFormat.money(DraftManager.MAX_TXN, lang)} at a time"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Keypad(value: String, onChange: (String) -> Unit) {
    val lang = LocalLang.current
    val delete = tr("মুছুন", "Delete")
    val point = tr("দশমিক", "Decimal point")
    Column(Modifier.widthIn(max = 360.dp), Arrangement.spacedBy(8.dp)) {
        listOf("123", "456", "789", ".0<").forEach { row ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                row.forEach { key ->
                    val label = when (key) { '<' -> delete; '.' -> point; else -> BanglaFormat.digits("$key", lang) }
                    Surface(
                        onClick = { onChange(if (key == '<') value.dropLast(1) else value + key) },
                        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                    ) {
                        Column(Modifier.clearAndSetSemantics { contentDescription = label }, Arrangement.Center, Alignment.CenterHorizontally) {
                            if (key == '<') Icon(Icons.AutoMirrored.Rounded.Backspace, null) else Text(if (key == '.') "." else label, style = MaterialTheme.typography.headlineSmall)
                        }
                    }
                }
            }
        }
    }
}
