package com.jumergeconflict.omnipay

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.jumergeconflict.omnipay.agent.LlmClient
import com.jumergeconflict.omnipay.agent.LlmException
import com.jumergeconflict.omnipay.agent.LlmReply
import com.jumergeconflict.omnipay.data.db.OmniPayDb
import com.jumergeconflict.omnipay.security.BiometricAuthenticator
import com.jumergeconflict.omnipay.security.BiometricResult
import com.jumergeconflict.omnipay.data.Account
import com.jumergeconflict.omnipay.data.AgentAsk
import com.jumergeconflict.omnipay.data.AgentLink
import com.jumergeconflict.omnipay.data.AgentRequest
import com.jumergeconflict.omnipay.data.AgentScope
import com.jumergeconflict.omnipay.data.PhoneBook
import com.jumergeconflict.omnipay.data.PhoneEntry
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.data.TxnStatus
import com.jumergeconflict.omnipay.data.MoneyRequest
import com.jumergeconflict.omnipay.data.RequestStatus
import com.jumergeconflict.omnipay.data.Biller
import com.jumergeconflict.omnipay.data.Bill
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.Extras
import com.jumergeconflict.omnipay.data.Limit
import com.jumergeconflict.omnipay.data.Offer
import com.jumergeconflict.omnipay.data.Schedule
import com.jumergeconflict.omnipay.data.Statement
import com.jumergeconflict.omnipay.data.Catalogue
import com.jumergeconflict.omnipay.data.BankLink
import com.jumergeconflict.omnipay.data.Banking
import com.jumergeconflict.omnipay.data.CashAgent
import com.jumergeconflict.omnipay.data.RemitPartner
import com.jumergeconflict.omnipay.data.Charity
import com.jumergeconflict.omnipay.data.Order
import com.jumergeconflict.omnipay.data.StoreCategory
import com.jumergeconflict.omnipay.data.StoreItem
import com.jumergeconflict.omnipay.net.OrderAnswer
import com.jumergeconflict.omnipay.net.Answer
import com.jumergeconflict.omnipay.net.Snapshot
import com.jumergeconflict.omnipay.net.Wallet
import com.jumergeconflict.omnipay.security.RiskLevel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import com.jumergeconflict.omnipay.security.Draft
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.FingerprintSensor
import com.jumergeconflict.omnipay.security.FraudShield
import com.jumergeconflict.omnipay.security.Identity
import com.jumergeconflict.omnipay.security.Profile
import com.jumergeconflict.omnipay.security.Proof
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.security.Signed
import com.jumergeconflict.omnipay.security.Verdict
import com.jumergeconflict.omnipay.security.ReportResult
import com.jumergeconflict.omnipay.security.Risk
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.voice.SpeechInput
import com.jumergeconflict.omnipay.voice.SpeechOutput
import com.jumergeconflict.omnipay.voice.SpeechState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.File

class FakeBiometrics(var result: BiometricResult = BiometricResult.Success) : BiometricAuthenticator {
    var calls = 0
    var onAuthenticate: () -> Unit = {}
    var approved: String? = null
    /** Set by testContainer: a yes here counts as the face or fingerprint the server wants for an AI agent's request. */
    var identity: FakeIdentity? = null
    val agentRequests = mutableListOf<String>()
    override suspend fun authenticate(title: String, subtitle: String, approves: String?, strong: Boolean, agentRequest: String?): BiometricResult {
        calls++; approved = approves; onAuthenticate()
        agentRequest?.let { agentRequests += it; if (result == BiometricResult.Success) identity?.agentProofs?.add(it) }
        return result
    }
}

class FakePhoneBook(var allowed: Boolean = true, var entries: List<PhoneEntry> = emptyList()) : PhoneBook {
    var reads = 0
    override fun allowed() = allowed
    override suspend fun read(): List<PhoneEntry> { reads++; return if (allowed) entries else emptyList() }
}

/** One account per number, with the server's rules that matter to the app. */
class FakeIdentity : Identity {
    class Person(var name: String, val nid: String, var pin: String, var face: FloatArray?, var finger: String? = null)
    val people = mutableMapOf<String, Person>()
    var online = true
    var asked = mutableListOf<String>()
    var here: Person? = null
    /** The payments approved so far. */
    val approved = mutableListOf<String>()
    /** AI agents' requests the owner proved themselves for, by face or fingerprint. */
    val agentProofs = mutableSetOf<String>()

