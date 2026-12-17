package com.jumergeconflict.omnipay.data.repo

import androidx.room.withTransaction
import com.jumergeconflict.omnipay.data.Account
import com.jumergeconflict.omnipay.data.AgentConnection
import com.jumergeconflict.omnipay.data.AgentKind
import com.jumergeconflict.omnipay.data.AgentPermission
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.Notice
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.data.db.OmniPayDb
import com.jumergeconflict.omnipay.net.Answer
import com.jumergeconflict.omnipay.net.Snapshot
import com.jumergeconflict.omnipay.net.Wallet
import com.jumergeconflict.omnipay.security.Draft
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.security.Ledger
import com.jumergeconflict.omnipay.security.PayResult
import com.jumergeconflict.omnipay.util.PhoneNumber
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

    private suspend fun save(now: Snapshot) = db.withTransaction {
        db.account().upsert(now.account)
        db.contacts().run { clear(); insert(now.contacts) }
        db.txns().run { clear(); insert(now.txns) }
        db.notices().run { clear(); insert(now.notices) }
        db.agents().run { clear(); insert(now.agents) }
    }

    suspend fun forget() = lock.withLock { asked = 0; withContext(Dispatchers.IO) { db.clearAllTables() } }
}

/** Null when it worked. */
private fun Answer.error(): AppError? = when (this) {
    is Answer.Ok -> null
    is Answer.Refused -> Errors.refused(reason)
    Answer.Unreachable -> Errors.NO_SERVER
}

class AccountRepo(private val db: OmniPayDb, private val books: Books) : Ledger {
    val account: Flow<Account> = db.account().observe().filterNotNull()
    val stale: StateFlow<Boolean> = books.stale

    /** The copy on this phone. There is one once someone has logged in. */
    suspend fun get(): Account = checkNotNull(db.account().get()) { "Nobody has logged in" }

    suspend fun refresh(maxAgeMs: Long = 5_000): Boolean = books.refresh(maxAgeMs)

    /** Loads the account this phone has just logged in to, in place of any other one. */
    suspend fun open(): AppError? = books.ask { load() }.error()
    suspend fun openDemo(): AppError? = books.ask { openDemo() }.error()
    suspend fun rename(name: String): AppError? = books.ask { rename(name) }.error()
    suspend fun reset(): AppError? = books.ask { reset() }.error()
    suspend fun forget() = books.forget()

    override suspend fun balance(): Long { refresh(); return get().balance }

    /** Only DraftManager calls this, after its checks. The server checks everything again. */
    override suspend fun execute(draft: Draft): PayResult {
        repeat(TRIES) { n ->
            when (val a = books.ask { pay(draft) }) {
                is Answer.Ok -> return PayResult.Success(checkNotNull(a.paid), a.now.account.balance)
                is Answer.Refused -> return PayResult.Failed(Errors.refused(a.reason))
                Answer.Unreachable -> if (n < TRIES - 1) delay(1_500)
            }
        }
        return PayResult.Failed(Errors.OUTCOME_UNKNOWN)
    }

    private companion object { const val TRIES = 3 }
}

class ContactRepo(private val db: OmniPayDb) {
    val contacts: Flow<List<Contact>> = db.contacts().observe()
    suspend fun all(): List<Contact> = db.contacts().all()
    suspend fun find(query: String): List<Contact> = ContactMatcher.find(query, all())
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

class AgentRepo(private val db: OmniPayDb, private val books: Books) {
    val agents: Flow<List<AgentConnection>> =
        db.agents().observe().map { rows -> AgentKind.entries.map { k -> rows.firstOrNull { it.agent == k } ?: AgentConnection(k) } }

    suspend fun get(agent: AgentKind): AgentConnection = db.agents().get(agent) ?: AgentConnection(agent)
    suspend fun connect(agent: AgentKind, permissions: Set<AgentPermission>): AppError? = books.ask { connect(agent, permissions) }.error()
    suspend fun disconnect(agent: AgentKind): AppError? = books.ask { disconnect(agent) }.error()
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
