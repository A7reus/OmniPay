package com.jumergeconflict.omnipay.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.jumergeconflict.omnipay.util.Lang

/** The single demo account. Balance is in poisha. */
@Entity(tableName = "account")
data class Account(
    @PrimaryKey val id: Int = 1,
    val nameBn: String,
    val nameEn: String,
    val phone: String,
    val balance: Long,
    /** The account last paid with each biller, as "electricity=12345678;gas=…", so the number needn't be said again. */
    val billAccounts: String = "",
) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)

    fun billAccount(biller: Biller): String? =
        billAccounts.split(";").map { it.split("=") }.firstOrNull { it.size == 2 && it[0] == biller.key }?.get(1)
}

/**
 * Someone to pay, ask for money or recharge. From the phone's contacts ([fromPhone]), or, for the demo account, from the server.
 * [onOmniPay] is null until the server has said. Money sent to a number without OmniPay waits for it to sign up, and only an
 * OmniPay account can be asked for money. Any number can be recharged.
 */
@Entity(tableName = "contacts")
data class Contact(
    @PrimaryKey val id: String,
    val nameBn: String,
    val nameEn: String,
    val phone: String,
    val onOmniPay: Boolean? = null,
    val fromPhone: Boolean = false,
    /** One of the owner's favourites (kept on the server), listed first when choosing whom to pay. */
    val favourite: Boolean = false,
) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)
}

enum class TxnType(val key: String, val bn: String, val en: String) {
    SENT("sent", "টাকা পাঠানো", "Sent"),
    RECEIVED("received", "টাকা পেয়েছেন", "Received"),
    RECHARGE("recharge", "মোবাইল রিচার্জ", "Recharge"),
    PAYMENT("payment", "পেমেন্ট", "Payment"),
    BILL("bill", "বিল পেমেন্ট", "Bill payment"),
    PURCHASE("purchase", "কেনাকাটা", "Purchase"),
    DONATION("donation", "দান", "Donation"),
    BANK("bank", "ব্যাংকে পাঠানো", "To bank"),
    CASH_OUT("cash_out", "ক্যাশ আউট", "Cash out"),
    LOAN_REPAY("loan_repay", "লোনের কিস্তি", "Loan repayment"),
    SAVINGS("savings", "সঞ্চয়ে জমা", "Savings deposit"),
    CASHBACK("cashback", "ক্যাশব্যাক", "Cashback"),
    ADD_MONEY("add_money", "অ্যাড মানি", "Add money"),
    CASH_IN("cash_in", "ক্যাশ ইন", "Cash in"),
    REMITTANCE("remittance", "রেমিট্যান্স", "Remittance"),
    LOAN("loan", "লোন", "Loan"),
    SAVINGS_OUT("savings_out", "সঞ্চয় থেকে তোলা", "From savings");

    /** Money in. Every other kind is money out. */
    val isCredit get() = this in CREDITS

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key?.lowercase() }
        private val CREDITS = setOf(RECEIVED, CASHBACK, ADD_MONEY, CASH_IN, REMITTANCE, LOAN, SAVINGS_OUT)
    }
}

/** [HELD]: sent to a number without OmniPay, waiting for it to sign up. [RETURNED]: it didn't in time, so the money came back. */
enum class TxnStatus(val key: String, val bn: String, val en: String) {
    SUCCESS("done", "সফল", "Successful"),
    FAILED("failed", "ব্যর্থ", "Failed"),
    HELD("held", "OmniPay খোলার অপেক্ষায়", "Waiting for them to join OmniPay"),
    RETURNED("returned", "আপনার কাছে ফেরত এসেছে", "Came back to you");

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: SUCCESS
    }
}

@Entity(tableName = "transactions")
data class Txn(
    @PrimaryKey val id: String,
    val type: TxnType,
    val nameBn: String,
    val nameEn: String,
    val phone: String,
    val amount: Long,
    val timestamp: Long,
    val status: TxnStatus = TxnStatus.SUCCESS,
    val note: String? = null,
    /** While [status] is HELD: when the money goes back to the sender if nobody has claimed it. */
    val heldUntil: Long? = null,
) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)
}

enum class RequestStatus(val key: String, val bn: String, val en: String) {
    PENDING("pending", "অপেক্ষায়", "Waiting"),
    PAID("paid", "দেওয়া হয়েছে", "Paid"),
    DECLINED("declined", "নাকচ হয়েছে", "Declined"),
    CANCELLED("cancelled", "বাতিল", "Cancelled"),
    EXPIRED("expired", "সময় শেষ", "Expired");

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: EXPIRED
    }
}

/**
 * Someone asking for money. [incoming]: they ask the owner, who can pay it like any payment or decline it; [phone] and the name
 * are the asker's. Otherwise the owner asked them, and the name is what the owner calls them.
 */
