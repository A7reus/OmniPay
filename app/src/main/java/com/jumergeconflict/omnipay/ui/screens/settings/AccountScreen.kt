package com.jumergeconflict.omnipay.ui.screens.settings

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
import com.jumergeconflict.omnipay.ui.components.ListGroup
import com.jumergeconflict.omnipay.ui.components.ListRow
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PinPad
import com.jumergeconflict.omnipay.ui.components.PlainButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.components.Toggle
import com.jumergeconflict.omnipay.ui.screens.auth.openFingerprintSettings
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
    var changingPin by remember { mutableStateOf(false) }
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
            session?.takeUnless { it.isDemo }?.let { me -> WaysIn(c, me, s, { open(Screen.FACE_SETUP) }, { changingPin = true }) { v -> scope.launch { c.settings.update { it.copy(biometricMethod = v) } } } }

            ListGroup(listOfNotNull(
                { shapes -> ActionRow(shapes, Icons.AutoMirrored.Rounded.Logout, tr("লগ আউট", "Log out")) { c.scope.launch { c.logOut() } } },
                if (session?.isDemo != false) null else { shapes -> ActionRow(shapes, Icons.Rounded.DeleteForever, tr("অ্যাকাউন্ট মুছুন", "Delete account"), danger = true) { deleting = true } },
            ))
        }
    }

    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(tr("অ্যাকাউন্ট মুছবেন?", "Delete your account?")) },
        text = { Text(tr("আমাদের সার্ভার আর এই ফোন থেকে আপনার নাম, মুখের তথ্য, PIN, ফিঙ্গারপ্রিন্টের চাবি, ব্যালান্স আর লেনদেনের তালিকা মুছে যাবে। প্রতারণা ঠেকাতে নম্বরের লেনদেনের রেকর্ড থেকে যাবে। এটা আর ফেরানো যাবে না।", "Your name, face data, PIN, fingerprint key, balance and history are deleted from our server and this phone. Payment records about the number stay, to catch fraud. This can't be undone.")) },
        confirmButton = { PlainButton(tr("মুছুন", "Delete"), { deleting = false; c.scope.launch { c.deleteAccount() } }) },
        dismissButton = { PlainButton(tr("না", "No"), { deleting = false }) },
    )
    if (changingPin) NewPinDialog({ changingPin = false }) { pin -> changingPin = false; c.scope.launch { c.changePin(pin) } }
    account?.let { a ->
        if (editing) ProfileDialog(a.name(lang), { editing = false }) { name -> editing = false; c.scope.launch { c.account.rename(name)?.let { c.say(it.text(lang)) } } }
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
