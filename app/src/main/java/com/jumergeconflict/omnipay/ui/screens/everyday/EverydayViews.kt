package com.jumergeconflict.omnipay.ui.screens.everyday

import com.jumergeconflict.omnipay.ui.theme.LocalReducedMotion
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Redeem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jumergeconflict.omnipay.data.Limit
import com.jumergeconflict.omnipay.data.Offer
import com.jumergeconflict.omnipay.data.Schedule
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.ListGroup
import com.jumergeconflict.omnipay.ui.components.ListRow
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat

/** Repeating payments, the due ones marked. [trailing] adds the buttons of the row, if any. */
@Composable
fun ScheduleList(items: List<Schedule>, title: String? = null, trailing: (@Composable (Schedule) -> Unit)? = null) {
    val lang = LocalLang.current
    ListGroup(items.map { s ->
        { shapes ->
            ListRow(
                shapes, BanglaFormat.digits(s.name(lang), lang),
                supporting = listOf(
                    BanglaFormat.money(s.amount, lang), s.every(lang),
                    if (s.due) tr("আজ দেওয়ার দিন", "Due today") else tr("পরেরটা ", "Next ") + BanglaFormat.date(s.nextDue, lang),
                ).joinToString(" · "),
                leading = { IconBadge(Icons.Rounded.EventRepeat, container = if (s.due) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer) },
                trailing = trailing?.let { { it(s) } },
            )
        }
    }, title = title)
}

/** What is left of each limit today and this month. The bar is only a picture of the words beside it. */
@Composable
fun LimitList(items: List<Limit>) {
    val lang = LocalLang.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.forEach { l ->
            OmniCard(Modifier.fillMaxWidth()) {
                Text(l.name(lang), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Usage(tr("আজ", "Today"), l.dayUsed, l.day)
                Usage(tr("এই মাসে", "This month"), l.monthUsed, l.month)
                Text(
                    tr("একবারে সর্বোচ্চ ", "At most ") + BanglaFormat.money(l.perPayment, lang) + tr("। আজ ${BanglaFormat.toBangla("${l.dayCountUsed}")}টা হয়েছে, ${BanglaFormat.toBangla("${l.dayCount}")}টা পর্যন্ত হয়।", " at a time. ${l.dayCountUsed} of ${l.dayCount} payments today."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Usage(label: String, used: Long, of: Long) {
    val lang = LocalLang.current
    val left = (of - used).coerceAtLeast(0)
    val words = "$label: " + tr("বাকি ${BanglaFormat.money(left, lang)}, ${BanglaFormat.money(of, lang)}-এর মধ্যে", "${BanglaFormat.money(left, lang)} left of ${BanglaFormat.money(of, lang)}")
    Column(Modifier.padding(top = 8.dp).semantics(mergeDescendants = true) { contentDescription = words }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(words, Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.bodyMedium)
        val share = { if (of == 0L) 1f else (used.toFloat() / of).coerceIn(0f, 1f) }
        // The wave keeps moving, so with reduced motion the bar is a plain one.
        if (LocalReducedMotion.current) LinearProgressIndicator(share, Modifier.fillMaxWidth().clearAndSetSemantics { })
        else LinearWavyProgressIndicator(share, Modifier.fillMaxWidth().clearAndSetSemantics { })
    }
}

/** Cashback offers, each with whether it was had this time. */
@Composable
fun OfferList(items: List<Offer>) {
    val lang = LocalLang.current
    ListGroup(items.map { o ->
        { shapes ->
            ListRow(
                shapes, o.text(lang),
                supporting = if (o.used) tr("এবার পেয়ে গেছেন", "Already had this time") else tr("চালু আছে, কিছু করতে হবে না", "On: nothing to do but pay"),
                leading = { IconBadge(Icons.Rounded.Redeem, container = MaterialTheme.colorScheme.tertiaryContainer) },
                trailing = if (o.used) ({ Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary) }) else null,
            )
        }
    })
}

/** A short line under a heading, for screens that need to say what something does. */
@Composable
fun Explainer(text: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
