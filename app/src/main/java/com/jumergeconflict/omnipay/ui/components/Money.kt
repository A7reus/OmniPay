package com.jumergeconflict.omnipay.ui.components

import androidx.compose.material.icons.rounded.Output
import androidx.compose.material.icons.rounded.Input
import androidx.compose.material.icons.rounded.Handshake
import androidx.compose.ui.semantics.heading
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Card
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.CreditScore
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Redeem
import androidx.compose.material.icons.rounded.Percent
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Visibility
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.navigation.UiController
import com.jumergeconflict.omnipay.ui.theme.LocalReducedMotion
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallMade
import androidx.compose.material.icons.rounded.CallReceived
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.data.TxnStatus
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.data.percent
import com.jumergeconflict.omnipay.security.Draft
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.Risk
import com.jumergeconflict.omnipay.security.RiskLevel
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Counts from the previous value to the new one, and shrinks to fit. TalkBack always reads the final value. */
@Composable
fun AnimatedMoney(amount: Long, style: TextStyle, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    val spec = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    val still = LocalReducedMotion.current
    var from by rememberSaveable { mutableLongStateOf(0L) }
    var shown by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(amount) {
        from = shown
        if (!still) Animatable(0f).animateTo(1f, spec) {
            shown = if (value >= 1f) amount else from + ((amount - from) * value.toDouble()).toLong()
        }
        shown = amount
    }
    Text(
        BanglaFormat.money(shown, lang), style = style.copy(lineHeight = 1.3.em), maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 20.sp, maxFontSize = style.fontSize),
        modifier = modifier.clearAndSetSemantics { contentDescription = BanglaFormat.money(amount, lang) },
    )
}

private val AMOUNT = Regex("""৳\s*[\d০-৯][\d০-৯,.]*""")

/** Hides every amount inside a sentence, for the spoken summary of Home while its balance is hidden. */
fun hideMoney(text: String, with: String): String = AMOUNT.replace(text) { m -> with + if (m.value.last() in ",.") m.value.last() else "" }

/**
 * The most important thing in the app, so the largest type and the strongest container.
 * With [ui] it is the one place where an amount is hidden: sliding the handle across (or a tap, or TalkBack's double-tap) shows it.
 */
@Composable
fun BalanceCard(balance: Long?, modifier: Modifier = Modifier, ui: UiController? = null, note: String? = null) {
    val lang = LocalLang.current
    val shown = ui == null || ui.moneyShown.collectAsStateWithLifecycle().value
    val label = tr("বর্তমান ব্যালান্স", "Current balance")
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val color = MaterialTheme.colorScheme.primaryContainer
    OmniCard(modifier.fillMaxWidth(), color = color, shape = MaterialTheme.shapes.extraLargeIncreased, padding = PaddingValues(24.dp, 20.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (ui != null && shown) RoundButton(Icons.Rounded.VisibilityOff, tr("ব্যালান্স লুকান", "Hide balance"), { ui.moneyShown.value = false })
        }
        AnimatedContent(shown, transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) }, label = "balance") { show ->
            if (show) AnimatedMoney(balance ?: 0L, MaterialTheme.typography.displayMediumEmphasized, Modifier.padding(vertical = 4.dp))
            else RevealSlider(tr("টেনে ব্যালান্স দেখুন", "Slide to see balance"), label) { ui?.moneyShown?.value = true }
        }
        if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * A handle in a pill, pulled to the far end to show the balance. Letting go early springs it back.
 * A tap anywhere on it does the same, so nobody needs to drag, and TalkBack hears a button.
 */
