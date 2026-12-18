package com.jumergeconflict.omnipay

import android.app.Application
import com.jumergeconflict.omnipay.agent.AssistantCard
import com.jumergeconflict.omnipay.agent.KeywordFallback
import com.jumergeconflict.omnipay.agent.ToolDeclarations
import com.jumergeconflict.omnipay.agent.ToolResult
import com.jumergeconflict.omnipay.agent.TurnContext
import com.jumergeconflict.omnipay.data.CashAgent
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.net.ServerWallet
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.security.VigilClient
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.util.Spot
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Add money, transfer to bank, cash out and in at agents, and remittance. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class BankingTest {
    private val identity = FakeIdentity()
    private val wallet = FakeWallet(identity)
    private val shield = FakeShield()
    private val place = FakeWhereabouts()
    private val c = testContainer(
        FakeBiometrics(), identity = identity, sensor = FakeSensor(SensorState.READY), wallet = wallet, phoneBook = FakePhoneBook(allowed = false), shield = shield, whereabouts = place,
    )

    @Before fun setUp() { CashAgent.hourNow = { 12 }; runBlocking { c.account.get() } }
    @After fun tearDown() { CashAgent.hourNow = { 12 } }

    private fun run(name: String, args: String = "{}", turn: TurnContext = TurnContext(false)): ToolResult =
        runBlocking { c.tools.execute(name, Json.parseToJsonElement(args).jsonObject, turn) }
    private fun ok(name: String, args: String = "{}", turn: TurnContext = TurnContext(false)) = run(name, args, turn).also { assertTrue("$name: ${it.error}", it.ok) }
    private fun error(name: String, args: String = "{}") = run(name, args).error?.code
    private fun ToolResult.draft() = data.getValue("transaction_draft_id").jsonPrimitive.content
    private fun confirm(draft: String) = ok("confirm_transaction", """{"transaction_draft_id":"$draft"}""", TurnContext(true))
    private fun balance() = runBlocking { c.account.balance() }

    @Test fun `money is added from the bank card after a read-back and a yes`() {
        val asked = ok("add_money", """{"amount":5000}""")
        assertNull("without the source it asks, and makes no draft", asked.data["transaction_draft_id"])
        assertTrue(asked.say!!, "কার্ড থেকে" in asked.say!!)

        val before = balance()
        val r = ok("add_money", """{"source":"card","amount":20000}""")
        val draft = c.drafts.get(r.draft())!!
        assertEquals(DraftKind.ADD_MONEY, draft.kind)
        assertEquals("card", shield.lastSource)
        assertTrue(draft.readBack(Lang.EN), "debit card ••9012" in draft.readBack(Lang.EN))
        assertEquals("nothing moves before the yes", before, balance())

        // More than the wallet holds: it comes from the bank, so the wallet's balance doesn't matter.
        val paid = confirm(r.draft())
        assertEquals(before + 20_000_00, balance())
        assertEquals(1_00_000_00L - 20_000_00, wallet.bank.balance)
        assertEquals(TxnType.ADD_MONEY, (paid.card as AssistantCard.Success).txn.type)
    }

    @Test fun `the bank can't give more than it has`() {
        wallet.bank = wallet.bank.copy(balance = 100_00)
        val r = ok("add_money", """{"source":"account","amount":500}""")
        assertEquals("BANK_BALANCE", run("confirm_transaction", """{"transaction_draft_id":"${r.draft()}"}""", TurnContext(true)).error?.code)
    }

    @Test fun `money goes to the bank account`() {
        val before = balance()
        val r = ok("transfer_to_bank", """{"amount":2000}""")
        val draft = c.drafts.get(r.draft())!!
        assertEquals(DraftKind.BANK, draft.kind)
        assertTrue(draft.readBack(Lang.BN), "হিসাব ••৪৭২১" in draft.readBack(Lang.BN))
        confirm(r.draft())
        assertEquals(before - 2_000_00, balance())
        assertEquals(1_00_000_00L + 2_000_00, wallet.bank.balance)
        assertEquals("INSUFFICIENT_BALANCE", error("transfer_to_bank", """{"amount":20000}"""))
    }

    @Test fun `cash out says the charge and the total, and takes both`() {
        place.spot = Spot(23.80, 90.37) // Mirpur
        val before = balance()
        val r = ok("cash_out", """{"agent":"nearest","amount":1000}""")
        val draft = c.drafts.get(r.draft())!!
        assertEquals(DraftKind.CASH_OUT, draft.kind)
        assertEquals("the nearest open one", "01594000801", draft.phone)
        assertEquals(15_00L, draft.risk.fee)
        val said = draft.readBack(Lang.EN)
        assertTrue(said, "৳15" in said && "৳1,015" in said && "Mirpur 10" in said)
        confirm(r.draft())
        assertEquals(before - 1_015_00, balance())
    }

    @Test fun `cash out leaves room for the charge, and closed agents are said to be closed`() {
        // 12,450.75 is there: 12,400 is, but 12,400 and its 186 charge isn't.
        assertEquals("NO_ROOM_FOR_FEE", error("cash_out", """{"agent":"Bondhu Store","amount":12400}"""))
        CashAgent.hourNow = { 23 }
        assertEquals("AGENT_CLOSED", error("cash_out", """{"agent":"Bondhu","amount":100}"""))
        // Late at night the nearest open one may be far away, but one is open day and night.
        place.spot = Spot(23.80, 90.37)
        val r = ok("cash_out", """{"agent":"nearest","amount":100}""")
        assertEquals("01594000809", c.drafts.get(r.draft())!!.phone)
    }

    @Test fun `without the location, agents are listed and the location is offered`() {
        val unknown = ok("find_agents")
        assertTrue(unknown.say!!, "allow location" in unknown.say!! || "লোকেশন" in unknown.say!!)
        val asked = ok("cash_out", """{"amount":500}""")
        assertNull("no agent chosen for them", asked.data["transaction_draft_id"])

        place.spot = Spot(22.36, 91.82) // Chattogram
        val near = (ok("find_agents").card as AssistantCard.CashAgents).items
        assertEquals("01594000809", near.first().first.phone)
        assertTrue(near.first().second!! < 1_000)
    }

    @Test fun `cash in brings money without a yes, from the smallest amount up`() {
        val before = balance()
        assertEquals("CASH_IN_MIN", error("cash_in", """{"agent":"Mirpur","amount":20}"""))
        val r = ok("cash_in", """{"agent":"01594000801","amount":3000}""")
        assertEquals(before + 3_000_00, balance())
        assertEquals(TxnType.CASH_IN, (r.card as AssistantCard.Success).txn.type)
    }

    @Test fun `a sample remittance comes once a day with its incentive`() {
        val before = balance()
        val r = ok("sample_remittance", """{"partner":"morupoth"}""")
        assertEquals(before + 16_550_00 + 413_75, balance())
        assertTrue(r.say!!, "Dubai" in r.say!! || "দুবাই" in r.say!!)
        assertEquals("REMIT_TODAY", error("sample_remittance"))
        val txns = runBlocking { c.txns.all() }
        assertTrue(txns.any { it.type == TxnType.INCENTIVE && it.type.isCredit })
    }

    @Test fun `the server's charge and bank account are read`() {
        val risk = VigilClient.parseRisk(Json.parseToJsonElement("""{"level":"safe","assessment_id":"a","fee_poisha":1500,"reasons":[]}""").jsonObject)
        assertEquals(15_00L, risk.fee)
        val snap = ServerWallet.snapshot(Json.parseToJsonElement(
            """{"account":{"name_bn":"ক","name_en":"K","phone":"01710000000","balance":100},"transactions":[{"id":"T","type":"fee","name_bn":"চার্জ","name_en":"Charge","phone":"01594000801","amount":1500,"timestamp":1}],
               "notices":[],"contacts":[],"bank":{"phone":"01593000701","name_bn":"কদম ব্যাংক","name_en":"Kadam Bank","account":"4721","card":"9012","balance":10000000}}""",
        ).jsonObject)
        assertEquals("4721", snap.extras.bank?.account)
        assertEquals(TxnType.FEE, snap.txns.single().type)
        assertFalse(TxnType.FEE.isCredit)
    }

    @Test fun `offline words open the right screens`() {
        assertEquals("cash_out", KeywordFallback.match("ক্যাশ আউট করবো")?.args?.get("screen")?.jsonPrimitive?.content)
        assertEquals("find_agents", KeywordFallback.match("কাছের এজেন্ট কোথায়")?.tool)
        assertEquals("bank_transfer", KeywordFallback.match("ব্যাংকে টাকা পাঠাও")?.args?.get("screen")?.jsonPrimitive?.content)
        assertEquals("add_money", KeywordFallback.match("add money from my card")?.args?.get("screen")?.jsonPrimitive?.content)
        assertEquals("list_agent_requests", KeywordFallback.match("এজেন্টের অনুরোধ দেখাও")?.tool)
        assertTrue(ToolDeclarations.all.size <= 96)
    }
}
