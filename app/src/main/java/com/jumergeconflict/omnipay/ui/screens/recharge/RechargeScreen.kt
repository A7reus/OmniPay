package com.jumergeconflict.omnipay.ui.screens.recharge

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import com.jumergeconflict.omnipay.ui.components.Keypad
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.selection.selectableGroup
import com.jumergeconflict.omnipay.ui.components.PickChip
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PlainButton
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.screens.send.ConfirmStep
import com.jumergeconflict.omnipay.ui.screens.send.PayFlowState
import com.jumergeconflict.omnipay.ui.screens.send.PayStep
import com.jumergeconflict.omnipay.ui.screens.send.PaymentFlowViewModel
import com.jumergeconflict.omnipay.ui.screens.send.SuccessStep
import com.jumergeconflict.omnipay.ui.screens.send.flowSummary
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.PhoneOperator

@Composable
fun RechargeScreen(c: AppContainer, onBack: () -> Unit, onDone: () -> Unit) {
    val vm = viewModel { PaymentFlowViewModel(c, DraftKind.RECHARGE) }
    val state by vm.state.collectAsStateWithLifecycle()
    val account by c.account.account.collectAsStateWithLifecycle(null)
    val back = { if (!vm.back()) onBack() }
    BackHandler { back() }
    ScreenSummary(c.ui, flowSummary(state, tr("মোবাইল রিচার্জ স্ক্রিন। নম্বর আর টাকার পরিমাণ দিন।", "Mobile recharge. Enter a number and an amount.")))

    OmniScaffold(Screen.MOBILE_RECHARGE.title(LocalLang.current), onBack = back) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
            when (state.step) {
                PayStep.CONFIRM -> ConfirmStep(state, vm) { back() }
                PayStep.SUCCESS -> SuccessStep(state, c, onDone)
                else -> RechargeForm(state, vm, account?.phone.orEmpty())
            }
        }
    }
}

@Composable
private fun RechargeForm(state: PayFlowState, vm: PaymentFlowViewModel, myNumber: String) {
    val lang = LocalLang.current
    var number by rememberSaveable { mutableStateOf("") }
    var picked by rememberSaveable { mutableStateOf<PhoneOperator?>(null) }
    var amount by rememberSaveable { mutableStateOf("") }
    val operator = picked ?: PhoneOperator.detect(number)

    Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
        OutlinedTextField(
            number, { number = it.take(17); picked = null }, Modifier.fillMaxWidth(), shape = OutlinedTextFieldDefaults.roundedShape, singleLine = true,
            label = { Text(tr("মোবাইল নম্বর", "Mobile number")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        )
        PlainButton(tr("আমার নম্বর ব্যবহার করুন", "Use my number"), { number = myNumber; picked = null })

        Text(tr("অপারেটর", "Operator"), style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.primary)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PhoneOperator.entries.forEach { PickChip(lang.pick(it.bn, it.en), operator == it, { picked = it }) }
        }

        Text(tr("টাকার পরিমাণ", "Amount"), style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.primary)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(20L, 50L, 100L, 200L, 500L).forEach { v ->
                PickChip(BanglaFormat.money(v * 100, lang), BanglaFormat.parseAmount(amount) == v * 100, { amount = "$v" })
            }
        }
        // Any other amount on the same keys as every other flow, not the phone's keyboard.
        Text(tr("অন্য পরিমাণ (২০–১,০০০)", "Other amount (20–1,000)"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "৳" + BanglaFormat.digits(amount.ifEmpty { "0" }, lang), Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.displaySmallEmphasized, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center,
        )
        Keypad(amount, { if (it.isEmpty() || Regex("""\d{1,4}""").matches(it)) amount = it.trimStart('0') }, point = false)
        ErrorText(state.error?.text(lang))
        PrimaryButton(tr("পরের ধাপ", "Next"), { vm.recharge(number, operator, amount) }, enabled = number.isNotBlank() && amount.isNotBlank(), loading = state.busy)
    }
}