@Composable
private fun RevealSlider(text: String, label: String, onReveal: () -> Unit) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val still = LocalReducedMotion.current
    val spring = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val offset = remember { Animatable(0f) }
    val thumb = 56.dp
    val pad = 4.dp
    val density = LocalDensity.current
    var travel by remember { mutableFloatStateOf(0f) } // how far the handle can go, in pixels
    fun finish() = scope.launch {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        if (!still) offset.animateTo(travel, spring)
        onReveal()
    }
    val action = tr("ব্যালান্স দেখান", "show balance")
    Box(
        Modifier.fillMaxWidth().height(thumb + pad * 2).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .onSizeChanged { travel = (it.width - with(density) { (thumb + pad * 2).toPx() }).coerceAtLeast(0f) }
            .clickable(onClickLabel = action) { finish() }
            .clearAndSetSemantics {
                contentDescription = label; stateDescription = text; role = Role.Button
                onClick(action) { finish(); true }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val progress = if (travel > 0f) (offset.value / travel).coerceIn(0f, 1f) else 0f
        Text(
            text, Modifier.fillMaxWidth().padding(start = thumb + pad * 3, end = 16.dp).graphicsLayer { alpha = 1f - progress },
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = MaterialTheme.typography.titleMedium.fontSize),
        )
        Surface(
            shape = CircleShape, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.padding(pad).size(thumb).graphicsLayer { translationX = offset.value.coerceIn(0f, travel) }
                .draggable(
                    rememberDraggableState { d -> scope.launch { offset.snapTo((offset.value + d).coerceIn(0f, travel)) } }, Orientation.Horizontal,
                    onDragStopped = { if (offset.value >= travel * 0.7f) finish() else if (still) offset.snapTo(0f) else offset.animateTo(0f, spring) },
                ),
        ) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Visibility, null) } }
    }
}

