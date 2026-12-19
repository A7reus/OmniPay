package com.jumergeconflict.omnipay.data.repo

import androidx.room.withTransaction
import com.jumergeconflict.omnipay.data.Account
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.data.AgentLink
import com.jumergeconflict.omnipay.data.AgentRequest
import com.jumergeconflict.omnipay.data.AgentScope
import com.jumergeconflict.omnipay.data.PhoneBook
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.Bill
import com.jumergeconflict.omnipay.data.Biller
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.Credit
import com.jumergeconflict.omnipay.data.Loan
import com.jumergeconflict.omnipay.data.Savings
import com.jumergeconflict.omnipay.data.Catalogue
import com.jumergeconflict.omnipay.data.BankLink
import com.jumergeconflict.omnipay.data.Banking
import com.jumergeconflict.omnipay.data.CashAgent
import com.jumergeconflict.omnipay.data.Extras
import com.jumergeconflict.omnipay.data.Order
import com.jumergeconflict.omnipay.data.Schedule
import com.jumergeconflict.omnipay.data.Statement
import com.jumergeconflict.omnipay.data.MoneyRequest
import com.jumergeconflict.omnipay.data.Notice
import com.jumergeconflict.omnipay.data.RequestStatus
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.data.db.OmniPayDb
import com.jumergeconflict.omnipay.net.Answer
import com.jumergeconflict.omnipay.net.OrderAnswer
import com.jumergeconflict.omnipay.net.PlanAnswer
import com.jumergeconflict.omnipay.net.Snapshot
import com.jumergeconflict.omnipay.net.Wallet
import com.jumergeconflict.omnipay.security.Draft
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.security.Ledger
import com.jumergeconflict.omnipay.security.PayResult
import com.jumergeconflict.omnipay.util.PhoneNumber
import com.jumergeconflict.omnipay.util.Whereabouts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

/** Asks the server, one question at a time so an older answer can't replace a newer one, and keeps a copy of each answer. */
class Books(private val db: OmniPayDb, private val wallet: Wallet, private val clock: () -> Long) {
    private val lock = Mutex()
    private var asked = 0L
    /** The last attempt didn't reach the server, so what is on the screen may be old. */
    val stale = MutableStateFlow(false)
    /** Repeating payments, limits and offers, from the last answer. */
    val extras = MutableStateFlow(Extras())

    suspend fun ask(question: suspend Wallet.() -> Answer): Answer = lock.withLock { send(question) }

    /** False when the server can't be reached. Doesn't ask again within [maxAgeMs]. */
    suspend fun refresh(maxAgeMs: Long): Boolean = lock.withLock {
        (!stale.value && asked != 0L && clock() - asked in 0 until maxAgeMs) || send { load() } is Answer.Ok
    }

    private suspend fun send(question: suspend Wallet.() -> Answer): Answer {
        val answer = wallet.question()
        stale.value = answer == Answer.Unreachable
        if (answer is Answer.Ok) { save(answer.now); asked = clock() }
        return answer
    }

    private suspend fun save(now: Snapshot) {
        extras.value = now.extras
        saveCopy(now)
    }

    private suspend fun saveCopy(now: Snapshot) = db.withTransaction {
        db.account().upsert(now.account)
        db.contacts().run { clear(fromPhone = false); insert(now.contacts) }
        db.txns().run { clear(); insert(now.txns) }
        db.notices().run { clear(); insert(now.notices) }
        db.agents().run { clear(); insert(now.agents); clearRequests(); insertRequests(now.requests) }
        db.moneyRequests().run { clear(); insert(now.asks) }
    }

    suspend fun forget() = lock.withLock { asked = 0; extras.value = Extras(); withContext(Dispatchers.IO) { db.clearAllTables() } }

    /** Questions whose answers aren't the whole account. */
    suspend fun <T> quick(question: suspend Wallet.() -> T): T = wallet.question()
}

