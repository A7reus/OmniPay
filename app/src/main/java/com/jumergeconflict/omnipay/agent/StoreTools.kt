package com.jumergeconflict.omnipay.agent

import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.Catalogue
import com.jumergeconflict.omnipay.data.Charity
import com.jumergeconflict.omnipay.data.Order
import com.jumergeconflict.omnipay.data.StoreItem
import com.jumergeconflict.omnipay.data.repo.AccountRepo
import com.jumergeconflict.omnipay.data.repo.StoreRepo
import com.jumergeconflict.omnipay.data.repo.error
import com.jumergeconflict.omnipay.net.OrderAnswer
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.DraftManager
import com.jumergeconflict.omnipay.security.DraftResult
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The sample store (tickets, game top-ups, vouchers, packs), donations and web-shop orders. Part of [ToolExecutor]:
 * buying and giving become drafts, read back in code's own words and confirmed like any payment.
 */
class StoreTools internal constructor(
    private val t: ToolExecutor,
    private val store: StoreRepo,
    private val account: AccountRepo,
    private val drafts: DraftManager,
) {
    private val lang get() = t.lang
    private fun money(amount: Long) = t.money(amount)

    internal val handlers: Map<String, Handler> = t.handlers(
        "list_store" to { a, _ -> list(a.str("category")) },
        "buy_item" to { a, turn -> buy(a, turn) },
        "list_purchases" to { _, _ -> purchases() },
        "donate" to { a, turn -> donate(a, turn) },
    )

    // ---- The store ----

    private suspend fun list(category: String?): ToolResult {
        val shop = store.catalogue() ?: return t.fail(Errors.NO_SERVER)
        val cat = category?.let { k -> shop.categories.firstOrNull { it.key == k } }
        if (cat == null) {
            val say = lang.pick("কেনা যায়: ", "You can buy: ") + shop.categories.joinToString(", ") { it.name(lang) } +
                lang.pick("। কোনটা দেখবেন?", ". Which would you like?")
            return t.ok(AssistantCard.Store(shop.items), say) {
                put("categories", JsonArray(shop.categories.map { c -> buildJsonObject { put("category", c.key); put("name", c.name(lang)) } }))
            }
        }
        val items = shop.items.filter { it.category == cat.key }
        val say = "${cat.name(lang)}: " + items.joinToString(" ") { i -> "${i.name(lang)}, ${i.about(lang)}, ${money(i.amount)}${if (i.seats) lang.pick(" প্রতি সিট", " a seat") else ""}।" }
        return t.ok(AssistantCard.Store(items), say) { put("items", JsonArray(items.map { describe(it) })) }
    }

    private fun describe(i: StoreItem) = buildJsonObject {
        put("item_id", i.id); put("name", i.name(lang)); put("details", i.about(lang)); put("seller", i.seller(lang))
        with(t) { amount("price", i.amount) }
        put("up_to_4", i.seats); put("needs", i.needs)
    }

    /** An item by id, or by its name in either language. */
    private fun find(shop: Catalogue, what: String): StoreItem? {
        val q = BanglaFormat.toLatin(what).trim().lowercase()
        shop.items.firstOrNull { it.id == q }?.let { return it }
        val words = q.split(" ").filter { it.length > 1 }
        return shop.items.filter { i ->
            listOf(i.nameBn, i.nameEn).map { BanglaFormat.toLatin(it).lowercase() }.any { n -> n.contains(q) || words.isNotEmpty() && words.all { n.contains(it) } }
        }.singleOrNull()
    }

    private suspend fun buy(a: Args, turn: TurnContext): ToolResult {
        val shop = store.catalogue() ?: return t.fail(Errors.NO_SERVER)
        val item = find(shop, a.str("item").orEmpty()) ?: return t.fail(NO_SUCH_ITEM)
        val quantity = a.num("quantity")?.toInt() ?: 1
        if (quantity !in 1..4 || quantity > 1 && !item.seats) return t.fail(if (item.seats) FOUR_AT_MOST else Errors.ONE_ONLY)
        val input = a.str("player_id") ?: a.str("phone")
        if (item.needs != "none" && input.isNullOrBlank()) return t.fail(
            if (item.needs == "player_id") AppError("PLAYER_ID_NEEDED", "আপনার প্লেয়ার আইডি কত?", "What's your player ID?")
            else AppError("PHONE_NEEDED", "কোন নম্বরে প্যাকটা নেবেন?", "Which number is the pack for?"),
        )
        val order = when (val o = store.order(item.id, quantity, input?.let { BanglaFormat.toLatin(it).filter(Char::isDigit) })) {
            is OrderAnswer.Ok -> o.order
            else -> return t.fail(o.error() ?: Errors.NO_SERVER)
        }
        return t.drafted(purchase(drafts, order), turn)
    }

    /** A web shop's order from a QR code or a link: paying it is a purchase of exactly that order. */
    suspend fun payOrder(id: String, turn: TurnContext): ToolResult {
        val found = store.find(id)
        found.error()?.let { return t.fail(it) }
        return t.drafted(purchase(drafts, (found as OrderAnswer.Ok).order), turn)
    }

    private suspend fun purchases(): ToolResult {
        account.refresh(0)
        val all = store.purchases()
        if (all.isEmpty()) return t.done(lang.pick("এখনো কিছু কেনেননি। কিনতে বলুন, যেমন, \"চট্টগ্রামের বাসের টিকিট কাটো\"।", "You haven't bought anything yet. To buy, say for example, \"buy a bus ticket to Chattogram\"."))
        val say = all.take(3).joinToString(" ") { o -> o.detail(lang) + "। " + o.codeName(lang) + " " + spell(o.code.orEmpty(), lang) + "।" }
        return t.ok(AssistantCard.Purchases(all), say) {
            put("purchases", JsonArray(all.map { o -> buildJsonObject { put("what", o.detail(lang)); put("seller", o.seller(lang)); put("code", o.code.orEmpty()); with(t) { amount("paid", o.amount) } } }))
        }
    }

    // ---- Donations ----

    private suspend fun donate(a: Args, turn: TurnContext): ToolResult {
        val shop = store.catalogue() ?: return t.fail(Errors.NO_SERVER)
        val charity = a.str("charity")?.let { charity(shop.charities, it) }
        val amount = a.money("amount")
        if (charity == null || amount == null) {
            val say = (if (charity == null) shop.charities.joinToString(" ") { "${it.name(lang)}: ${it.about(lang)}।" } + lang.pick(" কাকে দান করবেন, কত টাকা?", " Which one would you like to give to, and how much?")
                else lang.pick("${charity.name(lang)}-কে কত টাকা দান করবেন?", "How much would you like to give to ${charity.name(lang)}?")) +
                lang.pick(" কমপক্ষে ${money(shop.donationMin)}।", " At least ${money(shop.donationMin)}.")
            return t.ok(AssistantCard.Charities(charity?.let(::listOf) ?: shop.charities), say) {
                put("charities", JsonArray(shop.charities.map { c -> buildJsonObject { put("charity", c.key); put("name", c.name(lang)); put("work", c.about(lang)) } }))
            }
        }
        return t.drafted(drafts.create(DraftKind.DONATION, charity.nameBn, charity.nameEn, charity.phone, amount), turn)
    }

    private fun charity(all: List<Charity>, what: String): Charity? {
        val q = what.trim().lowercase()
        return all.firstOrNull { it.key == q } ?: all.filter { c -> listOf(c.nameBn, c.nameEn).any { it.lowercase().contains(q) || q.contains(it.lowercase().substringBefore(" ")) } }.singleOrNull()
    }

    companion object {
        val NO_SUCH_ITEM = AppError("NO_SUCH_ITEM", "এমন কিছু স্টোরে নেই। কী কী আছে শুনতে বলুন \"স্টোরে কী আছে\"।", "The store doesn't have that. To hear what it has, ask \"what's in the store\".")
        val FOUR_AT_MOST = AppError("FOUR_AT_MOST", "একবারে ১ থেকে ৪টা সিট নেওয়া যায়।", "You can buy 1 to 4 seats at a time.")

        /** Pays the seller of [order]. The fraud check and the server both hold it to that order. */
        suspend fun purchase(drafts: DraftManager, order: Order): DraftResult =
            drafts.create(DraftKind.PURCHASE, order.sellerBn, order.sellerEn, order.phone, order.amount, order = order)

        /** A code read out one character at a time, so it can be written down. */
        fun spell(code: String, lang: Lang) = code.filter { it.isLetterOrDigit() }.toList().joinToString(" ") { BanglaFormat.digits("$it", lang) }
    }
}
