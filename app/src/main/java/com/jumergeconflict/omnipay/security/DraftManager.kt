package com.jumergeconflict.omnipay.security

import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.BankLink
import com.jumergeconflict.omnipay.data.Bill
import com.jumergeconflict.omnipay.data.CashAgent
import com.jumergeconflict.omnipay.data.Loan
import com.jumergeconflict.omnipay.data.Savings
import com.jumergeconflict.omnipay.data.percent
import com.jumergeconflict.omnipay.data.Order
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.util.PhoneOperator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * [server] is the kind the server's fraud check and payment know it by. A [GROUP] is several sends, each its own payment.
 * A [PURCHASE] pays an order from the store or a web shop; a [DONATION] goes to one of the sample charities.
 * [ADD_MONEY] brings money in from the owner's own sample bank account or card, [BANK] sends it there, and [CASH_OUT] pays an agent,
 * who hands over the cash, plus a fee. [LOAN] brings in money borrowed from the bank, [LOAN_REPAY] pays it back, [SAVINGS] puts money
 * into a DPS or FDR (its first deposit opens it), and [SAVINGS_OUT] closes one and brings the money back.
 */
enum class DraftKind(val server: String) {
    SEND("send"), RECHARGE("recharge"), QR_PAYMENT("payment"), BILL("bill"), GROUP("send"), PURCHASE("purchase"), DONATION("donation"),
    ADD_MONEY("add_money"), BANK("bank"), CASH_OUT("cash_out"), LOAN("loan"), LOAN_REPAY("loan_repay"), SAVINGS("savings"), SAVINGS_OUT("savings_out");

    /** Fills the wallet rather than taking from it, so the balance doesn't limit it. */
    val incoming get() = this == ADD_MONEY || this == LOAN || this == SAVINGS_OUT
}

