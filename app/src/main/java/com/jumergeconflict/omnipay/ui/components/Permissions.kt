package com.jumergeconflict.omnipay.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notifications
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.core.content.ContextCompat
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.navigation.PhonePage
import com.jumergeconflict.omnipay.ui.theme.tr
import kotlinx.coroutines.launch

/** Asks for one of the phone's permissions. [touch] explains in a dialog; [spoken] explains out loud, for whoever may not see the screen. */
class PermissionAccess(val touch: () -> Unit, val spoken: () -> Unit)

/** Why OmniPay wants the contacts. Said before Android asks, by the dialog or by the assistant. */
val CONTACTS_REASON = "ফোনের কন্টাক্ট দেখালে নাম বলেই টাকা পাঠাতে বা রিচার্জ করতে পারবেন। কার OmniPay আছে জানতে শুধু নম্বরগুলো আমাদের সার্ভারে মেলানো হয়, রাখা হয় না।" to
    "With your phone's contacts you can pay or recharge people by name. Only the numbers are checked on our server, to see who has OmniPay, and they aren't kept."

/** Why OmniPay wants to show notifications. */
val NOTIFICATIONS_REASON = "নোটিফিকেশন চালু থাকলে OmniPay বন্ধ থাকলেও জানতে পারবেন, কোনো AI অ্যাপ আপনার অনুমতি চাইছে বা কেউ টাকা পাঠিয়েছে। নোটিফিকেশন থেকে কিছু অনুমোদন হয় না; সেটা অ্যাপেই, আপনার মুখ বা আঙুলের ছাপ দিয়ে।" to
    "With notifications on, you'll know when an AI app is waiting for your approval or someone sends you money, even while OmniPay is closed. Nothing is approved from a notification; that happens in the app, with your face or fingerprint."

/** Why OmniPay wants the phone's rough location. */
val LOCATION_REASON = "ফোনের আনুমানিক অবস্থান জানালে সবচেয়ে কাছের এজেন্ট আগে দেখাবো। অবস্থানটা শুধু ফোনেই কাজে লাগে, কোথাও পাঠানো হয় না।" to
    "With your phone's rough location I can list the nearest agents first. It is only used on the phone and never sent anywhere."

/** After a refusal Android stops asking, so the app's permission page is opened instead. Once allowed, the contacts are read at once. */
@Composable
fun rememberContactsAccess(c: AppContainer): PermissionAccess = rememberPermissionAccess(
    c, Manifest.permission.READ_CONTACTS, { c.contacts.allowed() }, { c.scope.launch { c.contacts.sync(0) } },
    CONTACTS_REASON, "কন্টাক্টের পারমিশন" to "Contacts permission", Icons.Rounded.Contacts, PhonePage.PERMISSIONS,
    "আগে অনুমতি দেননি, তাই ফোন আর জিজ্ঞেস করবে না। OmniPay-র পারমিশন পেজ খুলছি। সেখানে কন্টাক্ট চালু করুন।" to "You said no before, so the phone won't ask again. Opening OmniPay's permission page: turn on Contacts there.",
)

/** Coarse location only: a few hundred metres is plenty to find a shop. */
@Composable
fun rememberLocationAccess(c: AppContainer, onAllowed: () -> Unit = {}): PermissionAccess = rememberPermissionAccess(
    c, Manifest.permission.ACCESS_COARSE_LOCATION, { c.banking.locationAllowed() }, onAllowed,
    LOCATION_REASON, "অবস্থানের পারমিশন" to "Location permission", Icons.Rounded.LocationOn, PhonePage.PERMISSIONS,
    "আগে অনুমতি দেননি, তাই ফোন আর জিজ্ঞেস করবে না। OmniPay-র পারমিশন পেজ খুলছি। সেখানে লোকেশন চালু করুন।" to "You said no before, so the phone won't ask again. Opening OmniPay's permission page: turn on Location there.",
)

/** Android 13 and later ask; before that, or once refused or turned off, the app's notification settings are opened instead. */
@Composable
fun rememberNotificationsAccess(c: AppContainer, onAllowed: () -> Unit = {}): PermissionAccess = rememberPermissionAccess(
    c, if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null, c.notificationsAllowed, onAllowed,
    NOTIFICATIONS_REASON, "নোটিফিকেশন" to "Notifications", Icons.Rounded.Notifications, PhonePage.NOTIFICATIONS,
    "ফোন আর জিজ্ঞেস করবে না। OmniPay-র নোটিফিকেশন সেটিংস খুলছি। সেখানে নোটিফিকেশন চালু করুন।" to "The phone won't ask again. Opening OmniPay's notification settings: turn notifications on there.",
)

/** Whether [check] holds, looked at again each time OmniPay comes back from the phone's settings or a permission dialog. */
@Composable
fun rememberAllowed(check: () -> Boolean): Boolean {
    var on by remember { mutableStateOf(check()) }
    LifecycleResumeEffect(Unit) { on = check(); onPauseOrDispose {} }
    return on
}

/** [permission] null: there is nothing to ask for, only [page] to open. */
@Composable
private fun rememberPermissionAccess(
    c: AppContainer, permission: String?, allowed: () -> Boolean, onAllowed: () -> Unit,
    reasons: Pair<String, String>, titles: Pair<String, String>, icon: ImageVector, page: PhonePage, settingsNowText: Pair<String, String>,
): PermissionAccess {
    val context = LocalContext.current
    var explain by remember { mutableStateOf(false) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && allowed()) onAllowed() else refused = true
    }
    val reason = tr(reasons.first, reasons.second)
    val where = tr("এখন ফোন অনুমতি চাইবে। স্ক্রিনের ঠিক মাঝখানের একটু নিচে চাপ দিলেই অনুমতি দেওয়া হবে।", "Your phone will ask now. Tap just below the middle of the screen to allow it.")
    val settingsNow = tr(settingsNowText.first, settingsNowText.second)
    fun granted() = permission == null || ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    // Android only shows its dialog again if it would also show a reason. Otherwise it says no by itself.
    // Allowed but still off (notifications turned off in the phone's settings): only that page can turn it on.
    fun settingsOnly() = permission == null || granted() ||
        (refused && context.activity()?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, permission) } == false)
    fun ask() = if (permission == null || settingsOnly()) c.say(settingsNow) { context.open(page) } else launcher.launch(permission)
    if (explain) {
        LaunchedEffect(Unit) { c.say(reason) }
        AlertDialog(
            onDismissRequest = { explain = false },
            icon = { Icon(icon, null) },
            title = { Text(tr(titles.first, titles.second)) },
            text = { Text(reason) },
            confirmButton = { PlainButton(tr("ঠিক আছে", "Continue"), { explain = false; ask() }) },
            dismissButton = { PlainButton(tr("এখন না", "Not now"), { explain = false }) },
        )
    }
    return PermissionAccess(
        touch = { if (allowed()) onAllowed() else explain = true },
        spoken = {
            if (allowed()) onAllowed()
            // The assistant has just said why, so only where to tap is left.
            else if (talkBackOn(context) || settingsOnly()) ask() else c.say(where) { ask() }
        },
    )
}

internal tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
