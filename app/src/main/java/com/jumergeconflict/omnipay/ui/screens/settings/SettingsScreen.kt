package com.jumergeconflict.omnipay.ui.screens.settings

import com.jumergeconflict.omnipay.security.OwnerActions
import com.jumergeconflict.omnipay.ui.components.open
import com.jumergeconflict.omnipay.navigation.PhonePage
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import com.jumergeconflict.omnipay.ui.components.ComfortSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Help
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.BuildConfig
import com.jumergeconflict.omnipay.agent.ToolExecutor
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.repo.AppSettings
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.ui.components.ActionRow
import com.jumergeconflict.omnipay.ui.components.Avatar
import com.jumergeconflict.omnipay.ui.components.Choice
import com.jumergeconflict.omnipay.ui.components.ControlRow
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.GroupRow
import com.jumergeconflict.omnipay.ui.components.ListGroup
import com.jumergeconflict.omnipay.ui.components.ListRow
import com.jumergeconflict.omnipay.ui.components.Mascot
import com.jumergeconflict.omnipay.ui.components.MicIcon
import com.jumergeconflict.omnipay.ui.components.Toggle
import com.jumergeconflict.omnipay.ui.components.rememberAllowed
import com.jumergeconflict.omnipay.ui.components.rememberNotificationsAccess
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PlainButton
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.WordmarkStyle
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(c: AppContainer, open: (Screen) -> Unit) {
    val lang = LocalLang.current
    val scope = rememberCoroutineScope()
    val s by c.settings.settings.collectAsStateWithLifecycle()
    val account by c.account.account.collectAsStateWithLifecycle(null)
    var resetting by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val notifications = rememberNotificationsAccess(c)
    val notificationsOn = rememberAllowed(c.notificationsAllowed)
    fun update(change: (AppSettings) -> AppSettings) { scope.launch { c.settings.update(change) } }

    ScreenSummary(c.ui, tr("সেটিংস স্ক্রিন। ভয়েস অ্যাসিস্ট্যান্ট, ভাষা, কথার স্পিড, নোটিফিকেশন, কনট্রাস্ট, নড়াচড়া আর রং এখান থেকে বদলাতে পারেন। PIN আর ফিঙ্গারপ্রিন্ট আপনার অ্যাকাউন্টে।", "Settings. Change the voice assistant, language, speech rate, notifications, contrast, motion and colours here. Your PIN and fingerprint are in your account."))

    OmniScaffold(Screen.SETTINGS.title(lang), tall = true) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 112.dp), Arrangement.spacedBy(24.dp)) {
            ListGroup(listOf({ shapes ->
                ListRow(
                    shapes, account?.name(lang).orEmpty(), supporting = tr("নাম, মুখ, ফিঙ্গারপ্রিন্ট, PIN, লগ আউট", "Name, face, fingerprint, PIN, log out"),
                    leading = { Avatar(account?.name(lang) ?: "O", 56.dp, MaterialShapes.Cookie9Sided.toShape()) }, trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
                    onClickLabel = tr("অ্যাকাউন্ট খুলুন", "open your account"),
                ) { open(Screen.ACCOUNT) }
            }))

            val languages = listOf(Lang.BN to "বাংলা", Lang.EN to "English")
            ListGroup(listOf(
                { shapes ->
                    Toggle(
                        shapes, tr("ভয়েস অ্যাসিস্ট্যান্ট", "Voice assistant"),
                        tr("OmniPay কথা বলে আর আপনার কথা শোনে। বন্ধ থাকলে চুপ থাকে, সহকারীকে লিখে জিজ্ঞেস করুন। ভলিউম বাড়ানোর বোতাম চেপে ধরলে আবার চালু হয়।", "OmniPay speaks to you and listens. When it's off, the app stays quiet and you type to the assistant. Holding volume-up turns it back on."),
                        s.speaks, MicIcon,
                    ) { on -> scope.launch { c.tools.setVoice(on) } }
                },
                { shapes -> ControlRow(shapes, tr("অ্যাপের ভাষা", "App language")) { Choice(languages, s.language) { l -> update { it.copy(language = l, voiceLanguage = l) } } } },
                { shapes -> ControlRow(shapes, tr("যে ভাষায় কথা বলবেন", "Language you speak")) { Choice(languages, s.voiceLanguage) { l -> update { it.copy(voiceLanguage = l) } } } },
                { shapes -> SpeechRate(shapes, s.speechRate) { rate, sample -> scope.launch { c.settings.update { it.copy(speechRate = rate) }; c.say(sample) } } },
                { shapes -> ListRow(shapes, tr("না দেখেই মাইক চালু করুন", "Turn on the mic without looking"), supporting = tr("অ্যাপের যেকোনো জায়গায় ভলিউম বাড়ানোর বোতাম চেপে ধরলেই মাইক চালু হয়।", "Hold the volume-up button anywhere in the app to turn on the mic."), leading = { IconBadge(Icons.AutoMirrored.Rounded.VolumeUp) }) },
            ), title = tr("ভাষা ও ভয়েস", "Language and voice"))

            ListGroup(listOf({ shapes ->
                Toggle(
                    shapes, tr("নোটিফিকেশন", "Notifications"),
                    tr("OmniPay বন্ধ থাকলেও জানাবে, কোনো AI অ্যাপ আপনার অনুমতি চাইলে বা কেউ টাকা পাঠালে।", "Tells you when an AI app asks for your approval or someone sends you money, even while OmniPay is closed."),
                    notificationsOn, Icons.Rounded.Notifications,
                ) { on -> if (on) notifications.touch() else context.open(PhonePage.NOTIFICATIONS) } // only the phone's settings can turn them off
            }))

            ComfortSettings(s, ::update)

            ListGroup(buildList<GroupRow> {
                add { shapes -> ActionRow(shapes, Icons.AutoMirrored.Rounded.Help, tr("সাপোর্টে যোগাযোগ", "Contact support")) { open(Screen.SUPPORT) } }
                // Only the demo account starts over: a real one would get the sample balance back.
                if (c.session.current.isDemo) add { shapes -> ActionRow(shapes, Icons.Rounded.RestartAlt, tr("ডেমো ডেটা রিসেট", "Reset demo data")) { resetting = true } }
            }, title = tr("সাহায্য", "Help"))

            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Mascot(96.dp)
                Text("OmniPay", style = WordmarkStyle, color = MaterialTheme.colorScheme.primary)
                Text(tr("তৈরি করেছে টিম JU_MergeConflict", "Made by team JU_MergeConflict"), textAlign = TextAlign.Center)
                Text(tr("ভার্সন ", "Version ") + BuildConfig.VERSION_NAME, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (resetting) AlertDialog(
        onDismissRequest = { resetting = false },
        title = { Text(tr("ডেমো ডেটা রিসেট করবেন?", "Reset demo data?")) },
        text = { Text(OwnerActions.RESET_WARNING.let { tr(it.first, it.second) }) },
        confirmButton = {
            PlainButton(tr("রিসেট", "Reset"), { resetting = false; c.scope.launch { c.say(c.tools.resetDemo().say.orEmpty()) } })
        },
        dismissButton = { PlainButton(tr("না", "No"), { resetting = false }) },
    )
}

@Composable
private fun SpeechRate(shapes: ListItemShapes, saved: Float, onChosen: (Float, String) -> Unit) {
    var rate by remember(saved) { mutableFloatStateOf(saved) }
    val rateText = BanglaFormat.digits("%.1f".format(java.util.Locale.ROOT, rate), LocalLang.current) + "×"
    val label = tr("কথার স্পিড", "Speech rate")
    val sample = tr("আমি এই স্পিডে কথা বলব।", "I'll speak at this speed.")
    ControlRow(shapes, "$label: $rateText") {
        Slider(rate, { rate = it }, valueRange = 0.5f..2f, steps = 14, onValueChangeFinished = { onChosen(rate, sample) }, modifier = Modifier.semantics { contentDescription = label; stateDescription = rateText })
    }
}

@Composable
fun SupportScreen(c: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val lang = LocalLang.current
    val hotline = BanglaFormat.digits(ToolExecutor.HOTLINE, lang)
    ScreenSummary(c.ui, tr("সাপোর্ট স্ক্রিন। হটলাইন নম্বর $hotline।", "Support. The hotline number is $hotline."))
    OmniScaffold(Screen.SUPPORT.title(lang), onBack) { padding ->
        Column(Modifier.padding(padding).fillMaxWidth().padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            Mascot(168.dp)
            Text(tr("আমরা ২৪ ঘণ্টা আছি", "We're here 24 hours a day"), style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center)
            Text(hotline, style = MaterialTheme.typography.displayMediumEmphasized, color = MaterialTheme.colorScheme.primary)
            PrimaryButton(tr("কল করুন", "Call"), icon = Icons.Rounded.Call, onClick = {
                context.open(PhonePage.CALL_SUPPORT)
            })
            Text(tr("ডেমো নম্বর। কখনো PIN বা OTP কাউকে বলবেন না।", "Demo number. Never tell anyone your PIN or OTP."), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