/** Null when it worked. */
internal fun Answer.error(): AppError? = when (this) {
    is Answer.Ok -> null
    is Answer.Refused -> Errors.refused(reason)
    Answer.Unreachable -> Errors.NO_SERVER
}

class AccountRepo(private val db: OmniPayDb, private val books: Books) : Ledger {
    val account: Flow<Account> = db.account().observe().filterNotNull()
    val stale: StateFlow<Boolean> = books.stale

    /** The copy on this phone. There is one once someone has logged in. */
    suspend fun get(): Account = checkNotNull(db.account().get()) { "Nobody has logged in" }
    suspend fun cached(): Account? = db.account().get()

    suspend fun refresh(maxAgeMs: Long = 5_000): Boolean = books.refresh(maxAgeMs)

    /** Loads the account this phone has just logged in to, in place of any other one. */
    suspend fun open(): AppError? = books.ask { load() }.error()
    suspend fun openDemo(): AppError? = books.ask { openDemo() }.error()
    suspend fun rename(name: String): AppError? = books.ask { rename(name) }.error()
    suspend fun reset(): AppError? = books.ask { reset() }.error()
    suspend fun forget() = books.forget()

    override suspend fun balance(): Long { refresh(); return get().balance }

    /** Last month's bill of an account with a sample company. Null when the server can't be reached. */
    suspend fun bill(biller: Biller, account: String): Bill? = books.quick { bill(biller, account) }

    /** Only DraftManager calls this, after its checks. The server checks everything again. */
    override suspend fun execute(draft: Draft): PayResult {
        if (draft.kind == DraftKind.GROUP) return group(draft)
        repeat(TRIES) { n ->
            when (val a = books.ask { pay(draft) }) {
                // The money moved. A receipt this version can't read (a new kind of payment, say) mustn't turn that into an error,
                // or into "try again": the draft's own details stand in for it.
                is Answer.Ok -> return PayResult.Success(a.paid ?: standIn(TxnType.fromKey(if (draft.kind.server == "send") "sent" else draft.kind.server) ?: TxnType.PAYMENT,
                    draft.nameBn, draft.nameEn, draft.phone, draft.amount), a.now.account.balance)
                is Answer.Refused -> return PayResult.Failed(Errors.refused(a.reason))
                Answer.Unreachable -> if (n < TRIES - 1) delay(1_500)
            }
        }
        return PayResult.Failed(Errors.OUTCOME_UNKNOWN)
    }

    /** Each person's send is its own payment, approved together. Those that went through stay paid if a later one fails. */
    private suspend fun group(draft: Draft): PayResult {
        val paid = mutableListOf<PayResult.Success>()
        val missed = mutableListOf<Pair<Draft, AppError>>()
        draft.parts.forEach { part ->
            when (val r = execute(part)) {
                is PayResult.Success -> paid += r
                is PayResult.Failed -> missed += part to r.error
            }
        }
        val first = paid.firstOrNull() ?: return PayResult.Failed(missed.first().second)
        return PayResult.Success(first.txn, paid.last().newBalance, paid.drop(1).map { it.txn }, missed)
    }

    private companion object { const val TRIES = 3 }
}

/** In place of a receipt the server sent but this version couldn't read: what the payment was, as the app asked for it. */
fun standIn(type: TxnType, nameBn: String, nameEn: String, phone: String, amount: Long) =
    Txn("", type, nameBn, nameEn, phone, amount, System.currentTimeMillis())

/**
 * The phone's own contacts, each marked with whether it has an OmniPay account, plus the demo account's made-up people.
 * Money can only be sent to an OmniPay account; any number can be recharged.
 */
class ContactRepo(private val db: OmniPayDb, private val phoneBook: PhoneBook, private val books: Books, private val clock: () -> Long) {
    val contacts: Flow<List<Contact>> = db.contacts().observe()
    private val lock = Mutex()
    private var synced = 0L

