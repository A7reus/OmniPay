package com.jumergeconflict.omnipay.net

import com.jumergeconflict.omnipay.data.Account
import com.jumergeconflict.omnipay.data.AgentAsk
import com.jumergeconflict.omnipay.data.AgentLink
import com.jumergeconflict.omnipay.data.AgentRequest
import com.jumergeconflict.omnipay.data.AgentScope
import com.jumergeconflict.omnipay.data.Bill
import com.jumergeconflict.omnipay.data.Biller
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.MoneyRequest
import com.jumergeconflict.omnipay.data.Notice
import com.jumergeconflict.omnipay.data.RequestStatus
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.data.TxnStatus
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.security.Draft
import com.jumergeconflict.omnipay.security.RiskLevel
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.io.IOException

/** Everything the server knows about the account, at one moment. */
data class Snapshot(
    val account: Account, val txns: List<Txn>, val notices: List<Notice>, val contacts: List<Contact>,
    val agents: List<AgentLink> = emptyList(), val requests: List<AgentRequest> = emptyList(), val asks: List<MoneyRequest> = emptyList(),
)

sealed interface Answer {
    /** [paid] is the transaction, after a payment. */
    data class Ok(val now: Snapshot, val paid: Txn? = null) : Answer
    data class Refused(val reason: String) : Answer
    /** Nothing came back. The server may still have done it. */
    data object Unreachable : Answer
}

/** The money and history of the account this phone is logged in to. They live on the server; the app can only ask. */
interface Wallet {
    suspend fun load(): Answer
    /** Safe to repeat: the server makes each draft's payment once. */
    suspend fun pay(draft: Draft): Answer
    /** Null marks them all. */
    suspend fun markRead(ids: List<Long>?): Answer
    /** Which of these numbers have an OmniPay account. Null when the server can't be reached. */
    suspend fun lookup(phones: List<String>): Set<String>?
    /** What connected AI agents are waiting for. Null when the server can't be reached. */
    suspend fun agentRequests(): List<AgentRequest>?
    /** Approving needs a face or fingerprint proof for this request first (Identity.verify). [name] is what the user calls the receiver. */
    suspend fun answer(request: String, approve: Boolean, name: String? = null, scopes: Set<AgentScope>? = null): Answer
    suspend fun disconnect(agent: String): Answer
    /** Asks an OmniPay account for money. Nothing moves; [nameBn] and [nameEn] are what the owner calls them. */
    suspend fun requestMoney(phone: String, amount: Long, note: String?, nameBn: String, nameEn: String): Answer
    /** Says no to someone who asked the owner for money. */
    suspend fun decline(request: String): Answer
    /** Takes back the owner's own request. */
    suspend fun withdraw(request: String): Answer
    /** Last month's bill of one account with a sample company. Null when the server can't be reached. */
    suspend fun bill(biller: Biller, account: String): Bill?
    suspend fun rename(name: String): Answer
    /** Back to the sample balance and history. */
    suspend fun reset(): Answer
    suspend fun logOut()
    /** Debug builds only: an account of its own for this install, without an NID. */
    suspend fun openDemo(): Answer
}

class ServerWallet(private val backend: Backend) : Wallet {
    override suspend fun load() = ask("v1/me", null)
    override suspend fun pay(draft: Draft) = ask("v1/payments", buildJsonObject {
        put("assessment_id", draft.risk.assessmentId); put("name_bn", draft.nameBn); put("name_en", draft.nameEn)
        draft.note?.let { put("note", it) }
        put("accepted_risk", draft.risk.level == RiskLevel.DANGER) // DraftManager has asked a second time by now
    })
    override suspend fun markRead(ids: List<Long>?) = ask("v1/me/notices/read", buildJsonObject { put("ids", ids?.let { l -> JsonArray(l.map { JsonPrimitive(it) }) } ?: JsonNull) })
    override suspend fun lookup(phones: List<String>): Set<String>? = quietly {
        phones.chunked(1_000).flatMap { part ->
            backend.call("v1/people/lookup", buildJsonObject { put("phones", JsonArray(part.map { JsonPrimitive(it) })) }, WAIT).getValue("on_omnipay").jsonArray.map { it.jsonPrimitive.content }
        }.toSet()
    }
    override suspend fun agentRequests(): List<AgentRequest>? = quietly { backend.call("v1/me/agent-requests", timeoutMs = WAIT).each("requests", ::request).filterNotNull() }
    override suspend fun answer(request: String, approve: Boolean, name: String?, scopes: Set<AgentScope>?) = ask("v1/me/agent-requests/$request", buildJsonObject {
        put("approve", approve)
        name?.let { put("name", it) }
        scopes?.let { put("scopes", JsonArray(it.map { s -> JsonPrimitive(s.key) })) }
    })
    override suspend fun disconnect(agent: String) = ask("v1/me/agents/$agent", null, "DELETE")
    override suspend fun requestMoney(phone: String, amount: Long, note: String?, nameBn: String, nameEn: String) = ask("v1/money-requests", buildJsonObject {
        put("phone", phone); put("amount_poisha", amount); note?.let { put("note", it) }; put("name_bn", nameBn); put("name_en", nameEn)
    })
    override suspend fun decline(request: String) = ask("v1/money-requests/$request/decline", NOTHING)
    override suspend fun withdraw(request: String) = ask("v1/money-requests/$request", null, "DELETE")
    override suspend fun bill(biller: Biller, account: String): Bill? = quietly {
        val j = backend.call("v1/bills/lookup", buildJsonObject { put("biller", biller.key); put("account", account) }, WAIT)
        Bill(biller, j.text("phone"), j.text("account"), j.text("customer_bn"), j.text("customer_en"), j.text("month_bn"), j.text("month_en"),
            j.number("amount_poisha"), j.getValue("paid").jsonPrimitive.boolean)
    }
    override suspend fun rename(name: String) = ask("v1/me/name", buildJsonObject { put("name", name) }, "PUT")
    override suspend fun reset() = ask("v1/me/reset", NOTHING)
    override suspend fun logOut() { try { backend.call("v1/me/logout", NOTHING, WAIT) } catch (_: IOException) {} catch (_: IllegalArgumentException) {} }
    override suspend fun openDemo() = ask("v1/demo", NOTHING)

