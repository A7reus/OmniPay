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
    SAVINGS_OUT("savings_out", "সঞ্চয় থেকে তোলা", "From savings"),
    /** A charge, such as cash out's, as its own line next to what it was for. */
    FEE("fee", "চার্জ", "Charge"),
    /** The government's 2.5% on money sent home from abroad. */
    INCENTIVE("incentive", "প্রণোদনা", "Incentive");

    /** Money in. Every other kind is money out. */
    val isCredit get() = this in CREDITS

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key?.lowercase() }
        private val CREDITS = setOf(RECEIVED, CASHBACK, ADD_MONEY, CASH_IN, REMITTANCE, INCENTIVE, LOAN, SAVINGS_OUT)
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

/** What the server keeps besides the history: repeating payments, limits, offers, purchases and the bank. Only in memory; a refresh brings them back. */
data class Extras(
    val schedules: List<Schedule> = emptyList(), val limits: List<Limit> = emptyList(), val offers: List<Offer> = emptyList(), val orders: List<Order> = emptyList(),
    val bank: BankLink? = null,
    /** The loan running now, first, and the last few repaid. */
    val loans: List<Loan> = emptyList(),
    /** Savings plans open now, then the last few closed. */
    val savings: List<Savings> = emptyList(),
)

/**
 * The owner's sample account and debit card at a fictional bank (the server's banking.py), with its own sample balance, so adding money
 * and sending it to the bank move it between two places the owner can see. [account] and [card] are the last 4 digits only.
 */
data class BankLink(val phone: String, val nameBn: String, val nameEn: String, val account: String, val card: String, val balance: Long) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)

    /** Just "••4721", where the label already says which. */
    fun last(card: Boolean, lang: Lang) = "••" + com.jumergeconflict.omnipay.util.BanglaFormat.digits(if (card) this.card else account, lang)

    /** "account ••4721" or "debit card ••9012". */
    fun source(card: Boolean, lang: Lang): String {
        val digits = if (card) this.card else account
        val shown = if (lang == Lang.BN) com.jumergeconflict.omnipay.util.BanglaFormat.toBangla(digits) else digits
        return if (card) lang.pick("ডেবিট কার্ড ••$shown", "debit card ••$shown") else lang.pick("হিসাব ••$shown", "account ••$shown")
    }
}

/** A sample agent shop for cash in and cash out, open from [opens] to [closes] o'clock, Bangladesh time. */
data class CashAgent(
    val key: String, val phone: String, val nameBn: String, val nameEn: String, val areaBn: String, val areaEn: String,
    val lat: Double, val lng: Double, val opens: Int, val closes: Int,
) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)
    fun area(lang: Lang) = lang.pick(areaBn, areaEn)
    fun openAt(hour: Int) = hour in opens until closes
    val openNow get() = openAt(hourNow())

    /** "8 AM to 10 PM", "সকাল ৮টা থেকে রাত ১০টা", or "open day and night". */
    fun hours(lang: Lang): String {
        if (closes - opens >= 24) return lang.pick("দিনরাত খোলা", "open day and night")
        fun at(h: Int) = if (lang == Lang.BN) {
            val part = when (h) { in 4..11 -> "সকাল"; in 12..15 -> "দুপুর"; in 16..17 -> "বিকেল"; in 18..19 -> "সন্ধ্যা"; else -> "রাত" }
            "$part ${com.jumergeconflict.omnipay.util.BanglaFormat.toBangla("${(h + 11) % 12 + 1}")}টা"
        } else "${(h + 11) % 12 + 1} ${if (h < 12) "AM" else "PM"}"
        return lang.pick("${at(opens)} থেকে ${at(closes)}", "${at(opens)} to ${at(closes)}")
    }

    companion object {
        /** The hour in Bangladesh. Tests set their own. */
        @Volatile var hourNow: () -> Int = { java.time.ZonedDateTime.now(java.time.ZoneId.of("Asia/Dhaka")).hour }
    }

    /** In metres, worked out on the phone, so where the owner is never leaves it. */
    fun metresFrom(lat: Double, lng: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(this.lat - lat)
        val dLng = Math.toRadians(this.lng - lng)
        val a = Math.sin(dLat / 2).let { it * it } + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(this.lat)) * Math.sin(dLng / 2).let { it * it }
        return 2 * r * Math.asin(Math.sqrt(a))
    }
}

/** A sample money transfer company abroad. [sample] is what one sample transfer brings, in poisha, and [incentive] the 2.5% on top. */
data class RemitPartner(
    val key: String, val nameBn: String, val nameEn: String, val cityBn: String, val cityEn: String, val currency: String,
    val rate: Double, val sampleAmount: Int, val sample: Long, val incentive: Long,
) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)
    fun city(lang: Lang) = lang.pick(cityBn, cityEn)
}