    fun allowed() = phoneBook.allowed()
    suspend fun all(): List<Contact> = db.contacts().all()
    suspend fun find(query: String): List<Contact> { sync(); return ContactMatcher.find(query, all()) }

    /** Reads the phone's contacts again, and asks the server which have OmniPay. Not more often than [maxAgeMs]. */
    suspend fun sync(maxAgeMs: Long = 5 * 60_000) = lock.withLock {
        if (synced != 0L && clock() - synced in 0 until maxAgeMs) return@withLock
        val saved = db.contacts().all()
        // The demo account's sample contacts come from the server; a number there already is listed once.
        val theirs = saved.filter { !it.fromPhone }.map { it.phone }.toSet()
        val entries = phoneBook.read().filter { it.phone !in theirs }
        val before = saved.filter { it.fromPhone }.associate { it.phone to it.onOmniPay }
        val known = if (entries.isEmpty()) emptySet() else books.quick { lookup(entries.map { it.phone }) }
        db.withTransaction {
            db.contacts().clear(fromPhone = true)
            db.contacts().insert(entries.map { e ->
                // Without the server, keep what it said last time.
                Contact("p${e.phone}", e.name, e.name, e.phone, onOmniPay = known?.let { e.phone in it } ?: before[e.phone], fromPhone = true)
            })
        }
        if (known != null || entries.isEmpty()) synced = clock()
    }

    /** True or false when known. A number that isn't in the contacts is asked about. */
    suspend fun hasOmniPay(phone: String): Boolean? =
        all().firstOrNull { it.phone == phone && it.onOmniPay != null }?.onOmniPay ?: books.quick { lookup(listOf(phone)) }?.let { phone in it }
}

class TxnRepo(private val db: OmniPayDb) {
    val transactions: Flow<List<Txn>> = db.txns().observe()
    suspend fun all(): List<Txn> = db.txns().all()
    suspend fun get(id: String): Txn? = db.txns().get(id.trim().uppercase(Locale.ROOT))
}

class NoticeRepo(private val db: OmniPayDb, private val books: Books) {
    val notices: Flow<List<Notice>> = db.notices().observe()
    suspend fun all(): List<Notice> = db.notices().all()
    suspend fun markRead(ids: List<Long>? = null): AppError? = books.ask { markRead(ids) }.error()
}

/** AI agents connected through OmniPay's MCP server, and what they are waiting for. */
class AgentRepo(private val db: OmniPayDb, private val books: Books, private val clock: () -> Long) {
    val agents: Flow<List<AgentLink>> = db.agents().observe()
    /** Only the ones that can still be answered. */
    val requests: Flow<List<AgentRequest>> = db.agents().observeRequests().map { all -> all.filter { it.expiresAt > clock() } }

    suspend fun all(): List<AgentLink> = db.agents().all()
    suspend fun requests(): List<AgentRequest> = db.agents().requests().filter { it.expiresAt > clock() }
    suspend fun get(id: String): AgentRequest? = requests().firstOrNull { it.id == id }

    /** Asks the server for new requests. Cheap, so the app does it every few seconds while it is open. */
    suspend fun poll(): Boolean {
        val now = books.quick { agentRequests() } ?: return false
        db.withTransaction { db.agents().run { clearRequests(); insertRequests(now) } }
        return true
    }

    /** Approving needs a face or fingerprint proof for this request first. */
    suspend fun answer(request: String, approve: Boolean, name: String? = null, scopes: Set<AgentScope>? = null): Answer = books.ask { answer(request, approve, name, scopes) }
    suspend fun disconnect(agent: String): AppError? = books.ask { disconnect(agent) }.error()
}

/** People asking the owner for money, and the owner's own requests. Paying one is a payment like any other (DraftManager). */
class RequestRepo(private val db: OmniPayDb, private val books: Books, private val clock: () -> Long) {
    val all: Flow<List<MoneyRequest>> = db.moneyRequests().observe()
    /** Open requests to the owner, oldest first, so they are answered in order. */
    val waiting: Flow<List<MoneyRequest>> = all.map { it.waiting() }

