package com.jumergeconflict.omnipay.net

import com.jumergeconflict.omnipay.data.Account
import com.jumergeconflict.omnipay.data.AgentAsk
import com.jumergeconflict.omnipay.data.AgentLink
import com.jumergeconflict.omnipay.data.AgentRequest
import com.jumergeconflict.omnipay.data.AgentScope
import com.jumergeconflict.omnipay.data.Bill
import com.jumergeconflict.omnipay.data.BankLink
import com.jumergeconflict.omnipay.data.Banking
import com.jumergeconflict.omnipay.data.CashAgent
import com.jumergeconflict.omnipay.data.RemitPartner
import com.jumergeconflict.omnipay.data.Catalogue
import com.jumergeconflict.omnipay.data.Charity
import com.jumergeconflict.omnipay.data.Biller
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.Credit
import com.jumergeconflict.omnipay.data.CreditFactor
import com.jumergeconflict.omnipay.data.Loan
import com.jumergeconflict.omnipay.data.Savings
import com.jumergeconflict.omnipay.data.SavingsTerms
import com.jumergeconflict.omnipay.data.Extras
import com.jumergeconflict.omnipay.data.Limit
import com.jumergeconflict.omnipay.data.Offer
import com.jumergeconflict.omnipay.data.Order
import com.jumergeconflict.omnipay.data.Schedule
import com.jumergeconflict.omnipay.data.Statement
import com.jumergeconflict.omnipay.data.StoreCategory
import com.jumergeconflict.omnipay.data.StoreItem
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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.io.IOException

/** Everything the server knows about the account, at one moment. */
data class Snapshot(
    val account: Account, val txns: List<Txn>, val notices: List<Notice>, val contacts: List<Contact>,
    val agents: List<AgentLink> = emptyList(), val requests: List<AgentRequest> = emptyList(), val asks: List<MoneyRequest> = emptyList(),
    val extras: Extras = Extras(),
)

/** A loan offer or a new savings plan, waiting for its yes ([T]), or why there isn't one. */
sealed interface PlanAnswer<out T> {
    data class Ok<T>(val plan: T) : PlanAnswer<T>
    /** [limit]: for "loan_limit", the most that may be borrowed. */
    data class Refused(val reason: String, val limit: Long? = null) : PlanAnswer<Nothing>
    data object Unreachable : PlanAnswer<Nothing>
}

