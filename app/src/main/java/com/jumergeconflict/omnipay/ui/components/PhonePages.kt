package com.jumergeconflict.omnipay.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.jumergeconflict.omnipay.agent.ToolExecutor
import com.jumergeconflict.omnipay.navigation.PhonePage
import com.jumergeconflict.omnipay.security.KeystoreFingerprint

/** Leaves OmniPay for one of the phone's own screens. Some phones lack one of them, so the general settings are the way round. */
fun Context.open(page: PhonePage) {
    val intent = when (page) {
        PhonePage.PERMISSIONS -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        PhonePage.NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        PhonePage.VOICE -> Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
        PhonePage.FINGERPRINT -> KeystoreFingerprint.settings()
        PhonePage.CALL_SUPPORT -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:${ToolExecutor.HOTLINE}"))
    }
    try { startActivity(intent) }
    catch (_: ActivityNotFoundException) { if (page != PhonePage.CALL_SUPPORT) runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
}