    suspend fun all(): List<MoneyRequest> = db.moneyRequests().all()
    suspend fun waiting(): List<MoneyRequest> = all().waiting()
    suspend fun get(id: String): MoneyRequest? = all().firstOrNull { it.id == id }

    suspend fun ask(phone: String, amount: Long, note: String?, nameBn: String, nameEn: String): AppError? = books.ask { requestMoney(phone, amount, note, nameBn, nameEn) }.error()
    suspend fun decline(id: String): AppError? = books.ask { decline(id) }.error()
    suspend fun withdraw(id: String): AppError? = books.ask { withdraw(id) }.error()

    private fun List<MoneyRequest>.waiting() = filter { it.incoming && it.status == RequestStatus.PENDING && it.expiresAt > clock() }.sortedBy { it.createdAt }
}

/** Favourites, repeating payments, limits, offers and statements. */
class EverydayRepo(private val books: Books) {
    val extras: StateFlow<Extras> = books.extras
    val due: Flow<List<Schedule>> = books.extras.map { e -> e.schedules.filter { it.due } }

    fun schedules() = extras.value.schedules
    fun limits() = extras.value.limits
    fun offers() = extras.value.offers

    suspend fun favourite(c: Contact, on: Boolean): AppError? = books.ask { favourite(c.phone, c.nameBn, c.nameEn, on) }.error()
    suspend fun schedule(c: Contact, amount: Long, note: String?, monthly: Boolean, day: Int): AppError? =
        books.ask { schedule(c.phone, c.nameBn, c.nameEn, amount, note, monthly, day) }.error()
    suspend fun stop(id: String): AppError? = books.ask { stopSchedule(id) }.error()
    suspend fun skip(id: String): AppError? = books.ask { skipSchedule(id) }.error()
    suspend fun statement(month: String): Statement? = books.quick { statement(month) }
}

/** The sample store, charities and web-shop orders. Buying and giving are drafts, confirmed like any payment. */
class StoreRepo(private val books: Books) {
    @Volatile private var known: Catalogue? = null
    /** Paid orders, newest first, with their codes. */
    val purchases: Flow<List<Order>> = books.extras.map { it.orders }

    /** The same for everyone, so asked for once. */
    suspend fun catalogue(): Catalogue? = known ?: books.quick { catalogue() }?.also { known = it }
    suspend fun order(item: String, quantity: Int, input: String?): OrderAnswer = books.quick { order(item, quantity, input) }
    suspend fun find(id: String): OrderAnswer = books.quick { findOrder(id) }
    fun purchases() = books.extras.value.orders
}

/**
 * Money in and out: the owner's sample bank account, the agent shops and remittance. Adding money, sending to the bank and cash out are
 * drafts, confirmed like any payment. Cash in and remittance only bring money in, so they need no yes. Where the phone is stays on it.
 */
class BankingRepo(private val books: Books, private val whereabouts: Whereabouts) {
    @Volatile private var known: Banking? = null
    val bank: Flow<BankLink?> = books.extras.map { it.bank }

    fun bank() = books.extras.value.bank
    fun locationAllowed() = whereabouts.allowed()
    /** The same for everyone, so asked for once. */
    suspend fun catalogue(): Banking? = known ?: books.quick { banking() }?.also { known = it }

    /** Agents, the nearest first, each with its distance in metres. Without the phone's location: those open now first, in the list's order. */
    suspend fun agents(): List<Pair<CashAgent, Double?>>? {
        val all = catalogue()?.agents ?: return null
        val here = whereabouts.here() ?: return all.sortedByDescending { it.openNow }.map { it to null }
        return all.map { it to it.metresFrom(here.lat, here.lng) }.sortedBy { it.second }
    }

