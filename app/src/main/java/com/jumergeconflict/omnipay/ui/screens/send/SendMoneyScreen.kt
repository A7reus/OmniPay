package com.jumergeconflict.omnipay.ui.screens.send

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.rememberContactsAccess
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

    val access = rememberContactsAccess(c)
    var allowed by remember { mutableStateOf(c.contacts.allowed()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = c.contacts.allowed() } // it may have been allowed in the phone's settings
    LaunchedEffect(allowed) { c.contacts.sync(if (allowed) 60_000 else 0) }
    val first = tr("টাকা পাঠানোর স্ক্রিন। কাকে পাঠাবেন, নাম বা নম্বর দিন। যে নম্বরে OmniPay নেই, সেখানে টাকা ওনার OmniPay খোলার অপেক্ষায় থাকবে।",
        "Send money. Choose a contact or enter a number. Money to a number without OmniPay waits for them to join.") +
        if (allowed) "" else tr(" ফোনের কন্টাক্ট এখনো দেখা যাচ্ছে না। দেখতে চাইলে বলুন, কন্টাক্ট দেখাও।", " Your phone's contacts aren't shown yet. To see them, say: allow contacts.")
    ScreenSummary(c.ui, flowSummary(state, first))
    OmniScaffold(Screen.SEND_MONEY.title(lang), onBack = back) { padding ->
        Column(Modifier.padding(padding)) {
            when (state.step) {
                PayStep.RECIPIENT -> RecipientStep(contacts, state, vm, if (allowed) null else access.touch)
                PayStep.AMOUNT -> Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) { AmountStep(state, vm, account?.balance, c.ui) }
                PayStep.CONFIRM -> Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) { ConfirmStep(state, vm) { back() } }
                PayStep.SUCCESS -> Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) { SuccessStep(state, c, onDone) }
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
internal fun RecipientStep(
    contacts: List<Contact>, state: PayFlowState, vm: PickFlow, askForContacts: (() -> Unit)?, toNumber: String = tr("এই নম্বরে পাঠান", "Send to this number"),
) {
    val lang = LocalLang.current
    var query by rememberSaveable { mutableStateOf("") }
    val isNumber = query.isNotBlank() && BanglaFormat.toLatin(query).all { it.isDigit() || it in "+- " }
    val shown = when {
        query.isBlank() -> contacts
        isNumber -> contacts.filter { BanglaFormat.toLatin(query).filter(Char::isDigit) in it.phone }
        else -> ContactMatcher.find(query, contacts)
    }.sortedByDescending { it.favourite } // favourites first, the rest in their own order
    Column {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), shape = OutlinedTextFieldDefaults.roundedShape, singleLine = true, leadingIcon = { Icon(Icons.Rounded.Search, null) },
            label = { Text(tr("নাম বা মোবাইল নম্বর", "Name or mobile number")) },
        )
        Column(Modifier.padding(horizontal = 16.dp)) {
            askForContacts?.let { ask ->
                OmniCard(Modifier.fillMaxWidth().padding(top = 12.dp), color = MaterialTheme.colorScheme.secondaryContainer, padding = PaddingValues(16.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Rounded.Contacts, container = MaterialTheme.colorScheme.secondary)
                        Text(tr("ফোনের কন্টাক্ট থেকে বেছে নিন, কার OmniPay আছে দেখে।", "Pick from your phone's contacts, and see who has OmniPay."), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    }
                    PrimaryButton(tr("কন্টাক্ট দেখান", "Show my contacts"), ask, Modifier.padding(top = 12.dp))
                }
            }
            ErrorText(state.error?.text(lang))
            if (isNumber && shown.size != 1) PrimaryButton(toNumber, { vm.pickNumber(query) }, Modifier.padding(top = 12.dp))
        }
        LazyColumn(contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 112.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            itemsIndexed(shown, key = { _, it -> it.id }) { i, contact ->
                val number = BanglaFormat.digits(contact.phone, lang)
                // Everyone is listed. Those without OmniPay can be paid (the money waits for them) but not asked for money.
                ListRow(
                    ListItemDefaults.segmentedShapes(i, shown.size), contact.name(lang),
                    supporting = listOfNotNull(tr("প্রিয়", "Favourite").takeIf { contact.favourite }, number, tr("OmniPay নেই", "Not on OmniPay").takeIf { contact.onOmniPay == false }).joinToString(" · "),
                    leading = { Avatar(contact.name(lang), container = if (contact.onOmniPay == false) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.tertiaryContainer) },
                    trailing = when {
                        contact.favourite -> ({ Icon(Icons.Rounded.Star, null, tint = MaterialTheme.colorScheme.primary) })
                        contact.onOmniPay == true -> ({ Icon(Icons.Rounded.Verified, tr("OmniPay আছে", "On OmniPay"), tint = MaterialTheme.colorScheme.primary) })
                        else -> null
                    },
                ) { vm.pick(contact) }
            }
        }
    }
}
