package com.jumergeconflict.omnipay.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.jumergeconflict.omnipay.OmniPayApp
import com.jumergeconflict.omnipay.R
import com.jumergeconflict.omnipay.net.Backend
import com.jumergeconflict.omnipay.net.HttpError
import com.jumergeconflict.omnipay.util.Lang
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Push notifications through Firebase Cloud Messaging: an AI app waiting for the owner's answer, or money that arrived,
 * while OmniPay is closed.
 *
 * The APK holds no Firebase settings. They come from our server (GET /v1/push/config) and are kept on the phone, so a
 * message that wakes the app can be shown before the server is reached. Without them, or without the server, there are
 * simply no push notifications; the app polls for AI requests itself while it is open.
 */
class Push(private val context: Context, private val backend: Backend, private val scope: CoroutineScope) {
    private val saved = context.getSharedPreferences("push", Context.MODE_PRIVATE)
    @Volatile private var done = false

    /** At process start, with the settings from last time. */
    fun startFromSaved() {
        val keys = KEYS.map { saved.getString(it, null) ?: return }
        start(keys)
    }

    /** Once per run of the app: the server's settings (they may change), then this phone's address for messages. */
    suspend fun refresh() {
        if (done || !backend.configured) return
        try {
            val config = backend.call("v1/push/config", timeoutMs = 20_000)
            val keys = KEYS.map { requireNotNull(config[it]).jsonPrimitive.content }
            saved.edit { KEYS.zip(keys).forEach { (k, v) -> putString(k, v) } }
            start(keys)
            send(token())
            done = true
        } catch (e: HttpError) {
            if (e.code == 404) done = true else Log.w(TAG, "No push settings: ${e.message}") // 404: push is off on this server
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // no network, no Google Play services, ...: try again next time the app opens
            Log.w(TAG, "Push isn't ready: ${e.javaClass.simpleName}")
        }
    }

    /** Firebase gave this phone a new address. */
    fun tokenChanged(token: String) {
        scope.launch {
            try { send(token) } catch (e: IOException) { done = false; Log.w(TAG, "Couldn't send the new push token: ${e.message}") }
        }
    }

    private suspend fun send(token: String) {
        backend.call("v1/me/push-token", buildJsonObject { put("token", token) }, timeoutMs = 20_000, method = "PUT")
    }

    private fun start(keys: List<String>) {
        if (FirebaseApp.getApps(context).isNotEmpty()) return // started already; new settings are used from the next start
        val (projectId, appId, apiKey, senderId) = keys
        FirebaseApp.initializeApp(context, FirebaseOptions.Builder().setProjectId(projectId).setApplicationId(appId).setApiKey(apiKey).setGcmSenderId(senderId).build())
    }

    private suspend fun token(): String = suspendCancellableCoroutine { next ->
        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            if (task.isSuccessful && task.result != null) next.resume(task.result)
            else next.resumeWithException(IOException("No push token", task.exception))
        }
    }

    private companion object {
        const val TAG = "Push"
        val KEYS = listOf("project_id", "app_id", "api_key", "sender_id")
    }
}

/** Receives the server's messages. They carry the text in both languages; the app shows it in the owner's. */
class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) = (application as OmniPayApp).push.tokenChanged(token)

    override fun onMessageReceived(message: RemoteMessage) {
        val c = (application as OmniPayApp).container
        val data = message.data
        val inUse = c.inFront && !c.ui.locked.value
        if (c.inFront) c.scope.launch { c.account.refresh(0) }
        // In the open app an AI app's request comes up within seconds by itself (OmniPayRoot.AgentRequestWatch).
        if (data["kind"] == Alerts.AGENT && inUse) return
        // Only the phone with the account's SIM hears about the account. The demo account of debug builds has none.
        val session = runBlocking { c.session.load() }
        if (!session.isDemo && !c.sims.view().holds(session.sim)) return
        Alerts.show(this, data, runBlocking { c.settings.load() }.language)
    }
}

/** The notifications themselves. Nothing in them can approve anything: that needs the app, and the owner's face or finger. */
object Alerts {
    const val AGENT = "agent_request"
    private const val MONEY = "money"

    fun allowed(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    @SuppressLint("MissingPermission") // checked by allowed()
    fun show(context: Context, data: Map<String, String>, lang: Lang) {
        val kind = data["kind"] ?: return
        val title = lang.pick(data["title_bn"] ?: return, data["title_en"] ?: return)
        val body = lang.pick(data["body_bn"].orEmpty(), data["body_en"].orEmpty())
        if (!allowed(context)) return
        channels(context, lang)
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        val n = NotificationCompat.Builder(context, if (kind == AGENT) AGENT else MONEY)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(if (kind == AGENT) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS)
            .setPriority(if (kind == AGENT) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(open)
            .setAutoCancel(true)
            .apply { data["expires_seconds"]?.toLongOrNull()?.let { setTimeoutAfter(it * 1000) } }
            .build()
        NotificationManagerCompat.from(context).notify(id(kind, data["id"]), n)
    }

    /** The app is showing this request itself now. */
    fun cancel(context: Context, requestId: String) = NotificationManagerCompat.from(context).cancel(id(AGENT, requestId))

    private fun id(kind: String, requestId: String?) = if (kind == AGENT && requestId != null) requestId.hashCode() else System.currentTimeMillis().toInt()

    /** Named in the owner's language. Creating them again only renames them. */
    private fun channels(context: Context, lang: Lang) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel(AGENT, lang.pick("AI অ্যাপের অনুরোধ", "AI app requests"), NotificationManager.IMPORTANCE_HIGH)
                .apply { description = lang.pick("কোনো AI অ্যাপ আপনার অনুমতির অপেক্ষায় থাকলে", "When an AI app is waiting for your approval") },
            NotificationChannel(MONEY, lang.pick("টাকা আর অনুরোধ", "Money and requests"), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = lang.pick("কেউ টাকা পাঠালে, টাকা চাইলে, বা আপনার পাঠানো টাকা কেউ নিলে", "When someone sends you money, asks you for money, or collects money you sent") },
        ))
    }
}