/** The bank, agents and remittance companies, the same for everyone. Fees in thousandths: 15 is 1.5%. */
data class Banking(
    val bankPhone: String, val bankBn: String, val bankEn: String, val agents: List<CashAgent>, val partners: List<RemitPartner>,
    val cashOutFeePermille: Int, val cashInMin: Long, val incentivePermille: Int,
) {
    fun bankName(lang: Lang) = lang.pick(bankBn, bankEn)
    /** The cash-out charge on [amount], rounded up to the poisha like the server does. */
    fun fee(amount: Long) = -Math.floorDiv(-amount * cashOutFeePermille, 1000L)
    fun agent(phone: String) = agents.firstOrNull { it.phone == phone }
}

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

/**
 * A sample loan from the fictional bank (the server's credit.py). Interest is charged for each month started, so [payoff], what would
 * settle it today, can be less than what is left of [total]. [due] is the next instalment, number [dueNumber], by [dueAt].
 * A month is 30 days. Amounts in poisha.
 */
data class Loan(
    val id: String, val code: String, val principal: Long, val months: Int, val ratePermille: Int, val interest: Long, val total: Long,
    val instalment: Long, val paid: Long, val status: String, val startedAt: Long? = null, val closedAt: Long? = null,
    val payoff: Long = 0, val saved: Long = 0, val dueNumber: Int = 0, val dueAt: Long? = null, val due: Long = 0, val overdue: Boolean = false,
) {
    val active get() = status == "active"

    companion object {
        /** What a loan of [principal] for [months] would cost, worked out as the server does, before asking for it. */
        fun quote(principal: Long, months: Int, ratePermille: Int): Loan {
            val perMonth = -Math.floorDiv(-principal * ratePermille, 12_000L)
            val total = principal + perMonth * months
            return Loan("", "", principal, months, ratePermille, perMonth * months, total, -Math.floorDiv(-total, months.toLong()), 0, "quote")
        }
    }
}

/**
 * A sample DPS (the same deposit every month, [amount]) or FDR (one deposit of [amount]) at the fictional bank (savings.py).
 * Closing before [maturesAt] pays back what was put in plus part of the profit: [payoutNow], of which [profitNow] is profit.
 */
data class Savings(
    val id: String, val code: String, val type: String, val amount: Long, val months: Int, val ratePermille: Int, val paidCount: Int, val paid: Long,
    val status: String, val maturityValue: Long, val startedAt: Long? = null, val closedAt: Long? = null, val payout: Long? = null,
    val maturesAt: Long? = null, val profit: Long = 0, val matured: Boolean = false, val payoutNow: Long = 0, val profitNow: Long = 0, val nextDueAt: Long? = null,
) {
    val dps get() = type == "dps"
    val active get() = status == "active"
    /** Every DPS instalment is in. */
    val full get() = dps && paidCount >= months

    fun name(lang: Lang) = lang.pick(if (dps) "ডিপিএস" else "এফডিআর", if (dps) "DPS" else "FDR")
    /** "DPS 7K2M4P", as the history writes it. */
    fun title(lang: Lang) = "${name(lang)} $code"

    companion object {
        /** What it pays at the end if every deposit is on time, as the server works it out. */
        fun promised(dps: Boolean, amount: Long, months: Int, ratePermille: Int): Long =
            if (!dps) amount + amount * ratePermille * months * 30 / 365_000
            else amount * months + amount * ratePermille * 30 * (months * (months + 1) / 2) / 365_000
    }
}

/** One part of the credit score, in plain words: [points] of at most [max]. "record" has no max: it only takes points away. */
data class CreditFactor(val key: String, val points: Int, val max: Int, val nameBn: String, val nameEn: String, val saidBn: String, val saidEn: String) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)
    fun said(lang: Lang) = lang.pick(saidBn, saidEn)
}

/** What savings can be opened: DPS monthly amounts, and months with their yearly profit in permille. */
data class SavingsTerms(
    val dpsMonthly: List<Long>, val dps: List<Pair<Int, Int>>, val fdr: List<Pair<Int, Int>>, val fdrMin: Long, val fdrMax: Long, val most: Int,
    val earlySharePermille: Int,
)

/**
 * The sample credit score (credit.py), worked out on the server from the account's own history each time. [loanLimit] is what can be
 * borrowed now: nothing while a loan runs. [nextScore] would allow [nextLimit].
 */
data class Credit(
    val score: Int, val min: Int, val max: Int, val band: String, val bandBn: String, val bandEn: String, val factors: List<CreditFactor>,
    val tips: List<Pair<String, String>>, val loanLimit: Long, val scoreLimit: Long, val loanActive: Boolean, val loanMin: Long, val loanMonths: List<Int>,
    val loanRatePermille: Int, val nextScore: Int?, val nextLimit: Long?, val savings: SavingsTerms,
) {
    fun band(lang: Lang) = lang.pick(bandBn, bandEn)
}

/** "7%" or "৭.৫%" from a yearly rate in permille. */
fun percent(permille: Int, lang: Lang): String =
    com.jumergeconflict.omnipay.util.BanglaFormat.digits((if (permille % 10 == 0) "${permille / 10}" else "${permille / 10}.${permille % 10}") + "%", lang)
