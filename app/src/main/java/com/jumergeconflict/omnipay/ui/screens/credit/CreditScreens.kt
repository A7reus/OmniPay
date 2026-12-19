package com.jumergeconflict.omnipay.ui.screens.credit

import androidx.compose.material.icons.rounded.Handshake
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
import androidx.compose.material.icons.rounded.CreditScore
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.TipsAndUpdates
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.data.Credit
import com.jumergeconflict.omnipay.data.Loan
import com.jumergeconflict.omnipay.data.Savings
import com.jumergeconflict.omnipay.data.percent
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.ui.components.Choice
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.InfoNotice
import com.jumergeconflict.omnipay.ui.components.LabelValue
import com.jumergeconflict.omnipay.ui.components.ListGroup
import com.jumergeconflict.omnipay.ui.components.ListRow
import com.jumergeconflict.omnipay.ui.components.Loading
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.screens.everyday.Explainer
import com.jumergeconflict.omnipay.ui.screens.send.AmountStep
import com.jumergeconflict.omnipay.ui.screens.send.ConfirmStep
import com.jumergeconflict.omnipay.ui.screens.send.PayFlowState
import com.jumergeconflict.omnipay.ui.screens.send.PayStep
import com.jumergeconflict.omnipay.ui.screens.send.PaymentFlowViewModel
import com.jumergeconflict.omnipay.ui.screens.send.SuccessStep
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.LocalReducedMotion
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang

/**
 * The credit tab, taking a loan, and savings: the sample bank's products (the server's credit.py and savings.py). Every step that
 * moves money is a draft, read back and confirmed like any payment. The score is asked for each time it is shown, since every payment
 * can change it.
 */

/** The score, asked for once per [attempt] and again after money moved. Null while it comes, and [Boolean] true if it didn't. */
@Composable
private fun rememberCredit(c: AppContainer, attempt: Int, after: Any?): Pair<Credit?, Boolean> {
    val got by produceState<Pair<Credit?, Boolean>>(null to false, attempt, after) { value = c.credit.score().let { it to (it == null) } }
    return got
}

@Composable
private fun TryAgain(onClick: () -> Unit) {
    ErrorText(Errors.NO_SERVER.text(LocalLang.current))
    PrimaryButton(tr("আবার চেষ্টা করুন", "Try again"), onClick)
}

private fun n(number: Int, lang: Lang) = BanglaFormat.digits("$number", lang)

/** What the score means, in one breath: for TalkBack and the assistant. */
private fun spoken(c: Credit, loan: Loan?, lang: Lang): String = lang.pick(
    "ক্রেডিট স্কোর ${n(c.score, lang)}, ${n(c.max, lang)}-এর মধ্যে, ${c.bandBn}। ",
    "Credit score ${c.score} out of ${c.max}, ${c.bandEn}. ",
) + when {
    loan != null -> loanWords(loan, lang)
    c.loanLimit > 0 -> lang.pick("সর্বোচ্চ ${BanglaFormat.money(c.loanLimit, lang)} লোন নিতে পারবেন।", "You can borrow up to ${BanglaFormat.money(c.loanLimit, lang)}.")
    else -> lang.pick("এখনো লোন হবে না।", "No loan yet.")
}

private fun loanWords(l: Loan, lang: Lang): String {
    val due = l.dueAt?.let { BanglaFormat.dayMonth(it, lang) }.orEmpty()
    return lang.pick(
        "লোন চলছে। ${if (l.overdue) "কিস্তি বাকি পড়েছে। " else ""}পরের কিস্তি ${BanglaFormat.money(l.due, lang)}, $due-এর মধ্যে। আজ পুরো শোধ করতে ${BanglaFormat.money(l.payoff, lang)}।",
        "A loan is running. ${if (l.overdue) "An instalment is overdue. " else ""}The next instalment is ${BanglaFormat.money(l.due, lang)}, by $due. ${BanglaFormat.money(l.payoff, lang)} settles it today.",
    )
}

