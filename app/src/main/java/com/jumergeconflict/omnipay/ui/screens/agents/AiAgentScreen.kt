package com.jumergeconflict.omnipay.ui.screens.agents

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.agent.AgentRequests
import com.jumergeconflict.omnipay.data.AgentLink
import com.jumergeconflict.omnipay.data.AgentRequest
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.ListGroup
import com.jumergeconflict.omnipay.ui.components.ListRow
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.rememberAllowed
import com.jumergeconflict.omnipay.ui.components.rememberNotificationsAccess
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.components.YesNo
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** An AI app has no logo of its own here: only the first letter of its name, on a shape that marks it as an agent. */
@Composable
fun AgentBadge() = IconBadge(Icons.Rounded.Hub, container = MaterialTheme.colorScheme.tertiaryContainer, size = 48.dp, shape = MaterialShapes.Cookie6Sided.toShape())

/** What an AI app is waiting for, with the same words the app speaks, and its own yes and no. */
@Composable
fun AgentRequestCard(r: AgentRequest, text: String, enabled: Boolean, loading: Boolean, onAnswer: (Boolean) -> Unit) {
    val lang = LocalLang.current
    OmniCard(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            AgentBadge()
            Column(Modifier.weight(1f)) {
                Text(AgentRequests.title(r, lang), style = MaterialTheme.typography.titleMediumEmphasized)
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(16.dp))
        YesNo(tr("অনুমতি দিন", "Approve"), { onAnswer(true) }, tr("না", "Decline"), { onAnswer(false) }, enabled = enabled, loading = loading)
    }
}

@Composable
fun AiAgentScreen(c: AppContainer, onBack: () -> Unit) {
    val lang = LocalLang.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val links by c.agents.agents.collectAsStateWithLifecycle(emptyList())
    val requests by c.agents.requests.collectAsStateWithLifecycle(emptyList())
    val contacts by produceState(emptyMap<String, String>(), requests) { value = c.contacts.all().associate { it.phone to it.name(lang) } }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val notifications = rememberNotificationsAccess(c)
    val notificationsOn = rememberAllowed(c.notificationsAllowed)
    // Requests expire within minutes, so look again while this screen is open.
    LaunchedEffect(Unit) { while (true) { c.agents.poll(); delay(5_000) } }

    ScreenSummary(
        c.ui,
        tr("AI এজেন্ট স্ক্রিন। ", "AI agents screen. ") +
            (if (links.isEmpty()) tr("কোনো AI অ্যাপ কানেক্ট করা নেই। ", "No AI app is connected. ") else tr("কানেক্ট করা আছে: ${links.joinToString(", ") { it.name }}। ", "Connected: ${links.joinToString(", ") { it.name }}. ")) +
            (if (requests.isEmpty()) "" else tr("${BanglaFormat.digits(requests.size.toString(), lang)}টা অনুরোধ অপেক্ষায় আছে। বলুন \"এজেন্ট কী চায়\"। ", "${requests.size} request(s) are waiting. Say \"what does the agent want\". ")) +
            tr("নতুন অ্যাপ কানেক্ট করতে বলুন \"কীভাবে কানেক্ট করব\"।", "To connect a new app, say \"how do I connect an agent\"."),
    )

    fun answer(r: AgentRequest, yes: Boolean) {
        busy = r.id
        error = null
        scope.launch {
            val result = if (yes) c.tools.approveAgent(r.id) else c.tools.declineAgent(r.id)
            busy = null
            error = result.error?.text(lang)
            c.say(result.say.orEmpty())
        }
    }

    OmniScaffold(Screen.AI_AGENT.title(lang), onBack, tall = true) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(16.dp)) {
            Text(
                tr("Claude বা অন্য AI অ্যাপকে আপনার হয়ে ব্যালান্স দেখতে, লেনদেন খুঁজতে আর টাকা পাঠানোর অনুরোধ করতে দিন। প্রতিটা পেমেন্টে আপনার মুখ বা ফিঙ্গারপ্রিন্ট লাগবে।", "Let Claude or another AI app check your balance, look through your transactions and ask to send money for you. Every payment still needs your face or fingerprint."),
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ErrorText(error)
            if (requests.isNotEmpty()) {
                Text(tr("অপেক্ষায় আছে", "Waiting for you"), Modifier.padding(start = 16.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.primary)
                requests.forEach { r ->
                    AgentRequestCard(r, AgentRequests.describe(r, lang, r.receiver?.let { contacts[it] }), enabled = busy == null, loading = busy == r.id) { answer(r, it) }
                }
            }
            if (!notificationsOn) NotificationsCard(notifications.touch)
            ConnectCard(onCopy = {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("OmniPay MCP", AgentRequests.MCP_URL))
                c.say(lang.pick("ঠিকানাটা কপি করেছি।", "Copied the address."))
            }, onShare = {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, AgentRequests.MCP_URL), null))
            })
            if (links.isNotEmpty()) ListGroup(links.map { a -> { shapes -> LinkRow(shapes, a) } }, title = tr("কানেক্ট করা অ্যাপ", "Connected apps"))
            links.forEach { a ->
                SecondaryButton(tr("${a.name} ডিসকানেক্ট করুন", "Disconnect ${a.name}"), {
                    scope.launch {
                        error = c.agents.disconnect(a.id)?.text(lang)
                        if (error == null) c.say(lang.pick("${a.name} ডিসকানেক্ট করেছি।", "${a.name} is disconnected."))
                    }
                })
            }
        }
    }
}