    private fun profile(p: Person) = Verdict.Ok(Profile(p.name, p.nid, p.face != null, p.finger != null))
    private fun change(block: (Person) -> Unit): Verdict { val p = here; return if (!online) Verdict.Unreachable else if (p == null) Verdict.TooLate else { block(p); profile(p) } }

    override suspend fun exists(phone: String) = if (online) phone in people else null
    override suspend fun signUp(phone: String, name: String, nidLast4: String, pin: String, face: FloatArray): Verdict {
        if (!online) return Verdict.Unreachable
        if (phone in people) return Verdict.Exists
        return profile(Person(name, nidLast4, pin, face).also { people[phone] = it; here = it })
    }
    override suspend fun verify(phone: String, proof: Proof, approves: String?, agentRequest: String?): Verdict {
        asked += proof::class.simpleName!!
        if (!online) return Verdict.Unreachable
        val p = people[phone] ?: return Verdict.NoAccount
        if (agentRequest != null && proof is Proof.Pin) return Verdict.Off // biometric_only
        val saved = p.face
        val ok = when (proof) {
            is Proof.Pin -> proof.pin == p.pin
            is Proof.Face -> if (saved == null) return Verdict.Off else proof.frames.count { com.jumergeconflict.omnipay.kyc.FaceMath.similarity(it, saved) > 0.6f } >= 3
            is Proof.Fingerprint -> if (p.finger == null) return Verdict.Off else proof.signature == "signed challenge"
        }
        if (!ok) return Verdict.Wrong(if (proof is Proof.Pin) 4 else null)
        here = p
        approves?.let { approved += it }
        agentRequest?.let { agentProofs += it }
        return profile(p)
    }
    override suspend fun challenge() = "challenge".takeIf { online }
    override suspend fun addFingerprint(publicKey: String, signature: String) = change { it.finger = publicKey }
    override suspend fun removeFingerprint() = online.also { here?.finger = null }
    override suspend fun saveFace(face: FloatArray) = change { it.face = face }
    override suspend fun removeFace() = change { it.face = null }
    override suspend fun changePin(pin: String) = change { it.pin = pin }
    override suspend fun deleteAccount() = online.also { people.values.remove(here) }
}

class FakeSensor(var state: SensorState = SensorState.NONE, var result: Signed? = null) : FingerprintSensor {
    var prompts = 0
    private var key = false
    override fun state() = state
    override suspend fun newKey() = "key".also { key = true }
    override fun hasKey() = key
    override suspend fun sign(text: String, title: String, subtitle: String, cancel: String): Signed { prompts++; return result ?: Signed.Ok("signed $text") }
}

class FakeSpeechInput : SpeechInput {
    override val state = MutableStateFlow<SpeechState>(SpeechState.Idle)
    override fun start(lang: Lang) { state.value = SpeechState.Listening() }
    override fun stop() { state.value = SpeechState.Idle }
    override fun destroy() = Unit
}

class FakeSpeechOutput : SpeechOutput {
    val spoken = mutableListOf<String>()
    override val speaking = MutableStateFlow(false)
    private var done: (() -> Unit)? = null
    /** The voice has finished the last sentence. */
    fun finish() { done?.invoke(); done = null }
    override fun speak(text: String, rate: Float, onDone: () -> Unit) { spoken += text; done = onDone }
    override fun stop() { done = null }
}

/** Replays scripted replies. Throws as if offline when the script runs out. */
class FakeLlm(vararg replies: String) : LlmClient {
    private val queue = ArrayDeque(replies.toList())
    val requests = mutableListOf<List<JsonObject>>()
    fun enqueue(vararg replies: String) = queue.addAll(replies)

    override suspend fun generate(system: String, contents: List<JsonObject>, tools: JsonArray): LlmReply {
        requests += contents
        val next = queue.removeFirstOrNull() ?: throw LlmException("offline")
        return com.jumergeconflict.omnipay.agent.GeminiClient.parse("""{"candidates":[{"content":{"role":"model","parts":[$next]}}]}""")
    }

    companion object {
        fun text(t: String) = """{"text":"$t"}"""
        fun call(name: String, args: String = "{}") = """{"functionCall":{"id":"x","name":"$name","args":$args},"thoughtSignature":"sig"}"""
    }
}

