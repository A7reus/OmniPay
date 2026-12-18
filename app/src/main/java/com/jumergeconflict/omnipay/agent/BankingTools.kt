package com.jumergeconflict.omnipay.agent

import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.CashAgent
import com.jumergeconflict.omnipay.data.repo.AccountRepo
import com.jumergeconflict.omnipay.data.repo.BankingRepo
import com.jumergeconflict.omnipay.data.repo.error
import com.jumergeconflict.omnipay.navigation.UiController
import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.net.Answer
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.DraftManager
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.ui.components.LOCATION_REASON
import com.jumergeconflict.omnipay.ui.screens.banking.describe
import com.jumergeconflict.omnipay.ui.screens.banking.rate
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.util.PhoneNumber
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Money in and out by voice: adding money from the owner's sample bank, sending to it, cash out and cash in at sample agents, and a
 * sample remittance. Part of [ToolExecutor]. Adding money, sending to the bank and cash out are drafts, read back in code's own words
 * (with cash out's charge and total) and confirmed like any payment. Cash in and remittance only bring money in.
 */
class BankingTools internal constructor(
    private val t: ToolExecutor,
    private val banking: BankingRepo,
    private val account: AccountRepo,
    private val drafts: DraftManager,
    private val ui: UiController,
) {
    private val lang get() = t.lang
    private fun money(amount: Long) = t.money(amount)

    internal val handlers: Map<String, Handler> = t.handlers(
        "add_money" to { a, turn -> addMoney(a, turn) },
        "transfer_to_bank" to { a, turn -> toBank(a, turn) },
        "find_agents" to { _, _ -> agents() },
        "cash_out" to { a, turn -> cashOut(a, turn) },
        "cash_in" to { a, _ -> cashIn(a) },
        "sample_remittance" to { a, _ -> remittance(a.str("partner")) },
        "allow_location" to { _, _ ->
            if (banking.locationAllowed()) t.done(lang.pick("অবস্থান আগে থেকেই চালু আছে।", "Location is already allowed."))
            else {
                ui.send(UiEvent.AskLocation) // as with contacts: where to tap is said once this has been
                t.done(lang.pick(LOCATION_REASON.first, LOCATION_REASON.second), final = true)
            }
        },
    )

    private suspend fun bank() = banking.bank() ?: run { account.refresh(0); banking.bank() }

    private suspend fun addMoney(a: Args, turn: TurnContext): ToolResult {
        val b = bank() ?: return t.fail(Errors.NO_SERVER)
        val source = a.str("source")?.lowercase()?.takeIf { it == "account" || it == "card" }
        val amount = a.money("amount")
        if (source == null || amount == null) {
            val say = lang.pick(
                "${b.nameBn}: ${b.source(false, lang)}, ${b.source(true, lang)}। ব্যাংকে আছে ${money(b.balance)}। ",
                "${b.nameEn}: your ${b.source(false, lang)} and ${b.source(true, lang)}. The bank has ${money(b.balance)}. ",
            ) + when {
                source == null && amount == null -> lang.pick("হিসাব না কার্ড থেকে, কত টাকা আনবেন?", "From the account or the card, and how much?")
                source == null -> lang.pick("হিসাব থেকে, না কার্ড থেকে?", "From the account, or the card?")
                else -> lang.pick("কত টাকা আনবেন?", "How much would you like to add?")
            }
            return t.ok(say = say) { put("bank", b.nameEn); put("account", b.account); put("card", b.card); with(t) { amount("bank_balance", b.balance) } }
        }
        return t.drafted(drafts.create(DraftKind.ADD_MONEY, b.nameBn, b.nameEn, b.phone, amount, bank = b, source = source), turn)
    }

    private suspend fun toBank(a: Args, turn: TurnContext): ToolResult {
        val b = bank() ?: return t.fail(Errors.NO_SERVER)
        val amount = a.money("amount") ?: return t.done(lang.pick("${b.nameBn}, ${b.source(false, lang)}-এ কত টাকা পাঠাবেন?", "How much would you like to send to your ${b.nameEn} ${b.source(false, lang)}?"))
        return t.drafted(drafts.create(DraftKind.BANK, b.nameBn, b.nameEn, b.phone, amount, bank = b), turn)
    }

    private suspend fun agents(): ToolResult {
        val all = banking.agents() ?: return t.fail(Errors.NO_SERVER)
        val near = all.take(3)
        val say = (if (all.first().second == null) lang.pick(
            "অবস্থান জানা নেই, তাই দূরত্ব বলতে পারছি না। কাছেরগুলো আগে শুনতে বলুন \"লোকেশন চালু করো\"। ",
            "I don't know where you are, so I can't say how far. To hear the nearest first, say \"allow location\". ",
        ) else "") + near.joinToString(" ") { (ag, m) -> "${ag.name(lang)}, ${describe(ag, m, lang)}।" }
        return t.ok(AssistantCard.CashAgents(near), say) {
            put("agents", JsonArray(near.map { (ag, m) ->
                buildJsonObject { put("agent", ag.key); put("name", ag.name(lang)); put("area", ag.area(lang)); put("open_now", ag.openNow); m?.let { put("metres", it.toInt()) } }
            }))
        }
    }

    /** By name, number or area, or the nearest one that is open. */
    private suspend fun agent(what: String?): Pair<CashAgent?, List<Pair<CashAgent, Double?>>> {
        val all = banking.agents() ?: return null to emptyList()
        if (what == null || what.lowercase() in setOf("nearest", "কাছের", "closest")) {
            val located = all.firstOrNull()?.second != null
            return (if (located) all.firstOrNull { it.first.openNow }?.first else null) to all
        }
        PhoneNumber.normalize(what)?.let { n -> return all.firstOrNull { it.first.phone == n }?.first to all }
        val q = BanglaFormat.toLatin(what).trim().lowercase()
        val found = all.map { it.first }.filter { ag ->
            ag.key == q || listOf(ag.nameBn, ag.nameEn, ag.areaBn, ag.areaEn).map { BanglaFormat.toLatin(it).lowercase() }.any { it.contains(q) || q.contains(it) }
        }
        return found.singleOrNull() to all
    }

    private fun whichAgent(all: List<Pair<CashAgent, Double?>>): ToolResult {
        val near = all.take(3)
        val say = lang.pick("কোন এজেন্ট? ", "Which agent? ") + near.joinToString(" ") { (ag, m) -> "${ag.name(lang)}, ${describe(ag, m, lang)}।" }
        return t.ok(AssistantCard.CashAgents(near), say) { put("agents", JsonArray(near.map { (ag, _) -> buildJsonObject { put("agent", ag.key); put("name", ag.name(lang)) } })) }
    }

    private suspend fun cashOut(a: Args, turn: TurnContext): ToolResult {
        val (agent, all) = agent(a.str("agent"))
        if (all.isEmpty()) return t.fail(Errors.NO_SERVER)
        agent ?: return whichAgent(all)
        if (!agent.openNow) return t.fail(closed(agent))
        val amount = a.money("amount") ?: return t.done(lang.pick("${agent.nameBn} থেকে কত টাকা ক্যাশ আউট করবেন?", "How much would you like to cash out at ${agent.nameEn}?"))
        return t.drafted(drafts.create(DraftKind.CASH_OUT, agent.nameBn, agent.nameEn, agent.phone, amount, agent = agent), turn)
    }

    private suspend fun cashIn(a: Args): ToolResult {
        val (agent, all) = agent(a.str("agent"))
        if (all.isEmpty()) return t.fail(Errors.NO_SERVER)
        agent ?: return whichAgent(all)
        if (!agent.openNow) return t.fail(closed(agent))
        val amount = a.money("amount") ?: return t.done(lang.pick("কত টাকা ক্যাশ ইন করবেন?", "How much would you like to cash in?"))
        val answer = banking.cashIn(agent.phone, amount)
        answer.error()?.let { return t.fail(it) }
        val ok = answer as Answer.Ok
        val txn = ok.paid ?: return t.fail(Errors.NO_SERVER)
        val say = lang.pick("${agent.nameBn} থেকে ${money(amount)} ক্যাশ ইন হয়েছে। এখন ব্যালান্স ${money(ok.now.account.balance)}।",
            "${money(amount)} cashed in at ${agent.nameEn}. Your balance is now ${money(ok.now.account.balance)}.")
        return t.ok(AssistantCard.Success(txn, ok.now.account.balance), say, final = true) { put("status", "success"); with(t) { amount("new_balance", ok.now.account.balance) } }
    }

    private suspend fun remittance(partner: String?): ToolResult {
        val known = banking.catalogue() ?: return t.fail(Errors.NO_SERVER)
        val p = partner?.lowercase()?.let { k -> known.partners.firstOrNull { it.key == k || it.nameEn.lowercase().contains(k) || it.cityEn.lowercase() == k } } ?: known.partners.random()
        val answer = banking.remittance(p.key)
        answer.error()?.let { return t.fail(it) }
        val ok = answer as Answer.Ok
        val txn = ok.paid ?: return t.fail(Errors.NO_SERVER)
        val percent = BanglaFormat.digits("%.1f%%".format(java.util.Locale.ROOT, known.incentivePermille / 10.0), lang)
        val say = lang.pick(
            "${txn.nameBn} ${p.cityBn} থেকে ${money(txn.amount)} পাঠিয়েছেন, ${rate(p, lang)} হারে। সাথে $percent সরকারি প্রণোদনা ${money(p.incentive)}। এখন ব্যালান্স ${money(ok.now.account.balance)}।",
            "${txn.nameEn} sent ${money(txn.amount)} from ${p.cityEn}, at ${rate(p, lang)}. A $percent government incentive of ${money(p.incentive)} came with it. Your balance is now ${money(ok.now.account.balance)}.",
        )
        return t.ok(AssistantCard.Success(txn, ok.now.account.balance), say, final = true) { put("status", "success"); with(t) { amount("new_balance", ok.now.account.balance) } }
    }

    private fun closed(a: CashAgent) = AppError(
        "AGENT_CLOSED", "${a.nameBn} এখন বন্ধ। খোলা থাকে ${a.hours(Lang.BN)}। অন্য এজেন্ট খুঁজতে বলুন \"কাছের এজেন্ট\"।",
        "${a.nameEn} is closed now. It's open ${a.hours(Lang.EN)}. To find another, say \"nearest agent\".",
    )
}