/** Without notifications an AI app's request is only seen while OmniPay is open. */
@Composable
private fun NotificationsCard(onAllow: () -> Unit) {
    OmniCard(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.tertiaryContainer) {
        Text(tr("নোটিফিকেশন বন্ধ", "Notifications are off"), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(tr("চালু করলে OmniPay বন্ধ থাকলেও জানবেন, কোনো AI অ্যাপ আপনার অনুমতি চাইছে। না হলে অ্যাপ খুললে তবেই দেখবেন।", "Turn them on to know when an AI app is waiting for you, even while OmniPay is closed. Otherwise you'll only see it when you open the app."))
        Spacer(Modifier.height(16.dp))
        PrimaryButton(tr("নোটিফিকেশন চালু করুন", "Turn on notifications"), onAllow)
    }
}

@Composable
private fun LinkRow(shapes: androidx.compose.material3.ListItemShapes, a: AgentLink) {
    val lang = LocalLang.current
    val scopes = a.scopes.joinToString(", ") { lang.pick(it.bn, it.en) }
    val used = a.lastUsedAt?.let { tr("শেষ ব্যবহার ${BanglaFormat.dateTime(it, lang)}", "Last used ${BanglaFormat.dateTime(it, lang)}") } ?: tr("এখনো ব্যবহার হয়নি", "Not used yet")
    ListRow(shapes, a.name, supporting = "$scopes\n$used", leading = { AgentBadge() })
}

@Composable
private fun ConnectCard(onCopy: () -> Unit, onShare: () -> Unit) {
    val lang = LocalLang.current
    OmniCard(Modifier.fillMaxWidth()) {
        Text(tr("নতুন AI অ্যাপ কানেক্ট করুন", "Connect an AI app"), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(AgentRequests.connectSteps(lang).substringBefore(AgentRequests.MCP_URL).trimEnd(' ', ':', '：'), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Text(AgentRequests.MCP_URL, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(8.dp))
        Text(AgentRequests.connectSteps(lang).substringAfter(AgentRequests.MCP_URL).trimStart('।', '.', ' '), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(tr("কপি", "Copy"), onCopy, Modifier.weight(1f), icon = Icons.Rounded.ContentCopy)
            SecondaryButton(tr("শেয়ার", "Share"), onShare, Modifier.weight(1f), icon = Icons.Rounded.Share)
        }
    }
}
