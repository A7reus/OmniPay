package com.jumergeconflict.omnipay.agent

import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.Schedule
import com.jumergeconflict.omnipay.data.Statement
import com.jumergeconflict.omnipay.data.repo.AccountRepo
import com.jumergeconflict.omnipay.data.repo.ContactRepo
import com.jumergeconflict.omnipay.data.repo.EverydayRepo
import com.jumergeconflict.omnipay.navigation.UiController
import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.DraftManager
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.security.Recipient
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.PhoneNumber
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.YearMonth

/**
 * Group sends, favourites, repeating payments, limits, statements and offers. Part of [ToolExecutor], which owns the wording rules:
 * anything about money is said in code's own words, and anything that moves money becomes a draft that is read back.
 */
class EverydayTools internal constructor(
    private val t: ToolExecutor,
    private val everyday: EverydayRepo,
    private val account: AccountRepo,
    private val contacts: ContactRepo,
    private val drafts: DraftManager,
    private val pending: PendingActions,
    private val ui: UiController,
) {
    private val lang get() = t.lang
    private fun money(amount: Long) = t.money(amount)

    internal val handlers: Map<String, Handler> = t.handlers(
        "prepare_group_send" to { a, turn -> group(a, turn) },
        "scheduled_payments" to { a, turn -> schedules(a, turn) },
        "set_favourite" to { a, _ ->
            val on = a.bool("favourite") ?: true
            t.withPerson(a.str("recipient").orEmpty()) { p -> favourite(p, on) }
        },
        "get_limits" to { _, _ -> limits() },
        "make_statement" to { a, _ -> statement(a.str("month")) },
        "list_offers" to { _, _ -> offers() },
    )

    // ---- Group send ----

    private suspend fun group(a: Args, turn: TurnContext): ToolResult {
        val names = a.strings("recipients").ifEmpty { a.str("recipients")?.split(",", " আর ", " and ")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty() }
        if (names.size !in 2..DraftManager.MAX_GROUP) return t.fail(Errors.GROUP_SIZE)
        val amounts = a.strings("amounts").map { Args(buildJsonObject { put("v", it) }).money("v") ?: return t.fail(Errors.INVALID_AMOUNT) }
        val each = a.money("amount")
        if (amounts.isNotEmpty() && amounts.size != names.size) return t.fail(Errors.INVALID_AMOUNT)
        if (amounts.isEmpty() && each == null) return t.fail(Errors.INVALID_AMOUNT)
        val mine = account.get().phone
        val people = names.mapIndexed { i, name ->
            val p = person(name) ?: return t.fail(AppError("CONTACT_NOT_FOUND", "\"$name\" নামে কাউকে পাইনি। নামটা আবার বলুন, অথবা নম্বর বলুন।", "I couldn't find \"$name\". Say the name again, or give a number."))
            if (p.size > 1) return t.fail(AppError("AMBIGUOUS_RECIPIENT", "\"$name\" বলতে কে? " + p.joinToString(" নাকি ") { it.nameBn } + "?", "Which \"$name\"? " + p.joinToString(" or ") { it.nameEn } + "?"))
                .copy(card = AssistantCard.Contacts(p), final = true)
            val c = p.single()
            if (c.phone == mine) return t.fail(Errors.SELF_TRANSFER)
            Recipient(c.nameBn, c.nameEn, c.phone, amounts.getOrNull(i) ?: each!!, a.str("note")?.take(80))
        }
        return t.drafted(drafts.createGroup(people), turn)
    }

    /** Every contact the name could mean, a number as itself, or null when there is nobody. */
    private suspend fun person(name: String): List<Contact>? =
        contacts.find(name).ifEmpty { null } ?: PhoneNumber.normalize(name)?.let { listOf(Contact(it, it, it, it)) }

    // ---- Favourites ----

    suspend fun favourite(p: Contact, on: Boolean): ToolResult {
        val error = everyday.favourite(p, on)
        val name = p.name(lang)
        return t.done(error?.text(lang) ?: if (on) lang.pick("${BanglaFormat.digits(name, lang)}-কে প্রিয় তালিকায় রেখেছি। টাকা পাঠানোর সময় ওনাকে সবার আগে দেখবেন।", "$name is now a favourite, shown first when you send money.")
        else lang.pick("${BanglaFormat.digits(name, lang)}-কে প্রিয় তালিকা থেকে সরিয়েছি।", "$name is no longer a favourite."), final = true)
            .let { if (error != null) it.copy(error = error) else it }
    }

    // ---- Repeating payments ----

    private suspend fun schedules(a: Args, turn: TurnContext): ToolResult {
        account.refresh(0)
        return when (a.str("action") ?: "list") {
            "list" -> listSchedules()
            "create" -> createSchedule(a)
            "stop", "skip", "pay" -> {
                val s = pick(a) ?: return t.fail(NO_SCHEDULE)
                when (a.str("action")) {
                    "stop" -> t.done(everyday.stop(s.id)?.text(lang) ?: lang.pick("${s.name(lang)}-কে নিয়মিত পেমেন্ট বন্ধ করেছি।", "Stopped the repeating payment to ${s.name(lang)}."), final = true)
                    "skip" -> t.done(everyday.skip(s.id)?.text(lang) ?: lang.pick("এবারেরটা বাদ দিয়েছি। পরেরটা ${date(s)}।", "Skipped this one. The next is ${date(s)}."), final = true)
                    else -> payDue(s, turn)
                }
            }
            else -> t.fail(ToolExecutor.INVALID_ARGUMENT)
        }
    }

    /** The one meant by id or by the person's name, or the only one. Due ones first. */
    private suspend fun pick(a: Args): Schedule? {
        val all = everyday.schedules().sortedByDescending { it.due }
        a.str("schedule_id")?.let { id -> return all.firstOrNull { it.id == id } }
        val who = a.str("recipient") ?: return all.singleOrNull() ?: all.firstOrNull { it.due }
        val phones = person(who).orEmpty().map { it.phone }.toSet()
        return all.firstOrNull { it.phone in phones || it.nameBn.contains(who, true) || it.nameEn.contains(who, true) }
    }

    private fun date(s: Schedule) = BanglaFormat.date(s.nextDue, lang)

    fun describe(s: Schedule): String = lang.pick(
        "${BanglaFormat.ke(s.nameBn)} ${money(s.amount)}, ${s.every(lang)}" + if (s.due) "। আজ দেওয়ার দিন।" else "। পরেরটা ${date(s)}।",
        "${money(s.amount)} to ${s.nameEn}, ${s.every(lang)}" + if (s.due) ". It's due today." else ". The next is ${date(s)}.",
    )

    private fun listSchedules(): ToolResult {
        val all = everyday.schedules()
        if (all.isEmpty()) return t.done(lang.pick("কোনো নিয়মিত পেমেন্ট নেই। বানাতে বলুন, যেমন, \"প্রতি মাসের ১ তারিখে আম্মুকে ২০০০ টাকা\"।", "You have no repeating payments. To set one up, say for example, \"send Ammu 2000 taka on the 1st of every month\"."))
        val due = all.firstOrNull { it.due }
        due?.let { pending.current.value = PendingAction.PaySchedule(it.id) }
        val say = all.joinToString(" ") { describe(it) } + if (due != null) lang.pick(" ${BanglaFormat.ke(due.nameBn)} এখন দেবেন? \"হ্যাঁ\" বা \"না\" বলুন।", " Pay ${due.nameEn} now? Say \"yes\" or \"no\".") else ""
        return t.ok(AssistantCard.Schedules(all), say, final = due != null) {
            put("schedules", JsonArray(all.map { s -> buildJsonObject { put("schedule_id", s.id); put("name", s.name(lang)); with(t) { amount("amount", s.amount) }; put("next_due", s.nextDue.toString()); put("due", s.due) } }))
        }
    }

    private suspend fun createSchedule(a: Args): ToolResult {
        val amount = a.money("amount") ?: return t.fail(Errors.INVALID_AMOUNT)
        if (amount > DraftManager.MAX_TXN) return t.fail(Errors.LIMIT_EXCEEDED)
        val monthly = (a.str("every") ?: "month") != "week"
        val day = a.num("day")?.toInt() ?: (if (monthly) LocalDate.now(BanglaFormat.DHAKA).dayOfMonth.coerceAtMost(28) else LocalDate.now(BanglaFormat.DHAKA).dayOfWeek.value - 1)
        if (monthly && day !in 1..28 || !monthly && day !in 0..6) return t.fail(BAD_DAY)
        return t.withPerson(a.str("recipient").orEmpty()) { p ->
            val action = PendingAction.CreateSchedule(p.phone, p.nameBn, p.nameEn, amount, a.str("note")?.take(80), monthly, day)
            pending.current.value = action
            val question = scheduleQuestion(action)
            t.ok(AssistantCard.Ask(action, lang.pick("নিয়মিত পেমেন্ট", "Repeating payment"), question, lang.pick("রাখুন", "Set up")), question, final = true) { put("status", "waiting_for_user_yes") }
        }
    }

    fun scheduleQuestion(a: PendingAction.CreateSchedule): String {
        val s = Schedule("", a.phone, a.nameBn, a.nameEn, a.amount, a.note, a.monthly, a.day, LocalDate.now(BanglaFormat.DHAKA), false)
        return lang.pick(
            "${s.every(lang)} ${BanglaFormat.ke(a.nameBn)} ${money(a.amount)}। টাকা নিজে থেকে যাবে না: দিনটা এলে জিজ্ঞেস করব, আপনি হ্যাঁ বললে আর ভেরিফাই করলে যাবে। রাখব?",
            "${money(a.amount)} to ${a.nameEn}, ${s.every(lang)}. It won't pay by itself: when it's due I'll ask, and it goes when you say yes and verify. Set it up?",
        )
    }

    suspend fun answerSchedule(a: PendingAction.CreateSchedule, yes: Boolean): ToolResult {
        pending.clear(a)
        if (!yes) return t.done(lang.pick("ঠিক আছে, রাখিনি।", "Okay, I didn't set it up."))
        val error = everyday.schedule(Contact(a.phone, a.nameBn, a.nameEn, a.phone), a.amount, a.note, a.monthly, a.day)
        if (error != null) return t.fail(error).copy(final = true)
        val s = everyday.schedules().lastOrNull { it.phone == a.phone && it.amount == a.amount }
        return t.done(lang.pick("রেখেছি। ", "Done. ") + (s?.let { describe(it) } ?: "") +
            if (s?.due == true) lang.pick(" এখন দিতে চাইলে বলুন \"নিয়মিত পেমেন্ট দাও\"।", " To pay it now, say \"pay my repeating payment\".") else "", final = true)
    }

    /** The yes or no to "Pay it now?". */
    suspend fun answerDue(id: String, yes: Boolean): ToolResult {
        pending.clear(PendingAction.PaySchedule(id))
        if (!yes) return t.done(lang.pick("ঠিক আছে, এখন দিইনি। পরে দিতে বা এবারেরটা বাদ দিতে বলবেন।", "Okay, not now. You can pay it or skip this one later."))
        val s = everyday.schedules().firstOrNull { it.id == id } ?: return t.fail(NO_SCHEDULE).copy(final = true)
        return payDue(s, TurnContext(userSaidYes = false))
    }

    suspend fun payDue(s: Schedule, turn: TurnContext = TurnContext(userSaidYes = false)): ToolResult {
        pending.clear(PendingAction.PaySchedule(s.id))
        if (!s.due) return t.fail(Errors.NOT_DUE)
        return t.drafted(drafts.create(DraftKind.SEND, s.nameBn, s.nameEn, s.phone, s.amount, s.note, scheduleId = s.id), turn)
    }

    // ---- Limits, statements and offers ----

    private suspend fun limits(): ToolResult {
        account.refresh(0)
        val all = everyday.limits()
        if (all.isEmpty()) return t.fail(Errors.NO_SERVER)
        val say = all.joinToString(" ") { l ->
            lang.pick(
                "${l.nameBn}: আজ আর ${money(l.dayLeft)}, এই মাসে আর ${money(l.monthLeft)}।",
                "${l.nameEn}: ${money(l.dayLeft)} left today, ${money(l.monthLeft)} this month.",
            )
        } + lang.pick(" একবারে সর্বোচ্চ ${money(all.first().perPayment)}।", " At most ${money(all.first().perPayment)} at a time.")
        return t.ok(AssistantCard.Limits(all), say) {
            put("limits", JsonArray(all.map { l -> buildJsonObject { put("kind", l.kind); with(t) { amount("left_today", l.dayLeft); amount("left_this_month", l.monthLeft) } } }))
        }
    }

    /** [month]: "2026-11", "this" or "last". Says the totals, and offers the PDF to save or share. */
    suspend fun statement(month: String?): ToolResult {
        val now = YearMonth.now(BanglaFormat.DHAKA)
        val m = when (month?.lowercase()) {
            null, "", "last" -> now.minusMonths(1)
            "this", "current" -> now
            else -> runCatching { YearMonth.parse(BanglaFormat.toLatin(month).take(7)) }.getOrNull() ?: return t.fail(ToolExecutor.INVALID_ARGUMENT)
        }
        if (m.isAfter(now)) return t.fail(ToolExecutor.INVALID_ARGUMENT)
        val s = everyday.statement(m.toString()) ?: return t.fail(Errors.NO_SERVER)
        ui.send(UiEvent.ShareStatement(s))
        return t.done(summary(s) + lang.pick(" PDF বানিয়ে শেয়ার করার জায়গা খুলছি।", " Opening a PDF of it to save or share."), final = true)
    }

    fun summary(s: Statement): String = lang.pick(
        "${s.monthBn}: শুরুতে ${money(s.opening)}, এসেছে ${money(s.moneyIn)}, গেছে ${money(s.moneyOut)}, শেষে ${money(s.closing)}। লেনদেন ${BanglaFormat.toBangla("${s.txns.size}")}টা।",
        "${s.monthEn}: started with ${money(s.opening)}, ${money(s.moneyIn)} in, ${money(s.moneyOut)} out, ended with ${money(s.closing)}. ${s.txns.size} transactions.",
    )

    private suspend fun offers(): ToolResult {
        account.refresh(0)
        val all = everyday.offers()
        if (all.isEmpty()) return t.done(lang.pick("এখন কোনো অফার নেই।", "There are no offers right now."))
        val say = all.joinToString(" ") { o -> o.text(lang) + if (o.used) lang.pick(" (এবার পেয়ে গেছেন)", " (already had this time)") else "" }
        return t.ok(AssistantCard.Offers(all), say) {
            put("offers", JsonArray(all.map { o -> buildJsonObject { put("text", o.text(lang)); put("already_used", o.used) } }))
        }
    }

    private companion object {
        val NO_SCHEDULE = AppError("NO_SCHEDULE", "এমন কোনো নিয়মিত পেমেন্ট নেই।", "There's no repeating payment like that.")
        val BAD_DAY = AppError("BAD_DAY", "মাসের ১ থেকে ২৮ তারিখের মধ্যে একটা দিন বলুন।", "Choose a day from the 1st to the 28th of the month.")
    }
}