data class Draft(
    val id: String,
    val kind: DraftKind,
    val nameBn: String,
    val nameEn: String,
    val phone: String,
    val amount: Long,
    val note: String? = null,
    val operator: PhoneOperator? = null,
    val createdAt: Long = 0,
    /** What the server's fraud check said. Its id is also what the owner approves and what gets paid. */
    val risk: Risk,
    /** The request for money this pays, if any. */
    val requestId: String? = null,
    /** The bill this pays, for [DraftKind.BILL]. */
    val bill: Bill? = null,
    /** The repeating payment this is, when it is due. */
    val scheduleId: String? = null,
    /** For [DraftKind.GROUP]: one send per person, each checked for fraud on its own. [amount] is their total. */
    val parts: List<Draft> = emptyList(),
    /** For [DraftKind.PURCHASE]: what is bought. The seller is paid. */
    val order: Order? = null,
    /** For [DraftKind.ADD_MONEY] and [DraftKind.BANK]: the owner's bank account and card. */
    val bank: BankLink? = null,
    /** For [DraftKind.ADD_MONEY]: "account" or "card", where the money comes from. */
    val source: String? = null,
    /** For [DraftKind.CASH_OUT]: the shop that hands over the cash. */
    val agent: CashAgent? = null,
    /** For [DraftKind.LOAN] (the offer) and [DraftKind.LOAN_REPAY] (the loan running). */
    val loan: Loan? = null,
    /** For [DraftKind.SAVINGS] and [DraftKind.SAVINGS_OUT]: the plan. Status "new" until its first deposit. */
    val savings: Savings? = null,
) {
    /** What leaves the wallet: the amount, and cash out's fee. */
    val total get() = amount + risk.fee

    fun name(lang: Lang) = lang.pick(nameBn, nameEn)

    /** Who is paid, in a few words: the company for a bill, otherwise the name, or the number when there is no name. */
    fun payee(lang: Lang) = if (name(lang) == phone) BanglaFormat.digits(phone, lang) else name(lang)

    /** The read-back. Built from the draft itself, never from text the LLM wrote. */
    fun readBack(lang: Lang): String {
        val money = BanglaFormat.money(amount, lang)
        val number = BanglaFormat.digits(phone, lang)
        val who = if (name(lang) == phone) number else lang.pick("${name(lang)}, নম্বর $number", "${name(lang)}, number $number")
        val what = when (kind) {
            DraftKind.SEND -> lang.pick("$who। $money পাঠাবেন?", "Send $money to $who?")
            DraftKind.QR_PAYMENT -> lang.pick("$who। $money পেমেন্ট করবেন?", "Pay $money to $who?")
            DraftKind.RECHARGE -> lang.pick(
                "$number নম্বরে, ${operator?.bn.orEmpty()}, $money রিচার্জ করবেন?",
                "Recharge $number, ${operator?.en.orEmpty()}, with $money?",
            )
            DraftKind.GROUP -> lang.pick(
                "${BanglaFormat.toBangla("${parts.size}")} জনকে মোট $money: " + parts.joinToString(", ") { "${it.payee(lang)} ${BanglaFormat.money(it.amount, lang)}" } + "। পাঠাবেন?",
                "Send $money in all to ${parts.size} people: " + parts.joinToString(", ") { "${it.payee(lang)} ${BanglaFormat.money(it.amount, lang)}" } + "?",
            )
            DraftKind.PURCHASE -> order?.let { o ->
                lang.pick("${o.seller(lang)} থেকে ${o.detail(lang)}। $money দেবেন?", "${o.detail(lang)}, from ${o.seller(lang)}. Pay $money?")
            }.orEmpty()
            DraftKind.DONATION -> lang.pick("${name(lang)}-কে $money দান করবেন?", "Give $money to ${name(lang)}?")
            DraftKind.ADD_MONEY -> bank?.let { b ->
                val from = b.source(source == "card", lang)
                lang.pick("${b.nameBn}, $from থেকে $money আপনার OmniPay-তে আনবেন?", "Add $money to OmniPay from your ${b.nameEn} $from?")
            }.orEmpty()
            DraftKind.BANK -> bank?.let { b ->
                val to = b.source(false, lang)
                lang.pick("${b.nameBn}, আপনার $to-এ $money পাঠাবেন?", "Send $money to your ${b.nameEn} $to?")
            }.orEmpty()
            DraftKind.CASH_OUT -> {
                val where = agent?.let { lang.pick("${it.nameBn}, ${it.areaBn}", "${it.nameEn}, ${it.areaEn}") } ?: who
                val fee = BanglaFormat.money(risk.fee, lang)
                val total = BanglaFormat.money(total, lang)
                lang.pick("$where। $money ক্যাশ আউট। চার্জ $fee, মোট কাটা যাবে $total। করবেন?", "Cash out $money at $where. The charge is $fee, $total in all. Go ahead?")
            }
            DraftKind.LOAN -> loan?.let { l ->
                val months = BanglaFormat.digits("${l.months}", lang)
                lang.pick(
                    "${nameBn} থেকে $money লোন নেবেন? $months মাসে মোট ${BanglaFormat.money(l.total, lang)} শোধ করবেন, মাসে ${BanglaFormat.money(l.instalment, lang)}, প্রথম কিস্তি ৩০ দিনের মধ্যে। আগে শোধ করলে কম লাগবে।",
                    "Borrow $money from $nameEn? You repay ${BanglaFormat.money(l.total, lang)} in all over $months month${if (l.months != 1) "s" else ""}, ${BanglaFormat.money(l.instalment, lang)} a month, the first within 30 days. Paying early costs less.",
                )
            }.orEmpty()
            DraftKind.LOAN_REPAY -> loan?.let { l ->
                val left = l.payoff - amount
                lang.pick("$nameBn-এর লোনে $money দেবেন? ", "Pay $money towards your $nameEn loan? ") + if (left <= 0) lang.pick("এতে লোন পুরো শোধ হবে।", "That repays it in full.")
                else lang.pick("এরপর আজ পুরো শোধ করতে লাগবে ${BanglaFormat.money(left, lang)}।", "After this, ${BanglaFormat.money(left, lang)} would settle it today.")
            }.orEmpty()
            DraftKind.SAVINGS -> savings?.let { p ->
                val months = BanglaFormat.digits("${p.months}", lang)
                val rate = percent(p.ratePermille, lang)
                when {
                    p.status == "new" && p.dps -> lang.pick(
                        "$nameBn-এ ডিপিএস খুলবেন? প্রতি মাসে $money, $months মাস, বছরে $rate মুনাফা। প্রথম কিস্তি এখন জমা হবে। প্রতিটা কিস্তির আগে আপনাকে জিজ্ঞেস করা হবে। সব কিস্তি দিলে শেষে পাবেন ${BanglaFormat.money(p.maturityValue, lang)}।",
                        "Open a DPS at $nameEn? $money a month for $months months, $rate a year. The first instalment goes in now, and you'll be asked before each one. Pay them all and you get ${BanglaFormat.money(p.maturityValue, lang)} at the end.",
                    )
                    p.status == "new" -> lang.pick(
                        "$nameBn-এ $money এফডিআর করবেন? $months মাসের জন্য, বছরে $rate মুনাফা। মেয়াদ শেষে পাবেন ${BanglaFormat.money(p.maturityValue, lang)}।",
                        "Put $money in an FDR at $nameEn for $months months, at $rate a year? At the end you get ${BanglaFormat.money(p.maturityValue, lang)}.",
                    )
                    else -> lang.pick(
                        "${p.title(lang)}-এ $money জমা দেবেন? এটা $months-টার মধ্যে ${BanglaFormat.digits("${p.paidCount + 1}", lang)} নম্বর কিস্তি।",
                        "Pay $money into ${p.title(lang)}? It's instalment ${p.paidCount + 1} of ${p.months}.",
                    )
                }
            }.orEmpty()
            DraftKind.SAVINGS_OUT -> savings?.let { p ->
                val profit = BanglaFormat.money(p.profitNow, lang)
                lang.pick("${p.title(lang)} বন্ধ করে $money আপনার OmniPay-তে আনবেন? ", "Close ${p.title(lang)} and bring $money to your OmniPay? ") +
                    if (p.matured) lang.pick("মেয়াদ শেষ, তাই পুরো মুনাফা $profit পাবেন।", "It has matured, so you get the full profit of $profit.")
                    else lang.pick("মেয়াদের আগে বন্ধ করছেন, তাই এখন পর্যন্ত মুনাফার একটা অংশ পাবেন: $profit।", "It's before the end, so you get only part of the profit so far: $profit.")
            }.orEmpty()
            DraftKind.BILL -> bill?.let { b ->
                val account = BanglaFormat.digits(b.account, lang)
                lang.pick(
                    "${b.biller.bn}, ${b.biller.numberBn} $account, ${b.customerBn}। ${b.monthBn} মাসের বিল $money। দেবেন?",
                    "${b.biller.en}, ${b.biller.numberEn} $account, ${b.customerEn}. Pay the ${b.monthEn} bill of $money?",
                )
            }.orEmpty()
        }
        // The warning comes first, so it is heard before the question.
        val warning = risk.text(lang).let { if (it.isEmpty()) "" else "$it " }
        return warning + waits(lang) + what + if (risk.strong) lang.pick(
            " \"হ্যাঁ\" বলুন, তারপর ফিঙ্গারপ্রিন্ট বা PIN দিয়ে ভেরিফাই করুন।",
            " Say \"yes\", then verify with your fingerprint or PIN.",
        ) else lang.pick(
            " \"হ্যাঁ\" বলুন, তারপর মুখ, ফিঙ্গারপ্রিন্ট বা PIN দিয়ে ভেরিফাই করুন।",
            " Say \"yes\", then verify that it's you.",
        )
    }

    /** For a number without OmniPay: where the money goes, said before the question so the yes is an informed one. */
    fun waits(lang: Lang): String = if (!risk.held) "" else lang.pick(
        "এই নম্বরে এখনো OmniPay নেই। টাকাটা ${BanglaFormat.toBangla("${risk.heldDays}")} দিন ওনার অপেক্ষায় থাকবে। এর মধ্যে এই নম্বরে OmniPay না খুললে আপনার কাছে ফিরে আসবে। ",
        "This number has no OmniPay account yet. The money waits ${risk.heldDays} days for them to join, and comes back to you if they don't. ",
    )
}