/** The server's side of the money, for whoever [identity] has logged in. */
class FakeWallet(private val identity: FakeIdentity = FakeIdentity()) : Wallet {
    var online = true
    /** The server pays, but the answer gets lost this many times. */
    var lostAnswers = 0
    var asked = 0
    val paid = mutableListOf<Draft>()
    private var balance = SeedData.account.balance
    private var txns = SeedData.transactions(System.currentTimeMillis())
    private var notices = SeedData.notices(System.currentTimeMillis())
    var agents = emptyList<AgentLink>()
    val requests = mutableListOf<AgentRequest>()
    /** Numbers with an OmniPay account, besides the sample contacts. */
    val accounts = mutableSetOf<String>()
    var lookups = 0
    private val done = mutableMapOf<String, Txn>()
    /** Requests for money, both ways. */
    val asks = mutableListOf<MoneyRequest>()
    /** Bills paid, as "biller:account". */
    val paidBills = mutableSetOf<String>()
    /** Favourites by phone, with their names. */
    val favourites = mutableMapOf<String, Pair<String, String>>()
    val schedules = mutableListOf<Schedule>()
    var limits = listOf(Limit("send", "সেন্ড মানি", "Send money", 25_000_00, 50_000_00, 0, 50, 0, 300_000_00, 0))
    var offers = listOf(Offer("bill_cashback", "বিলে ১০% ক্যাশব্যাক", "10% cashback on bills", false))
    /** Orders, paid or not. A web shop's can be added here to be found by id. */
    val orders = mutableListOf<Order>()
    /** The sample bank account: last digits and balance. */
    var bank = BankLink("01593000701", "কদম ব্যাংক", "Kadam Bank", "4721", "9012", 1_00_000_00)
    var remittedToday = false
    /** The credit score as the server would say it; whether a loan runs is worked out from [loans]. */
    var credit = CREDIT
    val loans = mutableListOf<com.jumergeconflict.omnipay.data.Loan>()
    val plans = mutableListOf<com.jumergeconflict.omnipay.data.Savings>()
    /** What a refusal would say, for the next schedule, favourite or payment call. */
    var refuse: String? = null

    private fun now(): Snapshot {
        val me = identity.here
        val phone = identity.people.entries.firstOrNull { it.value === me }?.key ?: SeedData.account.phone
        val contacts = SeedData.contacts.map { if (it.phone in favourites) it.copy(favourite = true) else it } +
            favourites.filterKeys { f -> SeedData.contacts.none { it.phone == f } }.map { (phone, n) -> Contact("fav:$phone", n.first, n.second, phone, onOmniPay = onOmniPay(phone), favourite = true) }
        return Snapshot(
            Account(nameBn = me?.name ?: SeedData.account.nameBn, nameEn = me?.name ?: SeedData.account.nameEn, phone = phone, balance = balance), txns, notices, contacts, agents, requests.toList(), asks.toList(),
            Extras(schedules.toList(), limits, offers, orders.filter { it.paid }, bank, loans.filter { it.status != "offered" }, plans.filter { it.status != "new" }),
        )
    }
    private fun onOmniPay(phone: String) = phone in accounts || SeedData.contacts.any { it.phone == phone && it.onOmniPay != false }
    private fun answer(paid: Txn? = null, change: () -> Unit = {}): Answer { asked++; if (!online) return Answer.Unreachable; change(); return Answer.Ok(now(), paid) }