/** The balance in a line of small text, for screens where an amount is chosen. */
@Composable
fun BalanceLine(balance: Long) {
    val lang = LocalLang.current
    Text(tr("ব্যালান্স ", "Balance ") + BanglaFormat.money(balance, lang), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

val TxnType.icon
    get() = when (this) {
        TxnType.SENT -> Icons.Rounded.CallMade
        TxnType.RECEIVED -> Icons.Rounded.CallReceived
        TxnType.RECHARGE -> Icons.Rounded.PhoneAndroid
        TxnType.PAYMENT -> Icons.Rounded.Storefront
        TxnType.BILL -> Icons.AutoMirrored.Rounded.ReceiptLong
        TxnType.PURCHASE -> Icons.Rounded.ShoppingBag
        TxnType.DONATION -> Icons.Rounded.VolunteerActivism
        TxnType.ADD_MONEY -> Icons.Rounded.AccountBalance
        TxnType.BANK -> Icons.Rounded.Output
        TxnType.CASH_OUT -> Icons.Rounded.Payments
        TxnType.CASH_IN -> Icons.Rounded.Input
        TxnType.LOAN, TxnType.LOAN_REPAY -> Icons.Rounded.Handshake
        TxnType.SAVINGS, TxnType.SAVINGS_OUT -> Icons.Rounded.Savings
        TxnType.CASHBACK, TxnType.INCENTIVE -> Icons.Rounded.Redeem
        TxnType.REMITTANCE -> Icons.Rounded.Public
        TxnType.FEE -> Icons.Rounded.Percent
    }

/** Money that went to a number without OmniPay: still waiting for them, or back with the sender. */
@Composable
fun waitingText(txn: Txn): String? {
    val lang = LocalLang.current
    return when (txn.status) {
        TxnStatus.HELD -> txn.heldUntil?.let { until ->
            tr("${BanglaFormat.dateTime(until, lang).substringBefore(',')} পর্যন্ত ওনার OmniPay খোলার অপেক্ষায়। না খুললে আপনার কাছে ফিরে আসবে।",
                "Waiting for them to join OmniPay until ${BanglaFormat.dateTime(until, lang).substringBefore(',')}. If they don't, it comes back to you.")
        } ?: lang.pick(txn.status.bn, txn.status.en)
        TxnStatus.RETURNED -> tr("উনি OmniPay না খোলায় টাকাটা আপনার কাছে ফিরে এসেছে।", "They didn't join OmniPay in time, so the money came back to you.")
        else -> null
    }
}

@Composable
fun TxnRow(txn: Txn, shapes: ListItemShapes, onClick: (() -> Unit)? = null) {
    val lang = LocalLang.current
    val credit = txn.type.isCredit
    val back = txn.status == TxnStatus.RETURNED // it left and came back, so it counts neither way
    val status = lang.pick(txn.status.bn, txn.status.en).takeIf { txn.status == TxnStatus.HELD || back }
    ListRow(
        shapes, BanglaFormat.digits(txn.name(lang), lang),
        supporting = listOfNotNull(lang.pick(txn.type.bn, txn.type.en), status, BanglaFormat.dateTime(txn.timestamp, lang).substringBefore(',')).joinToString(" · "), // the time is in the details
        leading = { IconBadge(if (txn.status == TxnStatus.HELD) Icons.Rounded.HourglassTop else txn.type.icon, container = if (credit) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest) },
        trailing = {
            Text(
                (if (back) "" else if (credit) "+" else "-") + BanglaFormat.money(txn.amount, lang), style = MaterialTheme.typography.titleMediumEmphasized,
                color = if (credit) MaterialTheme.colorScheme.primary else if (back) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
        },
        onClickLabel = tr("বিস্তারিত দেখুন", "See details"), onClick = onClick,
    )
}

/** What a loan's or savings plan's code is called, by the entry's type. */
@Composable
fun planLabel(type: TxnType) = if (type == TxnType.LOAN || type == TxnType.LOAN_REPAY) tr("লোন", "Loan") else tr("সঞ্চয়", "Savings")

@Composable
fun draftTitle(kind: DraftKind) = when (kind) {
    DraftKind.SEND -> tr("টাকা পাঠানো", "Send money")
    DraftKind.RECHARGE -> tr("মোবাইল রিচার্জ", "Mobile recharge")
    DraftKind.QR_PAYMENT -> tr("QR পেমেন্ট", "QR payment")
    DraftKind.BILL -> tr("বিল পেমেন্ট", "Bill payment")
    DraftKind.GROUP -> tr("একসাথে কয়েকজনকে", "Group send")
    DraftKind.PURCHASE -> tr("কেনাকাটা", "Purchase")
    DraftKind.DONATION -> tr("দান", "Donation")
    DraftKind.ADD_MONEY -> tr("অ্যাড মানি", "Add money")
    DraftKind.BANK -> tr("ব্যাংকে পাঠানো", "Transfer to bank")
    DraftKind.CASH_OUT -> tr("ক্যাশ আউট", "Cash out")
    DraftKind.LOAN -> tr("লোন", "Loan")
    DraftKind.LOAN_REPAY -> tr("লোন শোধ", "Loan repayment")
    DraftKind.SAVINGS -> tr("সঞ্চয়ে জমা", "Savings deposit")
    DraftKind.SAVINGS_OUT -> tr("সঞ্চয় তোলা", "Close savings")
}

/** Something to know before saying yes that isn't a warning, such as money that will wait for its receiver. */
@Composable
fun InfoNotice(text: String, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, MaterialTheme.shapes.large, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.HourglassTop, null)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** The fraud warning. Never colour alone: an icon and the words carry the meaning. */
@Composable
fun RiskNotice(risk: Risk, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (risk.level) {
        RiskLevel.DANGER, RiskLevel.BLOCKED -> scheme.errorContainer to scheme.onErrorContainer
        RiskLevel.CAUTION -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        else -> scheme.surfaceContainerHighest to scheme.onSurface
    }
    Surface(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, MaterialTheme.shapes.large, container, content) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.Warning, tr("সতর্কতা", "Warning"))
            Text(risk.text(LocalLang.current), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Shows the draft's own data, used by both the chat and the manual flows. */
@Composable
fun ConfirmCard(draft: Draft, enabled: Boolean, loading: Boolean, onConfirm: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    OmniCard(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(draftTitle(draft.kind), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(BanglaFormat.money(draft.amount, lang), style = MaterialTheme.typography.displaySmallEmphasized, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(8.dp))
        val bill = draft.bill
        val order = draft.order
        val bank = draft.bank
        val agent = draft.agent
        val loan = draft.loan
        val plan = draft.savings
        if (loan != null) {
            LabelValue(tr("ব্যাংক", "Bank"), draft.name(lang))
            if (draft.kind == DraftKind.LOAN) {
                LabelValue(tr("মেয়াদ", "Term"), BanglaFormat.digits("${loan.months}", lang) + tr(" মাস", if (loan.months == 1) " month" else " months"))
                LabelValue(tr("সুদ", "Interest"), "${BanglaFormat.money(loan.interest, lang)} (${tr("বছরে ${percent(loan.ratePermille, lang)}", "${percent(loan.ratePermille, lang)} a year")})")
                LabelValue(tr("মোট শোধ", "Total to repay"), BanglaFormat.money(loan.total, lang))
                LabelValue(tr("মাসিক কিস্তি", "Each month"), BanglaFormat.money(loan.instalment, lang))
            } else {
                LabelValue(tr("আজ পুরো শোধে লাগে", "Settles it today"), BanglaFormat.money(loan.payoff, lang))
                LabelValue(tr("এরপর বাকি", "Left after this"), BanglaFormat.money((loan.payoff - draft.amount).coerceAtLeast(0), lang))
            }
        } else if (plan != null) {
            LabelValue(tr("ব্যাংক", "Bank"), draft.name(lang))
            LabelValue(tr("সঞ্চয়", "Plan"), if (plan.status == "new") plan.name(lang) else plan.title(lang))
            if (draft.kind == DraftKind.SAVINGS_OUT) {
                LabelValue(tr("জমা করেছেন", "Put in"), BanglaFormat.money(plan.paid, lang))
                LabelValue(tr("মুনাফা", "Profit"), BanglaFormat.money(plan.profitNow, lang))
                if (!plan.matured) InfoNotice(tr("মেয়াদের আগে বন্ধ করলে এখন পর্যন্ত মুনাফার একটা অংশ পাবেন।", "Closing before the end pays only part of the profit so far."))
            } else {
                if (plan.dps) LabelValue(tr("কিস্তি", "Instalment"), BanglaFormat.digits("${plan.paidCount + 1}/${plan.months}", lang))
                else LabelValue(tr("মেয়াদ", "Term"), BanglaFormat.digits("${plan.months}", lang) + tr(" মাস", " months"))
                LabelValue(tr("মুনাফা", "Profit"), tr("বছরে ", "") + percent(plan.ratePermille, lang) + tr("", " a year"))
                LabelValue(tr("শেষে পাবেন", "At the end"), BanglaFormat.money(plan.maturityValue, lang))
            }
        } else if (bank != null) {
            LabelValue(tr("ব্যাংক", "Bank"), bank.name(lang))
            LabelValue(if (draft.kind == DraftKind.ADD_MONEY) tr("কোথা থেকে", "From") else tr("কোথায়", "To"), bank.source(draft.source == "card", lang))
        } else if (agent != null) {
            LabelValue(tr("এজেন্ট", "Agent"), agent.name(lang))
            LabelValue(tr("এলাকা", "Area"), agent.area(lang))
            LabelValue(tr("নম্বর", "Number"), BanglaFormat.digits(draft.phone, lang))
        } else if (order != null) {
            LabelValue(tr("কী", "What"), order.detail(lang))
            LabelValue(tr("বিক্রেতা", "Seller"), order.seller(lang))
            LabelValue(tr("নম্বর", "Number"), BanglaFormat.digits(draft.phone, lang))
        } else if (draft.kind == DraftKind.GROUP) {
            draft.parts.forEach { p -> LabelValue(BanglaFormat.digits(p.payee(lang), lang), BanglaFormat.money(p.amount, lang)) }
        } else if (bill != null) {
            LabelValue(tr("কোম্পানি", "Company"), bill.biller.name(lang))
            LabelValue(bill.biller.number(lang), BanglaFormat.digits(bill.account, lang))
            LabelValue(tr("গ্রাহক", "Customer"), bill.customer(lang))
            LabelValue(tr("মাস", "Month"), bill.month(lang))
        } else {
            if (draft.name(lang) != draft.phone) LabelValue(tr("প্রাপক", "To"), draft.name(lang))
            LabelValue(tr("নম্বর", "Number"), BanglaFormat.digits(draft.phone, lang))
            draft.operator?.let { LabelValue(tr("অপারেটর", "Operator"), lang.pick(it.bn, it.en)) }
            draft.note?.let { LabelValue(tr("নোট", "Note"), it) }
        }
        if (draft.risk.fee > 0) {
            LabelValue(tr("চার্জ", "Fee"), BanglaFormat.money(draft.risk.fee, lang))
            LabelValue(tr("মোট কাটা যাবে", "Total taken"), BanglaFormat.money(draft.total, lang))
        } else if (loan == null && plan == null) LabelValue(tr("চার্জ", "Fee"), tr("ফ্রি", "Free"))
        draft.risk.takeIf { it.text(lang).isNotEmpty() }?.let { Spacer(Modifier.height(12.dp)); RiskNotice(it) }
        if (draft.risk.held) { Spacer(Modifier.height(12.dp)); InfoNotice(draft.waits(lang).trim()) }
        Spacer(Modifier.height(16.dp))
        YesNo(tr("কনফার্ম", "Confirm"), onConfirm, tr("বাতিল", "Cancel"), onCancel, enabled = enabled, loading = loading)
    }
}

/** Springs out of a point into a sunny shape, then the tick draws itself. */
@Composable
fun SuccessCheck(size: Dp, modifier: Modifier = Modifier) {
    val spring = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    val effects = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    val still = LocalReducedMotion.current
    val grow = remember { Animatable(if (still) 1f else 0f) }
    val tick = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { launch { grow.animateTo(1f, spring) }; delay(150); tick.animateTo(1f, effects) }
    val mark = MaterialTheme.colorScheme.onPrimary
    val path = remember { Path() }
    val partial = remember { Path() }
    val measure = remember { PathMeasure() }
    Canvas(
        modifier.size(size).graphicsLayer { scaleX = grow.value; scaleY = grow.value; rotationZ = (1 - grow.value) * -90f }
            .background(MaterialTheme.colorScheme.primary, MaterialShapes.Cookie12Sided.toShape()),
    ) {
        val w = this.size.width
        path.reset(); path.moveTo(w * 0.31f, w * 0.52f); path.lineTo(w * 0.45f, w * 0.65f); path.lineTo(w * 0.69f, w * 0.38f)
        measure.setPath(path, false)
        partial.reset()
        if (tick.value > 0f && measure.getSegment(0f, measure.length * tick.value, partial, true)) drawPath(partial, mark, style = Stroke(w * 0.075f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun SuccessCard(txn: Txn, newBalance: Long, modifier: Modifier = Modifier, more: List<Txn> = emptyList(), missed: List<String> = emptyList(), fee: Long = 0) {
    val lang = LocalLang.current
    OmniCard(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            SuccessCheck(112.dp, Modifier.padding(vertical = 8.dp))
            Text(tr("সফল হয়েছে!", "Success!"), style = MaterialTheme.typography.titleLargeEmphasized, color = MaterialTheme.colorScheme.primary)
            Text(BanglaFormat.money(txn.amount + more.sumOf { it.amount }, lang), style = MaterialTheme.typography.displaySmallEmphasized)
        }
        Spacer(Modifier.height(8.dp))
        if (more.isNotEmpty()) {  // a group send: who got what
            (listOf(txn) + more).forEach { t -> LabelValue(BanglaFormat.digits(t.name(lang), lang), BanglaFormat.money(t.amount, lang)) }
            if (missed.isNotEmpty()) { Spacer(Modifier.height(12.dp)); InfoNotice(tr("যায়নি: ", "Not sent: ") + missed.joinToString(", ")) }
        } else {
            LabelValue(if (txn.type.isCredit) tr("কোথা থেকে", "From") else if (txn.type == TxnType.CASH_OUT) tr("এজেন্ট", "Agent") else tr("প্রাপক", "To"), BanglaFormat.digits(txn.name(lang), lang))
            if (fee > 0) { LabelValue(tr("চার্জ", "Fee"), BanglaFormat.money(fee, lang)); LabelValue(tr("মোট কাটা হয়েছে", "Total taken"), BanglaFormat.money(txn.amount + fee, lang)) }
            if (txn.type in setOf(TxnType.ADD_MONEY, TxnType.BANK)) txn.note?.let { LabelValue(if (txn.note?.startsWith("Card") == true) tr("কার্ড", "Card") else tr("হিসাব", "Account"), BanglaFormat.digits(it, lang)) }
            else if (txn.type in setOf(TxnType.LOAN, TxnType.LOAN_REPAY, TxnType.SAVINGS, TxnType.SAVINGS_OUT)) txn.note?.let { LabelValue(planLabel(txn.type), it) }
            else if (txn.type == TxnType.REMITTANCE) txn.note?.let { LabelValue(tr("বিনিময়", "Exchange"), BanglaFormat.digits(it, lang)) }
            else if (txn.type == TxnType.BILL) txn.note?.let { LabelValue(tr("হিসাব নম্বর", "Account"), BanglaFormat.digits(it, lang)) }
            else if (txn.type == TxnType.PURCHASE) txn.note?.let { LabelValue(tr("কোড", "Code"), it, big = true, spoken = com.jumergeconflict.omnipay.agent.StoreTools.spell(it, lang)) }
            else if (txn.name(lang) != txn.phone) LabelValue(tr("নম্বর", "Number"), BanglaFormat.digits(txn.phone, lang))
            LabelValue(tr("রেফারেন্স", "Reference"), txn.id)
        }
        LabelValue(tr("নতুন ব্যালান্স", "New balance"), BanglaFormat.money(newBalance, lang))
        (listOf(txn) + more).firstNotNullOfOrNull { waitingText(it) }?.let { Spacer(Modifier.height(12.dp)); InfoNotice(it) }
    }
}
