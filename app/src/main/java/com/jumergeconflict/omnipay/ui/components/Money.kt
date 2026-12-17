package com.jumergeconflict.omnipay.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CallMade
import androidx.compose.material.icons.rounded.CallReceived
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.security.Draft
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.Risk
import com.jumergeconflict.omnipay.security.RiskLevel
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat

/** Counts from the previous value to the new one. TalkBack always reads the final value. */
@Composable
fun AnimatedMoney(amount: Long, style: TextStyle, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    var from by rememberSaveable { mutableLongStateOf(0L) }
    var shown by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(amount) {
        from = shown
        Animatable(0f).animateTo(1f, tween(800, easing = LinearOutSlowInEasing)) {
            shown = if (value >= 1f) amount else from + ((amount - from) * value.toDouble()).toLong()
        }
        shown = amount
    }
    Text(BanglaFormat.money(shown, lang), style = style, maxLines = 1, modifier = modifier.clearAndSetSemantics { contentDescription = BanglaFormat.money(amount, lang) })
}

@Composable
fun BalanceCard(balance: Long?, modifier: Modifier = Modifier) {
    OmniCard(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, color = MaterialTheme.colorScheme.primaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("বর্তমান ব্যালান্স", "Current balance"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                AnimatedMoney(balance ?: 0L, MaterialTheme.typography.displaySmall.copy(color = MaterialTheme.colorScheme.onPrimaryContainer))
            }
            IconBadge(Icons.Rounded.AccountBalanceWallet, container = MaterialTheme.colorScheme.primary, tint = MaterialTheme.colorScheme.onPrimary, size = 56.dp)
        }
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
fun TxnRow(txn: Txn, onClick: (() -> Unit)? = null) {
    val lang = LocalLang.current
    val money = BanglaFormat.money(txn.amount, lang)
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClickLabel = tr("বিস্তারিত দেখুন", "See details"), onClick = onClick) else Modifier)
            .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        val credit = txn.type.isCredit
        IconBadge(
            txn.type.icon, size = 44.dp,
            container = if (credit) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            tint = if (credit) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Text(BanglaFormat.digits(txn.name(lang), lang), style = MaterialTheme.typography.titleSmall)
            Text("${lang.pick(txn.type.bn, txn.type.en)} · ${BanglaFormat.dateTime(txn.timestamp, lang)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text((if (credit) "+" else "-") + money, style = MaterialTheme.typography.titleMedium, color = if (credit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }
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
        else -> scheme.surfaceContainerHigh to scheme.onSurface
    }
    Surface(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, RoundedCornerShape(16.dp), container, content) {
        Row(Modifier.padding(12.dp), Arrangement.spacedBy(12.dp)) {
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
            Text(BanglaFormat.money(draft.amount, lang), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(8.dp))
        if (draft.name(lang) != draft.phone) LabelValue(tr("প্রাপক", "To"), draft.name(lang))
        LabelValue(tr("নম্বর", "Number"), BanglaFormat.digits(draft.phone, lang))
        draft.operator?.let { LabelValue(tr("অপারেটর", "Operator"), lang.pick(it.bn, it.en)) }
        draft.note?.let { LabelValue(tr("নোট", "Note"), it) }
        LabelValue(tr("চার্জ", "Fee"), tr("ফ্রি", "Free"))
        draft.risk?.takeIf { it.text(lang).isNotEmpty() }?.let { Spacer(Modifier.height(12.dp)); RiskNotice(it) }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SecondaryButton(tr("বাতিল", "Cancel"), onCancel, Modifier.weight(1f), enabled && !loading)
            PrimaryButton(tr("কনফার্ম", "Confirm"), onConfirm, Modifier.weight(1f), enabled, loading)
        }
    }
}

/** A check mark that draws itself: first the circle, then the tick. */
@Composable
fun SuccessCheck(size: Dp, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(900, delayMillis = 100, easing = FastOutSlowInEasing)) }
    val ring = MaterialTheme.colorScheme.primary
    val fill = MaterialTheme.colorScheme.primaryContainer
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val stroke = Stroke(w * 0.07f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val circle = (progress.value / 0.6f).coerceAtMost(1f)
        val tick = ((progress.value - 0.5f) / 0.5f).coerceIn(0f, 1f)
        drawCircle(fill, radius = w / 2 * circle)
        drawArc(ring, -90f, 360f * circle, false, Offset(w * 0.05f, w * 0.05f), androidx.compose.ui.geometry.Size(w * 0.9f, w * 0.9f), style = stroke)
        val path = Path().apply { moveTo(w * 0.29f, w * 0.52f); lineTo(w * 0.44f, w * 0.66f); lineTo(w * 0.71f, w * 0.37f) }
        val measure = PathMeasure().apply { setPath(path, false) }
        val partial = Path()
        if (tick > 0f && measure.getSegment(0f, measure.length * tick, partial, true)) drawPath(partial, ring, style = stroke)
    }
}

@Composable
fun SuccessCard(txn: Txn, newBalance: Long, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    OmniCard(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            SuccessCheck(88.dp)
            Text(tr("সফল হয়েছে!", "Success!"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Text(BanglaFormat.money(txn.amount, lang), style = MaterialTheme.typography.displaySmall)
        }
        Spacer(Modifier.height(8.dp))
        LabelValue(tr("প্রাপক", "To"), BanglaFormat.digits(txn.name(lang), lang))
        if (txn.name(lang) != txn.phone) LabelValue(tr("নম্বর", "Number"), BanglaFormat.digits(txn.phone, lang))
        LabelValue(tr("রেফারেন্স", "Reference"), txn.id)
        LabelValue(tr("নতুন ব্যালান্স", "New balance"), BanglaFormat.money(newBalance, lang))
    }
}