    override suspend fun load() = answer()
    override suspend fun pay(draft: Draft): Answer {
        asked++
        if (!online) return Answer.Unreachable
        val txn = done.getOrPut(draft.id) {
            refuse?.let { refuse = null; return Answer.Refused(it) }
            plan(draft)?.let { return Answer.Refused(it) }
            if (draft.kind == DraftKind.ADD_MONEY) {
                if (draft.amount > bank.balance) return Answer.Refused("bank_balance")
                bank = bank.copy(balance = bank.balance - draft.amount)
                balance += draft.amount
            } else if (draft.kind.incoming) {
                balance += draft.amount
            } else {
                if (draft.total > balance) return Answer.Refused("balance")
                balance -= draft.total
                if (draft.kind == DraftKind.BANK) bank = bank.copy(balance = bank.balance + draft.amount)
            }
            draft.scheduleId?.let { id -> schedules.replaceAll { if (it.id == id) it.copy(due = false, nextDue = it.nextDue.plusMonths(1)) else it } }
            paid += draft
            val type = when (draft.kind) { DraftKind.SEND -> TxnType.SENT; DraftKind.RECHARGE -> TxnType.RECHARGE; DraftKind.QR_PAYMENT -> TxnType.PAYMENT; DraftKind.BILL -> TxnType.BILL; DraftKind.PURCHASE -> TxnType.PURCHASE; DraftKind.DONATION -> TxnType.DONATION
                DraftKind.ADD_MONEY -> TxnType.ADD_MONEY; DraftKind.BANK -> TxnType.BANK; DraftKind.CASH_OUT -> TxnType.CASH_OUT
                DraftKind.LOAN -> TxnType.LOAN; DraftKind.LOAN_REPAY -> TxnType.LOAN_REPAY; DraftKind.SAVINGS -> TxnType.SAVINGS; DraftKind.SAVINGS_OUT -> TxnType.SAVINGS_OUT
                DraftKind.GROUP -> error("a group is paid one by one") }
            var note = draft.note
            draft.order?.let { o ->
                val i = orders.indexOfFirst { it.id == o.id }
                if (i < 0) return Answer.Refused("order_changed")
                if (orders[i].paid) return Answer.Refused("order_paid")
                note = "CODE${i + 1}"
                orders[i] = orders[i].copy(paid = true, code = note, transactionId = "TXNFAKE${paid.size + 1}")
            }
            draft.requestId?.let { id -> asks.replaceAll { if (it.id == id) it.copy(status = RequestStatus.PAID) else it } }
            draft.bill?.let { paidBills += "${it.biller.key}:${it.account}" }
            val now = System.currentTimeMillis()
            val held = draft.risk.held
            Txn(
                "TXNFAKE${paid.size}", type, draft.nameBn, draft.nameEn, draft.phone, draft.amount, now, note = note,
                status = if (held) TxnStatus.HELD else TxnStatus.SUCCESS, heldUntil = if (held) now + draft.risk.heldDays * 86_400_000L else null,
            ).also { txns = listOf(it) + txns }
        }
        if (lostAnswers > 0) { lostAnswers--; return Answer.Unreachable }
        return Answer.Ok(now(), txn)
    }
    /** The loan or savings side of a payment, as the server's credit.py and savings.py do it. A refusal's reason, or null. */
    private fun plan(d: Draft): String? {
        val now = System.currentTimeMillis()
        val month = 30 * 86_400_000L
        d.loan?.let { offer ->
            val i = loans.indexOfFirst { it.id == offer.id }.takeIf { it >= 0 } ?: return "loan_changed"
            val l = loans[i]
            if (d.kind == DraftKind.LOAN) {
                if (l.status != "offered" || loans.any { it.active }) return "loan_changed"
                val perMonth = l.interest / l.months
                loans[i] = l.copy(status = "active", startedAt = now, payoff = l.principal + perMonth, due = minOf(l.instalment, l.principal + perMonth), dueNumber = 1, dueAt = now + month)
            } else {
                if (!l.active) return "loan_changed"
                if (d.amount > l.payoff) return "loan_amount"
                val done = d.amount == l.payoff
                val left = l.payoff - d.amount
                loans[i] = l.copy(paid = l.paid + d.amount, status = if (done) "repaid" else "active", payoff = left, due = minOf(l.instalment, left), dueNumber = l.dueNumber + 1)
            }
        }
        d.savings?.let { s ->
            val i = plans.indexOfFirst { it.id == s.id }.takeIf { it >= 0 } ?: return "savings_changed"
            val p = plans[i]
            if (d.kind == DraftKind.SAVINGS_OUT) {
                if (!p.active || d.amount != p.payoutNow) return "savings_changed"
                plans[i] = p.copy(status = "closed", payout = d.amount, closedAt = now)
            } else {
                if (d.amount != p.amount || (p.active && !p.dps)) return "savings_changed"
                if (p.full) return "savings_done"
                val count = p.paidCount + 1
                plans[i] = p.copy(
                    status = "active", paidCount = count, paid = p.paid + d.amount, payoutNow = p.paid + d.amount, startedAt = p.startedAt ?: now,
                    maturesAt = (p.startedAt ?: now) + p.months * month, nextDueAt = if (p.dps && count < p.months) (p.startedAt ?: now) + count * month else null,
                )
            }
        }
        return null
    }

