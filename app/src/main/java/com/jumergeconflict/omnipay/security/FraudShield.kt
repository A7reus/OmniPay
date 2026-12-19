package com.jumergeconflict.omnipay.security

import android.util.Log
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.Bill
import com.jumergeconflict.omnipay.net.Backend
import com.jumergeconflict.omnipay.net.HttpError
import com.jumergeconflict.omnipay.util.Lang
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException

enum class RiskLevel { SAFE, CAUTION, DANGER, BLOCKED }

/**
 * [strong] means a face isn't enough to approve this payment, because it is a large one. [refusal]: the server won't allow it at all.
 * [heldDays] above 0: the receiver has no OmniPay account yet, so the money would wait that many days for them to join.
 */
data class Risk(
    val level: RiskLevel, val bn: String = "", val en: String = "", val assessmentId: String? = null, val strong: Boolean = false,
    val refusal: AppError? = null, val heldDays: Int = 0,
    /** Cash out's charge, in poisha, as the server worked it out. */
    val fee: Long = 0,
) {
    fun text(lang: Lang) = lang.pick(bn, en)
    val held get() = heldDays > 0
}

enum class ReportResult { SENT, ALREADY_REPORTED, LIMIT_REACHED, FAILED }

/** The fraud check on the server (see /backend). */
interface FraudShield {
    /**
     * Null when the check didn't work. Then nothing can be paid, because silence would sound like "safe".
     * [requestId]: the payment answers someone's request for money. [bill]: it pays that bill. [orderId]: the order a purchase pays.
     * [source]: "account" or "card", where added money comes from. [plan]: the loan or savings plan it takes, repays, fills or closes.
     */
    suspend fun assess(
        kind: DraftKind, phone: String, amount: Long, requestId: String? = null, bill: Bill? = null, scheduleId: String? = null, orderId: String? = null,
        source: String? = null, plan: String? = null,
    ): Risk?
    /** What others have reported about a number. Null when it can't be looked up. */
    suspend fun lookUp(phone: String): Risk?
    suspend fun report(phone: String): ReportResult
}

class VigilClient(private val backend: Backend, private val deviceId: String) : FraudShield {
    override suspend fun assess(kind: DraftKind, phone: String, amount: Long, requestId: String?, bill: Bill?, scheduleId: String?, orderId: String?, source: String?, plan: String?): Risk? = attempt {
        val body = buildJsonObject {
            put("receiver", phone); put("amount_poisha", amount); put("device_id", deviceId)
            put("kind", kind.server)
            requestId?.let { put("request_id", it) }
            scheduleId?.let { put("schedule_id", it) }
            orderId?.let { put("order_id", it) }
            source?.let { put("source", it) }
            plan?.let { put("plan_id", it) }
            bill?.let { b -> put("bill", buildJsonObject { put("biller", b.biller.key); put("account", b.account) }) }
        }
        try {
            parseRisk(backend.call("v1/assess", body, WAIT)).also { requireNotNull(it.assessmentId) { "No assessment id" } }
        } catch (e: HttpError) {
            // The bill was paid meanwhile, the request was taken back, …: said before the user confirms, not after.
            if (e.code == 409 && e.reason != null) Risk(RiskLevel.BLOCKED, refusal = Errors.refused(e.reason!!)) else throw e
        }
    }

    override suspend fun lookUp(phone: String): Risk? = attempt { parseRisk(backend.call("v1/accounts/$phone", timeoutMs = WAIT)) }

    override suspend fun report(phone: String): ReportResult = try {
        val recorded = backend.call("v1/reports", buildJsonObject { put("phone", phone) }, WAIT)["recorded"]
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

    private suspend fun <T : Any> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Log.w("VigilClient", "Fraud check failed: ${e.message}"); null
    } catch (e: IllegalArgumentException) { // unexpected JSON
        Log.w("VigilClient", "Unexpected reply from the server"); null
    }

    companion object {
        private const val WAIT = 12_000L

        fun parseRisk(json: JsonObject): Risk {
            fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
            val level = requireNotNull(RiskLevel.entries.firstOrNull { it.name == json.text("level").uppercase() }) { "Unknown level" }
            val message = json["message"]?.jsonObject
            val reasons = json["reasons"]?.jsonArray?.map { it.jsonObject }.orEmpty()
            fun words(lang: String) = message?.text(lang) ?: reasons.joinToString(" ") { it.text(lang) }
            val held = if (json.text("held") == "true") json.text("held_days").toIntOrNull() ?: 7 else 0
            return Risk(
                level, words("bn"), words("en"), json.text("assessment_id").ifEmpty { null }, json.text("strong") == "true", heldDays = held,
                fee = json.text("fee_poisha").toLongOrNull() ?: 0,
            )
        }
    }
}
