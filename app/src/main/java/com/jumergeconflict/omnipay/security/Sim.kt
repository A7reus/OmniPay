package com.jumergeconflict.omnipay.security

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.jumergeconflict.omnipay.BuildConfig
import com.jumergeconflict.omnipay.util.PhoneNumber
import com.jumergeconflict.omnipay.util.PhoneOperator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom
import java.util.Locale

/** A message that arrived: who sent it, what it carried, and the SIM it came in on, when Android says. */
class Arrival(val from: String, val data: ByteArray, val sim: Int?)

enum class Sent { ARRIVED, NOT_SENT, NOT_ARRIVED }

/** The SIM cards in this phone, as Android describes them. Each SIM has an id, which stays the same while that SIM is in the phone. */
interface SimCards {
    /** A working SIM is in the phone. Needs no permission. */
    fun present(): Boolean
    /** The SIMs in the phone, each with its mobile network ("47001") when known. Null while OmniPay may not look. */
    fun networks(): Map<Int, String?>?
    /** The SIM that Android says has [phone]'s number. Many SIMs don't say their number, so null proves nothing. */
    fun withNumber(phone: String): Int?
    /** OmniPay may send a text and see the one that comes back. */
    fun canText(): Boolean
    /** Sends each SIM in [from] its own [data] to [to], then waits [waitMs] for an arrival that [accept]s. */
    suspend fun loop(from: List<Int>, to: String, data: Map<Int, ByteArray>, waitMs: Long, accept: (Arrival) -> Boolean): Pair<Sent, Arrival?>

    /** What the rest of the app needs to know, looked at again every few seconds. */
    fun view() = SimView(present(), networks()?.keys)
}

/** [sims] is null while OmniPay may not look. */
data class SimView(val present: Boolean, val sims: Set<Int>?) {
    /** The SIM proved for the account, [sim], is still in. */
    fun holds(sim: Int?) = present && sim != null && ((sim == SimProof.TRUSTED && BuildConfig.DEBUG) || sims?.contains(sim) == true)
}

/**
 * OmniPay only works on a phone with the SIM of the account's number in it. Asking the operator costs money, so the phone proves it:
 * either Android says one of its SIMs has that number, or a message sent from this phone to that number comes back to it.
 */
class SimProof(private val cards: SimCards, private val random: SecureRandom = SecureRandom()) {
    sealed interface Result {
        data class Ok(val sim: Int) : Result
        /** OmniPay may not look at the SIMs, or send the check. */
        data object NotAllowed : Result
        /** No signal, or no credit. */
        data object NotSent : Result
        /** It went out but didn't come back: the SIM for that number isn't in this phone. */
        data object NotArrived : Result
    }

    /** Without sending anything. Null when Android doesn't say, or may not be asked. */
    fun quick(phone: String): Int? = if (cards.networks() == null) null else cards.withNumber(phone)

    /**
     * A data message, which never shows up in the Messages app, so there's nothing to forward and no code anyone can read. It is
     * random each time and only counts if it comes from [phone] itself. It goes from the SIMs of [phone]'s operator, so that it costs one message.
     */
    suspend fun byMessage(phone: String): Result {
        val sims = cards.networks() ?: return Result.NotAllowed
        if (!cards.canText()) return Result.NotAllowed
        if (sims.isEmpty()) return Result.NotSent
        val network = PhoneOperator.detect(phone)?.network
        val from = sims.filterValues { it == network }.keys.ifEmpty { sims.keys }.sorted()
        // Each SIM sends its own secret. The one that comes back came from the number itself, so the SIM that sent it is the account's,
        // even when Android doesn't say which SIM it arrived on and two SIMs are on the same operator.
        val secrets = from.associateWith { ByteArray(SECRET_BYTES).also(random::nextBytes) }
        fun owner(a: Arrival) = secrets.entries.firstOrNull { it.value.contentEquals(a.data) }?.key
        val (sent, arrival) = cards.loop(from, phone, secrets, WAIT_MS) { PhoneNumber.normalize(it.from) == phone && owner(it) != null }
        return when (sent) {
            Sent.ARRIVED -> arrival?.let(::owner)?.let { Result.Ok(it) } ?: Result.NotArrived
            Sent.NOT_SENT -> Result.NotSent
            Sent.NOT_ARRIVED -> Result.NotArrived
        }
    }

    companion object {
        const val WAIT_MS = 60_000L
        private const val SECRET_BYTES = 16
        /** Debug builds only: a SIM taken on trust, for an emulator, whose SIM can't have a Bangladeshi number. */
        const val TRUSTED = -1
    }
}

