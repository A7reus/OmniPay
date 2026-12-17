package com.jumergeconflict.omnipay.ui.screens.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.BuildConfig
import com.jumergeconflict.omnipay.agent.ToolExecutor
import com.jumergeconflict.omnipay.data.repo.AppSettings
import com.jumergeconflict.omnipay.data.repo.BiometricMethod
import com.jumergeconflict.omnipay.data.repo.Contrast
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.Mascot
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.WordmarkStyle
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.util.PhoneNumber
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(c: AppContainer, open: (Screen) -> Unit) {
    val lang = LocalLang.current
    val scope = rememberCoroutineScope()
    val s by c.settings.settings.collectAsStateWithLifecycle()
    val account by c.account.account.collectAsStateWithLifecycle(null)
    var editing by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    fun update(change: (AppSettings) -> AppSettings) { scope.launch { c.settings.update(change) } }

    ScreenSummary(c.ui, tr("সেটিংস স্ক্রিন। ভাষা, কথার স্পিড, হাই কনট্রাস্ট, অ্যাক্সেসিবিলিটি আর সিকিউরিটি এখান থেকে বদলাতে পারেন।", "Settings. Change the language, speech rate, contrast, accessibility and security here."))

    OmniScaffold(Screen.SETTINGS.title(lang)) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 96.dp), Arrangement.spacedBy(16.dp)) {
            Section(tr("প্রোফাইল", "Profile")) {
                Text(account?.name(lang).orEmpty(), style = MaterialTheme.typography.titleMedium)
                Text(BanglaFormat.digits(account?.phone.orEmpty(), lang), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                SecondaryButton(tr("প্রোফাইল এডিট করুন", "Edit profile"), { editing = true })
            }
            Section(tr("ভাষা ও ভয়েস", "Language and voice")) {
                Label(tr("অ্যাপের ভাষা", "App language"))
                Choice(listOf(Lang.BN to "বাংলা", Lang.EN to "English"), s.language) { l -> update { it.copy(language = l, voiceLanguage = l) } }
                Label(tr("যে ভাষায় কথা বলবেন", "Language you speak"))
                Choice(listOf(Lang.BN to "বাংলা", Lang.EN to "English"), s.voiceLanguage) { l -> update { it.copy(voiceLanguage = l) } }
                var rate by remember(s.speechRate) { mutableFloatStateOf(s.speechRate) }
                val rateText = BanglaFormat.digits("%.1f".format(java.util.Locale.ROOT, rate), lang) + "×"
                val rateLabel = tr("কথার স্পিড", "Speech rate")
                val sample = tr("আমি এই স্পিডে কথা বলব।", "I'll speak at this speed.")
                Label("$rateLabel: $rateText")
                Slider(
                    rate, { rate = it }, valueRange = 0.5f..2f, steps = 14,
                    onValueChangeFinished = { scope.launch { c.settings.update { it.copy(speechRate = rate) }; c.say(sample) } },
                    modifier = Modifier.semantics { contentDescription = rateLabel; stateDescription = rateText },
                )
            }
            Section(tr("দেখা ও অ্যাক্সেসিবিলিটি", "Display and accessibility")) {
                Toggle(tr("অ্যাক্সেসিবিলিটি মোড", "Accessibility mode"), tr("বড় লেখা, হাই কনট্রাস্ট, বেশি ভয়েস গাইড", "Larger text, high contrast, more voice guidance"), s.accessibilityMode) { on -> update { it.copy(accessibilityMode = on) } }
                Toggle(tr("হাই কনট্রাস্ট", "High contrast"), null, s.contrast != Contrast.STANDARD) { on -> update { it.copy(contrast = if (on) Contrast.HIGH else Contrast.STANDARD) } }
                if (s.contrast != Contrast.STANDARD) Choice(listOf(Contrast.MEDIUM to tr("মাঝারি", "Medium"), Contrast.HIGH to tr("বেশি", "High")), s.contrast) { v -> update { it.copy(contrast = v) } }
            }
            Section(tr("সিকিউরিটি", "Security")) {
                Label(tr("পছন্দের বায়োমেট্রিক", "Preferred biometric"))
                Choice(BiometricMethod.entries.map { it to lang.pick(it.bn, it.en) }, s.biometricMethod) { v -> update { it.copy(biometricMethod = v) } }
                Text(tr("কোন সেন্সর চলবে তা ফোন ঠিক করে।", "Your phone decides which sensor is used."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (BuildConfig.DEBUG) Toggle("Fake biometrics (debug)", tr("সেন্সর ছাড়া এমুলেটরের জন্য", "For emulators without a sensor"), s.fakeBiometrics) { on -> update { it.copy(fakeBiometrics = on) } }
                Spacer(Modifier.height(8.dp))
                SecondaryButton(tr("লগ আউট", "Log out"), { c.ui.locked.value = true })
            }
            Section(tr("ডেমো", "Demo")) { SecondaryButton(tr("ডেমো ডেটা রিসেট", "Reset demo data"), { resetting = true }) }
            Section(tr("সাহায্য", "Help")) { SecondaryButton(tr("সাপোর্টে যোগাযোগ", "Contact support"), { open(Screen.SUPPORT) }) }
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Mascot(72.dp)
                Text("OmniPay", style = WordmarkStyle, color = MaterialTheme.colorScheme.primary)
                Text(tr("তৈরি করেছে টিম JU_MergeConflict", "Made by team JU_MergeConflict"), textAlign = TextAlign.Center)
                Text(tr("ভার্সন ", "Version ") + BuildConfig.VERSION_NAME, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (resetting) AlertDialog(
        onDismissRequest = { resetting = false },
        title = { Text(tr("ডেমো ডেটা রিসেট করবেন?", "Reset demo data?")) },
        text = { Text(tr("ব্যালান্স, লেনদেন, প্রোফাইল আর AI এজেন্ট আগের অবস্থায় ফিরে যাবে।", "The balance, transactions, profile and AI agents go back to how they started.")) },
        confirmButton = {
            val done = tr("ডেমো ডেটা রিসেট হয়েছে।", "Demo data has been reset.")
            TextButton({ resetting = false; scope.launch { c.account.resetDemo(); c.orchestrator.reset(); c.say(done) } }) { Text(tr("রিসেট", "Reset")) }
        },
        dismissButton = { TextButton({ resetting = false }) { Text(tr("না", "No")) } },
    )
    account?.let { a ->
        if (editing) ProfileDialog(a.name(lang), a.phone, { editing = false }) { name, phone -> editing = false; scope.launch { c.account.updateProfile(name, phone) } }
    }
}

@Composable
private fun ProfileDialog(name: String, phone: String, onClose: () -> Unit, onSave: (String, String) -> Unit) {
    val lang = LocalLang.current
    var newName by remember { mutableStateOf(name) }
    var newPhone by remember { mutableStateOf(phone) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("প্রোফাইল", "Profile")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(newName, { newName = it.take(40) }, label = { Text(tr("নাম", "Name")) }, singleLine = true)
                OutlinedTextField(newPhone, { newPhone = it.take(17) }, label = { Text(tr("মোবাইল নম্বর", "Mobile number")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                ErrorText(error)
            }
        },
        confirmButton = {
            TextButton({
                val number = PhoneNumber.normalize(newPhone)
                if (number == null) error = Errors.INVALID_NUMBER.text(lang) else if (newName.isNotBlank()) onSave(newName.trim(), number)
            }) { Text(tr("সেভ", "Save")) }
        },
        dismissButton = { TextButton(onClose) { Text(tr("বাতিল", "Cancel")) } },
    )
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 8.dp, bottom = 8.dp).semantics { heading() })
        OmniCard(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 6.dp))

@Composable
private fun <T> Choice(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(value == selected, { onSelect(value) }, SegmentedButtonDefaults.itemShape(i, options.size), Modifier.heightIn(min = 48.dp)) { Text(label) }
        }
    }
}

@Composable
private fun Toggle(title: String, subtitle: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, role = Role.Switch, onValueChange = onChange), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, onCheckedChange = null)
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
            Mascot(120.dp)
            Text(tr("আমরা ২৪ ঘণ্টা আছি", "We're here 24 hours a day"), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(hotline, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
            PrimaryButton(tr("কল করুন", "Call"), {
                try { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${ToolExecutor.HOTLINE}"))) } catch (_: ActivityNotFoundException) { }
            })
            Text(tr("ডেমো নম্বর। কখনো PIN বা OTP কাউকে বলবেন না।", "Demo number. Never tell anyone your PIN or OTP."), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