@Composable
private fun flowSummary(state: PayFlowState, fallback: String): String = when (state.step) {
    PayStep.CONFIRM -> state.draft?.readBack(LocalLang.current).orEmpty()
    PayStep.SUCCESS -> state.success?.let { tr("সফল হয়েছে। নতুন ব্যালান্স ${BanglaFormat.money(it.newBalance, LocalLang.current)}।", "Success. Your new balance is ${BanglaFormat.money(it.newBalance, LocalLang.current)}.") }.orEmpty()
    else -> fallback
}

/** The credit tab: the score and why, the loan, and the way to savings. Repaying happens right here. */
@Composable
fun CreditScreen(c: AppContainer, open: (Screen) -> Unit) {
    val vm = viewModel { PaymentFlowViewModel(c, DraftKind.LOAN_REPAY) }
    val state by vm.state.collectAsStateWithLifecycle()
    val lang = LocalLang.current
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val (credit, failed) = rememberCredit(c, attempt, state.success)
    val loans by c.credit.loans.collectAsStateWithLifecycle(emptyList())
    val plans by c.credit.savings.collectAsStateWithLifecycle(emptyList())
    val loan = loans.firstOrNull { it.active }
    LaunchedEffect(Unit) { c.account.refresh(0) }
    if (state.step != PayStep.RECIPIENT) BackHandler { vm.back() }
    ScreenSummary(c.ui, flowSummary(state, credit?.let { cr ->
        tr("ক্রেডিট। ", "Credit. ") + spoken(cr, loan, lang) + " " + cr.tips.joinToString(" ") { lang.pick(it.first, it.second) } +
            tr(" মুখে বলতে পারেন, যেমন, \"৫০০০ টাকা লোন নেব ৩ মাসের জন্য\" বা \"আমার সঞ্চয়\"।", " You can say, for example, \"borrow 5000 taka for 3 months\" or \"my savings\".")
    } ?: tr("ক্রেডিট স্কোর আসছে।", "Getting your credit score.")))
    OmniScaffold(Screen.CREDIT.title(lang), if (state.step == PayStep.RECIPIENT) null else ({ vm.back() })) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
            when (state.step) {
                PayStep.CONFIRM -> ConfirmStep(state, vm) { vm.back() }
                PayStep.SUCCESS -> SuccessStep(state, c) { open(Screen.HOME) }
                else -> Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
                    when {
                        credit == null && failed -> TryAgain { attempt++ }
                        credit == null -> Loading(Modifier.align(Alignment.CenterHorizontally).padding(32.dp))
                        else -> {
                            ScoreCard(credit)
                            if (loan != null) LoanCard(loan, busy = state.busy, onPay = { vm.repay(loan, it) })
                            else BorrowCard(credit) { open(Screen.LOAN) }
                            ErrorText(state.error?.text(lang))
                            if (credit.tips.isNotEmpty()) ListGroup(credit.tips.map { tip ->
                                { shapes -> ListRow(shapes, lang.pick(tip.first, tip.second), leading = { IconBadge(Icons.Rounded.TipsAndUpdates) }) }
                            }, title = tr("স্কোর বাড়াতে", "To raise your score"))
                            ListGroup(credit.factors.map { f ->
                                { shapes ->
                                    ListRow(shapes, f.name(lang), supporting = f.said(lang), trailing = {
                                        Text(
                                            if (f.max > 0) BanglaFormat.digits("${f.points}/${f.max}", lang) else if (f.points < 0) BanglaFormat.digits("${f.points}", lang) else "✓",
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                    })
                                }
                            }, title = tr("স্কোর কীভাবে হলো", "How it's worked out"))
                            val open_ = plans.filter { it.active }
                            ListGroup(listOf { shapes ->
                                ListRow(
                                    shapes, tr("সঞ্চয়: ডিপিএস আর এফডিআর", "Savings: DPS and FDR"), leading = { IconBadge(Icons.Rounded.Savings) },
                                    supporting = if (open_.isEmpty()) tr("কোনো সঞ্চয় চালু নেই", "No savings plan yet")
                                    else tr("${n(open_.size, lang)}টা চালু, জমা ", "${open_.size} open, ") + BanglaFormat.money(open_.sumOf { it.paid }, lang) + tr("", " saved"),
                                    onClickLabel = tr("খুলুন", "Open"),
                                ) { open(Screen.SAVINGS) }
                            })
                            Explainer(tr(
                                "স্কোর, ব্যাংক আর লোন নমুনা, টাকা ডেমো। স্কোর আপনার নিজের OmniPay লেনদেন থেকে হিসাব হয়, আর কোথাও যায় না।",
                                "The score, the bank and the loans are samples, and the money is demo money. The score comes from your own OmniPay history and goes nowhere else.",
                            ))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoreCard(credit: Credit) {
    val lang = LocalLang.current
    OmniCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken(credit, null, lang).substringBefore(".").substringBefore("।") },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(tr("ক্রেডিট স্কোর", "Credit score"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(n(credit.score, lang), style = MaterialTheme.typography.displayLargeEmphasized, color = MaterialTheme.colorScheme.primary)
            Text(credit.band(lang), style = MaterialTheme.typography.titleLargeEmphasized)
            Spacer(Modifier.height(12.dp))
            val done = (credit.score - credit.min).toFloat() / (credit.max - credit.min)
            if (LocalReducedMotion.current) LinearProgressIndicator({ done }, Modifier.fillMaxWidth()) else LinearWavyProgressIndicator({ done }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Text("${n(credit.min, lang)} – ${n(credit.max, lang)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BorrowCard(credit: Credit, onBorrow: () -> Unit) {
    val lang = LocalLang.current
    OmniCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Text(tr("লোন", "Loan"), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(
                if (credit.loanLimit > 0) tr("সর্বোচ্চ ${BanglaFormat.money(credit.loanLimit, lang)} পর্যন্ত, বছরে ${percent(credit.loanRatePermille, lang)} সুদ। আগে শোধ করলে সুদ কম।",
                    "Up to ${BanglaFormat.money(credit.loanLimit, lang)}, at ${percent(credit.loanRatePermille, lang)} a year. Paying early costs less.")
                else tr("এই স্কোরে এখনো লোন হবে না।", "This score doesn't allow a loan yet."),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (credit.nextScore != null && credit.nextLimit != null) Text(
                tr("স্কোর ${n(credit.nextScore, lang)} হলে ${BanglaFormat.money(credit.nextLimit, lang)} পর্যন্ত।", "At ${credit.nextScore}, up to ${BanglaFormat.money(credit.nextLimit, lang)}."),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (credit.loanLimit > 0) { Spacer(Modifier.height(12.dp)); PrimaryButton(tr("লোন নিন", "Take a loan"), onBorrow, icon = Icons.Rounded.Handshake) }
    }
}

@Composable
private fun LoanCard(loan: Loan, busy: Boolean, onPay: (Long) -> Unit) {
    val lang = LocalLang.current
    OmniCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Text(tr("আপনার লোন", "Your loan") + " ${loan.code}", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            LabelValue(tr("নিয়েছেন", "Borrowed"), BanglaFormat.money(loan.principal, lang))
            LabelValue(tr("দিয়েছেন", "Paid"), BanglaFormat.money(loan.paid, lang) + " / " + BanglaFormat.money(loan.total, lang))
            loan.dueAt?.let { LabelValue(tr("পরের কিস্তি", "Next instalment"), "${BanglaFormat.money(loan.due, lang)}, ${BanglaFormat.dayMonth(it, lang)}") }
            LabelValue(tr("আজ পুরো শোধে লাগে", "Settles it today"), BanglaFormat.money(loan.payoff, lang))
        }
        if (loan.overdue) { Spacer(Modifier.height(8.dp)); InfoNotice(tr("একটা কিস্তি বাকি পড়েছে। এতে ক্রেডিট স্কোর কমে যায়।", "An instalment is overdue. That lowers your credit score.")) }
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (loan.due < loan.payoff) PrimaryButton(tr("কিস্তি দিন ", "Pay the instalment, ") + BanglaFormat.money(loan.due, lang), { onPay(loan.due) }, loading = busy, icon = Icons.Rounded.Payments)
            SecondaryButton(tr("পুরো শোধ করুন ", "Repay it all, ") + BanglaFormat.money(loan.payoff, lang), { onPay(loan.payoff) }, enabled = !busy)
        }
    }
}

/** Taking a loan: the term, then the amount with what it costs, then the read-back. */
@Composable
fun LoanScreen(c: AppContainer, onBack: () -> Unit, onDone: () -> Unit) {
    val vm = viewModel { PaymentFlowViewModel(c, DraftKind.LOAN) }
    val state by vm.state.collectAsStateWithLifecycle()
    val lang = LocalLang.current
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val (credit, failed) = rememberCredit(c, attempt, null)
    val back = { if (!vm.back()) onBack() }
    BackHandler { back() }
    val quote = state.months?.let { m -> BanglaFormat.parseAmount(state.amount)?.takeIf { it > 0 }?.let { Loan.quote(it, m, credit?.loanRatePermille ?: 90) } }
    val costs = quote?.let {
        tr("মোট শোধ ${BanglaFormat.money(it.total, lang)}, মাসে ${BanglaFormat.money(it.instalment, lang)}।", "${BanglaFormat.money(it.total, lang)} to repay in all, ${BanglaFormat.money(it.instalment, lang)} a month.")
    }
    val limit = credit?.loanLimit ?: 0
    ScreenSummary(c.ui, when (state.step) {
        PayStep.AMOUNT -> tr("কত টাকা নেবেন, লিখুন। সর্বোচ্চ ${BanglaFormat.money(limit, lang)}।", "Enter how much to borrow, up to ${BanglaFormat.money(limit, lang)}.")
        else -> flowSummary(state, credit?.let {
            if (it.loanActive) Errors.LOAN_ACTIVE.text(lang)
            else tr("লোন নিন। সর্বোচ্চ ${BanglaFormat.money(limit, lang)}, বছরে ${percent(it.loanRatePermille, lang)} সুদ। কত মাসে শোধ করবেন, বেছে নিন।",
                "Take a loan. Up to ${BanglaFormat.money(limit, lang)}, at ${percent(it.loanRatePermille, lang)} a year. Choose how many months to repay over.")
        } ?: tr("লোন খুলছে।", "Opening loans."))
    })
    OmniScaffold(Screen.LOAN.title(lang), onBack = back) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
            when (state.step) {
                PayStep.CONFIRM -> ConfirmStep(state, vm) { back() }
                PayStep.SUCCESS -> SuccessStep(state, c, onDone)
                PayStep.AMOUNT -> AmountStep(
                    state, vm, null, c.ui, subtitle = tr("${n(state.months ?: 0, lang)} মাসে শোধ", "Repay over ${state.months} month${if (state.months == 1) "" else "s"}"),
                    note = (costs?.let { "$it " } ?: "") + tr("সর্বোচ্চ ", "Up to ") + BanglaFormat.money(limit, lang), most = null,
                )
                PayStep.RECIPIENT -> Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
                    when {
                        credit == null && failed -> TryAgain { attempt++ }
                        credit == null -> Loading(Modifier.align(Alignment.CenterHorizontally).padding(32.dp))
                        credit.loanActive -> ErrorText(Errors.LOAN_ACTIVE.text(lang))
                        credit.loanLimit <= 0 -> ErrorText(Errors.loanLimit(0).text(lang))
                        else -> {
                            Explainer(tr(
                                "ব্যাংকটা নমুনা, টাকা ডেমো। সুদ প্রতি শুরু হওয়া মাসের জন্য, তাই আগে শোধ করলে কম লাগে। একবারে একটাই লোন।",
                                "The bank is a sample and the money is demo money. Interest is for each month started, so repaying early costs less. One loan at a time.",
                            ))
                            val example = Loan.quote(credit.loanLimit, 1, credit.loanRatePermille)
                            ListGroup(credit.loanMonths.map { m ->
                                { shapes ->
                                    val q = Loan.quote(credit.loanLimit, m, credit.loanRatePermille)
                                    ListRow(
                                        shapes, tr("${n(m, lang)} মাসে শোধ", "Repay over $m month${if (m == 1) "" else "s"}"),
                                        supporting = tr("${BanglaFormat.money(credit.loanLimit, lang)} নিলে মাসে ${BanglaFormat.money(q.instalment, lang)}", "Borrowing ${BanglaFormat.money(credit.loanLimit, lang)}: ${BanglaFormat.money(q.instalment, lang)} a month"),
                                        leading = { IconBadge(Icons.Rounded.CreditScore) }, onClickLabel = tr("বেছে নিন", "Choose"),
                                    ) { vm.pickLoan(m) }
                                }
                            }, title = tr("কত মাসে শোধ করবেন", "How long to repay"))
                            Text(
                                tr("যেমন, ${BanglaFormat.money(credit.loanLimit, lang)} এক মাসের জন্য নিলে সুদ ${BanglaFormat.money(example.interest, lang)}।",
                                    "For example, ${BanglaFormat.money(credit.loanLimit, lang)} for one month costs ${BanglaFormat.money(example.interest, lang)} in interest."),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            ErrorText(state.error?.text(lang))
                        }
                    }
                }
            }
        }
    }
}

/** Savings plans: what is in each, and paying the next DPS instalment or closing one, right here. */
@Composable
fun SavingsScreen(c: AppContainer, onBack: () -> Unit, open: (Screen) -> Unit) {
    val vm = viewModel { PaymentFlowViewModel(c, DraftKind.SAVINGS) }
    val state by vm.state.collectAsStateWithLifecycle()
    val lang = LocalLang.current
    val all by c.credit.savings.collectAsStateWithLifecycle(emptyList())
    val plans = all.filter { it.active }
    val closed = all.filter { it.status == "closed" }
    LaunchedEffect(Unit) { c.account.refresh(0) }
    val back = { if (!vm.back()) onBack() }
    BackHandler { back() }
    ScreenSummary(c.ui, flowSummary(state,
        tr("সঞ্চয়। ", "Savings. ") + (if (plans.isEmpty()) tr("কোনো সঞ্চয় চালু নেই। ", "No savings plan yet. ") else plans.joinToString(" ") { planWords(it, lang) } + " ") +
            tr("মুখে বলতে পারেন, যেমন, \"মাসে ১০০০ টাকার ডিপিএস খুলব ১২ মাসের জন্য\"।", "You can say, for example, \"open a DPS of 1000 taka a month for 12 months\"."),
    ))
    OmniScaffold(Screen.SAVINGS.title(lang), onBack = back) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
            when (state.step) {
                PayStep.CONFIRM -> ConfirmStep(state, vm) { back() }
                PayStep.SUCCESS -> SuccessStep(state, c) { open(Screen.HOME) }
                else -> Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
                    Explainer(tr(
                        "ডিপিএস: প্রতি মাসে একই টাকা জমা, প্রতিবার আপনাকে জিজ্ঞেস করে। এফডিআর: একবারে টাকা রেখে দেওয়া। মেয়াদের আগে বন্ধ করলে এখন পর্যন্ত মুনাফার অর্ধেক পাবেন। ব্যাংক নমুনা, টাকা ডেমো।",
                        "DPS: the same deposit every month, each one asked for. FDR: one deposit kept for a while. Closing before the end pays half the profit so far. The bank is a sample; the money is demo money.",
                    ))
                    plans.forEach { p -> PlanCard(p, busy = state.busy, onDeposit = { vm.deposit(p) }, onClose = { vm.close(p) }) }
                    ErrorText(state.error?.text(lang))
                    PrimaryButton(tr("নতুন সঞ্চয় খুলুন", "Open a savings plan"), { open(Screen.OPEN_SAVINGS) }, icon = Icons.Rounded.Savings)
                    if (closed.isNotEmpty()) ListGroup(closed.map { p ->
                        { shapes ->
                            ListRow(shapes, p.title(lang), supporting = tr("বন্ধ, পেয়েছেন ", "Closed, paid ") + BanglaFormat.money(p.payout ?: 0, lang), leading = { IconBadge(Icons.Rounded.Savings) })
                        }
                    }, title = tr("বন্ধ করা", "Closed"))
                }
            }
        }
    }
}

private fun planWords(p: Savings, lang: Lang): String = if (p.dps) lang.pick(
    "${p.title(lang)}: মাসে ${BanglaFormat.money(p.amount, lang)}, ${n(p.months, lang)}-টার মধ্যে ${n(p.paidCount, lang)}টা কিস্তি, জমা ${BanglaFormat.money(p.paid, lang)}।",
    "${p.title(lang)}: ${BanglaFormat.money(p.amount, lang)} a month, ${p.paidCount} of ${p.months} instalments, ${BanglaFormat.money(p.paid, lang)} saved.",
) else lang.pick(
    "${p.title(lang)}: ${BanglaFormat.money(p.paid, lang)}, ${n(p.months, lang)} মাসের জন্য।",
    "${p.title(lang)}: ${BanglaFormat.money(p.paid, lang)} for ${p.months} months.",
)

@Composable
private fun PlanCard(p: Savings, busy: Boolean, onDeposit: () -> Unit, onClose: () -> Unit) {
    val lang = LocalLang.current
    OmniCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Text(p.title(lang), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (p.dps) {
                LabelValue(tr("প্রতি মাসে", "Each month"), BanglaFormat.money(p.amount, lang))
                LabelValue(tr("কিস্তি", "Instalments"), BanglaFormat.digits("${p.paidCount}/${p.months}", lang))
            } else LabelValue(tr("মেয়াদ", "Term"), n(p.months, lang) + tr(" মাস", " months"))
            LabelValue(tr("জমা", "Saved"), BanglaFormat.money(p.paid, lang))
            LabelValue(tr("মুনাফা", "Profit"), tr("বছরে ", "") + percent(p.ratePermille, lang) + tr("", " a year") + ", " + tr("এখন পর্যন্ত ", "so far ") + BanglaFormat.money(p.profit, lang))
            p.maturesAt?.let { LabelValue(tr("শেষ হবে", "Ends"), BanglaFormat.dayMonth(it, lang)) }
            p.nextDueAt?.let { LabelValue(tr("পরের কিস্তি", "Next instalment"), BanglaFormat.dayMonth(it, lang)) }
        }
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (p.dps && !p.full) PrimaryButton(tr("কিস্তি দিন ", "Pay the instalment, ") + BanglaFormat.money(p.amount, lang), onDeposit, loading = busy, icon = Icons.Rounded.Payments)
            SecondaryButton(tr("বন্ধ করে নিন ", "Close and take ") + BanglaFormat.money(p.payoutNow, lang), onClose, enabled = !busy)
        }
    }
}

/** A new DPS or FDR: the kind, the term and the amount, then its first deposit, read back. */
@Composable
fun OpenSavingsScreen(c: AppContainer, onBack: () -> Unit, onDone: () -> Unit) {
    val vm = viewModel { PaymentFlowViewModel(c, DraftKind.SAVINGS) }
    val state by vm.state.collectAsStateWithLifecycle()
    val lang = LocalLang.current
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val (credit, failed) = rememberCredit(c, attempt, null)
    var dps by rememberSaveable { mutableStateOf(true) }
    var months by rememberSaveable { mutableIntStateOf(12) }
    var monthly by rememberSaveable { mutableLongStateOf(1_000_00L) }
    val back = { if (!vm.back()) onBack() }
    BackHandler { back() }
    val terms = credit?.savings
    val rates = (if (dps) terms?.dps else terms?.fdr).orEmpty()
    if (rates.isNotEmpty() && rates.none { it.first == months }) months = rates[rates.size / 2].first
    val rate = rates.firstOrNull { it.first == months }?.second ?: 0
    val fdrAmount = BanglaFormat.parseAmount(state.amount)
    ScreenSummary(c.ui, when (state.step) {
        PayStep.AMOUNT -> tr("এফডিআর-এ কত টাকা রাখবেন, লিখুন। কমপক্ষে ${BanglaFormat.money(terms?.fdrMin ?: 0, lang)}।", "Enter how much to put in the FDR, at least ${BanglaFormat.money(terms?.fdrMin ?: 0, lang)}.")
        else -> flowSummary(state, tr("সঞ্চয় খুলুন। ডিপিএস না এফডিআর, কত মাস, আর কত টাকা বেছে নিন।", "Open savings. Choose DPS or FDR, how many months, and how much."))
    })
    OmniScaffold(Screen.OPEN_SAVINGS.title(lang), onBack = back) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
            when (state.step) {
                PayStep.CONFIRM -> ConfirmStep(state, vm) { back() }
                PayStep.SUCCESS -> SuccessStep(state, c, onDone)
                PayStep.AMOUNT -> AmountStep(
                    state, vm, null, c.ui, subtitle = tr("এফডিআর, ${n(months, lang)} মাস, বছরে ${percent(rate, lang)}", "FDR, $months months, ${percent(rate, lang)} a year"),
                    // Always a line here, so the keypad doesn't move under a finger once the first digit is in.
                    note = fdrAmount?.takeIf { it > 0 }?.let { tr("শেষে পাবেন ", "At the end: ") + BanglaFormat.money(Savings.promised(false, it, months, rate), lang) }
                        ?: tr("কমপক্ষে ", "At least ") + BanglaFormat.money(terms?.fdrMin ?: 0, lang),
                    most = terms?.fdrMax,
                )
                PayStep.RECIPIENT -> Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
                    when {
                        terms == null && failed -> TryAgain { attempt++ }
                        terms == null -> Loading(Modifier.align(Alignment.CenterHorizontally).padding(32.dp))
                        else -> {
                            Section(tr("কোনটা", "Which")) { Choice(listOf(true to tr("ডিপিএস: প্রতি মাসে", "DPS: monthly"), false to tr("এফডিআর: একবারে", "FDR: at once")), dps) { dps = it } }
                            Section(tr("কত মাস", "How many months")) {
                                Choice(rates.map { (m, r) -> m to "${n(m, lang)} · ${percent(r, lang)}" }, months) { months = it }
                            }
                            if (dps) {
                                Section(tr("প্রতি মাসে কত", "How much each month")) {
                                    Choice(terms.dpsMonthly.map { it to BanglaFormat.money(it, lang) }, monthly) { monthly = it }
                                }
                                val end = Savings.promised(true, monthly, months, rate)
                                Text(
                                    tr("সব কিস্তি দিলে শেষে পাবেন ${BanglaFormat.money(end, lang)}। প্রথম কিস্তি এখন জমা হবে।", "Pay every instalment and you get ${BanglaFormat.money(end, lang)} at the end. The first goes in now."),
                                    style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            ErrorText(state.error?.text(lang))
                            PrimaryButton(tr("পরের ধাপ", "Next"), { if (dps) vm.openSavings("dps", monthly, months) else vm.pickFdr(months) }, loading = state.busy)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        content()
    }
}
