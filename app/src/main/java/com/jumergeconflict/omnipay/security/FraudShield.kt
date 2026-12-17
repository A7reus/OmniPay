package com.jumergeconflict.omnipay.security

import android.util.Log
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.util.Lang
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** UNKNOWN means the check itself failed. The user is told, because silence would sound like "safe". */
enum class RiskLevel { SAFE, CAUTION, DANGER, BLOCKED, UNKNOWN }

data class Risk(val level: RiskLevel, val bn: String = "", val en: String = "", val assessmentId: String? = null) {
    fun text(lang: Lang) = lang.pick(bn, en)

    companion object {
        val UNCHECKED = Risk(RiskLevel.UNKNOWN, "প্রতারণার ঝুঁকি চেক করা যায়নি। প্রাপককে চিনলে তবেই পাঠান।", "The fraud check didn't work. Only continue if you know this person.")
    }
}

enum class ReportResult { SENT, ALREADY_REPORTED, LIMIT_REACHED, FAILED }

/** The fraud backend (see /backend). */
interface FraudShield {
    /** Free hosts sleep when idle. Called when the app opens, so the backend is awake by the first payment. */
    fun wake()
    /** Null when no backend is configured. Never throws for network trouble. */
    suspend fun assess(kind: DraftKind, phone: String, amount: Long): Risk?
    /** What others have reported about a number. Null when it can't be looked up. */
    suspend fun lookUp(phone: String): Risk?
    suspend fun report(phone: String): ReportResult
    /** Adds a finished payment to the account records, in the background. */
    fun paid(draft: Draft, txn: Txn)

    object Off : FraudShield {
        override fun wake() = Unit
        override suspend fun assess(kind: DraftKind, phone: String, amount: Long): Risk? = null
        override suspend fun lookUp(phone: String): Risk? = null
        override suspend fun report(phone: String) = ReportResult.FAILED
        override fun paid(draft: Draft, txn: Txn) = Unit
    }
}

class VigilClient(
    private val baseUrl: String,
    private val appKey: String,
    private val deviceId: String,
    private val myPhone: suspend () -> String,
    private val scope: CoroutineScope,
) : FraudShield {
    // Short, because the user is waiting to hear the read-back.
    private val http = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).callTimeout(4, TimeUnit.SECONDS).build()

    private class HttpError(val code: Int) : IOException("HTTP $code")

    override fun wake() { scope.launch { attempt { call("health") } } }

    override suspend fun assess(kind: DraftKind, phone: String, amount: Long): Risk? = attempt {
        parseRisk(call("v1/assess", transfer(kind, phone, amount)))
    } ?: Risk.UNCHECKED

    override suspend fun lookUp(phone: String): Risk? = attempt { parseRisk(call("v1/accounts/$phone")) }

    override suspend fun report(phone: String): ReportResult = try {
        val recorded = call("v1/reports", buildJsonObject { put("reporter", myPhone()); put("phone", phone) })["recorded"]
        if (recorded?.jsonPrimitive?.contentOrNull == "true") ReportResult.SENT else ReportResult.ALREADY_REPORTED
    } catch (e: HttpError) {
        if (e.code == 429) ReportResult.LIMIT_REACHED else ReportResult.FAILED
    } catch (_: IOException) {
        ReportResult.FAILED
    } catch (e: CancellationException) {
        throw e
    } catch (_: IllegalArgumentException) {
        ReportResult.FAILED
    }

    override fun paid(draft: Draft, txn: Txn) {
        scope.launch {
            // The transaction id makes repeats harmless.
            repeat(3) { n ->
                val done = attempt {
                    call("v1/transactions", transfer(draft.kind, txn.phone, txn.amount) {
                        put("id", txn.id)
                        draft.risk?.assessmentId?.let { put("assessment_id", it) }
                    })
                }
                if (done != null) return@launch
                delay(3_000L * (n + 1))
            }
        }
    }

    private suspend fun transfer(kind: DraftKind, phone: String, amount: Long, more: JsonObjectBuilder.() -> Unit = {}): JsonObject {
        val sender = myPhone()
        return buildJsonObject {
            put("sender", sender); put("receiver", phone); put("amount_poisha", amount); put("device_id", deviceId)
            put("kind", when (kind) { DraftKind.SEND -> "send"; DraftKind.QR_PAYMENT -> "payment"; DraftKind.RECHARGE -> "recharge" })
            more()
        }
    }

    private suspend fun <T : Any> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Log.w("VigilClient", "Fraud check failed: ${e.message}"); null
    } catch (e: IllegalArgumentException) { // unexpected JSON
        Log.w("VigilClient", "Unexpected reply from the fraud backend"); null
    }

    private suspend fun call(path: String, body: JsonObject? = null): JsonObject = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("${baseUrl.trimEnd('/')}/$path").header("X-App-Key", appKey)
            .apply { body?.let { post(it.toString().toRequestBody("application/json".toMediaType())) } }.build()
        http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw HttpError(r.code)
            Json.parseToJsonElement(r.body.string()).jsonObject
        }
    }

    companion object {
        fun parseRisk(json: JsonObject): Risk {
            fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
            val level = requireNotNull(RiskLevel.entries.firstOrNull { it.name == json.text("level").uppercase() }) { "Unknown level" }
            val message = json["message"]?.jsonObject
            val reasons = json["reasons"]?.jsonArray?.map { it.jsonObject }.orEmpty()
            fun words(lang: String) = message?.text(lang) ?: reasons.joinToString(" ") { it.text(lang) }
            return Risk(level, words("bn"), words("en"), json.text("assessment_id").ifEmpty { null })
        }
    }
}