    override suspend fun credit(): com.jumergeconflict.omnipay.data.Credit? {
        asked++
        if (!online) return null
        val running = loans.any { it.active }
        return credit.copy(loanActive = running, loanLimit = if (running) 0 else credit.scoreLimit)
    }
    override suspend fun offerLoan(amount: Long, months: Int): com.jumergeconflict.omnipay.net.PlanAnswer<com.jumergeconflict.omnipay.data.Loan> {
        asked++
        if (!online) return com.jumergeconflict.omnipay.net.PlanAnswer.Unreachable
        if (months !in credit.loanMonths) return com.jumergeconflict.omnipay.net.PlanAnswer.Refused("loan_term")
        if (loans.any { it.active }) return com.jumergeconflict.omnipay.net.PlanAnswer.Refused("loan_active")
        if (amount < credit.loanMin) return com.jumergeconflict.omnipay.net.PlanAnswer.Refused("loan_min")
        if (amount > credit.scoreLimit) return com.jumergeconflict.omnipay.net.PlanAnswer.Refused("loan_limit", credit.scoreLimit)
        val l = com.jumergeconflict.omnipay.data.Loan.quote(amount, months, credit.loanRatePermille).copy(id = "loan${loans.size + 1}", code = "LOAN0${loans.size + 1}", status = "offered")
        loans += l
        return com.jumergeconflict.omnipay.net.PlanAnswer.Ok(l)
    }
    override suspend fun openSavings(type: String, amount: Long, months: Int): com.jumergeconflict.omnipay.net.PlanAnswer<com.jumergeconflict.omnipay.data.Savings> {
        asked++
        if (!online) return com.jumergeconflict.omnipay.net.PlanAnswer.Unreachable
        val terms = credit.savings
        val rate = (if (type == "dps") terms.dps else terms.fdr).firstOrNull { it.first == months }?.second ?: return com.jumergeconflict.omnipay.net.PlanAnswer.Refused("savings_term")
        if (type == "dps" && amount !in terms.dpsMonthly) return com.jumergeconflict.omnipay.net.PlanAnswer.Refused("savings_amount")
        if (type == "fdr" && amount < terms.fdrMin) return com.jumergeconflict.omnipay.net.PlanAnswer.Refused("fdr_min")
        val p = com.jumergeconflict.omnipay.data.Savings(
            "plan${plans.size + 1}", "PLAN0${plans.size + 1}", type, amount, months, rate, 0, 0, "new",
            com.jumergeconflict.omnipay.data.Savings.promised(type == "dps", amount, months, rate),
        )
        plans += p
        return com.jumergeconflict.omnipay.net.PlanAnswer.Ok(p)
    }

