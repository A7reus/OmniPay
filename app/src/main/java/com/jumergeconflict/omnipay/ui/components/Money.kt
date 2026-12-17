package com.jumergeconflict.omnipay.ui.components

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
import androidx.compose.material.icons.rounded.Info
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
    var from by rememberSaveable { mutableLongStateOf(0L) }
    var shown by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(amount) {
        from = shown
        Animatable(0f).animateTo(1f, spec) {
            shown = if (value >= 1f) amount else from + ((amount - from) * value.toDouble()).toLong()
        }
        shown = amount
    }
    Text(
        BanglaFormat.money(shown, lang), style = style.copy(lineHeight = 1.3.em), maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 20.sp, maxFontSize = style.fontSize),
        modifier = modifier.clearAndSetSemantics { contentDescription = BanglaFormat.money(amount, lang) },
    )
}

/** The most important thing in the app, so the largest type and the strongest container. */
@Composable
fun BalanceCard(balance: Long?, modifier: Modifier = Modifier) {
    OmniCard(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, color = MaterialTheme.colorScheme.primaryContainer,
        shape = MaterialTheme.shapes.extraLargeIncreased, padding = PaddingValues(24.dp, 20.dp),
    ) {
        Text(tr("বর্তমান ব্যালান্স", "Current balance"), style = MaterialTheme.typography.titleMedium)
        AnimatedMoney(balance ?: 0L, MaterialTheme.typography.displayMediumEmphasized)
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
fun TxnRow(txn: Txn, shapes: ListItemShapes, onClick: (() -> Unit)? = null) {
    val lang = LocalLang.current
    val credit = txn.type.isCredit
    ListRow(
        shapes, BanglaFormat.digits(txn.name(lang), lang), supporting = "${lang.pick(txn.type.bn, txn.type.en)} · ${BanglaFormat.dateTime(txn.timestamp, lang).substringBefore(',')}", // the time is in the details
        leading = { IconBadge(txn.type.icon, container = if (credit) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest) },
        trailing = {
            Text(
                (if (credit) "+" else "-") + BanglaFormat.money(txn.amount, lang), style = MaterialTheme.typography.titleMediumEmphasized,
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
            Icon(if (risk.level == RiskLevel.UNKNOWN) Icons.Rounded.Info else Icons.Rounded.Warning, tr("সতর্কতা", "Warning"))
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
        draft.risk?.takeIf { it.text(lang).isNotEmpty() }?.let { Spacer(Modifier.height(12.dp)); RiskNotice(it) }
        Spacer(Modifier.height(16.dp))
        YesNo(tr("কনফার্ম", "Confirm"), onConfirm, tr("বাতিল", "Cancel"), onCancel, enabled = enabled, loading = loading)
    }
}

/** Springs out of a point into a sunny shape, then the tick draws itself. */
@Composable
fun SuccessCheck(size: Dp, modifier: Modifier = Modifier) {
    val spring = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    val effects = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    val grow = remember { Animatable(0f) }
    val tick = remember { Animatable(0f) }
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
fun SuccessCard(txn: Txn, newBalance: Long, modifier: Modifier = Modifier) {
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
        LabelValue(tr("নতুন ব্যালান্স", "New balance"), BanglaFormat.money(newBalance, lang))
    }
}
