package com.jumergeconflict.omnipay

import android.app.Application
import com.jumergeconflict.omnipay.agent.AssistantCard
import com.jumergeconflict.omnipay.agent.KeywordFallback
import com.jumergeconflict.omnipay.agent.PendingAction
import com.jumergeconflict.omnipay.agent.ToolResult
import com.jumergeconflict.omnipay.agent.TurnContext
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.security.SensorState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Group sends, repeating payments, favourites, limits, statements and offers. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class EverydayTest {
    private val identity = FakeIdentity()
    private val wallet = FakeWallet(identity)
    private val shield = FakeShield()
    private val c = testContainer(FakeBiometrics(), identity = identity, sensor = FakeSensor(SensorState.READY), wallet = wallet, phoneBook = FakePhoneBook(allowed = false), shield = shield)
    private val events = mutableListOf<UiEvent>()

    @Before fun setUp() {
        c.scope.launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) { c.ui.events.collect { events += it } }
        runBlocking { c.account.get() }
    }

    private fun run(name: String, args: String = "{}", turn: TurnContext = TurnContext(false)): ToolResult =
        runBlocking { c.tools.execute(name, Json.parseToJsonElement(args).jsonObject, turn) }
    private fun ok(name: String, args: String = "{}", turn: TurnContext = TurnContext(false)) = run(name, args, turn).also { assertTrue("$name: ${it.error}", it.ok) }
    private fun error(name: String, args: String = "{}") = run(name, args).error?.code
    private fun ToolResult.draft() = data.getValue("transaction_draft_id").jsonPrimitive.content
    private fun balance() = runBlocking { c.account.balance() }

    @Test fun `a group is read back once, checked once and paid to each`() = runBlocking {
        val before = balance()
        assertEquals("GROUP_SIZE", error("prepare_group_send", """{"recipients":["c3"],"amount":100}"""))
        assertEquals("GROUP_TWICE", error("prepare_group_send", """{"recipients":["c3","c3"],"amount":100}"""))
        assertEquals("INVALID_AMOUNT", error("prepare_group_send", """{"recipients":["c3","c4"],"amounts":["100"]}"""))
        val r = ok("prepare_group_send", """{"recipients":"করিম, ফাতেমা আর সুমি","amount":100}""")
        assertEquals(listOf("01910000103", "01610000104", "01510000105"), shield.assessed.takeLast(3))
        assertEquals("nothing moves before the yes", before, balance())
        val paid = ok("confirm_transaction", """{"transaction_draft_id":"${r.draft()}"}""", TurnContext(true))
        assertEquals(before - 300_00, balance())
        assertEquals(3, wallet.paid.size)
        val card = paid.card as AssistantCard.Success
        assertEquals(2, card.more.size)
        assertTrue(card.missed.isEmpty())
    }

    @Test fun `different amounts each, and one refused part doesn't stop the rest`() = runBlocking {
        val before = balance()
        val r = ok("prepare_group_send", """{"recipients":["c3","c4"],"amounts":["100","250"]}""")
        wallet.refuse = "day_limit" // for the first one paid
        val paid = ok("confirm_transaction", """{"transaction_draft_id":"${r.draft()}"}""", TurnContext(true))
        assertEquals(before - 250_00, balance())
        val card = paid.card as AssistantCard.Success
        assertEquals(1, card.missed.size)
        assertTrue(paid.say!!, "করিম" in paid.say!!)
    }

    @Test fun `a repeating payment is set up after a yes, and never pays by itself`() = runBlocking {
        assertEquals("BAD_DAY", error("scheduled_payments", """{"action":"create","recipient":"c6","amount":2000,"day":31}"""))
        val r = ok("scheduled_payments", """{"action":"create","recipient":"আম্মু","amount":2000,"day":1}""")
        val action = c.pending.current.value as PendingAction.CreateSchedule
        assertTrue(r.say!!, "নিজে থেকে যাবে না" in r.say!!)
        assertTrue("nothing is set up before the yes", wallet.schedules.isEmpty())
        assertTrue(c.tools.everyday.answerSchedule(action, true).ok)
        assertEquals(2000_00, wallet.schedules.single().amount)

        // When it's due, the owner is asked, and it goes like any payment: read back, yes, verify.
        val before = balance()
        wallet.schedules[0] = wallet.schedules[0].copy(due = true)
        val list = ok("scheduled_payments")
        assertTrue(list.card is AssistantCard.Schedules)
        assertEquals(PendingAction.PaySchedule("s1"), c.pending.current.value)
        assertEquals(before, balance())
        val draft = c.tools.everyday.answerDue("s1", true)
        assertEquals("s1", shield.lastSchedule)
        ok("confirm_transaction", """{"transaction_draft_id":"${draft.draft()}"}""", TurnContext(true))
        assertEquals(before - 2000_00, balance())
        assertFalse(c.everyday.schedules().single().due)
        assertEquals("NOT_DUE", error("scheduled_payments", """{"action":"pay"}"""))
    }

    @Test fun `a repeating payment can be skipped or stopped`() = runBlocking {
        c.tools.everyday.answerSchedule(PendingAction.CreateSchedule("01310000106", "আম্মু", "Ammu", 500_00, null, false, 4), true)
        assertEquals("NO_SCHEDULE", error("scheduled_payments", """{"action":"stop","recipient":"করিম"}"""))
        ok("scheduled_payments", """{"action":"skip","recipient":"আম্মু"}""")
        ok("scheduled_payments", """{"action":"stop"}""")
        assertTrue(wallet.schedules.isEmpty())
        wallet.refuse = "too_many_schedules"
        assertFalse(c.tools.everyday.answerSchedule(PendingAction.CreateSchedule("01310000106", "আম্মু", "Ammu", 500_00, null, true, 4), true).ok)
    }

    @Test fun `favourites come first and can be taken off`() = runBlocking {
        ok("set_favourite", """{"recipient":"ফাতেমা"}""")
        assertTrue(c.contacts.all().first { it.phone == "01610000104" }.favourite)
        ok("set_favourite", """{"recipient":"c4","favourite":false}""")
        assertFalse(c.contacts.all().first { it.phone == "01610000104" }.favourite)
        wallet.refuse = "too_many_favourites"
        assertEquals("TOO_MANY_FAVOURITES", error("set_favourite", """{"recipient":"c5"}"""))
    }

    @Test fun `limits are read out, and a payment over one is refused with what to do`() {
        val r = ok("get_limits")
        assertTrue(r.card is AssistantCard.Limits)
        assertTrue(r.say!!, "৳৫০,০০০" in r.say!!)
        val draft = ok("prepare_send_money", """{"recipient":"c3","amount":100}""").draft()
        wallet.refuse = "day_limit"
        assertEquals("DAY_LIMIT", run("confirm_transaction", """{"transaction_draft_id":"$draft"}""", TurnContext(true)).error?.code)
    }

    @Test fun `a statement is said and shared as a PDF`() {
        assertEquals("INVALID_ARGUMENT", error("make_statement", """{"month":"2999-01"}"""))
        assertEquals("INVALID_ARGUMENT", error("make_statement", """{"month":"soon"}"""))
        val r = ok("make_statement", """{"month":"last"}""")
        assertTrue(r.say!!, "PDF" in r.say!!)
        val shared = events.filterIsInstance<UiEvent.ShareStatement>().single().statement
        assertEquals(shared.opening + shared.moneyIn - shared.moneyOut, shared.closing)
    }

    @Test fun `offers are listed`() {
        val r = ok("list_offers")
        assertTrue(r.card is AssistantCard.Offers)
        assertTrue(r.say!!, "ক্যাশব্যাক" in r.say!!)
    }

    @Test fun `the offline matcher knows the new words`() {
        assertEquals("get_limits", KeywordFallback.match("আমার লিমিট কত")?.tool)
        assertEquals("scheduled_payments", KeywordFallback.match("নিয়মিত পেমেন্ট দেখাও")?.tool)
        assertEquals("list_offers", KeywordFallback.match("any cashback?")?.tool)
        assertEquals(TxnType.CASHBACK, TxnType.fromKey("cashback"))
        assertTrue(TxnType.CASHBACK.isCredit)
    }
}
