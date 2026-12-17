package com.jumergeconflict.omnipay.data.seed

import androidx.room.withTransaction
import com.jumergeconflict.omnipay.data.Account
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.Notice
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.data.db.OmniPayDb

/** Entirely fictional demo data. The numbers are patterned (…0000…) so they read as fake. */
object SeedData {
    val account = Account(nameBn = "ডেমো ইউজার", nameEn = "Demo User", phone = "01710000000", balance = 12_450_75)

    val contacts = listOf(
        Contact("c1", "রহিম", "Rahim", "01710000101"),
        Contact("c2", "রহিম উদ্দিন", "Rahim Uddin", "01810000102"),
        Contact("c3", "করিম", "Karim", "01910000103"),
        Contact("c4", "ফাতেমা", "Fatema", "01610000104"),
        Contact("c5", "সুমি", "Sumi", "01510000105"),
        Contact("c6", "আম্মু", "Ammu", "01310000106"),
        Contact("c7", "আব্বু", "Abbu", "01410000107"),
        Contact("c8", "নাসরিন আক্তার", "Nasrin Akter", "01720000108"),
    )

    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR

    fun transactions(now: Long, myPhone: String = account.phone): List<Txn> {
        fun c(id: String) = contacts.first { it.id == id }
        fun txn(n: Int, type: TxnType, contact: Contact, taka: Long, ago: Long, note: String? = null) =
            Txn("TXN7K2M%02d".format(java.util.Locale.ROOT, n), type, contact.nameBn, contact.nameEn, contact.phone, taka * 100, now - ago, note = note)

        val me = Contact("me", "আমার নম্বর", "My number", myPhone)
        val grocery = Contact("m1", "মায়ের দোয়া স্টোর", "Mayer Doa Store", "01730000201")
        val pharmacy = Contact("m2", "সেবা ফার্মেসি", "Sheba Pharmacy", "01830000202")
        val tea = Contact("m3", "বটতলা ক্যান্টিন", "Bottola Canteen", "01930000203")
        return listOf(
            txn(15, TxnType.RECEIVED, c("c7"), 3000, 3 * HOUR, "হাতখরচ"),
            txn(14, TxnType.PAYMENT, tea, 120, 7 * HOUR),
            txn(13, TxnType.SENT, c("c3"), 500, DAY + 2 * HOUR),
            txn(12, TxnType.RECHARGE, me, 50, 2 * DAY),
            txn(11, TxnType.PAYMENT, grocery, 845, 3 * DAY + 4 * HOUR),
            txn(10, TxnType.SENT, c("c6"), 2000, 5 * DAY, "বাজার খরচ"),
            txn(9, TxnType.RECEIVED, c("c5"), 750, 6 * DAY + 5 * HOUR),
            txn(8, TxnType.PAYMENT, pharmacy, 430, 8 * DAY),
            txn(7, TxnType.SENT, c("c1"), 1000, 10 * DAY + 3 * HOUR),
            txn(6, TxnType.RECHARGE, c("c6"), 100, 12 * DAY),
            txn(5, TxnType.RECEIVED, c("c2"), 1500, 15 * DAY + HOUR),
            txn(4, TxnType.SENT, c("c4"), 650, 18 * DAY),
            txn(3, TxnType.PAYMENT, grocery, 1260, 21 * DAY + 6 * HOUR),
            txn(2, TxnType.RECHARGE, me, 200, 25 * DAY),
            txn(1, TxnType.RECEIVED, c("c7"), 5000, 29 * DAY),
        )
    }

    private fun notices(now: Long) = listOf(
        Notice(
            titleBn = "টাকা পেয়েছেন", titleEn = "Money received",
            bodyBn = "আব্বু আপনাকে ৳৩,০০০ পাঠিয়েছেন", bodyEn = "Abbu sent you ৳3,000", timestamp = now - 3 * HOUR,
        ),
        Notice(
            titleBn = "সিকিউরিটি টিপস", titleEn = "Security tip",
            bodyBn = "OmniPay-র কেউ কখনো ফোনে বা মেসেজে আপনার PIN বা OTP চাইবে না। কাউকে বলবেন না।",
            bodyEn = "Nobody from OmniPay will ever call or message you for your PIN or OTP. Don't share them with anyone.", timestamp = now - 2 * DAY,
        ),
        Notice(
            titleBn = "OmniPay-তে স্বাগতম", titleEn = "Welcome to OmniPay",
            bodyBn = "এখন কথা বলেই ব্যাংকিং করুন, AI এজেন্টের সাথে।", bodyEn = "Bank by voice, with your AI agent.",
            timestamp = now - 29 * DAY, read = true,
        ),
    )

    suspend fun seedIfEmpty(db: OmniPayDb, now: Long = System.currentTimeMillis(), owner: Account = account) = db.withTransaction {
        if (db.account().get() != null) return@withTransaction
        db.account().upsert(owner)
        db.contacts().insert(contacts)
        db.txns().insert(transactions(now, owner.phone))
        db.notices().insert(notices(now))
    }
}