@Entity(tableName = "money_requests")
data class MoneyRequest(
    @PrimaryKey val id: String,
    val incoming: Boolean,
    val phone: String,
    val nameBn: String,
    val nameEn: String,
    val amount: Long,
    val note: String? = null,
    val status: RequestStatus = RequestStatus.PENDING,
    val createdAt: Long,
    val expiresAt: Long,
) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)
}

/** The sample companies whose bills can be paid. The same list as backend/vigil/bills.py; nothing real is paid. */
enum class Biller(val key: String, val kindBn: String, val kindEn: String, val bn: String, val en: String, val numberBn: String, val numberEn: String) {
    ELECTRICITY("electricity", "বিদ্যুৎ", "Electricity", "নদী বিদ্যুৎ", "Nodi Electric", "মিটার নম্বর", "Meter number"),
    GAS("gas", "গ্যাস", "Gas", "শাপলা গ্যাস", "Shapla Gas", "গ্রাহক নম্বর", "Customer number"),
    WATER("water", "পানি", "Water", "মেঘ পানি", "Megh Water", "হিসাব নম্বর", "Account number"),
    INTERNET("internet", "ইন্টারনেট", "Internet", "তারা নেট", "Tara Net", "গ্রাহক আইডি", "Customer ID"),
    EDUCATION("education", "স্কুলের বেতন", "School fees", "আলোঘর স্কুল", "Alorghor School", "স্টুডেন্ট আইডি", "Student ID"),
    TAX("tax", "পৌর কর", "Municipal tax", "সবুজপুর পৌরসভা", "Sabujpur Municipality", "হোল্ডিং নম্বর", "Holding number"),
    INSURANCE("insurance", "বিমা", "Insurance", "ছায়া বিমা", "Chhaya Insurance", "পলিসি নম্বর", "Policy number"),
    MICROFINANCE("microfinance", "ক্ষুদ্রঋণের কিস্তি", "Microfinance", "সমতা ক্ষুদ্রঋণ", "Somota Microfinance", "সদস্য নম্বর", "Member number"),
    CABLE("cable", "ক্যাবল টিভি", "Cable TV", "রংধনু ক্যাবল", "Rongdhonu Cable", "গ্রাহক আইডি", "Subscriber ID");

    fun name(lang: Lang) = lang.pick(bn, en)
    fun number(lang: Lang) = lang.pick(numberBn, numberEn)

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key?.lowercase() }
        /** 6 to 12 digits, like the server wants. */
        fun validAccount(text: String) = text.length in 6..12 && text.all { it in '0'..'9' }
    }
}

/** Last month's bill of one account, as the server worked it out. [phone] is the company's OmniPay account, which is paid. */
data class Bill(
    val biller: Biller,
    val phone: String,
    val account: String,
    val customerBn: String,
    val customerEn: String,
    val monthBn: String,
    val monthEn: String,
    val amount: Long,
    val paid: Boolean,
) {
    fun customer(lang: Lang) = lang.pick(customerBn, customerEn)
    fun month(lang: Lang) = lang.pick(monthBn, monthEn)
}

@Entity(tableName = "notifications")
data class Notice(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val titleBn: String,
    val titleEn: String,
    val bodyBn: String,
    val bodyEn: String,
    val timestamp: Long,
    val read: Boolean = false,
)

/** What a connected AI agent may do. The user picks them when approving the connection. */
enum class AgentScope(val key: String, val bn: String, val en: String) {
    BALANCE("balance", "ব্যালান্স দেখা", "See your balance"),
    HISTORY("history", "লেনদেন দেখা", "See your transactions"),
    PAYMENTS("payments", "টাকা পাঠানো আর রিচার্জের অনুরোধ", "Ask to send money and recharge");

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key?.lowercase() }
        fun parse(keys: String) = keys.split(",").mapNotNull { fromKey(it) }.toSet()
    }
}

/** An AI agent (Claude, ChatGPT, …) the user connected through OmniPay's MCP server. See docs/agents.md. */
@Entity(tableName = "agents")
data class AgentLink(
    @PrimaryKey val id: String,
    val name: String,
    val scopeKeys: String,
    val createdAt: Long,
    val lastUsedAt: Long? = null,
) {
    val scopes get() = AgentScope.parse(scopeKeys)
}

enum class AgentAsk { LINK, SEND, RECHARGE }

/**
 * Something an agent asked for that waits for the user: connecting ([AgentAsk.LINK]), or a payment. Nothing happens until the user
 * says yes and proves who they are with their face or fingerprint; the server checks both.
 */
@Entity(tableName = "agent_requests")
data class AgentRequest(
    @PrimaryKey val id: String,
    val kind: AgentAsk,
    val agent: String,
    val createdAt: Long,
    val expiresAt: Long,
    /** Shown on the agent's sign-in page too, so the user can tell it is their own request. */
    val code: String? = null,
    val scopeKeys: String = "",
    val amount: Long? = null,
    val receiver: String? = null,
    val note: String? = null,
    val receiverName: String? = null,
    /** A face isn't enough for this amount. */
    val strong: Boolean = false,
    val riskLevel: String? = null,
    val riskBn: String = "",
    val riskEn: String = "",
) {
    val scopes get() = AgentScope.parse(scopeKeys)
    fun risk(lang: Lang) = lang.pick(riskBn, riskEn)
}

