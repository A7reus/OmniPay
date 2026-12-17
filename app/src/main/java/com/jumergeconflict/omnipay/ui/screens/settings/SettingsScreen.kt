package com.jumergeconflict.omnipay.ui.screens.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Help
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Accessibility
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.InvertColors
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.BuildConfig
import com.jumergeconflict.omnipay.agent.ToolExecutor
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.repo.AppSettings
import com.jumergeconflict.omnipay.data.repo.BiometricMethod
import com.jumergeconflict.omnipay.data.repo.Contrast
import com.jumergeconflict.omnipay.data.repo.Session
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.security.BiometricResult
import com.jumergeconflict.omnipay.security.PinRules
import com.jumergeconflict.omnipay.security.Profile
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.security.Verdict
import com.jumergeconflict.omnipay.security.error
import com.jumergeconflict.omnipay.security.setUpFingerprint
import com.jumergeconflict.omnipay.ui.components.ActionRow
import com.jumergeconflict.omnipay.ui.components.Avatar
import com.jumergeconflict.omnipay.ui.components.Choice
import com.jumergeconflict.omnipay.ui.components.ControlRow
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.GroupRow
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.ListGroup
import com.jumergeconflict.omnipay.ui.components.ListRow
import com.jumergeconflict.omnipay.ui.components.Mascot
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PinPad
import com.jumergeconflict.omnipay.ui.components.PlainButton
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.components.Toggle
import com.jumergeconflict.omnipay.ui.screens.auth.openFingerprintSettings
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
    val session by c.session.session.collectAsStateWithLifecycle()
    val account by c.account.account.collectAsStateWithLifecycle(null)
    var editing by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    var changingPin by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    fun update(change: (AppSettings) -> AppSettings) { scope.launch { c.settings.update(change) } }

    ScreenSummary(c.ui, tr("সেটিংস স্ক্রিন। ভাষা, কথার স্পিড, হাই কনট্রাস্ট, অ্যাক্সেসিবিলিটি আর সিকিউরিটি এখান থেকে বদলাতে পারেন।", "Settings. Change the language, speech rate, contrast, accessibility and security here."))

    OmniScaffold(Screen.SETTINGS.title(lang), tall = true) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 112.dp), Arrangement.spacedBy(24.dp)) {
            val nid = session?.takeIf { it.nidLast4.isNotEmpty() }?.let { "\n" + tr("NID-র শেষ ৪ সংখ্যা: ", "NID ending in ") + BanglaFormat.digits(it.nidLast4, lang) }.orEmpty()
            ListGroup(listOf({ shapes ->
                ListRow(
                    shapes, account?.name(lang).orEmpty(), supporting = BanglaFormat.digits(account?.phone.orEmpty(), lang) + nid,
                    leading = { Avatar(account?.name(lang) ?: "O", 56.dp, MaterialShapes.Cookie9Sided.toShape()) }, trailing = { Icon(Icons.Rounded.Edit, null) },
                    onClickLabel = tr("প্রোফাইল এডিট করুন", "Edit profile"),
                ) { editing = true }
            }))

            val languages = listOf(Lang.BN to "বাংলা", Lang.EN to "English")
            ListGroup(listOf(
                { shapes -> ControlRow(shapes, tr("অ্যাপের ভাষা", "App language")) { Choice(languages, s.language) { l -> update { it.copy(language = l, voiceLanguage = l) } } } },
                { shapes -> ControlRow(shapes, tr("যে ভাষায় কথা বলবেন", "Language you speak")) { Choice(languages, s.voiceLanguage) { l -> update { it.copy(voiceLanguage = l) } } } },
                { shapes -> SpeechRate(shapes, s.speechRate) { rate, sample -> scope.launch { c.settings.update { it.copy(speechRate = rate) }; c.say(sample) } } },
                { shapes -> ListRow(shapes, tr("না দেখেই মাইক চালু করুন", "Turn on the mic without looking"), supporting = tr("অ্যাপের যেকোনো জায়গায় ভলিউম বাড়ানোর বোতাম চেপে ধরলেই মাইক চালু হয়।", "Hold the volume-up button anywhere in the app to turn on the mic."), leading = { IconBadge(Icons.AutoMirrored.Rounded.VolumeUp) }) },
            ), title = tr("ভাষা ও ভয়েস", "Language and voice"))

            ListGroup(listOfNotNull(
                { shapes -> Toggle(shapes, tr("অ্যাক্সেসিবিলিটি মোড", "Accessibility mode"), ACCESSIBILITY.let { tr(it.first, it.second) }, s.accessibilityMode, Icons.Rounded.Accessibility) { on -> update { it.copy(accessibilityMode = on) } } },
                { shapes -> Toggle(shapes, tr("হাই কনট্রাস্ট", "High contrast"), null, s.contrast != Contrast.STANDARD, Icons.Rounded.InvertColors) { on -> update { it.copy(contrast = if (on) Contrast.HIGH else Contrast.STANDARD) } } },
                if (s.contrast == Contrast.STANDARD) null else { shapes ->
                    ControlRow(shapes, tr("কতটা কনট্রাস্ট", "How much contrast")) { Choice(listOf(Contrast.MEDIUM to tr("মাঝারি", "Medium"), Contrast.HIGH to tr("বেশি", "High")), s.contrast) { v -> update { it.copy(contrast = v) } } }
                },
            ), title = tr("দেখা ও অ্যাক্সেসিবিলিটি", "Display and accessibility"))

            // The debug demo account isn't on the server, so it has none of these.
            session?.takeUnless { it.isDemo }?.let { me -> WaysIn(c, me, s, { open(Screen.FACE_SETUP) }, { changingPin = true }) { v -> update { it.copy(biometricMethod = v) } } }
            if (BuildConfig.DEBUG) ListGroup(listOf({ shapes -> Toggle(shapes, "Fake biometrics (debug)", tr("সেন্সর ছাড়া এমুলেটরের জন্য", "For emulators without a sensor"), s.fakeBiometrics) { on -> update { it.copy(fakeBiometrics = on) } } }))

            ListGroup(listOfNotNull(
                { shapes -> ActionRow(shapes, Icons.AutoMirrored.Rounded.Help, tr("সাপোর্টে যোগাযোগ", "Contact support")) { open(Screen.SUPPORT) } },
                { shapes -> ActionRow(shapes, Icons.Rounded.RestartAlt, tr("ডেমো ডেটা রিসেট", "Reset demo data")) { resetting = true } },
                { shapes -> ActionRow(shapes, Icons.AutoMirrored.Rounded.Logout, tr("লগ আউট", "Log out")) { c.ui.tryFace.value = false; c.scope.launch { c.session.logOut(); c.ui.lock() } } },
                if (session?.isDemo != false) null else { shapes -> ActionRow(shapes, Icons.Rounded.DeleteForever, tr("অ্যাকাউন্ট মুছুন", "Delete account"), danger = true) { deleting = true } },
            ), title = tr("সাহায্য ও অ্যাকাউন্ট", "Help and account"))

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
        text = { Text(tr("ব্যালান্স, লেনদেন আর AI এজেন্ট আগের অবস্থায় ফিরে যাবে।", "The balance, transactions and AI agents go back to how they started.")) },
        confirmButton = {
            val done = tr("ডেমো ডেটা রিসেট হয়েছে।", "Demo data has been reset.")
            PlainButton(tr("রিসেট", "Reset"), { resetting = false; scope.launch { c.account.resetDemo(keepOwner = !c.session.current.isDemo); c.orchestrator.reset(); c.say(done) } })
        },
        dismissButton = { PlainButton(tr("না", "No"), { resetting = false }) },
    )
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(tr("অ্যাকাউন্ট মুছবেন?", "Delete your account?")) },
        text = { Text(tr("আমাদের সার্ভার থেকে আপনার নাম, মুখের তথ্য, PIN আর ফিঙ্গারপ্রিন্টের চাবি মুছে যাবে। এই ফোনের লেনদেনের তালিকাও মুছবে। প্রতারণা ঠেকাতে নম্বরের লেনদেনের রেকর্ড থেকে যাবে। এটা আর ফেরানো যাবে না।", "Your name, face data, PIN and fingerprint key are deleted from our server, and the list of transactions from this phone. Payment records about the number stay, to catch fraud. This can't be undone.")) },
        confirmButton = { PlainButton(tr("মুছুন", "Delete"), { deleting = false; c.scope.launch { c.deleteAccount() } }) },
        dismissButton = { PlainButton(tr("না", "No"), { deleting = false }) },
    )
    if (changingPin) NewPinDialog({ changingPin = false }) { pin -> changingPin = false; c.scope.launch { c.changePin(pin) } }
    account?.let { a ->
        if (editing) ProfileDialog(a.name(lang), { editing = false }) { name -> editing = false; scope.launch { c.account.rename(name) } }
    }
}