/** The account side of a payment. [execute] must pay a draft at most once, however often it is tried. */
interface Ledger {
    suspend fun balance(): Long
    suspend fun execute(draft: Draft): PayResult
}

sealed interface DraftResult {
    data class Ok(val draft: Draft) : DraftResult
    data class Rejected(val error: AppError) : DraftResult
}

sealed interface PayResult {
    /** For a group: [txn] is the first payment, [more] the others, and [missed] the people whose payment didn't go through. */
    data class Success(val txn: Txn, val newBalance: Long, val more: List<Txn> = emptyList(), val missed: List<Pair<Draft, AppError>> = emptyList()) : PayResult
    data class Failed(val error: AppError) : PayResult
}

/**
 * The app's only way to a payment, for both the voice and the manual flow. The server repeats every check that matters (backend/vigil/wallet.py).
 * A payment needs: a live draft, an explicit user yes, and a passed biometric check. In that order.
 * The fraud check runs when the draft is made: a blocked payment never becomes a draft, and a dangerous one needs a second yes.
 */
class DraftManager(
    private val ledger: Ledger,
    private val biometrics: BiometricAuthenticator,
    private val shield: FraudShield,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val drafts = ConcurrentHashMap<String, Draft>()
    /** Dangerous drafts whose first yes has been answered with "are you sure?". */
    private val warned = ConcurrentHashMap.newKeySet<String>()
    private val ids = AtomicInteger()
    private val payLock = Mutex()
    private val _completed = MutableSharedFlow<Pair<String, PayResult.Success>>(extraBufferCapacity = 8)

    /** (draft id, result) for every completed payment, so a manual screen notices a voice confirmation. */
    val completed = _completed.asSharedFlow()

    suspend fun create(
        kind: DraftKind,
        nameBn: String,
        nameEn: String,
        phone: String,
        amount: Long,
        note: String? = null,
        operator: PhoneOperator? = null,
        requestId: String? = null,
        bill: Bill? = null,
        scheduleId: String? = null,
        order: Order? = null,
        bank: BankLink? = null,
        source: String? = null,
        agent: CashAgent? = null,
        loan: Loan? = null,
        savings: Savings? = null,
    ): DraftResult {
        check(kind, amount)?.let { return DraftResult.Rejected(it) }
        val plan = (loan?.id ?: savings?.id)?.ifEmpty { null }
        val risk = shield.assess(kind, phone, amount, requestId, bill, scheduleId, order?.id, source, plan) ?: return DraftResult.Rejected(Errors.NOT_CHECKED)
        risk.refusal?.let { return DraftResult.Rejected(it) }
        if (risk.level == RiskLevel.BLOCKED) return DraftResult.Rejected(AppError(Errors.RISK_BLOCKED, risk.bn, risk.en))
        if (risk.fee > 0 && amount + risk.fee > ledger.balance()) return DraftResult.Rejected(Errors.NO_ROOM_FOR_FEE)
        val draft = Draft(
            "D${ids.incrementAndGet()}", kind, nameBn, nameEn, phone, amount, note, operator, clock(), risk, requestId, bill, scheduleId,
            order = order, bank = bank, source = source, agent = agent, loan = loan, savings = savings,
        )
        drafts[draft.id] = draft
        return DraftResult.Ok(draft)
    }

    /**
     * Money to 2 to [MAX_GROUP] people at once, each [Recipient] with its own amount. Every send gets its own fraud check; one that
     * would be refused or blocked stops the whole group, naming the person. One yes and one identity check then pay them all.
     */
    suspend fun createGroup(people: List<Recipient>): DraftResult {
        if (people.size !in 2..MAX_GROUP) return DraftResult.Rejected(Errors.GROUP_SIZE)
        if (people.map { it.phone }.toSet().size != people.size) return DraftResult.Rejected(Errors.GROUP_TWICE)
        people.forEach { p ->
            check(DraftKind.SEND, p.amount)?.let { e -> return DraftResult.Rejected(e.copy(bn = "${p.nameBn}: ${e.bn}", en = "${p.nameEn}: ${e.en}")) }
        }
        val total = people.sumOf { it.amount }
        if (total > ledger.balance()) return DraftResult.Rejected(Errors.INSUFFICIENT_BALANCE)
        val parts = people.map { p ->
            val risk = shield.assess(DraftKind.SEND, p.phone, p.amount) ?: return DraftResult.Rejected(Errors.NOT_CHECKED)
            val error = risk.refusal ?: AppError(Errors.RISK_BLOCKED, risk.bn, risk.en).takeIf { risk.level == RiskLevel.BLOCKED }
            if (error != null) return DraftResult.Rejected(error.copy(bn = "${p.nameBn}: ${error.bn}", en = "${p.nameEn}: ${error.en}"))
            Draft("D${ids.incrementAndGet()}", DraftKind.SEND, p.nameBn, p.nameEn, p.phone, p.amount, p.note, createdAt = clock(), risk = risk)
        }
        val worst = parts.maxOf { it.risk.level }
        val warnings = parts.filter { it.risk.text(Lang.BN).isNotEmpty() }
        val risk = Risk(
            worst,
            bn = warnings.joinToString(" ") { "${it.nameBn}: ${it.risk.bn}" }, en = warnings.joinToString(" ") { "${it.nameEn}: ${it.risk.en}" },
            assessmentId = parts.joinToString(",") { it.risk.assessmentId.orEmpty() }, strong = total >= STRONG,
            heldDays = parts.maxOf { it.risk.heldDays },
        )
        val names = parts.joinToString(", ") { it.nameBn } to parts.joinToString(", ") { it.nameEn }
        val draft = Draft("D${ids.incrementAndGet()}", DraftKind.GROUP, names.first, names.second, "", total, createdAt = clock(), risk = risk, parts = parts)
        drafts[draft.id] = draft
        return DraftResult.Ok(draft)
    }

    fun get(id: String): Draft? = drafts[id]?.takeUnless { isExpired(it) }

    fun cancel(id: String): Boolean = remove(id) != null

    private fun remove(id: String): Draft? { warned.remove(id); return drafts.remove(id) }

    suspend fun confirm(id: String, userSaidYes: Boolean, lang: Lang = Lang.BN): PayResult = payLock.withLock {
        val draft = drafts[id] ?: return PayResult.Failed(Errors.DRAFT_NOT_FOUND)
        if (isExpired(draft)) return expire(id)
        if (!userSaidYes) return PayResult.Failed(Errors.CONFIRMATION_REQUIRED)
        check(draft.kind, draft.amount, all = draft.kind != DraftKind.GROUP, fee = draft.risk.fee)?.let { return PayResult.Failed(it) }
        if (draft.risk.level == RiskLevel.DANGER && warned.add(id)) return PayResult.Failed(Errors.RISK_SECOND_YES)

        val money = BanglaFormat.money(draft.amount, lang)
        val auth = biometrics.authenticate(
            title = lang.pick("পেমেন্ট ভেরিফাই করুন", "Verify payment"),
            subtitle = "${draft.payee(lang)} · $money",
            approves = draft.risk.assessmentId, strong = draft.risk.strong,
        )
        when (auth) {
            BiometricResult.Success -> Unit
            BiometricResult.Cancelled -> return PayResult.Failed(Errors.BIOMETRIC_CANCELLED)
            is BiometricResult.Failed -> return PayResult.Failed(auth.error)
        }
        // The prompt can stay open for a while, or the draft can be cancelled behind it: look again.
        if (drafts[id] == null) return PayResult.Failed(Errors.DRAFT_NOT_FOUND)
        if (isExpired(draft)) return expire(id)
        remove(id)
        // Anything unexpected after the money may have moved says so, never "try again", which could pay twice.
        val result = try { ledger.execute(draft) } catch (e: CancellationException) { throw e } catch (_: Exception) { PayResult.Failed(Errors.OUTCOME_UNKNOWN) }
        result.also { if (it is PayResult.Success) _completed.emit(id to it) }
    }

    private fun expire(id: String): PayResult {
        remove(id)
        return PayResult.Failed(Errors.DRAFT_EXPIRED)
    }

    private fun isExpired(d: Draft) = clock() - d.createdAt > TTL_MS

    /**
     * [all]: also one payment's limit. A group's total may be over it; each of its sends may not. Adding money, a loan and closing savings
     * fill the wallet, so the balance doesn't matter; the server checks the rest. Savings come back whole, and a loan can be paid off whole,
     * over the limit or not.
     * [fee]: cash out's charge, also taken from the balance.
     */
    private suspend fun check(kind: DraftKind, amount: Long, all: Boolean = true, fee: Long = 0): AppError? = when {
        amount <= 0 -> Errors.INVALID_AMOUNT
        kind == DraftKind.RECHARGE && amount !in RECHARGE_MIN..RECHARGE_MAX -> Errors.RECHARGE_LIMIT
        kind == DraftKind.DONATION && amount < DONATION_MIN -> Errors.DONATION_MIN
        all && amount > MAX_TXN && kind != DraftKind.SAVINGS_OUT && kind != DraftKind.LOAN_REPAY -> Errors.LIMIT_EXCEEDED
        kind.incoming -> null
        amount + fee > ledger.balance() -> if (fee > 0 && amount <= ledger.balance()) Errors.NO_ROOM_FOR_FEE else Errors.INSUFFICIENT_BALANCE
        else -> null
    }

    companion object {
        const val TTL_MS = 2 * 60_000L
        const val MAX_TXN = 25_000_00L
        const val RECHARGE_MIN = 20_00L
        const val RECHARGE_MAX = 1_000_00L
        const val MAX_GROUP = 7
        /** thresholds.yaml, store.donation_min_taka. */
        const val DONATION_MIN = 10_00L
        /** From here a face isn't enough (thresholds.yaml, strong_taka). The server says so for one payment; a group adds up. */
        const val STRONG = 5_000_00L
    }
}

