package com.jumergeconflict.omnipay.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.navigation.PhonePage
import com.jumergeconflict.omnipay.ui.theme.tr
import kotlinx.coroutines.launch

/** Asks for the phone's contacts. [touch] explains in a dialog; [spoken] explains out loud, for whoever may not see the screen. */
class ContactsAccess(val touch: () -> Unit, val spoken: () -> Unit)

/** Why OmniPay wants the contacts. Said before Android asks, by the dialog or by the assistant. */
val CONTACTS_REASON = "ফোনের কন্টাক্ট দেখালে নাম বলেই টাকা পাঠাতে বা রিচার্জ করতে পারবেন। কার OmniPay আছে জানতে শুধু নম্বরগুলো আমাদের সার্ভারে মেলানো হয়, রাখা হয় না।" to
    "With your phone's contacts you can pay or recharge people by name. Only the numbers are checked on our server, to see who has OmniPay, and they aren't kept."

/** After a refusal Android stops asking, so the app's permission page is opened instead. Once allowed, the contacts are read at once. */
@Composable
fun rememberContactsAccess(c: AppContainer): ContactsAccess {
    val context = LocalContext.current
    var explain by remember { mutableStateOf(false) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) c.scope.launch { c.contacts.sync(0) } else refused = true
    }
    val reason = tr(CONTACTS_REASON.first, CONTACTS_REASON.second)
    val where = tr("এখন ফোন অনুমতি চাইবে। স্ক্রিনের ঠিক মাঝখানের একটু নিচে চাপ দিলেই অনুমতি দেওয়া হবে।", "Your phone will ask now. Tap just below the middle of the screen to allow it.")
    val settingsNow = tr("আগে অনুমতি দেননি, তাই ফোন আর জিজ্ঞেস করবে না। OmniPay-র পারমিশন পেজ খুলছি। সেখানে কন্টাক্ট চালু করুন।", "You said no before, so the phone won't ask again. Opening OmniPay's permission page: turn on Contacts there.")
    // Android only shows its dialog again if it would also show a reason. Otherwise it says no by itself.
    fun refusedForGood() = refused && context.activity()?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.READ_CONTACTS) } == false
    fun ask() = if (refusedForGood()) c.say(settingsNow) { context.open(PhonePage.PERMISSIONS) } else permission.launch(Manifest.permission.READ_CONTACTS)
    if (explain) {
        LaunchedEffect(Unit) { c.say(reason) }
        AlertDialog(
            onDismissRequest = { explain = false },
            icon = { Icon(Icons.Rounded.Contacts, null) },
            title = { Text(tr("কন্টাক্টের পারমিশন", "Contacts permission")) },
            text = { Text(reason) },
            confirmButton = { PlainButton(tr("ঠিক আছে", "Continue"), { explain = false; ask() }) },
            dismissButton = { PlainButton(tr("এখন না", "Not now"), { explain = false }) },
        )
    }
    return ContactsAccess(
        touch = { if (c.contacts.allowed()) c.scope.launch { c.contacts.sync(0) } else explain = true },
        spoken = {
            if (c.contacts.allowed()) c.scope.launch { c.contacts.sync(0) }
            // The assistant has just said why (CONTACTS_REASON), so only where to tap is left.
            else if (talkBackOn(context) || refusedForGood()) ask() else c.say(where) { ask() }
        },
    )
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