    override suspend fun markRead(ids: List<Long>?) = answer { notices = notices.map { if (ids == null || it.id in ids) it.copy(read = true) else it } }
    override suspend fun lookup(phones: List<String>): Set<String>? {
        lookups++
        if (!online) return null
        return phones.filter { p -> p in accounts || SeedData.contacts.any { it.phone == p } }.toSet()
    }
    override suspend fun agentRequests(): List<AgentRequest>? = requests.toList().takeIf { online }
    override suspend fun answer(request: String, approve: Boolean, name: String?, scopes: Set<AgentScope>?): Answer {
        asked++
        if (!online) return Answer.Unreachable
        val r = requests.firstOrNull { it.id == request } ?: return Answer.Refused("no_request")
        if (!approve) { requests -= r; return Answer.Ok(now()) }
        if (request !in identity.agentProofs) return Answer.Refused("verify_first")
        requests -= r
        if (r.kind == AgentAsk.LINK) { agents = agents + AgentLink("link-${r.id}", r.agent, r.scopeKeys, System.currentTimeMillis()); return Answer.Ok(now()) }
        val amount = checkNotNull(r.amount)
        if (amount > balance) return Answer.Refused("balance")
        balance -= amount
        val type = if (r.kind == AgentAsk.SEND) TxnType.SENT else TxnType.RECHARGE
        val who = name ?: r.receiverName ?: r.receiver!!
        val txn = Txn("TXNAGENT${r.id}", type, who, who, r.receiver!!, amount, System.currentTimeMillis(), note = r.note)
        txns = listOf(txn) + txns
        return Answer.Ok(now(), txn)
    }
    override suspend fun disconnect(agent: String) = answer { agents = agents.filter { it.id != agent } }
    override suspend fun requestMoney(phone: String, amount: Long, note: String?, nameBn: String, nameEn: String): Answer {
        if (online && !onOmniPay(phone)) { asked++; return Answer.Refused("not_omnipay") }
        return answer { val now = System.currentTimeMillis(); asks += MoneyRequest("ask${asks.size + 1}", false, phone, nameBn, nameEn, amount, note, createdAt = now, expiresAt = now + 7 * 86_400_000L) }
    }
    private fun close(request: String, status: RequestStatus): Answer {
        if (online && asks.none { it.id == request && it.status == RequestStatus.PENDING }) { asked++; return Answer.Refused("no_request") }
        return answer { asks.replaceAll { if (it.id == request) it.copy(status = status) else it } }
    }
    override suspend fun decline(request: String) = close(request, RequestStatus.DECLINED)
    override suspend fun withdraw(request: String) = close(request, RequestStatus.CANCELLED)
    override suspend fun bill(biller: Biller, account: String): Bill? = if (!online) null else
        Bill(biller, "0179000040${biller.ordinal + 1}", account, "করিম", "Karim", "নভেম্বর ২০২৬", "November 2026", 1_250_00, "${biller.key}:$account" in paidBills)
    override suspend fun favourite(phone: String, nameBn: String, nameEn: String, on: Boolean): Answer {
        refuse?.let { refuse = null; asked++; return Answer.Refused(it) }
        return answer { if (on) favourites[phone] = nameBn to nameEn else favourites -= phone }
    }
    override suspend fun schedule(phone: String, nameBn: String, nameEn: String, amount: Long, note: String?, monthly: Boolean, day: Int): Answer {
        refuse?.let { refuse = null; asked++; return Answer.Refused(it) }
        return answer { schedules += Schedule("s${schedules.size + 1}", phone, nameBn, nameEn, amount, note, monthly, day, java.time.LocalDate.now().plusDays(3), false) }
    }
    override suspend fun stopSchedule(id: String) = answer { schedules.removeAll { it.id == id } }
    override suspend fun skipSchedule(id: String) = answer { schedules.replaceAll { if (it.id == id) it.copy(due = false, nextDue = it.nextDue.plusMonths(1)) else it } }
    override suspend fun statement(month: String): Statement? = if (!online) null else {
        val out = txns.filter { !it.type.isCredit }.sumOf { it.amount }
        val got = txns.filter { it.type.isCredit }.sumOf { it.amount }
        Statement(month, "নভেম্বর ২০২৬", "November 2026", "রহিম", "Rahim", SeedData.account.phone, balance - got + out, balance, got, out, txns)
    }
    override suspend fun catalogue(): Catalogue? = if (!online) null else CATALOGUE
    override suspend fun order(item: String, quantity: Int, input: String?): OrderAnswer {
        if (!online) return OrderAnswer.Unreachable
        val i = CATALOGUE.items.firstOrNull { it.id == item } ?: return OrderAnswer.Refused("no_item")
        if (quantity > 1 && !i.seats) return OrderAnswer.Refused("one_only")
        if (i.needs == "player_id" && input?.all { it.isDigit() } != true) return OrderAnswer.Refused("player_id")
        val o = Order("o${orders.size + 1}", i.id, i.category, i.nameBn, i.nameEn, quantity, i.sellerBn, i.sellerEn, i.phone, i.amount * quantity,
            "${i.nameBn} ×$quantity", "${i.nameEn} ×$quantity", paid = false, expired = false, web = false)
        orders += o
        return OrderAnswer.Ok(o)
    }
    override suspend fun findOrder(id: String): OrderAnswer = if (!online) OrderAnswer.Unreachable else
        orders.firstOrNull { it.id == id }?.let { OrderAnswer.Ok(it) } ?: OrderAnswer.Refused("no_order")
    override suspend fun banking(): Banking? = if (!online) null else BANKING
    override suspend fun cashIn(agent: String, amount: Long): Answer {
        asked++
        if (!online) return Answer.Unreachable
        val a = BANKING.agent(agent) ?: return Answer.Refused("not_agent")
        if (amount < BANKING.cashInMin) return Answer.Refused("cash_in_min")
        balance += amount
        val txn = Txn("TXNCASHIN${txns.size}", TxnType.CASH_IN, a.nameBn, a.nameEn, a.phone, amount, System.currentTimeMillis())
        txns = listOf(txn) + txns
        return Answer.Ok(now(), txn)
    }
    override suspend fun sampleRemittance(partner: String?): Answer {
        asked++
        if (!online) return Answer.Unreachable
        if (remittedToday) return Answer.Refused("remit_today")
        remittedToday = true
        val p = BANKING.partners.firstOrNull { it.key == partner } ?: BANKING.partners.first()
        balance += p.sample + p.incentive
        val now = System.currentTimeMillis()
        val txn = Txn("TXNREMIT", TxnType.REMITTANCE, "রফিকুল ইসলাম, ${p.nameBn}", "Rafiqul Islam, ${p.nameEn}", "01595000901", p.sample, now, note = "${p.currency} ${p.sampleAmount}")
        txns = listOf(Txn("TXNREMITI", TxnType.INCENTIVE, "সরকারি প্রণোদনা", "Government incentive", "01595000901", p.incentive, now + 1, note = "2.5%"), txn) + txns
        return Answer.Ok(now(), txn)
    }
    override suspend fun rename(name: String) = answer { identity.here?.name = name }
    override suspend fun reset() = answer { balance = SeedData.account.balance; txns = SeedData.transactions(System.currentTimeMillis()) }
    override suspend fun logOut() { identity.here = null }
    override suspend fun openDemo() = answer()
}