class AndroidSimCards(private val context: Context) : SimCards {
    private fun allowed(vararg permissions: String) = permissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    private val telephony get() = context.getSystemService(TelephonyManager::class.java)
    private val subscriptions get() = context.getSystemService(SubscriptionManager::class.java)

    override fun present(): Boolean {
        val t = telephony ?: return false
        val slots = if (Build.VERSION.SDK_INT >= 30) t.activeModemCount else @Suppress("DEPRECATION") t.phoneCount
        return (0 until slots).any { runCatching { t.getSimState(it) }.getOrNull() == TelephonyManager.SIM_STATE_READY }
    }

    @SuppressLint("MissingPermission")
    private fun active(): List<SubscriptionInfo>? =
        if (!allowed(Manifest.permission.READ_PHONE_STATE)) null
        else runCatching { subscriptions?.activeSubscriptionInfoList.orEmpty() }.getOrNull()

    override fun networks() = active()?.associate { it.subscriptionId to it.network() }

    private fun SubscriptionInfo.network(): String? =
        if (Build.VERSION.SDK_INT >= 29) mccString?.let { mcc -> mncString?.let { mcc + it } }
        else @Suppress("DEPRECATION") "%03d%02d".format(Locale.ROOT, mcc, mnc)

    @SuppressLint("MissingPermission", "HardwareIds")
    override fun withNumber(phone: String): Int? {
        if (!allowed(Manifest.permission.READ_PHONE_NUMBERS)) return null
        return active()?.firstOrNull { info ->
            val number = runCatching {
                if (Build.VERSION.SDK_INT >= 33) subscriptions?.getPhoneNumber(info.subscriptionId) else @Suppress("DEPRECATION") info.number
            }.getOrNull()
            number?.let(PhoneNumber::normalize) == phone
        }?.subscriptionId
    }

    override fun canText() = allowed(Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS)

    @SuppressLint("MissingPermission")
    override suspend fun loop(from: List<Int>, to: String, data: Map<Int, ByteArray>, waitMs: Long, accept: (Arrival) -> Boolean): Pair<Sent, Arrival?> = withContext(Dispatchers.Main.immediate) {
        if (!canText()) return@withContext Sent.NOT_SENT to null
        val arrived = CompletableDeferred<Arrival>()
        val allFailed = CompletableDeferred<Unit>()
        var tried = 0
        var failed = 0
        // Runs on the main thread, like this function, so the counts need no lock.
        val incoming = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val parts = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull().orEmpty()
                val sender = parts.firstOrNull()?.originatingAddress ?: return
                val sim = intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, intent.getIntExtra("subscription", -1)).takeIf { it >= 0 }
                val arrival = Arrival(sender, parts.fold(ByteArray(0)) { all, p -> all + (p.userData ?: ByteArray(0)) }, sim)
                if (accept(arrival)) arrived.complete(arrival)
            }
        }
        val reports = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) { if (resultCode != Activity.RESULT_OK && ++failed >= tried) allFailed.complete(Unit) }
        }
        val dataSms = IntentFilter(DATA_SMS_RECEIVED).apply { addDataScheme("sms"); addDataAuthority("*", PORT.toString()) }
        ContextCompat.registerReceiver(context, incoming, dataSms, Manifest.permission.BROADCAST_SMS, null, ContextCompat.RECEIVER_EXPORTED)
        ContextCompat.registerReceiver(context, reports, IntentFilter(SENT), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            from.forEachIndexed { i, sim ->
                val report = PendingIntent.getBroadcast(context, i, Intent(SENT).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                if (runCatching { sender(sim).sendDataMessage(to, null, PORT, data.getValue(sim), report, null) }.isSuccess) tried++
            }
            if (tried == 0) return@withContext Sent.NOT_SENT to null
            withTimeoutOrNull(waitMs) {
                select<Pair<Sent, Arrival?>> {
                    arrived.onAwait { Sent.ARRIVED to it }
                    allFailed.onAwait { Sent.NOT_SENT to null }
                }
            } ?: (Sent.NOT_ARRIVED to null)
        } finally {
            context.unregisterReceiver(incoming)
            context.unregisterReceiver(reports)
        }
    }

    private fun sender(sim: Int): SmsManager =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java).createForSubscriptionId(sim)
        else @Suppress("DEPRECATION") SmsManager.getSmsManagerForSubscriptionId(sim)

    private companion object {
        const val DATA_SMS_RECEIVED = "android.intent.action.DATA_SMS_RECEIVED"
        const val SENT = "com.jumergeconflict.omnipay.SIM_CHECK_SENT"
        /** The port the check goes to. A message to a port is handed to the app listening there, not to the Messages app. */
        const val PORT: Short = 8091
    }
}
