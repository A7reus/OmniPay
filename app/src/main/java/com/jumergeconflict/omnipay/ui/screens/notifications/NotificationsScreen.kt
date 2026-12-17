package com.jumergeconflict.omnipay.ui.screens.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.jumergeconflict.omnipay.ui.components.OmniCard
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
    val unread = notices.orEmpty().count { !it.read }
    ScreenSummary(
        c.ui,
        tr("নোটিফিকেশন স্ক্রিন, ${BanglaFormat.toBangla("$unread")}টা নতুন। ", "Notifications, $unread new. ") + notices?.firstOrNull()?.let { lang.pick(it.bodyBn, it.bodyEn) }.orEmpty(),
    )
    OmniScaffold(Screen.NOTIFICATIONS.title(lang), onBack, actions = {
        if (unread > 0) IconButton({ scope.launch { c.notices.markRead() } }) { Icon(Icons.Rounded.DoneAll, tr("সব পড়া হয়েছে", "Mark all as read")) }
    }) { padding ->
        val list = notices ?: return@OmniScaffold
        if (list.isEmpty()) EmptyState(tr("কোনো নোটিফিকেশন নেই", "No notifications"))
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list, key = { it.id }) { n ->
                val state = if (n.read) tr("পড়া হয়েছে", "Read") else tr("নতুন", "New")
                OmniCard(
                    Modifier.fillMaxWidth().semantics { stateDescription = state }, padding = PaddingValues(16.dp),
                    color = if (n.read) MaterialTheme.colorScheme.surfaceContainerLow else cardColor,
                    onClick = { scope.launch { c.notices.markRead(listOf(n.id)) } },
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconBadge(
                            Icons.Rounded.Notifications, size = 40.dp,
                            container = if (n.read) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.primaryContainer,
                        )
                        Column {
                            Text(lang.pick(n.titleBn, n.titleEn), style = MaterialTheme.typography.titleSmall)
                            Text(lang.pick(n.bodyBn, n.bodyEn), style = MaterialTheme.typography.bodyMedium)
                            Text(BanglaFormat.dateTime(n.timestamp, lang), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
