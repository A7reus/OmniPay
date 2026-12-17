package com.jumergeconflict.omnipay.ui.screens.agents

import android.annotation.SuppressLint
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.data.AgentConnection
import com.jumergeconflict.omnipay.data.AgentKind
import com.jumergeconflict.omnipay.data.AgentPermission
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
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
        container = MaterialTheme.colorScheme.tertiaryContainer, tint = MaterialTheme.colorScheme.onTertiaryContainer,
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

    OmniScaffold(Screen.AI_AGENT.title(lang), onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 96.dp), Arrangement.spacedBy(16.dp)) {
            Text(tr("আপনার AI, আপনার এজেন্ট", "Your AI, your agent"), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Text(
                tr("আপনার পছন্দের AI-কে পার্সোনাল ফাইন্যান্স এজেন্ট বানান। আপনার পারমিশন ছাড়া কিছুই শেয়ার হবে না।", "Make your favourite AI your personal finance agent. Nothing is shared without your permission."),
                style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth(),
            )
            ErrorText(error)
            agents.forEach { a ->
                AgentCard(
                    a,
                    onConnect = { error = null; consent = a.agent },
                    onDisconnect = { scope.launch { c.agents.disconnect(a.agent) } },
                    onPermission = { p, on -> scope.launch { c.agents.connect(a.agent, if (on) a.permissions + p else a.permissions - p) } },
                )
            }
            Text(tr("ডেমো: এই কানেকশন শুধু দেখানোর জন্য, আসল ডেটা কোথাও যায় না।", "Demo: these connections are simulated. No data leaves your phone."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    consent?.let { agent ->
        AlertDialog(
            onDismissRequest = { consent = null },
            title = { Text(tr("${agent.label} কানেক্ট করবেন?", "Connect ${agent.label}?")) },
            text = {
                Text(
                    tr(
                        "${agent.label} আপনার ব্যালান্স আর লেনদেন দেখতে পারবে, কিন্তু নিজে থেকে টাকা পাঠাতে পারবে না। এরপর ফিঙ্গারপ্রিন্ট বা ফেস ভেরিফাই করতে হবে।",
                        "${agent.label} will be able to see your balance and transactions, but can't send money by itself. You'll verify with your fingerprint or face next.",
                    ),
                )
            },
            confirmButton = {
                TextButton({
                    consent = null
                    scope.launch { c.tools.connectAgent(agent).let { r -> error = r.error?.text(lang); c.say(r.say.orEmpty()) } }
                }) { Text(tr("পারমিশন দিন", "Allow")) }
            },
            dismissButton = { TextButton({ consent = null }) { Text(tr("না", "No")) } },
        )
    }
}

@Composable
private fun AgentCard(a: AgentConnection, onConnect: () -> Unit, onDisconnect: () -> Unit, onPermission: (AgentPermission, Boolean) -> Unit) {
    val lang = LocalLang.current
    OmniCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            AgentLogo(a.agent)
            Column(Modifier.weight(1f)) {
                Text(a.agent.label, style = MaterialTheme.typography.titleLarge)
                Text(
                    if (a.connected) tr("কানেক্টেড", "Connected") else tr("কানেক্ট করা নেই", "Not connected"), style = MaterialTheme.typography.labelMedium,
                    color = if (a.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        if (a.connected) {
            AgentPermission.entries.forEach { p ->
                val on = p in a.permissions
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(on, role = Role.Switch) { onPermission(p, it) }, verticalAlignment = Alignment.CenterVertically) {
                    Text(lang.pick(p.bn, p.en), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(on, onCheckedChange = null)
                }
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton(tr("ডিসকানেক্ট করুন", "Disconnect"), onDisconnect)
        } else PrimaryButton(tr("কানেক্ট করুন", "Connect"), onConnect)
    }
}
