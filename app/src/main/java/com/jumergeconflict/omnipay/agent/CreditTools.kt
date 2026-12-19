package com.jumergeconflict.omnipay.agent

import com.jumergeconflict.omnipay.data.Credit
import com.jumergeconflict.omnipay.data.Savings
import com.jumergeconflict.omnipay.data.percent
import com.jumergeconflict.omnipay.data.repo.AccountRepo
import com.jumergeconflict.omnipay.data.repo.BankingRepo
import com.jumergeconflict.omnipay.data.repo.CreditRepo
import com.jumergeconflict.omnipay.data.repo.error
import com.jumergeconflict.omnipay.net.PlanAnswer
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.DraftManager
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The sample credit score, loans and savings by voice. Part of [ToolExecutor]. Taking a loan, repaying it, every savings deposit and
 * closing a plan is a draft, read back in code's own words (what it costs, what comes back) and confirmed like any payment.
 * Nothing is ever paid by itself: each DPS instalment is asked for.
 */
class CreditTools internal constructor(
    private val t: ToolExecutor,
    private val credit: CreditRepo,
    private val banking: BankingRepo,
    private val account: AccountRepo,
    private val drafts: DraftManager,
) {
    private val lang get() = t.lang
    private fun money(amount: Long) = t.money(amount)
    private fun n(number: Int) = BanglaFormat.digits("$number", lang)

    internal val handlers: Map<String, Handler> = t.handlers(
        "credit_score" to { _, _ -> score() },
        "take_loan" to { a, turn -> takeLoan(a, turn) },
        "repay_loan" to { a, turn -> repay(a, turn) },
        "my_savings" to { _, _ -> mySavings() },
        "open_savings" to { a, turn -> openSavings(a, turn) },
        "savings_deposit" to { a, turn -> deposit(a.str("plan"), turn) },
        "close_savings" to { a, turn -> close(a.str("plan"), turn) },
    )

    private suspend fun bank() = banking.bank() ?: run { account.refresh(0); banking.bank() }

    /** What a score allows, in one sentence. */
    private fun allows(c: Credit): String = when {
        c.loanActive -> lang.pick("একটা লোন চলছে, তাই এখন নতুন লোন হবে না।", "A loan is running, so there's no new loan for now.")
        c.loanLimit <= 0 -> lang.pick("এখনো লোন হবে না।", "It doesn't allow a loan yet.")
        else -> lang.pick("এখন সর্বোচ্চ ${money(c.loanLimit)} লোন নিতে পারবেন।", "You can borrow up to ${money(c.loanLimit)} now.")
    } + (if (c.nextScore != null && c.nextLimit != null) lang.pick(
        " স্কোর ${n(c.nextScore)} হলে ${money(c.nextLimit)} পর্যন্ত।", " At ${c.nextScore} it would be up to ${money(c.nextLimit)}.",
    ) else "")

    private suspend fun score(): ToolResult {
        val c = credit.score() ?: return t.fail(Errors.NO_SERVER)
        account.refresh(0)
        val loan = credit.loan()
        val say = lang.pick(
            "আপনার ক্রেডিট স্কোর ${n(c.score)}, ${c.max.let(::n)}-এর মধ্যে। ${c.band(lang)}। ",
            "Your credit score is ${c.score} out of ${c.max}: ${c.band(lang)}. ",
        ) + allows(c) + (loan?.let { l -> " " + loanNow(l) } ?: "") +
            (if (c.tips.isEmpty()) "" else lang.pick(" বাড়াতে: ", " To raise it: ") + c.tips.joinToString(" ") { lang.pick(it.first, it.second) })
        return t.ok(say = say) {
            put("score", c.score); put("max", c.max); put("band", c.bandEn)
            with(t) { amount("loan_limit", c.loanLimit) }
            put("factors", JsonArray(c.factors.map { f -> buildJsonObject { put("name", f.name(lang)); put("said", f.said(lang)); put("points", f.points); put("max", f.max) } }))
        }
    }

    private fun loanNow(l: com.jumergeconflict.omnipay.data.Loan): String {
        val due = l.dueAt?.let { BanglaFormat.dayMonth(it, lang) }.orEmpty()
        return lang.pick(
            "লোন চলছে: ${if (l.overdue) "কিস্তি বাকি পড়েছে! " else ""}পরের কিস্তি ${money(l.due)}, $due-এর মধ্যে। আজ পুরো শোধ করতে লাগবে ${money(l.payoff)}।",
            "Your loan: ${if (l.overdue) "an instalment is overdue! " else ""}the next instalment is ${money(l.due)}, by $due. ${money(l.payoff)} would settle it today.",
        )
    }

    private suspend fun takeLoan(a: Args, turn: TurnContext): ToolResult {
        val c = credit.score() ?: return t.fail(Errors.NO_SERVER)
        if (c.loanActive) return t.fail(Errors.LOAN_ACTIVE)
        if (c.loanLimit <= 0) return t.fail(Errors.loanLimit(0))
        val amount = a.money("amount")
        val months = a.int("months")
        if (amount == null || months == null) {
            val terms = c.loanMonths.joinToString(", ") { n(it) }
            val say = lang.pick(
                "আপনার ক্রেডিট স্কোর ${n(c.score)}। সর্বোচ্চ ${money(c.loanLimit)} লোন পাবেন, $terms মাসের জন্য, বছরে ${percent(c.loanRatePermille, lang)} সুদ। আগে শোধ করলে সুদ কম। ",
                "Your credit score is ${c.score}. You can borrow up to ${money(c.loanLimit)}, for $terms months, at ${percent(c.loanRatePermille, lang)} a year. Paying early costs less. ",
            ) + when {
                amount == null && months == null -> lang.pick("কত টাকা, কত মাসের জন্য নেবেন?", "How much, and for how many months?")
                amount == null -> lang.pick("কত টাকা নেবেন?", "How much would you like to borrow?")
                else -> lang.pick("কত মাসে শোধ করবেন: $terms?", "Over how many months: $terms?")
            }
            return t.ok(say = say) { with(t) { amount("loan_limit", c.loanLimit) }; put("months", JsonArray(c.loanMonths.map { kotlinx.serialization.json.JsonPrimitive(it) })) }
        }
        if (months !in c.loanMonths) return t.fail(Errors.LOAN_TERM)
        val b = bank() ?: return t.fail(Errors.NO_SERVER)
        val offer = credit.offer(amount, months)
        offer.error()?.let { return t.fail(it) }
        return t.drafted(drafts.create(DraftKind.LOAN, b.nameBn, b.nameEn, b.phone, amount, loan = (offer as PlanAnswer.Ok).plan), turn)
    }

    private suspend fun repay(a: Args, turn: TurnContext): ToolResult {
        account.refresh(0)
        val loan = credit.loan() ?: return t.done(lang.pick("কোনো লোন চলছে না।", "You have no loan running."))
        val b = bank() ?: return t.fail(Errors.NO_SERVER)
        val amount = a.money("amount") ?: when (a.str("how")) {
            "full" -> loan.payoff
            "instalment" -> loan.due
            else -> return t.ok(say = loanNow(loan) + lang.pick(" কিস্তি দেবেন, না পুরোটা?", " Pay the instalment, or all of it?")) {
                with(t) { amount("instalment", loan.due); amount("payoff", loan.payoff) }
            }
        }
        if (amount > loan.payoff) return t.fail(Errors.LOAN_AMOUNT)
        return t.drafted(drafts.create(DraftKind.LOAN_REPAY, b.nameBn, b.nameEn, b.phone, amount, loan = loan), turn)
    }

    /** One plan, in a sentence. */
    private fun describe(p: Savings): String {
        val ends = p.maturesAt?.let { BanglaFormat.dayMonth(it, lang) }.orEmpty()
        return if (p.dps) lang.pick(
            "${p.title(lang)}: মাসে ${money(p.amount)}, ${n(p.months)}-টার মধ্যে ${n(p.paidCount)}টা কিস্তি জমা, মোট ${money(p.paid)}। এখন পর্যন্ত মুনাফা ${money(p.profit)}।" +
                (p.nextDueAt?.let { " পরের কিস্তি ${BanglaFormat.dayMonth(it, lang)}।" } ?: ""),
            "${p.title(lang)}: ${money(p.amount)} a month, ${p.paidCount} of ${p.months} instalments in, ${money(p.paid)} in all. Profit so far ${money(p.profit)}." +
                (p.nextDueAt?.let { " The next instalment is due ${BanglaFormat.dayMonth(it, lang)}." } ?: ""),
        ) else lang.pick(
            "${p.title(lang)}: ${money(p.paid)}, ${n(p.months)} মাসের জন্য, শেষ হবে $ends। এখন পর্যন্ত মুনাফা ${money(p.profit)}।",
            "${p.title(lang)}: ${money(p.paid)} for ${p.months} months, ending $ends. Profit so far ${money(p.profit)}.",
        )
    }

    private suspend fun mySavings(): ToolResult {
        account.refresh(0)
        val plans = credit.plans()
        if (plans.isEmpty()) return t.done(lang.pick("কোনো সঞ্চয় চালু নেই। খুলতে বলুন \"ডিপিএস খুলব\" বা \"এফডিআর খুলব\"।", "You have no savings plan. To open one, say \"open a DPS\" or \"open an FDR\"."))
        return t.ok(say = plans.joinToString(" ") { describe(it) }) {
            put("plans", JsonArray(plans.map { p -> buildJsonObject { put("plan", p.code); put("type", p.type); with(t) { amount("paid", p.paid); amount("profit", p.profit) } } }))
        }
    }

    private suspend fun openSavings(a: Args, turn: TurnContext): ToolResult {
        val type = a.str("type")?.lowercase()?.takeIf { it == "dps" || it == "fdr" }
        val amount = a.money("amount")
        val months = a.int("months")
        if (type == null || amount == null || months == null) {
            val c = credit.score() ?: return t.fail(Errors.NO_SERVER)
            val s = c.savings
            val dps = lang.pick(
                "ডিপিএস: প্রতি মাসে ${s.dpsMonthly.joinToString(", ") { money(it) }}, " + s.dps.joinToString(", ") { (m, r) -> "${n(m)} মাসে বছরে ${percent(r, lang)}" } + "।",
                "A DPS: ${s.dpsMonthly.joinToString(", ") { money(it) }} a month, " + s.dps.joinToString(", ") { (m, r) -> "${m} months at ${percent(r, lang)} a year" } + ".",
            )
            val fdr = lang.pick(
                "এফডিআর: কমপক্ষে ${money(s.fdrMin)} একবারে, " + s.fdr.joinToString(", ") { (m, r) -> "${n(m)} মাসে বছরে ${percent(r, lang)}" } + "।",
                "An FDR: at least ${money(s.fdrMin)} at once, " + s.fdr.joinToString(", ") { (m, r) -> "${m} months at ${percent(r, lang)} a year" } + ".",
            )
            val say = when (type) {
                "dps" -> dps + lang.pick(" মাসে কত, কত মাস?", " How much a month, and for how many months?")
                "fdr" -> fdr + lang.pick(" কত টাকা, কত মাসের জন্য?", " How much, and for how many months?")
                else -> "$dps $fdr" + lang.pick(" কোনটা খুলবেন?", " Which would you like?")
            }
            return t.ok(say = say) { put("type", type ?: "") }
        }
        val b = bank() ?: return t.fail(Errors.NO_SERVER)
        val plan = credit.open(type, amount, months)
        plan.error()?.let { return t.fail(it) }
        return t.drafted(drafts.create(DraftKind.SAVINGS, b.nameBn, b.nameEn, b.phone, amount, savings = (plan as PlanAnswer.Ok).plan), turn)
    }

    /** By its code, DPS or FDR when there is only one, or its monthly amount. Null and the choices when it isn't clear. */
    private fun find(what: String?, among: List<Savings>): Savings? {
        if (among.size == 1 && what == null) return among.single()
        val q = BanglaFormat.toLatin(what ?: return null).trim().lowercase()
        among.firstOrNull { it.code.lowercase() == q.replace(" ", "") }?.let { return it }
        val type = when { "dps" in q || "ডিপিএস" in q -> "dps"; "fdr" in q || "এফডিআর" in q -> "fdr"; else -> null }
        val amount = BanglaFormat.parseAmount(q.filter { it.isDigit() || it == '.' })
        return among.filter { (type == null || it.type == type) && (amount == null || it.amount == amount) }.singleOrNull()
    }

    private fun which(among: List<Savings>): ToolResult =
        t.ok(say = lang.pick("কোনটা? ", "Which one? ") + among.joinToString(" ") { describe(it) }) {
            put("plans", JsonArray(among.map { p -> buildJsonObject { put("plan", p.code); put("type", p.type); with(t) { amount("amount", p.amount) } } }))
        }

    private suspend fun deposit(what: String?, turn: TurnContext): ToolResult {
        account.refresh(0)
        val open = credit.plans().filter { it.dps && !it.full }
        if (open.isEmpty()) return t.done(lang.pick("কিস্তি বাকি আছে এমন কোনো ডিপিএস নেই।", "You have no DPS with an instalment left to pay."))
        val p = find(what, open) ?: return which(open)
        val b = bank() ?: return t.fail(Errors.NO_SERVER)
        return t.drafted(drafts.create(DraftKind.SAVINGS, b.nameBn, b.nameEn, b.phone, p.amount, savings = p), turn)
    }

    private suspend fun close(what: String?, turn: TurnContext): ToolResult {
        account.refresh(0)
        val plans = credit.plans()
        if (plans.isEmpty()) return t.done(lang.pick("কোনো সঞ্চয় চালু নেই।", "You have no savings plan."))
        val p = find(what, plans) ?: return which(plans)
        val b = bank() ?: return t.fail(Errors.NO_SERVER)
        return t.drafted(drafts.create(DraftKind.SAVINGS_OUT, b.nameBn, b.nameEn, b.phone, p.payoutNow, savings = p), turn)
    }

    companion object {
        /** Said after the money moved: what happens next. [loanNow] is the loan after it, if one still runs. */
        fun done(kind: DraftKind, amount: Long, plan: Savings?, loanNow: com.jumergeconflict.omnipay.data.Loan?, lang: Lang): String {
            val money = BanglaFormat.money(amount, lang)
            return when (kind) {
                DraftKind.LOAN -> lang.pick("$money লোন আপনার OmniPay-তে এসেছে।", "$money borrowed, and it's in your OmniPay.") + (loanNow?.dueAt?.let { due ->
                    lang.pick(" প্রথম কিস্তি ${BanglaFormat.money(loanNow.due, lang)}, ${BanglaFormat.dayMonth(due, lang)}-এর মধ্যে।",
                        " The first instalment of ${BanglaFormat.money(loanNow.due, lang)} is due by ${BanglaFormat.dayMonth(due, lang)}.")
                } ?: "")
                DraftKind.LOAN_REPAY -> lang.pick("লোনে $money দেওয়া হয়েছে।", "Paid $money towards your loan.") + if (loanNow == null)
                    lang.pick(" লোন পুরো শোধ হয়েছে, এতে ক্রেডিট স্কোর বাড়বে।", " The loan is repaid in full, which raises your credit score.")
                else lang.pick(" আজ পুরো শোধ করতে লাগবে ${BanglaFormat.money(loanNow.payoff, lang)}।", " ${BanglaFormat.money(loanNow.payoff, lang)} would settle it today.")
                DraftKind.SAVINGS -> when {
                    plan == null -> lang.pick("সঞ্চয়ে $money জমা হয়েছে।", "$money saved.")
                    plan.status == "new" -> lang.pick("${plan.name(lang)} খোলা হয়েছে, $money জমা হয়েছে।", "Your ${plan.name(lang)} is open, with $money in it.")
                    else -> lang.pick("${plan.title(lang)}-এ $money জমা হয়েছে।", "$money paid into ${plan.title(lang)}.")
                }
                else -> lang.pick("${plan?.title(lang) ?: "সঞ্চয়"} বন্ধ হয়েছে, $money আপনার OmniPay-তে এসেছে।", "${plan?.title(lang) ?: "Your savings"} is closed, and $money came to your OmniPay.")
            }
        }
    }
}