/** Face, fingerprint and PIN. Every change but turning the fingerprint off needs the owner to prove who they are first. */
@Composable
private fun WaysIn(c: AppContainer, me: Session, s: AppSettings, onFace: () -> Unit, onPin: () -> Unit, onFirst: (BiometricMethod) -> Unit) {
    val lang = LocalLang.current
    val context = LocalContext.current
    var sensor by remember { mutableStateOf(c.fingerprint.state()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { sensor = c.fingerprint.state() }
    fun afterCheck(bn: String, en: String, then: suspend () -> Unit) {
        c.scope.launch { if (c.biometrics.authenticate(lang.pick(bn, en), "") == BiometricResult.Success) then() }
    }
    fun tell(error: AppError?, bn: String, en: String) = c.say(error?.text(lang) ?: lang.pick(bn, en))

    val finger: GroupRow? = when (sensor) {
        SensorState.READY -> { shapes ->
            Toggle(shapes, tr("ফিঙ্গারপ্রিন্ট", "Fingerprint"), tr("শুধু এই ফোনে কাজ করে। আঙুলের ছাপ ফোনের বাইরে যায় না।", "Works on this phone only. Your fingerprint never leaves it."), me.fingerprint, Icons.Rounded.Fingerprint) { on ->
                if (on) afterCheck("ফিঙ্গারপ্রিন্ট চালু করুন", "Turn on your fingerprint") {
                    val error = setUpFingerprint(c.identity, c.fingerprint, lang)
                    if (error == null) c.session.save(c.session.current.copy(fingerprint = true))
                    tell(error, "ফিঙ্গারপ্রিন্ট চালু হয়েছে।", "Your fingerprint is on.")
                } else c.scope.launch {
                    val gone = c.identity.removeFingerprint()
                    if (gone) c.session.save(c.session.current.copy(fingerprint = false))
                    tell(Verdict.Unreachable.error().takeUnless { gone }, "ফিঙ্গারপ্রিন্ট বন্ধ করেছি।", "Your fingerprint is off.")
                }
            }
        }
        SensorState.NOT_SET -> { shapes -> ActionRow(shapes, Icons.Rounded.Fingerprint, tr("ফোনে আঙুলের ছাপ যোগ করুন", "Add a finger to the phone")) { context.openFingerprintSettings() } }
        else -> null
    }
    ListGroup(listOfNotNull(
        { shapes ->
            Toggle(shapes, tr("মুখ", "Face"), tr("অ্যাপ খুললেই আপনাকে চিনবে। বন্ধ করলে সার্ভার থেকে মুখের তথ্য মুছে যায়।", "Recognises you when the app opens. Turning it off deletes your face data from the server."), me.face, Icons.Rounded.Face) { on ->
                if (on) afterCheck("মুখ যোগ করুন", "Add your face") { onFace() }
                else afterCheck("মুখের তথ্য মুছুন", "Delete your face data") {
                    val error = c.identity.removeFace().error()
                    if (error == null) c.session.save(c.session.current.copy(face = false))
                    tell(error, "মুখের তথ্য মুছে দিয়েছি।", "Your face data is deleted.")
                }
            }
        },
        finger,
        if (!me.face || !me.fingerprint) null else { shapes -> ControlRow(shapes, tr("আগে কোনটা চাইব", "Try this first")) { Choice(BiometricMethod.entries.map { it to lang.pick(it.bn, it.en) }, s.biometricMethod, onSelect = onFirst) } },
        { shapes -> ActionRow(shapes, Icons.Rounded.Pin, tr("PIN বদলান", "Change PIN"), tr("কোনোটা কাজ না করলে আপনার OmniPay PIN লাগবে।", "If nothing else works, you use your OmniPay PIN.")) { afterCheck("PIN বদলান", "Change your PIN") { onPin() } } },
    ), title = tr("সিকিউরিটি", "Security"))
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

/** Said at the start of sign-up too. */
internal val ACCESSIBILITY = "বড় লেখা, হাই কনট্রাস্ট, আর মাইক নিজে থেকেই চালু হয়" to "Larger text, high contrast, and the mic opens by itself"

/** Asks for the new PIN twice. */
@Composable
private fun NewPinDialog(onClose: () -> Unit, onDone: (String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<AppError?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (chosen == null) tr("নতুন ৫ সংখ্যার PIN দিন", "Enter a new 5-digit PIN") else tr("একই PIN আবার দিন", "Enter the same PIN again"), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ErrorText(error?.text(LocalLang.current))
                PinPad(pin, { pin = it; error = null }, { full ->
                    val first = chosen
                    pin = ""
                    when {
                        first == null && PinRules.tooEasy(full) -> error = PinRules.TOO_EASY
                        first == null -> chosen = full
                        first != full -> { chosen = null; error = PinRules.DIFFERENT }
                        else -> onDone(full)
                    }
                }, keyColor = MaterialTheme.colorScheme.surfaceContainerHighest)
            }
        },
        confirmButton = { PlainButton(tr("বাতিল", "Cancel"), onClose) },
    )
}

@Composable
private fun ProfileDialog(name: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    var newName by remember { mutableStateOf(name) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("প্রোফাইল", "Profile")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(newName, { newName = it.take(40) }, label = { Text(tr("নাম", "Name")) }, singleLine = true, shape = OutlinedTextFieldDefaults.roundedShape)
                Text(tr("মোবাইল নম্বর দিয়ে লগ ইন হয়, তাই এখানে বদলানো যায় না।", "You log in with your mobile number, so it can't be changed here."), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            PlainButton(tr("সেভ", "Save"), { if (newName.isNotBlank()) onSave(newName.trim()) })
        },
        dismissButton = { PlainButton(tr("বাতিল", "Cancel"), onClose) },
    )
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
                try { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${ToolExecutor.HOTLINE}"))) } catch (_: ActivityNotFoundException) { }
            })
            Text(tr("ডেমো নম্বর। কখনো PIN বা OTP কাউকে বলবেন না।", "Demo number. Never tell anyone your PIN or OTP."), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