/** One person of a group send. */
data class Recipient(val nameBn: String, val nameEn: String, val phone: String, val amount: Long, val note: String? = null)

object Errors {
    val NO_SERVER = AppError("NO_SERVER", "সার্ভারে কানেক্ট করা যাচ্ছে না। ইন্টারনেট দেখে আবার চেষ্টা করুন।", "Can't reach the server. Check your internet and try again.")
    val NOT_CHECKED = AppError("NOT_CHECKED", "সার্ভারে কানেক্ট করা যাচ্ছে না, তাই নম্বরটা নিরাপদ কি না দেখা যায়নি। টাকা কাটা হয়নি। ইন্টারনেট দেখে আবার চেষ্টা করুন।", "Can't reach the server, so the number couldn't be checked for fraud. No money was moved. Check your internet and try again.")
    /** The payment went out but no answer came back, three times. Saying "failed" could make someone pay twice. */
    val OUTCOME_UNKNOWN = AppError("OUTCOME_UNKNOWN", "সার্ভার থেকে উত্তর আসেনি, তাই টাকা গেছে কি না এখনই বলা যাচ্ছে না। আবার পাঠানোর আগে অ্যাক্টিভিটি দেখে নিন।", "The server didn't answer, so I can't tell yet whether the money was sent. Check Activity before you try again.")
    private val BLOCKED = AppError(RISK_BLOCKED, "নিরাপত্তার জন্য এই পেমেন্ট আটকে দেওয়া হয়েছে। টাকা কাটা হয়নি।", "This payment was stopped for safety. No money was moved.")
    private val REFUSED = AppError("REFUSED", "সার্ভার এটা করতে দেয়নি। আবার চেষ্টা করুন।", "The server didn't allow that. Please try again.")
    private val LOG_IN = AppError("LOG_IN", "নিরাপত্তার জন্য আবার ভেরিফাই করুন, তারপর চেষ্টা করুন।", "For your safety, verify that it's you again, then retry.")

