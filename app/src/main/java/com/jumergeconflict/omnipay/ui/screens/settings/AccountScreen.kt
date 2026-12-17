package com.jumergeconflict.omnipay.ui.screens.settings

import androidx.compose.runtime.LaunchedEffect
import com.jumergeconflict.omnipay.agent.ToolResult
import com.jumergeconflict.omnipay.agent.ToolExecutor
import com.jumergeconflict.omnipay.security.OwnerActions
import com.jumergeconflict.omnipay.ui.components.talkBackOn
import com.jumergeconflict.omnipay.ui.components.open
import com.jumergeconflict.omnipay.navigation.PhonePage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.repo.AppSettings
import com.jumergeconflict.omnipay.data.repo.BiometricMethod
import com.jumergeconflict.omnipay.data.repo.Session
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.security.PinRules
import com.jumergeconflict.omnipay.security.Profile
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.security.error
import com.jumergeconflict.omnipay.ui.components.ActionRow
import com.jumergeconflict.omnipay.ui.components.Avatar
import com.jumergeconflict.omnipay.ui.components.Choice
import com.jumergeconflict.omnipay.ui.components.ControlRow
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.GroupRow
import com.jumergeconflict.omnipay.ui.components.ListGroup
import com.jumergeconflict.omnipay.ui.components.ListRow
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PinPad
import com.jumergeconflict.omnipay.ui.components.PlainButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.components.Toggle
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import kotlinx.coroutines.launch

/** Everything about the person: who they are, how OmniPay recognises them, and the way out. Opened from the name on Home. */
@Composable
fun AccountScreen(c: AppContainer, onBack: () -> Unit, open: (Screen) -> Unit) {
    val lang = LocalLang.current
    val scope = rememberCoroutineScope()
    val s by c.settings.settings.collectAsStateWithLifecycle()
    val session by c.session.session.collectAsStateWithLifecycle()
    val account by c.account.account.collectAsStateWithLifecycle(null)
    var editing by remember { mutableStateOf(false) }
    val changingPin by c.ui.changingPin.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf(false) }

    ScreenSummary(c.ui, tr("আপনার অ্যাকাউন্ট, ${account?.nameBn.orEmpty()}। নাম, মুখ, ফিঙ্গারপ্রিন্ট আর PIN এখান থেকে বদলাতে পারেন, বা লগ আউট করতে পারেন।", "Your account, ${account?.nameEn.orEmpty()}. Change your name, face, fingerprint and PIN here, or log out."))

    OmniScaffold(Screen.ACCOUNT.title(lang), onBack, tall = true) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 112.dp), Arrangement.spacedBy(24.dp)) {
            val nid = session?.takeIf { it.nidLast4.isNotEmpty() }?.let { "\n" + tr("NID-র শেষ ৪ সংখ্যা: ", "NID ending in ") + BanglaFormat.digits(it.nidLast4, lang) }.orEmpty()
            ListGroup(listOf({ shapes ->
                ListRow(
                    shapes, account?.name(lang).orEmpty(), supporting = BanglaFormat.digits(account?.phone.orEmpty(), lang) + nid,
                    leading = { Avatar(account?.name(lang) ?: "O", 56.dp, MaterialShapes.Cookie9Sided.toShape()) }, trailing = { Icon(Icons.Rounded.Edit, null) },
                    onClickLabel = tr("প্রোফাইল এডিট করুন", "Edit profile"),
                ) { editing = true }
            }))

            // The debug demo account has no face, fingerprint or PIN.
            session?.takeUnless { it.isDemo }?.let { me -> WaysIn(c, me, s) { v -> scope.launch { c.settings.update { it.copy(biometricMethod = v) } } } }

            ListGroup(listOfNotNull(
                { shapes -> ActionRow(shapes, Icons.AutoMirrored.Rounded.Logout, tr("লগ আউট", "Log out")) { c.scope.launch { c.owner.logOut() } } },
                if (session?.isDemo != false) null else { shapes -> ActionRow(shapes, Icons.Rounded.DeleteForever, tr("অ্যাকাউন্ট মুছুন", "Delete account"), danger = true) { deleting = true } },
            ))
        }
    }

    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(tr("অ্যাকাউন্ট মুছবেন?", "Delete your account?")) },
        text = { Text(OwnerActions.DELETE_WARNING.let { tr(it.first, it.second) }) },
        confirmButton = { PlainButton(tr("মুছুন", "Delete"), { deleting = false; c.scope.launch { c.say(c.tools.deleteAccount().say.orEmpty()) } }) },
        dismissButton = { PlainButton(tr("না", "No"), { deleting = false }) },
    )
    if (changingPin) NewPinDialog(c, { c.ui.changingPin.value = false }) { pin ->
        c.ui.changingPin.value = false
        c.scope.launch { c.say(c.owner.changePin(pin)?.text(lang) ?: lang.pick("PIN বদলে গেছে।", "Your PIN has been changed.")) }
    }
    account?.let { a ->
        if (editing) ProfileDialog(a.name(lang), { editing = false }) { name -> editing = false; c.scope.launch { c.say(c.tools.changeName(name).say.orEmpty()) } }
    }
}

