package com.jumergeconflict.omnipay.ui.screens.bills

import androidx.compose.foundation.selection.selectableGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.data.Account
import com.jumergeconflict.omnipay.data.Biller
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.LabelValue
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PickChip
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

/** Electricity, gas, water and internet bills. The companies are samples; the bill is found by the server and paid once. */
@Composable
fun BillScreen(c: AppContainer, onBack: () -> Unit, onDone: () -> Unit) {
    val vm = viewModel { PaymentFlowViewModel(c, DraftKind.BILL) }
    val state by vm.state.collectAsStateWithLifecycle()
    val account by c.account.account.collectAsStateWithLifecycle(null)
    val back = { if (!vm.back()) onBack() }
    BackHandler { back() }
    val lang = LocalLang.current
    val bill = state.bill
    ScreenSummary(
        c.ui, flowSummary(
            state,
            if (bill != null) tr(
                "${bill.biller.bn}, ${bill.customerBn}, ${bill.monthBn} মাসের বিল ${BanglaFormat.money(bill.amount, lang)}। দিতে \"বিল দিন\" চাপুন।",
                "${bill.biller.en}, ${bill.customerEn}, the ${bill.monthEn} bill is ${BanglaFormat.money(bill.amount, lang)}. Tap Pay bill to pay it.",
            ) else tr(
                "বিল দেওয়ার স্ক্রিন। কোম্পানি বেছে নম্বর দিন। মুখে বলতেও পারেন, যেমন, \"বিদ্যুৎ বিল দাও\"। কোম্পানিগুলো নমুনা।",
                "Pay bill. Choose a company and enter the number. You can also say, for example, \"pay my electricity bill\". The companies are samples.",
            ),
        ),
    )

    OmniScaffold(Screen.BILL_PAYMENT.title(lang), onBack = back) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
            when (state.step) {
                PayStep.CONFIRM -> ConfirmStep(state, vm) { back() }
                PayStep.SUCCESS -> SuccessStep(state, c, onDone)
                else -> BillForm(state, vm, account)
            }
        }
    }
}

@Composable
private fun BillForm(state: PayFlowState, vm: PaymentFlowViewModel, me: Account?) {
    val lang = LocalLang.current
    var biller by rememberSaveable { mutableStateOf(Biller.ELECTRICITY) }
    var number by rememberSaveable(biller, me?.billAccounts) { mutableStateOf(me?.billAccount(biller).orEmpty()) }
    val bill = state.bill

    Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
        Text(tr("কোম্পানি", "Company"), style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.primary)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Biller.entries.forEach { b ->
                PickChip("${lang.pick(b.kindBn, b.kindEn)}: ${b.name(lang)}", biller == b, { biller = b; vm.forgetBill() })
            }
        }
        OutlinedTextField(
            number, { number = it.take(16); vm.forgetBill() }, Modifier.fillMaxWidth(), shape = OutlinedTextFieldDefaults.roundedShape, singleLine = true,
            label = { Text(biller.number(lang)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        ErrorText(state.error?.text(lang))
        if (bill == null) {
            PrimaryButton(tr("বিল দেখুন", "Find the bill"), { vm.lookUp(biller, BanglaFormat.toLatin(number).trim()) }, enabled = number.isNotBlank(), loading = state.busy)
        } else {
            OmniCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr("${bill.monthBn} মাসের বিল", "${bill.monthEn} bill"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(BanglaFormat.money(bill.amount, lang), style = MaterialTheme.typography.displaySmallEmphasized, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(8.dp))
                LabelValue(tr("কোম্পানি", "Company"), bill.biller.name(lang))
                LabelValue(bill.biller.number(lang), BanglaFormat.digits(bill.account, lang))
                LabelValue(tr("গ্রাহক", "Customer"), lang.pick(bill.customerBn, bill.customerEn))
            }
            PrimaryButton(tr("বিল দিন", "Pay bill"), vm::payBill, loading = state.busy)
        }
        Text(
            tr("এই কোম্পানিগুলো নমুনা, আসল নয়। বিল একবারই দেওয়া যায়।", "These companies are samples, not real ones. Each bill can be paid once."),
            Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
    }
}