    private suspend fun <T : Any> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) { // unexpected JSON
        null
    }

    private suspend fun ask(path: String, body: JsonObject?, method: String = if (body == null) "GET" else "POST"): Answer = try {
        val r = backend.call(path, body, WAIT, method)
        Answer.Ok(snapshot(r), r["transaction"]?.let { txn(it.jsonObject) })
    } catch (e: HttpError) {
        e.reason?.let { Answer.Refused(it) } ?: Answer.Unreachable
    } catch (_: IOException) {
        Answer.Unreachable
    } catch (e: CancellationException) {
        throw e
    } catch (_: RuntimeException) { // unexpected JSON
        Answer.Unreachable
    }

    companion object {
        private const val WAIT = 12_000L
        private val NOTHING = JsonObject(emptyMap())

        private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
        private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.long
        private fun JsonObject.maybe(key: String) = this[key]?.jsonPrimitive?.contentOrNull
        private fun JsonObject.keys(key: String) = this[key]?.let { v -> (v as? JsonArray)?.joinToString(",") { it.jsonPrimitive.content } }.orEmpty()
        private fun <T> JsonObject.each(key: String, read: (JsonObject) -> T) = getValue(key).jsonArray.map { read(it.jsonObject) }

        private fun txn(j: JsonObject) = Txn(
            j.text("id"), requireNotNull(TxnType.fromKey(j.text("type"))), j.text("name_bn"), j.text("name_en"), j.text("phone"),
            j.number("amount"), j.number("timestamp"), note = j["note"]?.jsonPrimitive?.contentOrNull,
            status = TxnStatus.fromKey(j.maybe("status")), heldUntil = j.maybe("held_until")?.toLongOrNull(),
        )

        private fun moneyRequest(j: JsonObject) = MoneyRequest(
            j.text("id"), j.text("direction") == "in", j.text("phone"), j.text("name_bn"), j.text("name_en"), j.number("amount"),
            j.maybe("note"), RequestStatus.fromKey(j.text("status")), j.number("created_at"), j.number("expires_at"),
        )

        fun snapshot(j: JsonObject) = Snapshot(
            account = j.getValue("account").jsonObject.let {
                Account(
                    nameBn = it.text("name_bn"), nameEn = it.text("name_en"), phone = it.text("phone"), balance = it.number("balance"),
                    billAccounts = (j["bill_accounts"] as? JsonObject)?.entries?.joinToString(";") { (k, v) -> "$k=${v.jsonPrimitive.content}" }.orEmpty(),
                )
            },
            txns = j.each("transactions", ::txn),
            notices = j.each("notices") { Notice(it.number("id"), it.text("title_bn"), it.text("title_en"), it.text("body_bn"), it.text("body_en"), it.number("timestamp"), it.getValue("read").jsonPrimitive.boolean) },
            contacts = j.each("contacts") { Contact(it.text("id"), it.text("name_bn"), it.text("name_en"), it.text("phone"), onOmniPay = true) },
            agents = j["agents"]?.let { j.each("agents") { a -> AgentLink(a.text("id"), a.text("name"), a.keys("scopes"), a.number("created_at"), a.maybe("last_used_at")?.toLongOrNull()) } }.orEmpty(),
            requests = j["agent_requests"]?.let { j.each("agent_requests", ::request).filterNotNull() }.orEmpty(),
            asks = j["money_requests"]?.let { j.each("money_requests", ::moneyRequest) }.orEmpty(),
        )

        /** One request an agent is waiting on. Kinds this app doesn't know yet are left out. */
        fun request(r: JsonObject): AgentRequest? {
            val kind = AgentAsk.entries.firstOrNull { it.name == r.text("kind").uppercase() } ?: return null
            val risk = r["risk"] as? JsonObject
            val message = risk?.get("message") as? JsonObject
            return AgentRequest(
                id = r.text("id"), kind = kind, agent = r.text("agent"),
                createdAt = r.number("created_at"), expiresAt = r.number("expires_at"), code = r.maybe("code"), scopeKeys = r.keys("scopes"),
                amount = r.maybe("amount_poisha")?.toLongOrNull(), receiver = r.maybe("receiver"), note = r.maybe("note"), receiverName = r.maybe("receiver_name"),
                strong = r.maybe("strong") == "true", riskLevel = risk?.maybe("level"), riskBn = message?.maybe("bn").orEmpty(), riskEn = message?.maybe("en").orEmpty(),
            )
        }
    }
}
