package com.jumergeconflict.omnipay.ui.components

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
import com.jumergeconflict.omnipay.data.TxnType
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

/** Stands in for an amount that nobody has asked to see. The same length every time, so it gives nothing away. */
const val HIDDEN = "৳ ••••"
private val AMOUNT = Regex("""৳\s*[\d০-৯][\d০-৯,.]*""")

/** Hides every amount inside a sentence. */
fun hideMoney(text: String, with: String = HIDDEN): String = AMOUNT.replace(text) { m -> with + if (m.value.last() in ",.") m.value.last() else "" }

/** Shows and hides every amount in the app at once. */
@Composable
fun MoneyEye(ui: UiController) {
    val shown by ui.moneyShown.collectAsStateWithLifecycle()
    RoundButton(if (shown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (shown) tr("টাকার অঙ্ক লুকান", "Hide amounts") else tr("টাকার অঙ্ক দেখান", "Show amounts"), { ui.moneyShown.value = !shown })
}

/** The most important thing in the app, so the largest type and the strongest container. With [ui] the amount is hidden until it is tapped. */
@Composable
fun BalanceCard(balance: Long?, modifier: Modifier = Modifier, ui: UiController? = null, note: String? = null) {
    val lang = LocalLang.current
    val shown = ui == null || ui.moneyShown.collectAsStateWithLifecycle().value
    val touch = rememberTouch()
    val label = tr("বর্তমান ব্যালান্স", "Current balance")
    val state = if (shown) BanglaFormat.money(balance ?: 0, lang) else tr("লুকানো আছে", "hidden")
    val action = if (shown) tr("লুকান", "hide it") else tr("দেখান", "show it")
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val content: @Composable ColumnScope.() -> Unit = {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (ui != null) Icon(if (shown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null)
        }
        AnimatedContent(shown, transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) }, label = "balance") { show ->
            if (show) AnimatedMoney(balance ?: 0L, MaterialTheme.typography.displayMediumEmphasized)
            else Text(HIDDEN, style = MaterialTheme.typography.displayMediumEmphasized.copy(lineHeight = 1.3.em), maxLines = 1)
        }
        if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium)
    }
    val color = MaterialTheme.colorScheme.primaryContainer
    val shape = MaterialTheme.shapes.extraLargeIncreased
    val padding = PaddingValues(24.dp, 20.dp)
    if (ui == null) OmniCard(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, color = color, shape = shape, padding = padding, content = content)
    else Card(
        { ui.moneyShown.value = !shown }, modifier.fillMaxWidth().bouncy(touch, 0.97f).clearAndSetSemantics {
            contentDescription = listOfNotNull(label, note).joinToString(". "); stateDescription = state; role = Role.Button
            onClick(action) { ui.moneyShown.value = !ui.moneyShown.value; true }
        }, shape = shape, colors = CardDefaults.cardColors(color, contentColorFor(color)), interactionSource = touch,
    ) { Column(Modifier.padding(padding), content = content) }
}

/** The balance in a line of small text, for screens where an amount is chosen. Tap to show or hide it. */
@Composable
fun BalanceLine(balance: Long, ui: UiController) {
    val lang = LocalLang.current
    val shown by ui.moneyShown.collectAsStateWithLifecycle()
    val state = if (shown) BanglaFormat.money(balance, lang) else tr("লুকানো আছে", "hidden")
    val label = tr("ব্যালান্স", "Balance")
    TextButton({ ui.moneyShown.value = !shown }, ButtonDefaults.shapes(), Modifier.heightIn(min = 48.dp).semantics { stateDescription = state }, interactionSource = rememberTouch()) {
        Text("$label ${if (shown) BanglaFormat.money(balance, lang) else HIDDEN}", Modifier.clearAndSetSemantics { contentDescription = label }, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(8.dp))
        Icon(if (shown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null, Modifier.size(20.dp))
    }
}

val TxnType.icon
    get() = when (this) {
        TxnType.SENT -> Icons.Rounded.CallMade
        TxnType.RECEIVED -> Icons.Rounded.CallReceived
        TxnType.RECHARGE -> Icons.Rounded.PhoneAndroid
        TxnType.PAYMENT -> Icons.Rounded.Storefront
    }

@Composable
fun TxnRow(txn: Txn, shapes: ListItemShapes, shown: Boolean = true, onClick: (() -> Unit)? = null) {
    val hidden = tr("টাকার অঙ্ক লুকানো আছে", "Amount hidden")
    val lang = LocalLang.current
    val credit = txn.type.isCredit
    ListRow(
        shapes, BanglaFormat.digits(txn.name(lang), lang), supporting = "${lang.pick(txn.type.bn, txn.type.en)} · ${BanglaFormat.dateTime(txn.timestamp, lang).substringBefore(',')}", // the time is in the details
        leading = { IconBadge(txn.type.icon, container = if (credit) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest) },
        trailing = {
            Text(
                (if (credit) "+" else "-") + if (shown) BanglaFormat.money(txn.amount, lang) else HIDDEN, if (shown) Modifier else Modifier.semantics { contentDescription = hidden }, style = MaterialTheme.typography.titleMediumEmphasized,
                color = if (credit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        },
        onClickLabel = tr("বিস্তারিত দেখুন", "See details"), onClick = onClick,
    )
}

@Composable
fun draftTitle(kind: DraftKind) = when (kind) {
    DraftKind.SEND -> tr("টাকা পাঠানো", "Send money")
    DraftKind.RECHARGE -> tr("মোবাইল রিচার্জ", "Mobile recharge")
    DraftKind.QR_PAYMENT -> tr("QR পেমেন্ট", "QR payment")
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
        if (draft.name(lang) != draft.phone) LabelValue(tr("প্রাপক", "To"), draft.name(lang))
        LabelValue(tr("নম্বর", "Number"), BanglaFormat.digits(draft.phone, lang))
        draft.operator?.let { LabelValue(tr("অপারেটর", "Operator"), lang.pick(it.bn, it.en)) }
        draft.note?.let { LabelValue(tr("নোট", "Note"), it) }
        LabelValue(tr("চার্জ", "Fee"), tr("ফ্রি", "Free"))
        draft.risk.takeIf { it.text(lang).isNotEmpty() }?.let { Spacer(Modifier.height(12.dp)); RiskNotice(it) }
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
fun SuccessCard(txn: Txn, newBalance: Long, modifier: Modifier = Modifier, ui: UiController? = null) {
    val lang = LocalLang.current
    OmniCard(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            SuccessCheck(112.dp, Modifier.padding(vertical = 8.dp))
            Text(tr("সফল হয়েছে!", "Success!"), style = MaterialTheme.typography.titleLargeEmphasized, color = MaterialTheme.colorScheme.primary)
            Text(BanglaFormat.money(txn.amount, lang), style = MaterialTheme.typography.displaySmallEmphasized)
        }
        Spacer(Modifier.height(8.dp))
        LabelValue(tr("প্রাপক", "To"), BanglaFormat.digits(txn.name(lang), lang))
        if (txn.name(lang) != txn.phone) LabelValue(tr("নম্বর", "Number"), BanglaFormat.digits(txn.phone, lang))
        LabelValue(tr("রেফারেন্স", "Reference"), txn.id)
        if (ui == null) LabelValue(tr("নতুন ব্যালান্স", "New balance"), BanglaFormat.money(newBalance, lang))
        else Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { BalanceLine(newBalance, ui) }
    }
}
