package com.jumergeconflict.omnipay.data.repo

import androidx.room.withTransaction
import com.jumergeconflict.omnipay.data.Account
import com.jumergeconflict.omnipay.data.AgentConnection
import com.jumergeconflict.omnipay.data.AgentKind
import com.jumergeconflict.omnipay.data.AgentPermission
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.Notice
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.data.db.OmniPayDb
import com.jumergeconflict.omnipay.data.seed.SeedData
import com.jumergeconflict.omnipay.security.Draft
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.Ledger
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.util.PhoneNumber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.random.Random

class AccountRepo(private val db: OmniPayDb, private val clock: () -> Long) : Ledger {
    val account: Flow<Account> = db.account().observe().filterNotNull()

    suspend fun get(): Account {
        SeedData.seedIfEmpty(db, clock())
        return checkNotNull(db.account().get())
    }

    override suspend fun balance(): Long = get().balance

    suspend fun rename(name: String) = db.account().upsert(get().copy(nameBn = name, nameEn = name))

    /** A newly registered user starts with the sample balance and history, under their own name and number. */
    suspend fun openFor(name: String, phone: String) = startOver(SeedData.account.copy(nameBn = name, nameEn = name, phone = phone))

    /** Only DraftManager calls this, after its checks. Deduct + transaction + notification are one DB transaction. */
    override suspend fun execute(draft: Draft): Txn? = db.withTransaction {
        if (db.account().deduct(draft.amount) == 0) return@withTransaction null
        val now = clock()
        val txn = Txn(
            id = "TXN" + (1..7).map { "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".random(Random) }.joinToString(""),
            type = when (draft.kind) {
                DraftKind.SEND -> TxnType.SENT
                DraftKind.RECHARGE -> TxnType.RECHARGE
                DraftKind.QR_PAYMENT -> TxnType.PAYMENT
            },
            nameBn = draft.nameBn, nameEn = draft.nameEn, phone = draft.phone,
            amount = draft.amount, timestamp = now, note = draft.note,
        )
        db.txns().insert(listOf(txn))
        val bn = BanglaFormat.money(draft.amount, Lang.BN)
        val en = BanglaFormat.money(draft.amount, Lang.EN)
        db.notices().insert(
            listOf(
                when (draft.kind) {
                    DraftKind.RECHARGE -> Notice(
                        titleBn = "রিচার্জ সফল", titleEn = "Recharge successful",
                        bodyBn = "${BanglaFormat.toBangla(draft.phone)} নম্বরে $bn রিচার্জ হয়েছে",
                        bodyEn = "$en recharged to ${draft.phone}", timestamp = now,
                    )
                    DraftKind.SEND -> Notice(
                        titleBn = "টাকা পাঠানো হয়েছে", titleEn = "Money sent",
                        bodyBn = "${BanglaFormat.ke(draft.nameBn)} $bn পাঠানো হয়েছে",
                        bodyEn = "$en sent to ${draft.nameEn}", timestamp = now,
                    )
                    DraftKind.QR_PAYMENT -> Notice(
                        titleBn = "পেমেন্ট সফল", titleEn = "Payment successful",
                        bodyBn = "${BanglaFormat.ke(draft.nameBn)} $bn পেমেন্ট করা হয়েছে",
                        bodyEn = "$en paid to ${draft.nameEn}", timestamp = now,
                    )
                },
            ),
        )
        txn
    }

    /** Back to the sample data. Someone who registered keeps their name and number. */
    suspend fun resetDemo(keepOwner: Boolean) =
        startOver(if (keepOwner) SeedData.account.copy(nameBn = get().nameBn, nameEn = get().nameEn, phone = get().phone) else SeedData.account)

    private suspend fun startOver(owner: Account) {
        withContext(Dispatchers.IO) { db.clearAllTables() }
        SeedData.seedIfEmpty(db, clock(), owner)
    }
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

class NoticeRepo(private val db: OmniPayDb) {
    val notices: Flow<List<Notice>> = db.notices().observe()
    suspend fun all(): List<Notice> = db.notices().all()
    suspend fun markRead(ids: List<Long>? = null) =
        if (ids == null) db.notices().markAllRead() else db.notices().markRead(ids)
}

class AgentRepo(private val db: OmniPayDb) {
    val agents: Flow<List<AgentConnection>> =
        db.agents().observe().map { rows -> AgentKind.entries.map { k -> rows.firstOrNull { it.agent == k } ?: AgentConnection(k) } }

    suspend fun get(agent: AgentKind): AgentConnection = db.agents().get(agent) ?: AgentConnection(agent)

    suspend fun connect(agent: AgentKind, permissions: Set<AgentPermission>) =
        db.agents().upsert(AgentConnection(agent, true, permissions.joinToString(",") { it.key }))

    suspend fun disconnect(agent: AgentKind) = db.agents().upsert(AgentConnection(agent))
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
