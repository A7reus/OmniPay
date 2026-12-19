package com.jumergeconflict.omnipay.ui.screens.activities

import androidx.compose.foundation.selection.selectableGroup
import com.jumergeconflict.omnipay.ui.components.PickChip
import com.jumergeconflict.omnipay.ui.components.InfoNotice
import com.jumergeconflict.omnipay.ui.components.waitingText
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.agent.PendingAction
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.ui.components.EmptyState
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.LabelValue
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.Icons
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PlainButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.components.TxnRow
import com.jumergeconflict.omnipay.ui.components.icon
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import kotlinx.coroutines.launch

@Composable
fun ActivitiesScreen(c: AppContainer, open: (Screen) -> Unit) {
    val lang = LocalLang.current
    val txns by c.txns.transactions.collectAsStateWithLifecycle(null)
    var filter by rememberSaveable { mutableIntStateOf(0) } // which of [ACTIVITY_FILTERS]; 0 is all
    var selected by remember { mutableStateOf<Txn?>(null) }
    val shown = txns?.filter { filter == 0 || it.type in ACTIVITY_FILTERS[filter].types }

    ScreenSummary(
        c.ui,
        tr("অ্যাক্টিভিটি স্ক্রিন। মোট ${BanglaFormat.toBangla("${shown?.size ?: 0}")}টা লেনদেন। ", "Activity screen, ${shown?.size ?: 0} transactions. ") +
            shown?.firstOrNull()?.let { tr("সবশেষ: ${it.nameBn}, ${it.type.bn}, ${BanglaFormat.money(it.amount, lang)}।", "Latest: ${it.type.en}, ${it.nameEn}, ${BanglaFormat.money(it.amount, lang)}.") }.orEmpty(),
    )

    OmniScaffold(Screen.ACTIVITIES.title(lang), tall = true, actions = {
        TextButton({ open(Screen.STATEMENTS) }) { Icon(Icons.Rounded.Description, null); Text(tr("স্টেটমেন্ট", "Statement"), Modifier.padding(start = 8.dp)) }
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).selectableGroup(), Arrangement.spacedBy(8.dp)) {
                ACTIVITY_FILTERS.forEachIndexed { i, f -> PickChip(lang.pick(f.bn, f.en), filter == i, { filter = i }) }
            }
            when {
                shown == null -> Unit
                shown.isEmpty() -> EmptyState(tr("এখানে কোনো লেনদেন নেই", "No transactions here"))
                else -> LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 112.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    itemsIndexed(shown, key = { _, it -> it.id }) { i, txn -> TxnRow(txn, ListItemDefaults.segmentedShapes(i, shown.size)) { selected = txn } }
                }
            }
        }
    }

    selected?.let { txn ->
        ModalBottomSheet({ selected = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                IconBadge(txn.type.icon, size = 80.dp, shape = MaterialShapes.Cookie9Sided.toShape())
                Text(BanglaFormat.money(txn.amount, lang), style = MaterialTheme.typography.displaySmallEmphasized)
                Text(lang.pick(txn.type.bn, txn.type.en), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LabelValue(if (txn.type.isCredit) tr("প্রেরক", "From") else if (txn.type in setOf(TxnType.CASH_OUT, TxnType.FEE)) tr("এজেন্ট", "Agent") else tr("প্রাপক", "To"), BanglaFormat.digits(txn.name(lang), lang))
                if (txn.phone.isNotBlank()) LabelValue(tr("নম্বর", "Number"), BanglaFormat.digits(txn.phone, lang))
                LabelValue(tr("সময়", "Time"), BanglaFormat.dateTime(txn.timestamp, lang))
                LabelValue(tr("স্ট্যাটাস", "Status"), lang.pick(txn.status.bn, txn.status.en))
                LabelValue(tr("রেফারেন্স", "Reference"), txn.id)
                txn.note?.takeIf { txn.type != TxnType.CASHBACK }?.let {
                    when (txn.type) {
                        TxnType.BILL -> LabelValue(tr("হিসাব নম্বর", "Account number"), BanglaFormat.digits(it, lang))
                        TxnType.PURCHASE -> LabelValue(tr("কোড", "Code"), it, big = true, spoken = com.jumergeconflict.omnipay.agent.StoreTools.spell(it, lang))
                        TxnType.ADD_MONEY, TxnType.BANK -> LabelValue(if (it.startsWith("Card")) tr("কার্ড", "Card") else tr("হিসাব", "Account"), BanglaFormat.digits(it, lang))
                        TxnType.REMITTANCE -> LabelValue(tr("বিনিময়", "Exchange"), BanglaFormat.digits(it, lang))
                        TxnType.INCENTIVE -> LabelValue(tr("হার", "Rate"), BanglaFormat.digits(it, lang))
                        TxnType.LOAN, TxnType.LOAN_REPAY, TxnType.SAVINGS, TxnType.SAVINGS_OUT -> LabelValue(com.jumergeconflict.omnipay.ui.components.planLabel(txn.type), it)
                        else -> LabelValue(tr("নোট", "Note"), it)
                    }
                }
                waitingText(txn)?.let { Spacer(Modifier.height(12.dp)); InfoNotice(it) }
                // Only a person or a shop can be reported, not a biller or OmniPay's own rewards.
                if (txn.type in setOf(TxnType.SENT, TxnType.RECEIVED, TxnType.PAYMENT) && txn.phone.isNotBlank()) ReportButton(c, txn)
            }
        }
    }
}