    suspend fun cashIn(agent: String, amount: Long): Answer = books.ask { cashIn(agent, amount) }
    suspend fun remittance(partner: String?): Answer = books.ask { sampleRemittance(partner) }
}

/**
 * The sample credit score, loans and savings (the server's credit.py and savings.py). The score is asked for fresh each time: it
 * changes with every payment. Taking a loan, repaying it and every savings deposit or closing is a payment draft, approved like any other.
 */
class CreditRepo(private val books: Books) {
    val loans: Flow<List<Loan>> = books.extras.map { it.loans }
    val savings: Flow<List<Savings>> = books.extras.map { it.savings }

    /** The loan running now. */
    fun loan() = books.extras.value.loans.firstOrNull { it.active }
    fun plans() = books.extras.value.savings.filter { it.active }
    fun plan(code: String) = plans().firstOrNull { it.code.equals(code.trim(), ignoreCase = true) || it.id == code }

    suspend fun score(): Credit? = books.quick { credit() }
    suspend fun offer(amount: Long, months: Int): PlanAnswer<Loan> = books.quick { offerLoan(amount, months) }
    suspend fun open(type: String, amount: Long, months: Int): PlanAnswer<Savings> = books.quick { openSavings(type, amount, months) }
}

/** Null when it worked. */
fun <T> PlanAnswer<T>.error(): AppError? = when (this) {
    is PlanAnswer.Ok -> null
    is PlanAnswer.Refused -> if (reason == "loan_limit" && limit != null) Errors.loanLimit(limit) else Errors.refused(reason)
    PlanAnswer.Unreachable -> Errors.NO_SERVER
}

/** Null when it worked. */
internal fun OrderAnswer.error(): AppError? = when (this) {
    is OrderAnswer.Ok -> when {
        order.paid -> Errors.ORDER_PAID
        order.expired -> Errors.ORDER_EXPIRED
        else -> null
    }
    is OrderAnswer.Refused -> Errors.refused(reason)
    OrderAnswer.Unreachable -> Errors.NO_SERVER
}

/** Fuzzy matching on Bangla and English names, tolerant of the spelling variants STT produces. */
object ContactMatcher {
    fun find(query: String, contacts: List<Contact>): List<Contact> {
        contacts.filter { it.id == query.trim().lowercase(Locale.ROOT) }.let { if (it.isNotEmpty()) return it }
        PhoneNumber.normalize(query)?.let { n -> return contacts.filter { it.phone == n } }
        val q = normalize(query)
        if (q.isEmpty()) return emptyList()
        listOf(q, stripSuffix(q)).distinct().forEach { candidate ->
            // "রহিম উদ্দিন" is one person, but "রহিম" matches both রহিম and রহিম উদ্দিন.
            contacts.filter { c -> names(c).any { " $it ".contains(" $candidate ") } }.let { if (it.isNotEmpty()) return it }
        }
        val stem = stripSuffix(q)
        return contacts.filter { c ->
            names(c).any { name ->
                (listOf(name) + name.split(" ")).any { part ->
                    distance(part, stem) <= (if (maxOf(part.length, stem.length) >= 6) 2 else if (stem.length >= 3) 1 else 0)
                }
            }
        }
    }

    private fun names(c: Contact) = listOf(normalize(c.nameBn), normalize(c.nameEn))

    private fun stripSuffix(s: String) = s.removeSuffix("কে").removeSuffix("এর").removeSuffix("ের").trim(' ', '-')

    private fun normalize(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(Locale.ROOT).trim(), java.text.Normalizer.Form.NFC)
            .replace('ী', 'ি').replace('ূ', 'ু').replace('ণ', 'ন').replace('শ', 'স').replace('ষ', 'স')
            .replace(Regex("\\s+"), " ")

    private fun distance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            prev = cur
        }
        return prev[b.length]
    }
}
