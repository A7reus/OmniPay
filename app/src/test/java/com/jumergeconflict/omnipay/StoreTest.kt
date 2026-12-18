package com.jumergeconflict.omnipay

import android.app.Application
import com.jumergeconflict.omnipay.agent.AssistantCard
import com.jumergeconflict.omnipay.agent.KeywordFallback
import com.jumergeconflict.omnipay.agent.StoreTools
import com.jumergeconflict.omnipay.agent.ToolResult
import com.jumergeconflict.omnipay.agent.TurnContext
import com.jumergeconflict.omnipay.data.Order
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.util.QrPayload
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The store, donations and web-shop orders. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class StoreTest {
    private val identity = FakeIdentity()
    private val wallet = FakeWallet(identity)
    private val shield = FakeShield()
    private val c = testContainer(FakeBiometrics(), identity = identity, sensor = FakeSensor(SensorState.READY), wallet = wallet, phoneBook = FakePhoneBook(allowed = false), shield = shield)

    @Before fun setUp() { runBlocking { c.account.get() } }

    private fun run(name: String, args: String = "{}", turn: TurnContext = TurnContext(false)): ToolResult =
        runBlocking { c.tools.execute(name, Json.parseToJsonElement(args).jsonObject, turn) }
    private fun ok(name: String, args: String = "{}", turn: TurnContext = TurnContext(false)) = run(name, args, turn).also { assertTrue("$name: ${it.error}", it.ok) }
    private fun error(name: String, args: String = "{}") = run(name, args).error?.code
    private fun ToolResult.draft() = data.getValue("transaction_draft_id").jsonPrimitive.content
    private fun balance() = runBlocking { c.account.balance() }

    @Test fun `a ticket is ordered, read back, and paid to the seller with its code`() = runBlocking {
        val before = balance()
        val r = ok("buy_item", """{"item":"bus_ctg","quantity":2}""")
        val draft = c.drafts.get(r.draft())!!
        assertEquals(DraftKind.PURCHASE, draft.kind)
        assertEquals(1360_00L, draft.amount)
        assertEquals("01591000501", draft.phone)
        assertEquals("the fraud check is held to the order", "o1", shield.lastOrder)
        assertTrue(draft.readBack(Lang.EN), "Shonar Tori Paribahan" in draft.readBack(Lang.EN))
        assertEquals("nothing moves before the yes", before, balance())

        val paid = ok("confirm_transaction", """{"transaction_draft_id":"${r.draft()}"}""", TurnContext(true))
        assertEquals(before - 1360_00, balance())
        val txn = (paid.card as AssistantCard.Success).txn
        assertEquals(TxnType.PURCHASE, txn.type)
        assertEquals("CODE1", txn.note)
        assertTrue(paid.say!!, StoreTools.spell("CODE1", Lang.BN) in paid.say!!)

        val list = ok("list_purchases")
        assertEquals(1, (list.card as AssistantCard.Purchases).items.size)
    }

    @Test fun `an item can be named, and what it needs is asked for`() {
        assertEquals("NO_SUCH_ITEM", error("buy_item", """{"item":"helicopter"}"""))
        assertEquals("PLAYER_ID_NEEDED", error("buy_item", """{"item":"Star Clash: 100 gems"}"""))
        assertEquals("ONE_ONLY", error("buy_item", """{"item":"game_100","quantity":2,"player_id":"12345678"}"""))
        assertEquals("FOUR_AT_MOST", error("buy_item", """{"item":"bus_ctg","quantity":5}"""))
        val r = ok("buy_item", """{"item":"১০০ জেম","player_id":"১২৩৪৫৬৭৮"}""")
        assertEquals(120_00L, c.drafts.get(r.draft())!!.amount)
    }

    @Test fun `the store lists its categories, then a category`() {
        val all = ok("list_store")
        assertEquals(2, (all.card as AssistantCard.Store).items.size)
        val bus = ok("list_store", """{"category":"bus"}""")
        assertEquals(listOf("bus_ctg"), (bus.card as AssistantCard.Store).items.map { it.id })
    }

    @Test fun `a donation lists the charities until it knows who and how much`() = runBlocking {
        val list = ok("donate")
        assertEquals(1, (list.card as AssistantCard.Charities).items.size)
        assertEquals(Errors.DONATION_MIN.code, error("donate", """{"charity":"ashar_alo","amount":5}"""))
        val before = balance()
        val r = ok("donate", """{"charity":"Ashar Alo","amount":100}""")
        assertEquals(DraftKind.DONATION, c.drafts.get(r.draft())!!.kind)
        val paid = ok("confirm_transaction", """{"transaction_draft_id":"${r.draft()}"}""", TurnContext(true))
        assertEquals(before - 100_00, balance())
        assertEquals(TxnType.DONATION, (paid.card as AssistantCard.Success).txn.type)
    }

    @Test fun `a web shop's code pays exactly its order, once`() = runBlocking {
        val order = Order("w1", "shop_jute", "shop", "পাটের ব্যাগ", "Jute bag", 1, "হাটবাজার", "Haatbazar", "01891000505", 320_00, "পাটের ব্যাগ", "Jute bag", paid = false, expired = false, web = true)
        wallet.orders += order
        // The amount in the code is ignored: the order's own is paid.
        val qr = QrPayload("01891000505", "Haatbazar", 1_00, "order:w1").encode()
        val r = ok("prepare_qr_payment", """{"qr_data":"$qr"}""")
        val draft = c.drafts.get(r.draft())!!
        assertEquals(DraftKind.PURCHASE, draft.kind)
        assertEquals(320_00L, draft.amount)
        ok("confirm_transaction", """{"transaction_draft_id":"${r.draft()}"}""", TurnContext(true))
        assertEquals(Errors.ORDER_PAID.code, error("prepare_qr_payment", """{"qr_data":"$qr"}"""))
        assertEquals(Errors.ORDER_GONE.code, error("prepare_qr_payment", """{"qr_data":"${QrPayload("01891000505", "Haatbazar", null, "order:nope").encode()}"}"""))
    }

    @Test fun `a code keeps its order, and only an order ref is one`() {
        val q = QrPayload("01891000505", "Haatbazar", 320_00, "order:3f2a-9c")
        assertEquals(q, QrPayload.parse(q.encode()))
        assertEquals("3f2a-9c", QrPayload.parse(q.encode())!!.orderId)
        assertNull(QrPayload("01891000505", "Haatbazar", ref = "invoice:7").orderId)
        assertNull(QrPayload.parse("omnipay://pay?to=01891000505&name=x")!!.ref)
    }

    @Test fun `the server's reasons for orders are said plainly`() {
        assertEquals(Errors.ORDER_EXPIRED, Errors.refused("order_expired"))
        assertEquals(Errors.ORDER_GONE, Errors.refused("order_changed"))
        assertEquals(Errors.NOT_CHARITY, Errors.refused("not_charity"))
        assertEquals(Errors.PLAYER_ID, Errors.refused("player_id"))
    }

    @Test fun `offline, the words still find the store and donations, not a bill`() {
        assertEquals("donate", KeywordFallback.match("আশার আলোতে দান করতে চাই")?.tool)
        assertEquals("list_purchases", KeywordFallback.match("আমার কেনাকাটা দেখাও")?.tool)
        assertEquals("store", KeywordFallback.match("buy a train ticket")?.args?.get("screen")?.jsonPrimitive?.content)
        assertTrue(KeywordFallback.match("বিল প্রদান করো")?.tool != "donate")
    }
}
