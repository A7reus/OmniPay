package com.jumergeconflict.omnipay.ui.screens.send

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.repo.ContactMatcher
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.ui.components.Avatar
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.ListRow
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat

@Composable
fun SendMoneyScreen(c: AppContainer, onBack: () -> Unit, onDone: () -> Unit) {
    val vm = viewModel { PaymentFlowViewModel(c, DraftKind.SEND) }
    val state by vm.state.collectAsStateWithLifecycle()
    val account by c.account.account.collectAsStateWithLifecycle(null)
    val contacts by c.contacts.contacts.collectAsStateWithLifecycle(emptyList())
    val lang = LocalLang.current
    val back = { if (!vm.back()) onBack() }
    BackHandler { back() }

    ScreenSummary(c.ui, flowSummary(state, tr("টাকা পাঠানোর স্ক্রিন। কাকে পাঠাবেন, নাম বা নম্বর দিন।", "Send money. Choose a contact or enter a number.")))
    OmniScaffold(Screen.SEND_MONEY.title(lang), onBack = back) { padding ->
        Column(Modifier.padding(padding)) {
            when (state.step) {
                PayStep.RECIPIENT -> RecipientStep(contacts, state, vm)
                PayStep.AMOUNT -> Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) { AmountStep(state, vm, account?.balance, c.ui) }
                PayStep.CONFIRM -> Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) { ConfirmStep(state, vm) { back() } }
                PayStep.SUCCESS -> Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) { SuccessStep(state, c.ui, onDone) }
            }
        }
    }
}

@Composable
fun flowSummary(state: PayFlowState, first: String): String {
    val lang = LocalLang.current
    return when (state.step) {
        PayStep.RECIPIENT -> first
        PayStep.AMOUNT -> tr("${BanglaFormat.ke(state.recipient?.nameBn.orEmpty())} কত টাকা দেবেন, লিখুন।", "Enter how much to give ${state.recipient?.nameEn.orEmpty()}.")
        PayStep.CONFIRM -> state.draft?.readBack(lang).orEmpty()
        PayStep.SUCCESS -> state.success?.let { tr("সফল হয়েছে। নতুন ব্যালান্স ${BanglaFormat.money(it.newBalance, lang)}।", "Success. Your new balance is ${BanglaFormat.money(it.newBalance, lang)}.") }.orEmpty()
    }
}

@Composable
private fun RecipientStep(contacts: List<Contact>, state: PayFlowState, vm: PaymentFlowViewModel) {
    val lang = LocalLang.current
    var query by rememberSaveable { mutableStateOf("") }
    val isNumber = query.isNotBlank() && BanglaFormat.toLatin(query).all { it.isDigit() || it in "+- " }
    val shown = when {
        query.isBlank() -> contacts
        isNumber -> contacts.filter { BanglaFormat.toLatin(query).filter(Char::isDigit) in it.phone }
        else -> ContactMatcher.find(query, contacts)
    }
    Column {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), shape = OutlinedTextFieldDefaults.roundedShape, singleLine = true, leadingIcon = { Icon(Icons.Rounded.Search, null) },
            label = { Text(tr("নাম বা মোবাইল নম্বর", "Name or mobile number")) },
        )
        Column(Modifier.padding(horizontal = 16.dp)) {
            ErrorText(state.error?.text(lang))
            if (isNumber && shown.size != 1) PrimaryButton(tr("এই নম্বরে পাঠান", "Send to this number"), { vm.pickNumber(query) }, Modifier.padding(top = 12.dp))
        }
        LazyColumn(contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 112.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            itemsIndexed(shown, key = { _, it -> it.id }) { i, contact ->
                ListRow(ListItemDefaults.segmentedShapes(i, shown.size), contact.name(lang), supporting = BanglaFormat.digits(contact.phone, lang), leading = { Avatar(contact.name(lang)) }) { vm.pick(contact) }
            }
        }
    }
}