/** Asks first: a report affects someone else's account. */
@Composable
private fun ReportButton(c: AppContainer, txn: Txn) {
    val scope = rememberCoroutineScope()
    val report = PendingAction.Report(txn.phone, txn.nameBn, txn.nameEn)
    var asking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val question = c.tools.reportQuestion(report)
    val done = result
    if (done != null) Text(done, Modifier.padding(top = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
    else SecondaryButton(tr("প্রতারণার অভিযোগ করুন", "Report fraud"), { asking = true; c.say(question) }, Modifier.padding(top = 16.dp).fillMaxWidth())
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(tr("প্রতারণার অভিযোগ", "Report fraud")) },
        text = { Text(question) },
        confirmButton = {
            PlainButton(tr("হ্যাঁ, অভিযোগ করুন", "Yes, report"), { asking = false; scope.launch { c.tools.sendReport(report).say.orEmpty().let { result = it; c.say(it) } } })
        },
        dismissButton = { PlainButton(tr("না", "No"), { asking = false }) },
    )
}

/** What Activity can show. Every kind of money is in exactly one, so nothing can only be found under All. */
class ActivityFilter(val bn: String, val en: String, val types: Set<TxnType>)

val ACTIVITY_FILTERS = listOf(
    ActivityFilter("সব", "All", TxnType.entries.toSet()),
    ActivityFilter("পাঠানো", "Sent", setOf(TxnType.SENT)),
    ActivityFilter("পাওয়া", "Received", setOf(TxnType.RECEIVED, TxnType.REMITTANCE, TxnType.INCENTIVE)),
    ActivityFilter("রিচার্জ ও বিল", "Recharge and bills", setOf(TxnType.RECHARGE, TxnType.BILL)),
    ActivityFilter("পেমেন্ট ও কেনাকাটা", "Payments and shopping", setOf(TxnType.PAYMENT, TxnType.PURCHASE, TxnType.DONATION)),
    ActivityFilter("ব্যাংক ও ক্যাশ", "Bank and cash", setOf(TxnType.ADD_MONEY, TxnType.BANK, TxnType.CASH_IN, TxnType.CASH_OUT)),
    ActivityFilter("লোন ও সঞ্চয়", "Loans and savings", setOf(TxnType.LOAN, TxnType.LOAN_REPAY, TxnType.SAVINGS, TxnType.SAVINGS_OUT)),
    ActivityFilter("ক্যাশব্যাক", "Cashback", setOf(TxnType.CASHBACK)),
    ActivityFilter("চার্জ", "Charges", setOf(TxnType.FEE)),
)
