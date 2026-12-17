package com.jumergeconflict.omnipay.ui.screens.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.ui.components.Avatar
import com.jumergeconflict.omnipay.ui.components.BalanceCard
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.MicButton
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat

@Composable
fun HomeScreen(c: AppContainer, open: (Screen) -> Unit, onMic: () -> Unit) {
    val lang = LocalLang.current
    val account by c.account.account.collectAsStateWithLifecycle(null)
    val notices by c.notices.notices.collectAsStateWithLifecycle(emptyList())
    val more by c.ui.moreExpanded.collectAsStateWithLifecycle()
    val unread = notices.count { !it.read }

    ScreenSummary(
        c.ui,
        tr(
            "আপনি হোম স্ক্রিনে আছেন। ব্যালান্স ${BanglaFormat.money(account?.balance ?: 0, lang)}। এখান থেকে টাকা পাঠাতে, রিচার্জ করতে, AI এজেন্ট দেখতে বা QR স্ক্যান করতে পারেন।",
            "You're on the home screen. Your balance is ${BanglaFormat.money(account?.balance ?: 0, lang)}. You can send money, recharge, see AI agents or scan a QR code.",
        ),
    )

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Avatar(account?.name(lang) ?: "O", 52.dp)
                Column {
                    Text(account?.name(lang).orEmpty(), style = MaterialTheme.typography.titleMedium)
                    Text(BanglaFormat.digits(account?.phone.orEmpty(), lang), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val bell = if (unread > 0) tr("নোটিফিকেশন, ${BanglaFormat.toBangla("$unread")}টা নতুন", "Notifications, $unread new") else tr("নোটিফিকেশন", "Notifications")
            IconButton({ open(Screen.NOTIFICATIONS) }, Modifier.size(52.dp).semantics { contentDescription = bell }) {
                BadgedBox({ if (unread > 0) Badge() }) { Icon(Icons.Rounded.Notifications, null, Modifier.size(28.dp)) }
            }
        }

        BalanceCard(account?.balance)

        TileRow(
            { Tile(tr("টাকা পাঠান", "Send money"), Icons.AutoMirrored.Rounded.Send, it) { open(Screen.SEND_MONEY) } },
            { Tile(tr("অ্যাকাউন্ট হেলথ", "Account health"), Icons.Rounded.MonitorHeart, it, soon = true) { open(Screen.ACCOUNT_HEALTH) } },
        )
        TileRow(
            { Tile(tr("AI এজেন্ট", "AI agent"), Icons.Rounded.SmartToy, it) { open(Screen.AI_AGENT) } },
            { Tile(tr("ক্রেডিট ডেটা ইমপোর্ট", "Import credit data"), Icons.Rounded.CloudDownload, it, soon = true) { open(Screen.IMPORT_CREDIT) } },
        )

        val moreState = if (more) tr("খোলা", "Expanded") else tr("বন্ধ", "Collapsed")
        TextButton({ c.ui.moreExpanded.value = !more }, Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp).semantics { stateDescription = moreState }) {
            Text(tr("আরও", "More"))
            Icon(if (more) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
        }
        AnimatedVisibility(more) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(12.dp)) {
                val m = Modifier.weight(1f).fillMaxHeight()
                Tile(tr("মোবাইল রিচার্জ", "Mobile recharge"), Icons.Rounded.PhoneAndroid, m) { open(Screen.MOBILE_RECHARGE) }
                Tile(tr("বিল পেমেন্ট", "Bill payment"), Icons.AutoMirrored.Rounded.ReceiptLong, m, soon = true) { open(Screen.BILL_PAYMENT) }
                Tile(tr("আমার QR", "My QR"), Icons.Rounded.QrCode2, m) { open(Screen.MY_QR) }
            }
        }

        OmniCard(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondaryContainer, onClick = onMic) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("ভয়েস নেভিগেশন চালু করুন", "Turn on voice navigation"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    Text(
                        tr("বলুন \"OmniPay, আমার ব্যালান্স কত?\"", "Say \"OmniPay, what's my balance?\""),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                // The whole card is the button for TalkBack, so the mic isn't announced twice.
                MicButton(onMic, Modifier.clearAndSetSemantics {}, size = 76.dp)
            }
        }
    }
}

@Composable
private fun TileRow(vararg tiles: @Composable (Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(12.dp)) {
        tiles.forEach { it(Modifier.weight(1f).fillMaxHeight()) }
    }
}

@Composable
private fun Tile(label: String, icon: ImageVector, modifier: Modifier, soon: Boolean = false, onClick: () -> Unit) {
    OmniCard(modifier, padding = PaddingValues(16.dp), onClick = onClick) {
        Box(Modifier.fillMaxWidth()) {
            IconBadge(icon)
            if (soon) Text(tr("শীঘ্রই", "Soon"), Modifier.align(Alignment.TopEnd), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
        }
        Text(label, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall)
    }
}
