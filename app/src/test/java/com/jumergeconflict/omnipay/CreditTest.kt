package com.jumergeconflict.omnipay

import android.app.Application
import com.jumergeconflict.omnipay.agent.KeywordFallback
import com.jumergeconflict.omnipay.agent.ToolResult
import com.jumergeconflict.omnipay.agent.TurnContext
import com.jumergeconflict.omnipay.data.Loan
import com.jumergeconflict.omnipay.data.Savings
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.DraftResult
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.util.Lang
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

/** The credit score, loans and DPS/FDR savings: by voice, each money step a draft that needs a yes and the owner. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CreditTest {
    private val identity = FakeIdentity()
    private val wallet = FakeWallet(identity)
    private val shield = FakeShield()
    private val c = testContainer(FakeBiometrics(), identity = identity, sensor = FakeSensor(SensorState.READY), wallet = wallet, phoneBook = FakePhoneBook(allowed = false), shield = shield)

    @Before fun setUp() { runBlocking { c.account.get() } }

    private fun run(name: String, args: String = "{}", turn: TurnContext = TurnContext(false)): ToolResult =
        runBlocking { c.tools.execute(name, Json.parseToJsonElement(args).jsonObject, turn) }
    private fun ok(name: String, args: String = "{}", turn: TurnContext = TurnContext(false)) = run(name, args, turn).also { assertTrue("$name: ${it.error}", it.ok) }
    private fun ToolResult.draft() = data.getValue("transaction_draft_id").jsonPrimitive.content
    private fun confirm(draft: String) = ok("confirm_transaction", """{"transaction_draft_id":"$draft"}""", TurnContext(true))
    private fun balance() = runBlocking { c.account.balance() }

    @Test fun `the score says why and what it allows`() {
        val r = ok("credit_score")
        assertTrue(r.say!!, "৫৫৬" in r.say!! && "৳৫,০০০" in r.say!! && "৬২০" in r.say!!)
        assertTrue("a tip to raise it", "DPS" in r.say!!)
    }

    @Test fun `a loan is offered, read back with its cost, and comes in only after the yes`() {
        val asked = ok("take_loan")
        assertNull(asked.data["transaction_draft_id"])
        assertTrue(asked.say!!, "৯%" in asked.say!!)

        val before = balance()
        val r = ok("take_loan", """{"amount":5000,"months":3}""")
        val draft = c.drafts.get(r.draft())!!
        assertEquals(DraftKind.LOAN, draft.kind)
        assertEquals("loan1", shield.lastPlan)
        assertTrue(draft.readBack(Lang.EN), "৳5,112.50" in draft.readBack(Lang.EN) && "৳1,704.17 a month" in draft.readBack(Lang.EN))
        assertEquals(before, balance())

        val done = confirm(r.draft())
        assertEquals(before + 5_000_00, balance())
        assertTrue(done.say!!, "৳১,৭০৪.১৭" in done.say!!)
        assertEquals("one loan at a time", "LOAN_ACTIVE", run("take_loan", """{"amount":1000,"months":1}""").error?.code)

        val repay = ok("repay_loan", """{"how":"full"}""")
        assertTrue(c.drafts.get(repay.draft())!!.readBack(Lang.EN).let { "in full" in it })
        val paid = confirm(repay.draft())
        assertTrue(paid.say!!, "পুরো শোধ" in paid.say!!)
        assertNull(c.credit.loan())
        assertEquals(TxnType.LOAN_REPAY, runBlocking { c.txns.all() }.first().type)
    }

    @Test fun `too large a loan says how much is allowed`() {
        val r = run("take_loan", """{"amount":20000,"months":3}""")
        assertEquals("LOAN_LIMIT", r.error?.code)
        assertTrue(r.say!!, "৳৫,০০০" in r.say!!)
        assertEquals("LOAN_TERM", run("take_loan", """{"amount":2000,"months":2}""").error?.code)
    }

    @Test fun `a DPS takes each instalment when asked, and closing brings the money back`() {
        val start = balance()
        val opened = ok("open_savings", """{"type":"dps","amount":1000,"months":12}""")
        assertTrue(c.drafts.get(opened.draft())!!.readBack(Lang.EN).let { "asked before each one" in it })
        confirm(opened.draft())
        assertEquals(start - 1_000_00, balance())

        val second = ok("savings_deposit")  // the only DPS: no need to say which
        assertTrue(c.drafts.get(second.draft())!!.readBack(Lang.EN).let { "instalment 2 of 12" in it })
        confirm(second.draft())
        assertEquals(2, c.credit.plans().single().paidCount)

        val close = ok("close_savings", """{"plan":"dps"}""")
        assertEquals(DraftKind.SAVINGS_OUT, c.drafts.get(close.draft())!!.kind)
        confirm(close.draft())
        assertEquals(start, balance())
        assertTrue(c.credit.plans().isEmpty())
    }

    @Test fun `an FDR needs its minimum and the options are said first`() {
        val asked = ok("open_savings", """{"type":"fdr"}""")
        assertTrue(asked.say!!, "৳৫,০০০" in asked.say!!)
        assertEquals("FDR_MIN", run("open_savings", """{"type":"fdr","amount":1000,"months":6}""").error?.code)
        assertEquals("SAVINGS_TERMS", run("open_savings", """{"type":"dps","amount":700,"months":12}""").error?.code)
    }

    @Test fun `savings come back whole, even over one payment's limit`() = runBlocking {
        val big = Savings("p", "P1", "dps", 5_000_00, 24, 75, 24, 1_20_000_00, "active", 0, payoutNow = 1_20_500_00, profitNow = 500_00)
        val r = c.drafts.create(DraftKind.SAVINGS_OUT, "কদম ব্যাংক", "Kadam Bank", "01593000701", big.payoutNow, savings = big)
        assertTrue("$r", r is DraftResult.Ok)
    }

    @Test fun `the quote is the server's sum`() {
        val q = Loan.quote(5_000_00, 3, 90)
        assertEquals(listOf(112_50L, 5_112_50L, 1_704_17L), listOf(q.interest, q.total, q.instalment))
        assertEquals(savingsPromised(), Savings.promised(true, 1_000_00, 12, 70))
    }

    private fun savingsPromised() = 1_000_00L * 12 + 1_000_00L * 70 * 30 * (12 * 13 / 2) / 365_000  // savings.promised in the server

    @Test fun `credit words reach the right tools without the model`() {
        assertEquals("credit_score", KeywordFallback.match("আমার ক্রেডিট স্কোর কত")?.tool)
        assertEquals("repay_loan", KeywordFallback.match("লোন শোধ করব")?.tool)
    }
}
