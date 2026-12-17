package com.jumergeconflict.omnipay.ui.screens.agents

import android.annotation.SuppressLint
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.data.AgentConnection
import com.jumergeconflict.omnipay.data.AgentKind
import com.jumergeconflict.omnipay.data.AgentPermission
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.GroupRow
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.ListGroup
import com.jumergeconflict.omnipay.ui.components.ListRow
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PlainButton
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.components.Toggle
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import kotlinx.coroutines.launch

/** Uses res/drawable/<logoResource>.png once the team adds it; a neutral icon until then. */
@SuppressLint("DiscouragedApi")
@Composable
fun AgentLogo(agent: AgentKind) {
    val context = LocalContext.current
    val id = remember(agent) { context.resources.getIdentifier(agent.logoResource, "drawable", context.packageName) }
    if (id != 0) Image(painterResource(id), null, Modifier.size(48.dp).clip(CircleShape))
    else IconBadge(
        if (agent == AgentKind.GROKBOT) Icons.Rounded.AutoAwesome else Icons.Rounded.Hub,
        container = MaterialTheme.colorScheme.tertiaryContainer, size = 48.dp,
        shape = (if (agent == AgentKind.GROKBOT) MaterialShapes.Clover4Leaf else MaterialShapes.Cookie6Sided).toShape(),
    )
}

@Composable
fun AiAgentScreen(c: AppContainer, onBack: () -> Unit) {
    val lang = LocalLang.current
    val scope = rememberCoroutineScope()
    val agents by c.agents.agents.collectAsStateWithLifecycle(emptyList())
    var consent by remember { mutableStateOf<AgentKind?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val connected = agents.filter { it.connected }.joinToString(", ") { it.agent.label }
    ScreenSummary(
        c.ui,
        tr("AI এজেন্ট স্ক্রিন। ", "AI agent screen. ") +
            if (connected.isEmpty()) tr("GrokBot বা OpenAI Dots কানেক্ট করতে পারেন।", "You can connect GrokBot or OpenAI Dots.") else tr("কানেক্ট করা আছে: $connected।", "Connected: $connected."),
    )

    OmniScaffold(Screen.AI_AGENT.title(lang), onBack, tall = true) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(16.dp)) {
            Text(tr("আপনার AI, আপনার এজেন্ট", "Your AI, your agent"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Text(
                tr("আপনার পছন্দের AI-কে পার্সোনাল ফাইন্যান্স এজেন্ট বানান। আপনার পারমিশন ছাড়া কিছুই শেয়ার হবে না।", "Make your favourite AI your personal finance agent. Nothing is shared without your permission."),
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ErrorText(error)
            agents.forEach { a ->
                AgentCard(
                    a,
                    onConnect = { error = null; consent = a.agent },
                    onDisconnect = { scope.launch { error = c.agents.disconnect(a.agent)?.text(lang) } },
                    onPermission = { p, on -> scope.launch { error = c.agents.connect(a.agent, if (on) a.permissions + p else a.permissions - p)?.text(lang) } },
                )
            }
            Text(tr("ডেমো: এই কানেকশন শুধু দেখানোর জন্য। GrokBot বা OpenAI-এর কাছে কিছুই যায় না।", "Demo: these connections are only simulated. Nothing is sent to GrokBot or OpenAI."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    consent?.let { agent ->
        AlertDialog(
            onDismissRequest = { consent = null },
            title = { Text(tr("${agent.label} কানেক্ট করবেন?", "Connect ${agent.label}?")) },
            text = {
                Text(
                    tr(
                        "${agent.label} আপনার ব্যালান্স আর লেনদেন দেখতে পারবে, কিন্তু নিজে থেকে টাকা পাঠাতে পারবে না। এরপর মুখ, ফিঙ্গারপ্রিন্ট বা PIN দিয়ে ভেরিফাই করতে হবে।",
                        "${agent.label} will be able to see your balance and transactions, but can't send money by itself. You'll verify that it's you next.",
                    ),
                )
            },
            confirmButton = {
                PlainButton(tr("পারমিশন দিন", "Allow"), {
                    consent = null
                    scope.launch { c.tools.connectAgent(agent).let { r -> error = r.error?.text(lang); c.say(r.say.orEmpty()) } }
                })
            },
            dismissButton = { PlainButton(tr("না", "No"), { consent = null }) },
        )
    }
}

@Composable
private fun AgentCard(a: AgentConnection, onConnect: () -> Unit, onDisconnect: () -> Unit, onPermission: (AgentPermission, Boolean) -> Unit) {
    val lang = LocalLang.current
    val status = if (a.connected) tr("কানেক্টেড", "Connected") else tr("কানেক্ট করা নেই", "Not connected")
    val head: GroupRow = { shapes -> ListRow(shapes, a.agent.label, supporting = status, leading = { AgentLogo(a.agent) }, trailing = if (a.connected) ({ Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary) }) else null) }
    val permissions = AgentPermission.entries.map<_, GroupRow> { p -> { shapes -> Toggle(shapes, lang.pick(p.bn, p.en), null, p in a.permissions) { onPermission(p, it) } } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ListGroup(listOf(head) + if (a.connected) permissions else emptyList())
        if (a.connected) SecondaryButton(tr("ডিসকানেক্ট করুন", "Disconnect"), onDisconnect) else PrimaryButton(tr("কানেক্ট করুন", "Connect"), onConnect)
    }
}