val CREDIT = com.jumergeconflict.omnipay.data.Credit(
    556, 300, 900, "fair", "মোটামুটি", "fair",
    listOf(
        com.jumergeconflict.omnipay.data.CreditFactor("history", 29, 80, "কত দিনের লেনদেন", "History", "২৯ দিন ধরে OmniPay ব্যবহার করছেন", "29 days of history"),
        com.jumergeconflict.omnipay.data.CreditFactor("savings", 0, 80, "সঞ্চয়", "Savings", "কোনো সঞ্চয় চালু নেই", "No savings plan"),
    ),
    listOf("একটা DPS বা FDR খুলুন।" to "Open a DPS or an FDR."),
    5_000_00, 5_000_00, false, 500_00, listOf(1, 3, 6), 90, 620, 10_000_00,
    com.jumergeconflict.omnipay.data.SavingsTerms(listOf(500_00, 1_000_00, 2_000_00, 5_000_00), listOf(6 to 60, 12 to 70, 24 to 75), listOf(3 to 65, 6 to 70, 12 to 80), 5_000_00, 25_000_00, 5, 500),
)

val BANKING = Banking(
    "01593000701", "কদম ব্যাংক", "Kadam Bank",
    listOf(
        CashAgent("a01", "01594000801", "নিউ সততা টেলিকম", "New Shototha Telecom", "মিরপুর ১০", "Mirpur 10", 23.8069, 90.3687, 8, 22),
        CashAgent("a02", "01594000802", "বন্ধু স্টোর", "Bondhu Store", "ধানমন্ডি ২৭", "Dhanmondi 27", 23.7561, 90.3747, 9, 21),
        CashAgent("a09", "01594000809", "জিইসি মোড় টেলিকম", "GEC Mor Telecom", "চট্টগ্রাম", "Chattogram", 22.3590, 91.8217, 0, 24),
    ),
    listOf(RemitPartner("morupoth", "মরুপথ রেমিট", "Morupoth Remit", "দুবাই", "Dubai", "AED", 33.10, 500, 16_550_00, 413_75)),
    15, 50_00, 25,
)

val CATALOGUE = Catalogue(
    listOf(StoreCategory("bus", "বাসের টিকিট", "Bus tickets"), StoreCategory("game", "গেম টপ-আপ", "Game top-up")),
    listOf(
        StoreItem("bus_ctg", "bus", "ঢাকা → চট্টগ্রাম", "Dhaka → Chattogram", 680_00, "কাল সকাল ৮টা", "Tomorrow 8 AM", "none", true, "সোনার তরী পরিবহন", "Shonar Tori Paribahan", "01591000501"),
        StoreItem("game_100", "game", "তারাযুদ্ধ: ১০০ জেম", "Star Clash: 100 gems", 120_00, "", "", "player_id", false, "তারাযুদ্ধ গেমস", "Tarajuddho Games", "01791000504"),
    ),
    listOf(Charity("ashar_alo", "01592000601", "আশার আলো ফাউন্ডেশন", "Ashar Alo Foundation", "পথশিশুদের পড়াশোনা", "Schooling for street children")),
    10_00,
)

class FakeShield(var risk: Risk? = Risk(RiskLevel.SAFE, assessmentId = "a1")) : FraudShield {
    val reported = mutableListOf<String>()
    /** Numbers without OmniPay: money sent to them waits a week. */
    var held = emptySet<String>()
    var lastRequest: String? = null
    var lastBill: Bill? = null
    var lastSchedule: String? = null
    var lastOrder: String? = null
    var lastSource: String? = null
    var lastPlan: String? = null
    val assessed = mutableListOf<String>()
    override suspend fun assess(kind: DraftKind, phone: String, amount: Long, requestId: String?, bill: Bill?, scheduleId: String?, orderId: String?, source: String?, plan: String?): Risk? {
        lastRequest = requestId; lastBill = bill; lastSchedule = scheduleId; lastOrder = orderId; lastSource = source; lastPlan = plan; assessed += phone
        return risk?.let {
            when {
                kind == DraftKind.SEND && phone in held -> it.copy(heldDays = 7)
                kind == DraftKind.CASH_OUT -> it.copy(fee = -Math.floorDiv(-amount * 15, 1000L))  // 1.5%, like the server
                else -> it
            }
        }
    }
    override suspend fun lookUp(phone: String) = risk
    override suspend fun report(phone: String): ReportResult { reported += phone; return ReportResult.SENT }
}

