package com.jumergeconflict.omnipay.security

import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.util.PhoneOperator
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class DraftKind { SEND, RECHARGE, QR_PAYMENT }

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
    /** What the fraud check said. Null when no fraud backend is configured. */
    val risk: Risk? = null,
) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)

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
        }
        // The warning comes first, so it is heard before the question.
        val warning = risk?.text(lang).orEmpty().let { if (it.isEmpty()) "" else "$it " }
        return warning + what + lang.pick(
            " \"হ্যাঁ\" বলুন, তারপর ফিঙ্গারপ্রিন্ট বা ফেস ভেরিফাই করুন।",
            " Say \"yes\", then verify with your fingerprint or face.",
        )
    }
}

/** The account side of a payment. [execute] must be atomic and return null when the balance is too low. */
interface Ledger {
    suspend fun balance(): Long
    suspend fun execute(draft: Draft): Txn?
}

sealed interface DraftResult {
    data class Ok(val draft: Draft) : DraftResult
    data class Rejected(val error: AppError) : DraftResult
}

sealed interface PayResult {
    data class Success(val txn: Txn, val newBalance: Long) : PayResult
    data class Failed(val error: AppError) : PayResult
}

/**
 * The only way money moves in OmniPay, for both the voice and the manual flow.
 * A payment needs: a live draft, an explicit user yes, and a passed biometric check. In that order.
 * The fraud check runs when the draft is made: a blocked payment never becomes a draft, and a dangerous one needs a second yes.
 */
class DraftManager(
    private val ledger: Ledger,
    private val biometrics: BiometricAuthenticator,
    private val shield: FraudShield = FraudShield.Off,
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
    ): DraftResult {
        check(kind, amount)?.let { return DraftResult.Rejected(it) }
        val risk = shield.assess(kind, phone, amount)
        if (risk?.level == RiskLevel.BLOCKED) return DraftResult.Rejected(AppError(Errors.RISK_BLOCKED, risk.bn, risk.en))
        val draft = Draft("D${ids.incrementAndGet()}", kind, nameBn, nameEn, phone, amount, note, operator, clock(), risk)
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
        check(draft.kind, draft.amount)?.let { return PayResult.Failed(it) }
        if (draft.risk?.level == RiskLevel.DANGER && warned.add(id)) return PayResult.Failed(Errors.RISK_SECOND_YES)

        val money = BanglaFormat.money(draft.amount, lang)
        val auth = biometrics.authenticate(
            title = lang.pick("পেমেন্ট ভেরিফাই করুন", "Verify payment"),
            subtitle = "${if (draft.name(lang) == draft.phone) BanglaFormat.digits(draft.phone, lang) else draft.name(lang)} · $money",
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
        val txn = ledger.execute(draft) ?: return PayResult.Failed(Errors.INSUFFICIENT_BALANCE)
        shield.paid(draft, txn)
        PayResult.Success(txn, ledger.balance()).also { _completed.emit(id to it) }
    }

    private fun expire(id: String): PayResult {
        remove(id)
        return PayResult.Failed(Errors.DRAFT_EXPIRED)
    }

    private fun isExpired(d: Draft) = clock() - d.createdAt > TTL_MS

    private suspend fun check(kind: DraftKind, amount: Long): AppError? = when {
        amount <= 0 -> Errors.INVALID_AMOUNT
        kind == DraftKind.RECHARGE && amount !in RECHARGE_MIN..RECHARGE_MAX -> Errors.RECHARGE_LIMIT
        amount > MAX_TXN -> Errors.LIMIT_EXCEEDED
        amount > ledger.balance() -> Errors.INSUFFICIENT_BALANCE
        else -> null
    }

    companion object {
        const val TTL_MS = 2 * 60_000L
        const val MAX_TXN = 25_000_00L
        const val RECHARGE_MIN = 20_00L
        const val RECHARGE_MAX = 1_000_00L
    }
}

object Errors {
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
    val BIOMETRIC_CANCELLED = AppError("BIOMETRIC_CANCELLED", "ভেরিফাই হয়নি, তাই টাকা কাটা হয়নি।", "Not verified, so no money was moved.")
    val BIOMETRIC_LOCKOUT = AppError("BIOMETRIC_LOCKOUT", "অনেকবার ভুল হয়েছে। একটু পরে আবার চেষ্টা করুন।", "Too many attempts. Please try again later.")
    val BIOMETRIC_NOT_SET = AppError(
        "BIOMETRIC_NOT_SET",
        "ফোনে ফিঙ্গারপ্রিন্ট, ফেস বা স্ক্রিন লক সেট করা নেই। আগে ফোনের সেটিংস থেকে চালু করুন।",
        "No fingerprint, face or screen lock is set up. Turn one on in your phone's settings first.",
    )
    val INVALID_NUMBER = AppError("INVALID_NUMBER", "মোবাইল নম্বরটা ঠিক নেই। ১১ ডিজিটের নম্বর দিন।", "That mobile number isn't valid. Use an 11-digit number.")
    val INVALID_QR = AppError("INVALID_QR", "এটা OmniPay-র QR কোড নয়।", "That isn't an OmniPay QR code.")
    val SELF_TRANSFER = AppError("SELF_TRANSFER", "নিজের নম্বরে টাকা পাঠানো যায় না।", "You can't send money to your own number.")
}