    /** The server's reasons, see backend/vigil/wallet.py. */
    fun refused(reason: String): AppError = when (reason) {
        "expired" -> DRAFT_EXPIRED
        "no_assessment" -> DRAFT_NOT_FOUND
        "blocked" -> BLOCKED
        "risk" -> RISK_SECOND_YES
        "limit" -> LIMIT_EXCEEDED
        "recharge_limit" -> RECHARGE_LIMIT
        "self" -> SELF_TRANSFER
        "balance" -> INSUFFICIENT_BALANCE
        "not_approved" -> BIOMETRIC_CANCELLED
        "log_in" -> LOG_IN
        "not_omnipay" -> NOT_ON_OMNIPAY
        "no_request" -> AGENT_REQUEST_GONE
        "verify_first" -> NOT_VERIFIED
        "request_changed" -> AGENT_REQUEST_GONE
        "bill_paid" -> BILL_PAID
        "bill_changed" -> BILL_CHANGED
        "too_many_held" -> TOO_MANY_WAITING
        "too_many" -> TOO_MANY_ASKS
        "day_limit" -> DAY_LIMIT
        "month_limit" -> MONTH_LIMIT
        "not_due" -> NOT_DUE
        "schedule_changed" -> SCHEDULE_CHANGED
        "too_many_favourites" -> TOO_MANY_FAVOURITES
        "too_many_schedules" -> TOO_MANY_SCHEDULES
        "order_paid" -> ORDER_PAID
        "order_expired" -> ORDER_EXPIRED
        "order_changed", "no_order" -> ORDER_GONE
        "no_item" -> NO_ITEM
        "player_id" -> PLAYER_ID
        "phone" -> INVALID_NUMBER
        "one_only" -> ONE_ONLY
        "not_charity" -> NOT_CHARITY
        "donation_min" -> DONATION_MIN
        "bank_balance" -> BANK_BALANCE
        "bank_changed" -> BANK_CHANGED
        "not_agent" -> NOT_AGENT
        "cash_in_min" -> CASH_IN_MIN
        "remit_today" -> REMIT_TODAY
        "agent_closed" -> AGENT_CLOSED
        "loan_active" -> LOAN_ACTIVE
        "loan_limit" -> LOAN_LIMIT
        "loan_min" -> LOAN_MIN
        "loan_term" -> LOAN_TERM
        "loan_changed" -> LOAN_CHANGED
        "loan_amount" -> LOAN_AMOUNT
        "savings_changed" -> SAVINGS_CHANGED
        "savings_done" -> SAVINGS_DONE
        "savings_amount", "savings_term" -> SAVINGS_TERMS
        "fdr_min" -> FDR_MIN
        "savings_most" -> SAVINGS_MOST
        "try_again" -> TRY_AGAIN
        else -> REFUSED
    }