/**
 * One SIM, id 1, on Grameenphone. By default Android says it has every number; set [number] to make it say only one, or null for a
 * SIM that doesn't say. A check message comes back when [comesBack] says so for the number it went to.
 */
class FakeSims(
    var present: Boolean = true, var allowed: Boolean = true, var canText: Boolean = true,
    var sims: Map<Int, String?> = mapOf(1 to "47001"), var number: String? = ANY, var comesBack: (String) -> Boolean = { true }, var from: (String) -> String = { it },
) : com.jumergeconflict.omnipay.security.SimCards {
    val sent = mutableListOf<Pair<List<Int>, String>>()
    override fun present() = present
    override fun networks() = sims.takeIf { allowed }
    override fun withNumber(phone: String) = sims.keys.firstOrNull()?.takeIf { allowed && (number == ANY || number == phone) }
    override fun canText() = canText
    /** The SIM with the number, which sends the message that comes back: the last one sent from, unless set. */
    var holder: Int? = null
    /** Whether Android says which SIM a message arrived on. */
    var saysSim = true
    override suspend fun loop(from: List<Int>, to: String, data: Map<Int, ByteArray>, waitMs: Long, accept: (com.jumergeconflict.omnipay.security.Arrival) -> Boolean): Pair<com.jumergeconflict.omnipay.security.Sent, com.jumergeconflict.omnipay.security.Arrival?> {
        sent += from to to
        val by = holder ?: from.last()
        val arrival = com.jumergeconflict.omnipay.security.Arrival(this.from(to), data.getValue(by).copyOf(), by.takeIf { saysSim })
        return if (comesBack(to) && accept(arrival)) com.jumergeconflict.omnipay.security.Sent.ARRIVED to arrival else com.jumergeconflict.omnipay.security.Sent.NOT_ARRIVED to null
    }
    companion object { const val ANY = "*" }
}

/** The Android keystore doesn't exist in unit tests. Flips the bits, so a test can tell sealed from plain. */
object FakeSealer : com.jumergeconflict.omnipay.security.Sealer {
    override fun seal(plain: ByteArray) = ByteArray(plain.size) { plain[it].toInt().inv().toByte() }
    override fun open(sealed: ByteArray) = seal(sealed)
}

fun testStore() = PreferenceDataStoreFactory.create { File.createTempFile("settings", ".preferences_pb").apply { delete() } }

fun testBackend(url: String) = com.jumergeconflict.omnipay.net.Backend(url, testStore(), FakeSealer)

/** [bio] null uses the real verify screen. */
fun testContainer(
    bio: FakeBiometrics? = FakeBiometrics(), llm: LlmClient = FakeLlm(), speech: FakeSpeechOutput = FakeSpeechOutput(), shield: FraudShield = FakeShield(),
    identity: FakeIdentity = FakeIdentity(), sensor: FingerprintSensor = FakeSensor(), wallet: FakeWallet = FakeWallet(identity), loggedOut: Flow<Unit> = emptyFlow(),
    phoneBook: PhoneBook = PhoneBook.NONE, sims: FakeSims = FakeSims(), whereabouts: com.jumergeconflict.omnipay.util.Whereabouts = FakeWhereabouts(),
): AppContainer {
    bio?.identity = identity
    val context = ApplicationProvider.getApplicationContext<Context>()
    return AppContainer(
        db = Room.inMemoryDatabaseBuilder(context, OmniPayDb::class.java).allowMainThreadQueries().build(),
        store = testStore(),
        identity = identity,
        fingerprint = sensor,
        speechInput = lazy { FakeSpeechInput() },
        speechOutput = lazy { speech },
        llm = llm,
        wallet = wallet,
        shield = shield,
        loggedOut = loggedOut,
        phoneBook = phoneBook,
        whereabouts = whereabouts,
        sims = sims,
        testBiometrics = bio,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
    ).also { runBlocking { it.account.refresh() }; it.cameBack(0) } // on the screen, as if the activity had started: it speaks only then
}

/** Where the phone is: [spot] null when the location isn't allowed. */
class FakeWhereabouts(var spot: com.jumergeconflict.omnipay.util.Spot? = null) : com.jumergeconflict.omnipay.util.Whereabouts {
    override fun allowed() = spot != null
    override suspend fun here() = spot
}