sealed interface OrderAnswer {
    data class Ok(val order: Order) : OrderAnswer
    data class Refused(val reason: String) : OrderAnswer
    data object Unreachable : OrderAnswer
}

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
    /** Adds or removes a favourite. Its name is what the owner calls them. */
    suspend fun favourite(phone: String, nameBn: String, nameEn: String, on: Boolean): Answer
    /** A payment that comes round [monthly] or weekly on [day] (1-28, or 0-6 from Monday). It is asked for when due, never made by itself. */
    suspend fun schedule(phone: String, nameBn: String, nameEn: String, amount: Long, note: String?, monthly: Boolean, day: Int): Answer
    suspend fun stopSchedule(id: String): Answer
    /** Leaves out the date that is due, without paying. */
    suspend fun skipSchedule(id: String): Answer
    /** One month, "2026-11". Null when the server can't be reached. */
    suspend fun statement(month: String): Statement?
    /** What can be bought and given to. Null when it can't be had. */
    suspend fun catalogue(): Catalogue?
    /** Prices and holds an order. Nothing is paid. */
    suspend fun order(item: String, quantity: Int, input: String?): OrderAnswer
    /** An order to pay: one's own, or a web shop's from a QR code. */
    suspend fun findOrder(id: String): OrderAnswer
    /** The bank, the agents and the remittance companies. Null when it can't be had. */
    suspend fun banking(): Banking?
    /** A sample agent puts cash in. Money only comes in, so it needs no check. */
    suspend fun cashIn(agent: String, amount: Long): Answer
    /** Money from a sample relative abroad, with the incentive. Once a day. [partner] null: any company. */
    suspend fun sampleRemittance(partner: String?): Answer
    /** The credit score with its reasons, what can be borrowed and what savings can be opened. Null when it can't be had. */
    suspend fun credit(): Credit?
    /** An offer to borrow [amount] over [months]. Taking it is a payment draft of kind LOAN. */
    suspend fun offerLoan(amount: Long, months: Int): PlanAnswer<Loan>
    /** A new DPS or FDR ([type] "dps" or "fdr"). Its first deposit is a payment draft of kind SAVINGS. */
    suspend fun openSavings(type: String, amount: Long, months: Int): PlanAnswer<Savings>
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
    override suspend fun favourite(phone: String, nameBn: String, nameEn: String, on: Boolean) =
        if (on) ask("v1/me/favourites", buildJsonObject { put("phone", phone); put("name_bn", nameBn); put("name_en", nameEn) }, "PUT")
        else ask("v1/me/favourites/$phone", null, "DELETE")
    override suspend fun schedule(phone: String, nameBn: String, nameEn: String, amount: Long, note: String?, monthly: Boolean, day: Int) = ask("v1/schedules", buildJsonObject {
        put("phone", phone); put("name_bn", nameBn); put("name_en", nameEn); put("amount_poisha", amount); note?.let { put("note", it) }
        put("every", if (monthly) "month" else "week"); put("day", day)
    })
    override suspend fun stopSchedule(id: String) = ask("v1/schedules/$id", null, "DELETE")
    override suspend fun skipSchedule(id: String) = ask("v1/schedules/$id/skip", NOTHING)
    override suspend fun statement(month: String): Statement? = quietly {
        val j = backend.call("v1/me/statement?month=$month", null, WAIT)
        Statement(
            j.text("month"), j.text("month_bn"), j.text("month_en"), j.text("name_bn"), j.text("name_en"), j.text("phone"),
            j.number("opening"), j.number("closing"), j.number("money_in"), j.number("money_out"), j.getValue("transactions").jsonArray.mapNotNull { txn(it.jsonObject) },
        )
    }
    override suspend fun catalogue(): Catalogue? = quietly {
        val j = backend.call("v1/store", null, WAIT)
        Catalogue(
            j.each("categories") { StoreCategory(it.text("key"), it.text("name_bn"), it.text("name_en")) },
            j.each("items") {
                StoreItem(it.text("id"), it.text("category"), it.text("name_bn"), it.text("name_en"), it.number("amount_poisha"), it.text("about_bn"), it.text("about_en"),
                    it.text("needs"), it.getValue("seats").jsonPrimitive.boolean, it.text("seller_bn"), it.text("seller_en"), it.text("phone"))
            },
            j.each("charities") { Charity(it.text("key"), it.text("phone"), it.text("name_bn"), it.text("name_en"), it.text("about_bn"), it.text("about_en")) },
            j.number("donation_min_poisha"),
        )
    }
    override suspend fun order(item: String, quantity: Int, input: String?) =
        orderCall { backend.call("v1/store/orders", buildJsonObject { put("item", item); put("quantity", quantity); input?.let { put("input", it) } }, WAIT) }
    override suspend fun findOrder(id: String) = orderCall { backend.call("v1/orders/$id", null, WAIT) }

    private suspend fun orderCall(call: suspend () -> JsonObject): OrderAnswer = try {
        OrderAnswer.Ok(order(call()))
    } catch (e: HttpError) {
        e.reason?.let { OrderAnswer.Refused(it) } ?: if (e.code == 404) OrderAnswer.Refused("no_order") else OrderAnswer.Unreachable
    } catch (_: IOException) {
        OrderAnswer.Unreachable
    } catch (e: CancellationException) {
        throw e
    } catch (_: RuntimeException) {
        OrderAnswer.Unreachable
    }
    override suspend fun banking(): Banking? = quietly {
        val j = backend.call("v1/banking", null, WAIT)
        val bank = j.getValue("bank").jsonObject
        Banking(
            bank.text("phone"), bank.text("name_bn"), bank.text("name_en"),
            j.each("agents") {
                CashAgent(it.text("key"), it.text("phone"), it.text("name_bn"), it.text("name_en"), it.text("area_bn"), it.text("area_en"),
                    it.getValue("lat").jsonPrimitive.double, it.getValue("lng").jsonPrimitive.double, it.getValue("opens").jsonPrimitive.int,
                    it.getValue("closes").jsonPrimitive.int)
            },
            j.each("partners") {
                RemitPartner(it.text("key"), it.text("name_bn"), it.text("name_en"), it.text("city_bn"), it.text("city_en"), it.text("currency"),
                    it.getValue("rate").jsonPrimitive.double, it.getValue("sample_amount").jsonPrimitive.int, it.number("sample_poisha"), it.number("sample_incentive_poisha"))
            },
            j.getValue("cash_out_fee_permille").jsonPrimitive.int, j.number("cash_in_min_poisha"), j.getValue("incentive_permille").jsonPrimitive.int,
        )
    }
    override suspend fun cashIn(agent: String, amount: Long) = ask("v1/cash-in", buildJsonObject { put("agent", agent); put("amount_poisha", amount) })
    override suspend fun sampleRemittance(partner: String?) = ask("v1/remittance/sample", buildJsonObject { partner?.let { put("partner", it) } })
    override suspend fun credit(): Credit? = quietly { credit(backend.call("v1/credit", null, WAIT)) }
    override suspend fun offerLoan(amount: Long, months: Int) = plan({ loan(it) }) {
        backend.call("v1/loans", buildJsonObject { put("amount_poisha", amount); put("months", months) }, WAIT)
    }
    override suspend fun openSavings(type: String, amount: Long, months: Int) = plan({ savings(it) }) {
        backend.call("v1/savings", buildJsonObject { put("type", type); put("amount_poisha", amount); put("months", months) }, WAIT)
    }

    private suspend fun <T> plan(read: (JsonObject) -> T, call: suspend () -> JsonObject): PlanAnswer<T> = try {
        PlanAnswer.Ok(read(call()))
    } catch (e: HttpError) {
        e.reason?.let { PlanAnswer.Refused(it, e.detail?.get("limit")?.jsonPrimitive?.longOrNull) } ?: PlanAnswer.Unreachable
    } catch (_: IOException) {
        PlanAnswer.Unreachable
    } catch (e: CancellationException) {
        throw e
    } catch (_: RuntimeException) {
        PlanAnswer.Unreachable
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

        /** Null for a kind of entry this version doesn't know, which is left out rather than breaking the whole answer. */
        private fun txn(j: JsonObject) = TxnType.fromKey(j.text("type"))?.let { type -> Txn(
            j.text("id"), type, j.text("name_bn"), j.text("name_en"), j.text("phone"),
            j.number("amount"), j.number("timestamp"), note = j["note"]?.jsonPrimitive?.contentOrNull,
            status = TxnStatus.fromKey(j.maybe("status")), heldUntil = j.maybe("held_until")?.toLongOrNull(),
        ) }

        private fun schedule(j: JsonObject) = Schedule(
            j.text("id"), j.text("phone"), j.text("name_bn"), j.text("name_en"), j.number("amount"), j.maybe("note"),
            j.text("every") == "month", j.number("day").toInt(), java.time.LocalDate.parse(j.text("next_due")), j.getValue("due").jsonPrimitive.boolean,
        )

        fun order(j: JsonObject) = Order(
            j.text("id"), j.text("item"), j.text("category"), j.text("name_bn"), j.text("name_en"), j.number("quantity").toInt(),
            j.text("seller_bn"), j.text("seller_en"), j.text("phone"), j.number("amount"), j.text("detail_bn"), j.text("detail_en"),
            paid = j.text("status") == "paid", expired = j.getValue("expired").jsonPrimitive.boolean, web = j.getValue("web").jsonPrimitive.boolean,
            code = j.maybe("code"), transactionId = j.maybe("transaction_id"), paidAt = j.maybe("paid_at")?.toLongOrNull(),
        )

        private fun JsonObject.opt(key: String) = this[key]?.jsonPrimitive?.longOrNull

        fun loan(j: JsonObject) = Loan(
            j.text("id"), j.text("code"), j.number("principal"), j.number("months").toInt(), j.number("rate_permille").toInt(), j.number("interest"),
            j.number("total"), j.number("instalment"), j.number("paid"), j.text("status"), j.opt("started_at"), j.opt("closed_at"),
            payoff = j.opt("payoff") ?: 0, saved = j.opt("saved") ?: 0, dueNumber = j.opt("due_number")?.toInt() ?: 0, dueAt = j.opt("due_at"),
            due = j.opt("due") ?: 0, overdue = j["overdue"]?.jsonPrimitive?.booleanOrNull == true,
        )

        fun savings(j: JsonObject) = Savings(
            j.text("id"), j.text("code"), j.text("type"), j.number("amount"), j.number("months").toInt(), j.number("rate_permille").toInt(),
            j.number("paid_count").toInt(), j.number("paid"), j.text("status"), j.number("maturity_value"), j.opt("started_at"), j.opt("closed_at"),
            payout = j.opt("payout"), maturesAt = j.opt("matures_at"), profit = j.opt("profit") ?: 0, matured = j["matured"]?.jsonPrimitive?.booleanOrNull == true,
            payoutNow = j.opt("payout_now") ?: 0, profitNow = j.opt("profit_now") ?: 0, nextDueAt = j.opt("next_due_at"),
        )

        private fun terms(j: JsonArray) = j.map { it.jsonObject.let { t -> t.number("months").toInt() to t.number("rate_permille").toInt() } }

        fun credit(j: JsonObject): Credit {
            val loan = j.getValue("loan").jsonObject
            val next = loan["next"] as? JsonObject
            val s = j.getValue("savings").jsonObject
            return Credit(
                j.number("score").toInt(), j.number("min").toInt(), j.number("max").toInt(), j.text("band"), j.text("band_bn"), j.text("band_en"),
                j.each("factors") { f -> CreditFactor(f.text("key"), f.number("points").toInt(), f.number("max").toInt(), f.text("name_bn"), f.text("name_en"), f.text("said_bn"), f.text("said_en")) },
                j.each("tips") { it.text("bn") to it.text("en") },
                loan.number("limit"), loan.number("score_limit"), loan.getValue("active").jsonPrimitive.boolean, loan.number("min"),
                loan.getValue("months").jsonArray.map { it.jsonPrimitive.int }, loan.number("rate_permille").toInt(),
                next?.number("score")?.toInt(), next?.number("limit"),
                SavingsTerms(
                    s.getValue("dps_monthly").jsonArray.map { it.jsonPrimitive.long }, terms(s.getValue("dps").jsonArray), terms(s.getValue("fdr").jsonArray),
                    s.number("fdr_min"), s.number("fdr_max"), s.number("most").toInt(), s.number("early_share_permille").toInt(),
                ),
            )
        }

        private fun limit(j: JsonObject) = Limit(
            j.text("kind"), j.text("name_bn"), j.text("name_en"), j.number("per_payment"), j.number("day"), j.number("day_used"),
            j.number("day_count").toInt(), j.number("day_count_used").toInt(), j.number("month"), j.number("month_used"),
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
            txns = j.each("transactions", ::txn).filterNotNull(),
            notices = j.each("notices") { Notice(it.number("id"), it.text("title_bn"), it.text("title_en"), it.text("body_bn"), it.text("body_en"), it.number("timestamp"), it.getValue("read").jsonPrimitive.boolean) },
            contacts = j.each("contacts") { Contact(it.text("id"), it.text("name_bn"), it.text("name_en"), it.text("phone"), onOmniPay = true) }.let { people ->
                // A favourite is listed under the name the owner gave it, in place of a sample person with the same number.
                val favourites = j["favourites"]?.let { j.each("favourites") { f ->
                    Contact("fav:${f.text("phone")}", f.text("name_bn"), f.text("name_en"), f.text("phone"), onOmniPay = f.maybe("on_omnipay")?.toBooleanStrictOrNull(), favourite = true)
                } }.orEmpty()
                favourites + people.filter { p -> favourites.none { it.phone == p.phone } }
            },
            agents = j["agents"]?.let { j.each("agents") { a -> AgentLink(a.text("id"), a.text("name"), a.keys("scopes"), a.number("created_at"), a.maybe("last_used_at")?.toLongOrNull()) } }.orEmpty(),
            requests = j["agent_requests"]?.let { j.each("agent_requests", ::request).filterNotNull() }.orEmpty(),
            asks = j["money_requests"]?.let { j.each("money_requests", ::moneyRequest) }.orEmpty(),
            extras = Extras(
                schedules = j["schedules"]?.let { j.each("schedules", ::schedule) }.orEmpty(),
                limits = j["limits"]?.let { j.each("limits", ::limit) }.orEmpty(),
                offers = j["offers"]?.let { j.each("offers") { o -> Offer(o.text("id"), o.text("bn"), o.text("en"), o.getValue("used").jsonPrimitive.boolean) } }.orEmpty(),
                orders = j["orders"]?.let { j.each("orders", ::order) }.orEmpty(),
                bank = (j["bank"] as? JsonObject)?.let { BankLink(it.text("phone"), it.text("name_bn"), it.text("name_en"), it.text("account"), it.text("card"), it.number("balance")) },
                loans = j["loans"]?.let { j.each("loans", ::loan) }.orEmpty(),
                savings = j["savings"]?.let { j.each("savings", ::savings) }.orEmpty(),
            ),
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
