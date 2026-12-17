package com.jumergeconflict.omnipay.ui.screens.notifications

import androidx.compose.ui.semantics.contentDescription
import com.jumergeconflict.omnipay.ui.components.rememberTouch
import com.jumergeconflict.omnipay.ui.components.hideMoney
import com.jumergeconflict.omnipay.ui.components.MoneyEye
import com.jumergeconflict.omnipay.ui.components.RoundButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Badge
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.ui.components.EmptyState
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.cardColor
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import kotlinx.coroutines.launch

@Composable
fun NotificationsScreen(c: AppContainer, onBack: () -> Unit) {
    val lang = LocalLang.current
    val scope = rememberCoroutineScope()
    val notices by c.notices.notices.collectAsStateWithLifecycle(null)
    val shown by c.ui.moneyShown.collectAsStateWithLifecycle()
    val hidden = tr("লুকানো", "hidden")
    val unread = notices.orEmpty().count { !it.read }
    ScreenSummary(
        c.ui,
        tr("নোটিফিকেশন স্ক্রিন, ${BanglaFormat.toBangla("$unread")}টা নতুন। ", "Notifications, $unread new. ") + notices?.firstOrNull()?.let { lang.pick(it.bodyBn, it.bodyEn) }.orEmpty(),
    )
    val count = if (unread > 0) tr("${BanglaFormat.toBangla("$unread")}টা নতুন", "$unread new") else tr("সব পড়া হয়েছে", "All read")
    OmniScaffold(Screen.NOTIFICATIONS.title(lang), onBack, tall = true, subtitle = count, actions = {
        MoneyEye(c.ui)
        if (unread > 0) RoundButton(Icons.Rounded.DoneAll, tr("সব পড়া হয়েছে", "Mark all as read"), { scope.launch { c.notices.markRead() } })
    }) { padding ->
        val list = notices ?: return@OmniScaffold
        if (list.isEmpty()) EmptyState(tr("কোনো নোটিফিকেশন নেই", "No notifications"))
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 112.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            itemsIndexed(list, key = { _, it -> it.id }) { i, n ->
                val state = if (n.read) tr("পড়া হয়েছে", "Read") else tr("নতুন", "New")
                SegmentedListItem(
                    { scope.launch { c.notices.markRead(listOf(n.id)) } }, ListItemDefaults.segmentedShapes(i, list.size), Modifier.semantics { stateDescription = state },
                    colors = ListItemDefaults.segmentedColors(containerColor = cardColor), interactionSource = rememberTouch(),
                    leadingContent = { IconBadge(Icons.Rounded.Notifications, container = if (n.read) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.primaryContainer) },
                    trailingContent = if (n.read) null else ({ Badge(containerColor = MaterialTheme.colorScheme.primary) }),
                    supportingContent = {
                        Column {
                            val body = lang.pick(n.bodyBn, n.bodyEn)
                            if (shown) Text(body) else Text(hideMoney(body), Modifier.semantics { contentDescription = hideMoney(body, hidden) })
                            Text(BanglaFormat.dateTime(n.timestamp, lang), style = MaterialTheme.typography.bodySmall)
                        }
                    },
                ) { Text(lang.pick(n.titleBn, n.titleEn), style = if (n.read) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleSmallEmphasized) }
            }
        }
    }
}