/** An error a user can hear and read. [code] is what the LLM sees. */
data class AppError(val code: String, val bn: String, val en: String) {
    fun text(lang: Lang) = lang.pick(bn, en)
}

/** A payment that comes round every [every] month or week. It is never made by itself: when [due], the owner is asked. */
data class Schedule(
    val id: String, val phone: String, val nameBn: String, val nameEn: String, val amount: Long, val note: String?,
    val monthly: Boolean, val day: Int, val nextDue: java.time.LocalDate, val due: Boolean,
) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)

    /** "every month on the 5th", "every Monday". */
    fun every(lang: Lang): String = if (monthly) lang.pick("প্রতি মাসের ${com.jumergeconflict.omnipay.util.BanglaFormat.toBangla("$day")} তারিখে", "every month on day $day")
    else lang.pick("প্রতি ${WEEKDAYS[day].first}", "every ${WEEKDAYS[day].second}")

    companion object {
        /** Monday first, as the server counts them. */
        val WEEKDAYS = listOf("সোমবার" to "Monday", "মঙ্গলবার" to "Tuesday", "বুধবার" to "Wednesday", "বৃহস্পতিবার" to "Thursday", "শুক্রবার" to "Friday", "শনিবার" to "Saturday", "রবিবার" to "Sunday")
    }
}

/** How much is left of one daily and monthly limit. Amounts in poisha. */
data class Limit(
    val kind: String, val nameBn: String, val nameEn: String, val perPayment: Long,
    val day: Long, val dayUsed: Long, val dayCount: Int, val dayCountUsed: Int, val month: Long, val monthUsed: Long,
) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)
    val dayLeft get() = (day - dayUsed).coerceAtLeast(0)
    val monthLeft get() = (month - monthUsed).coerceAtLeast(0)
}

/** A cashback offer. [used]: this period's cashback was had already. */
data class Offer(val id: String, val bn: String, val en: String, val used: Boolean) {
    fun text(lang: Lang) = lang.pick(bn, en)
}

/** What the server keeps besides the history: repeating payments, limits, offers and purchases. Only in memory; a refresh brings them back. */
data class Extras(
    val schedules: List<Schedule> = emptyList(), val limits: List<Limit> = emptyList(), val offers: List<Offer> = emptyList(), val orders: List<Order> = emptyList(),
)

/** Something a sample seller sells (the server's catalogue, store.py). [needs]: "none", "player_id" or "phone". [seats]: 1 to 4 can be bought. */
data class StoreItem(
    val id: String, val category: String, val nameBn: String, val nameEn: String, val amount: Long, val aboutBn: String, val aboutEn: String,
    val needs: String, val seats: Boolean, val sellerBn: String, val sellerEn: String, val phone: String,
) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)
    fun about(lang: Lang) = lang.pick(aboutBn, aboutEn)
    fun seller(lang: Lang) = lang.pick(sellerBn, sellerEn)
}

data class StoreCategory(val key: String, val nameBn: String, val nameEn: String) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)
}

data class Charity(val key: String, val phone: String, val nameBn: String, val nameEn: String, val aboutBn: String, val aboutEn: String) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)
    fun about(lang: Lang) = lang.pick(aboutBn, aboutEn)
}

/** What can be bought, and given to. The same for everyone. */
data class Catalogue(val categories: List<StoreCategory>, val items: List<StoreItem>, val charities: List<Charity>, val donationMin: Long)

/** Something ordered, before or after it is paid. [phone] is the seller's account, which is paid; [code] comes with the payment. */
data class Order(
    val id: String, val item: String, val category: String, val nameBn: String, val nameEn: String, val quantity: Int,
    val sellerBn: String, val sellerEn: String, val phone: String, val amount: Long, val detailBn: String, val detailEn: String,
    val paid: Boolean, val expired: Boolean, val web: Boolean, val code: String? = null, val transactionId: String? = null, val paidAt: Long? = null,
) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)
    fun seller(lang: Lang) = lang.pick(sellerBn, sellerEn)
    fun detail(lang: Lang) = lang.pick(detailBn, detailEn)
    /** What the code is called: a ticket's PNR, a voucher's code, or the reference of anything else. */
    fun codeName(lang: Lang) = when (category) {
        "bus", "train", "movie" -> lang.pick("টিকিট নম্বর (PNR)", "Ticket number (PNR)")
        "voucher" -> lang.pick("ভাউচার কোড", "Voucher code")
        else -> lang.pick("রেফারেন্স", "Reference")
    }
}

/** A month's statement, from the server, for the PDF. */
data class Statement(
    val month: String, val monthBn: String, val monthEn: String, val nameBn: String, val nameEn: String, val phone: String,
    val opening: Long, val closing: Long, val moneyIn: Long, val moneyOut: Long, val txns: List<Txn>,
)