/** Face, fingerprint and PIN. The assistant has the same tools. */
@Composable
private fun WaysIn(c: AppContainer, me: Session, s: AppSettings, onFirst: (BiometricMethod) -> Unit) {
    val lang = LocalLang.current
    val context = LocalContext.current
    var sensor by remember { mutableStateOf(c.fingerprint.state()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { sensor = c.fingerprint.state() }
    fun run(change: suspend () -> ToolResult) { c.scope.launch { c.say(change().say.orEmpty()) } }

    val finger: GroupRow? = when (sensor) {
        SensorState.READY -> { shapes ->
            Toggle(shapes, tr("ফিঙ্গারপ্রিন্ট", "Fingerprint"), tr("শুধু এই ফোনে কাজ করে। আঙুলের ছাপ ফোনের বাইরে যায় না।", "Works on this phone only. Your fingerprint never leaves it."), me.fingerprint, Icons.Rounded.Fingerprint) { on -> run { c.tools.setFingerprint(on) } }
        }
        SensorState.NOT_SET -> { shapes -> ActionRow(shapes, Icons.Rounded.Fingerprint, tr("ফোনে আঙুলের ছাপ যোগ করুন", "Add a finger to the phone")) { context.open(PhonePage.FINGERPRINT) } }
        else -> null
    }
    ListGroup(listOfNotNull(
        { shapes ->
            Toggle(shapes, tr("মুখ", "Face"), tr("অ্যাপ খুললেই আপনাকে চিনবে। বন্ধ করলে সার্ভার থেকে মুখের তথ্য মুছে যায়।", "Recognises you when the app opens. Turning it off deletes your face data from the server."), me.face, Icons.Rounded.Face) { on -> run { c.tools.setFace(on) } }
        },
        finger,
        if (!me.face || !me.fingerprint) null else { shapes -> ControlRow(shapes, tr("আগে কোনটা চাইব", "Try this first")) { Choice(BiometricMethod.entries.map { it to lang.pick(it.bn, it.en) }, s.biometricMethod, onSelect = onFirst) } },
        { shapes -> ActionRow(shapes, Icons.Rounded.Pin, tr("PIN বদলান", "Change PIN"), tr("কোনোটা কাজ না করলে আপনার OmniPay PIN লাগবে।", "If nothing else works, you use your OmniPay PIN.")) { run { c.tools.changePin() } } },
    ), title = tr("সিকিউরিটি", "Security"))
}

/** Asks for the new PIN twice. */
@Composable
private fun NewPinDialog(c: AppContainer, onClose: () -> Unit, onDone: (String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<AppError?>(null) }
    val context = LocalContext.current
    val title = if (chosen == null) tr("নতুন ৫ সংখ্যার PIN দিন", "Enter a new 5-digit PIN") else tr("একই PIN আবার দিন", "Enter the same PIN again")
    val why = error?.text(LocalLang.current)
    // The first time, the answer to whoever asked for this already says what to do.
    LaunchedEffect(chosen, why) { if ((chosen != null || why != null) && !talkBackOn(context)) c.say(listOfNotNull(why, "$title।").joinToString(" ")) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ErrorText(why)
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
                OutlinedTextField(newName, { newName = it.take(ToolExecutor.MAX_NAME) }, label = { Text(tr("নাম", "Name")) }, singleLine = true, shape = OutlinedTextFieldDefaults.roundedShape)
                Text(tr("মোবাইল নম্বর দিয়ে লগ ইন হয়, তাই এখানে বদলানো যায় না।", "You log in with your mobile number, so it can't be changed here."), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            PlainButton(tr("সেভ", "Save"), { if (newName.count(Char::isLetter) >= 2) onSave(newName.trim()) })
        },
        dismissButton = { PlainButton(tr("বাতিল", "Cancel"), onClose) },
    )
}