    const val RISK_BLOCKED = "RISK_BLOCKED"
    val RISK_SECOND_YES = AppError(
        "RISK_SECOND_YES",
        "এটা প্রতারণা হতে পারে। তারপরও টাকা দিতে চাইলে আবার \"হ্যাঁ\" বলুন বা কনফার্ম চাপুন। না চাইলে \"না\" বলুন।",
        "This may be a scam. If you still want to pay, say \"yes\" or tap Confirm again. To stop, say \"no\".",
    )
    val INVALID_AMOUNT = AppError("INVALID_AMOUNT", "টাকার পরিমাণ ঠিক নেই। আবার বলুন।", "That amount isn't valid. Please try again.")
    val LIMIT_EXCEEDED = AppError("LIMIT_EXCEEDED", "একবারে সর্বোচ্চ ৳২৫,০০০ পাঠানো যায়।", "You can send at most ৳25,000 at a time.")
    val RECHARGE_LIMIT = AppError("RECHARGE_LIMIT", "রিচার্জ ৳২০ থেকে ৳১,০০০ এর মধ্যে হতে হবে।", "A recharge must be between ৳20 and ৳1,000.")
    val INSUFFICIENT_BALANCE = AppError("INSUFFICIENT_BALANCE", "আপনার ব্যালান্সে যথেষ্ট টাকা নেই।", "You don't have enough balance.")
    val DRAFT_NOT_FOUND = AppError("DRAFT_NOT_FOUND", "এই লেনদেনটা আর নেই। আবার শুরু করুন।", "That transaction no longer exists. Please start again.")
    val DRAFT_EXPIRED = AppError("DRAFT_EXPIRED", "সময় শেষ হয়ে গেছে। নিরাপত্তার জন্য আবার শুরু করুন।", "That timed out. For your safety, please start again.")
    val CONFIRMATION_REQUIRED = AppError("CONFIRMATION_REQUIRED", "আগে \"হ্যাঁ\" বলুন অথবা কনফার্ম চাপুন।", "Please say \"yes\" or tap Confirm first.")
    val AGENT_REQUEST_GONE = AppError("AGENT_REQUEST_GONE", "অনুরোধটা আর নেই। হয়তো সময় পার হয়ে গেছে বা বাতিল হয়েছে।", "That request is gone. It may have expired or been cancelled.")
    val NOT_VERIFIED = AppError("NOT_VERIFIED", "ভেরিফাই হয়নি, তাই অনুমতি দেওয়া হয়নি।", "Not verified, so nothing was approved.")
    val BIOMETRIC_CANCELLED = AppError("BIOMETRIC_CANCELLED", "ভেরিফাই হয়নি, তাই টাকা কাটা হয়নি।", "Not verified, so no money was moved.")
    val INVALID_NUMBER = AppError("INVALID_NUMBER", "মোবাইল নম্বরটা ঠিক নেই। ১১ ডিজিটের নম্বর দিন।", "That mobile number isn't valid. Use an 11-digit number.")
    val INVALID_QR = AppError("INVALID_QR", "এটা OmniPay-র QR কোড নয়।", "That isn't an OmniPay QR code.")
    /** Only an OmniPay account can be asked for money. Sending to any number works: the money waits for it. */
    val NOT_ON_OMNIPAY = AppError(
        "NOT_ON_OMNIPAY",
        "এই নম্বরে OmniPay অ্যাকাউন্ট নেই, তাই টাকা চাওয়া যাবে না। চাইলে ওনাকে টাকা পাঠাতে পারেন: OmniPay খোলা পর্যন্ত সেটা অপেক্ষা করবে।",
        "This number has no OmniPay account, so you can't ask it for money. You can still send money to it: it waits until they join.",
    )
    val BILL_PAID = AppError("BILL_PAID", "এই বিল আগেই দেওয়া হয়েছে। টাকা কাটা হয়নি।", "This bill has already been paid. No money was moved.")
    val BILL_CHANGED = AppError("BILL_CHANGED", "বিলটা বদলে গেছে। আবার দেখে নিন।", "The bill has changed. Please look it up again.")
    val TOO_MANY_WAITING = AppError(
        "TOO_MANY_WAITING",
        "OmniPay নেই এমন নম্বরে পাঠানো অনেক টাকা এখনো অপেক্ষায় আছে। সেগুলো পৌঁছালে বা ফিরে এলে আবার পাঠান।",
        "Too much of your money is already waiting for people to join OmniPay. Try again once some of it has arrived or come back.",
    )
    val TOO_MANY_ASKS = AppError("TOO_MANY_ASKS", "আজ অনেকবার টাকা চেয়েছেন। কাল আবার চেষ্টা করুন।", "You've asked for money too many times today. Please try again tomorrow.")
    val GROUP_SIZE = AppError("GROUP_SIZE", "একসাথে ২ থেকে ৭ জনকে পাঠানো যায়।", "A group send goes to 2 to 7 people.")
    val GROUP_TWICE = AppError("GROUP_TWICE", "একই জনকে দুবার রাখা হয়েছে।", "Someone is in the group twice.")
    val DAY_LIMIT = AppError("DAY_LIMIT", "আজকের লিমিট শেষ, তাই এটা হবে না। কাল আবার চেষ্টা করুন। কত বাকি জানতে বলুন \"আমার লিমিট কত\"।", "That's over today's limit, so it can't go through. Try again tomorrow. To hear what's left, ask \"what are my limits\".")
    val MONTH_LIMIT = AppError("MONTH_LIMIT", "এই মাসের লিমিট শেষ, তাই এটা হবে না। কত বাকি জানতে বলুন \"আমার লিমিট কত\"।", "That's over this month's limit, so it can't go through. To hear what's left, ask \"what are my limits\".")
    val NOT_DUE = AppError("NOT_DUE", "এই পেমেন্টের দিন এখনো আসেনি, বা এটা আগেই দেওয়া হয়েছে।", "That payment isn't due yet, or it has already been paid.")
    val SCHEDULE_CHANGED = AppError("SCHEDULE_CHANGED", "নিয়মিত পেমেন্টটা বদলে গেছে। আবার দেখে নিন।", "That repeating payment has changed. Please look at it again.")
    val TOO_MANY_FAVOURITES = AppError("TOO_MANY_FAVOURITES", "সর্বোচ্চ ১০ জন প্রিয় রাখা যায়। আগে একজনকে সরান।", "You can have at most 10 favourites. Remove one first.")
    val TOO_MANY_SCHEDULES = AppError("TOO_MANY_SCHEDULES", "সর্বোচ্চ ১০টা নিয়মিত পেমেন্ট রাখা যায়। আগে একটা বন্ধ করুন।", "You can have at most 10 repeating payments. Stop one first.")
    val ORDER_PAID = AppError("ORDER_PAID", "এই অর্ডারের টাকা আগেই দেওয়া হয়েছে। টাকা কাটা হয়নি।", "This order has already been paid. No money was moved.")
    val ORDER_EXPIRED = AppError("ORDER_EXPIRED", "অর্ডারের সময় শেষ। আবার অর্ডার করুন।", "The order has timed out. Please order again.")
    val ORDER_GONE = AppError("ORDER_GONE", "অর্ডারটা পাওয়া যাচ্ছে না বা বদলে গেছে। আবার অর্ডার করুন।", "That order can't be found or has changed. Please order again.")
    val NO_ITEM = AppError("NO_ITEM", "এই জিনিসটা এখানে কেনা যায় না।", "That can't be bought here.")
    val PLAYER_ID = AppError("PLAYER_ID", "প্লেয়ার আইডি ৬ থেকে ১২ ডিজিটের সংখ্যা হতে হবে।", "The player ID must be 6 to 12 digits.")
    val ONE_ONLY = AppError("ONE_ONLY", "এটা একবারে একটাই কেনা যায়।", "Only one of these can be bought at a time.")
    val NOT_CHARITY = AppError("NOT_CHARITY", "এই নম্বরটা OmniPay-র কোনো দাতব্য সংস্থার নয়।", "That number isn't one of OmniPay's charities.")
    val DONATION_MIN = AppError("DONATION_MIN", "কমপক্ষে ৳১০ দান করা যায়।", "The smallest donation is ৳10.")
    val BANK_BALANCE = AppError("BANK_BALANCE", "ব্যাংক হিসাবে এত টাকা নেই। কম টাকা আনুন।", "Your bank account hasn't got that much. Try a smaller amount.")
    val BANK_CHANGED = AppError("BANK_CHANGED", "ব্যাংকের তথ্য বদলে গেছে। আবার শুরু করুন।", "The bank details have changed. Please start again.")
    val NOT_AGENT = AppError("NOT_AGENT", "এই নম্বরটা OmniPay-র কোনো এজেন্টের নয়। কাছের এজেন্ট খুঁজতে বলুন \"কাছের এজেন্ট\"।", "That number isn't an OmniPay agent. To find one, say \"nearest agent\".")
    val NO_ROOM_FOR_FEE = AppError("NO_ROOM_FOR_FEE", "চার্জসহ এত টাকা আপনার ব্যালান্সে নেই। একটু কম টাকা ক্যাশ আউট করুন।", "Your balance doesn't cover this and the charge. Cash out a little less.")
    val AGENT_CLOSED = AppError("AGENT_CLOSED", "এই এজেন্ট এখন বন্ধ। অন্য এজেন্ট খুঁজতে বলুন \"কাছের এজেন্ট\"।", "That agent is closed now. To find another, say \"nearest agent\".")
    /** The same, naming the shop and its hours. */
    fun agentClosed(a: com.jumergeconflict.omnipay.data.CashAgent) = AppError(
        "AGENT_CLOSED", "${a.nameBn} এখন বন্ধ। খোলা থাকে ${a.hours(Lang.BN)}। অন্য এজেন্ট খুঁজতে বলুন \"কাছের এজেন্ট\"।",
        "${a.nameEn} is closed now. It's open ${a.hours(Lang.EN)}. To find another, say \"nearest agent\".",
    )
    val CASH_IN_MIN = AppError("CASH_IN_MIN", "কমপক্ষে ৳৫০ ক্যাশ ইন করা যায়।", "The smallest cash in is ৳50.")
    val REMIT_TODAY = AppError("REMIT_TODAY", "আজকের নমুনা রেমিট্যান্স আগেই এসেছে। কাল আবার চেষ্টা করুন।", "Today's sample remittance has already arrived. Try again tomorrow.")
    val LOAN_ACTIVE = AppError("LOAN_ACTIVE", "একটা লোন এখনো চলছে। একবারে একটাই লোন নেওয়া যায়, আগে সেটা শোধ করুন।", "A loan is still running. You can have one at a time, so repay it first.")
    val LOAN_LIMIT = AppError("LOAN_LIMIT", "আপনার ক্রেডিট স্কোরে এত টাকা লোন হবে না। কত পাবেন জানতে বলুন \"আমার ক্রেডিট স্কোর\"।", "Your credit score doesn't allow a loan that large. To hear how much it does, ask \"what's my credit score\".")
    /** The same, saying how much may be borrowed. */
    fun loanLimit(limit: Long) = if (limit <= 0) AppError(
        "LOAN_LIMIT", "আপনার ক্রেডিট স্কোরে এখনো লোন হবে না। কীভাবে বাড়াবেন জানতে বলুন \"আমার ক্রেডিট স্কোর\"।", "Your credit score doesn't allow a loan yet. To hear how to raise it, ask \"what's my credit score\".",
    ) else AppError(
        "LOAN_LIMIT", "আপনার ক্রেডিট স্কোরে সর্বোচ্চ ${BanglaFormat.money(limit, Lang.BN)} লোন হবে।", "Your credit score allows a loan of up to ${BanglaFormat.money(limit, Lang.EN)}.",
    )
    val LOAN_MIN = AppError("LOAN_MIN", "কমপক্ষে ৳৫০০ লোন নেওয়া যায়।", "The smallest loan is ৳500.")
    val LOAN_TERM = AppError("LOAN_TERM", "লোন ১, ৩ বা ৬ মাসের জন্য নেওয়া যায়।", "A loan can be for 1, 3 or 6 months.")
    val LOAN_CHANGED = AppError("LOAN_CHANGED", "লোনের তথ্য বদলে গেছে বা সময় পার হয়ে গেছে। আবার শুরু করুন।", "The loan has changed or the offer timed out. Please start again.")
    val LOAN_AMOUNT = AppError("LOAN_AMOUNT", "লোনে যত বাকি তার চেয়ে বেশি দেওয়া যায় না।", "That's more than is owed on the loan.")
    val SAVINGS_CHANGED = AppError("SAVINGS_CHANGED", "সঞ্চয়ের তথ্য বদলে গেছে বা সময় পার হয়ে গেছে। আবার শুরু করুন।", "The savings plan has changed or timed out. Please start again.")
    val SAVINGS_DONE = AppError("SAVINGS_DONE", "এই ডিপিএস-এর সব কিস্তি জমা হয়ে গেছে।", "Every instalment of this DPS is already in.")
    val SAVINGS_TERMS = AppError("SAVINGS_TERMS", "ডিপিএস মাসে ৳৫০০, ৳১,০০০, ৳২,০০০ বা ৳৫,০০০, আর ৬, ১২ বা ২৪ মাসের জন্য হয়। এফডিআর ৩, ৬ বা ১২ মাসের।", "A DPS is ৳500, ৳1,000, ৳2,000 or ৳5,000 a month, for 6, 12 or 24 months. An FDR is for 3, 6 or 12 months.")
    val FDR_MIN = AppError("FDR_MIN", "এফডিআর কমপক্ষে ৳৫,০০০ দিয়ে খুলতে হয়।", "An FDR needs at least ৳5,000.")
    val SAVINGS_MOST = AppError("SAVINGS_MOST", "একসাথে সর্বোচ্চ ৫টা সঞ্চয় চালু রাখা যায়।", "You can have at most 5 savings plans at once.")
    val TRY_AGAIN = AppError("TRY_AGAIN", "কিছু একটা মেলেনি, টাকা কাটা হয়নি। আবার চেষ্টা করুন।", "Something didn't match, and no money was moved. Please try again.")
    val SELF_TRANSFER = AppError("SELF_TRANSFER", "নিজের নম্বরে টাকা পাঠানো যায় না।", "You can't send money to your own number.")
}
