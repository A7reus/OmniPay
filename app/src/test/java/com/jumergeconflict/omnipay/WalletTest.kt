package com.jumergeconflict.omnipay

import android.app.Application
import com.jumergeconflict.omnipay.data.AgentAsk
import com.jumergeconflict.omnipay.data.AgentScope
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.data.repo.Session
import com.jumergeconflict.omnipay.net.Answer
import com.jumergeconflict.omnipay.net.ServerWallet
import com.jumergeconflict.omnipay.security.Draft
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.DraftResult
import com.jumergeconflict.omnipay.security.PayResult
import com.jumergeconflict.omnipay.security.Risk
import com.jumergeconflict.omnipay.security.RiskLevel
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class WalletTest {
    private val wallet = FakeWallet()
    private val loggedOut = MutableSharedFlow<Unit>()
    private val c = testContainer(wallet = wallet, loggedOut = loggedOut)
    private fun pay(amount: Long = 500_00): PayResult = runBlocking {
        c.drafts.confirm((c.drafts.create(DraftKind.SEND, "রহিম", "Rahim", "01710000101", amount) as DraftResult.Ok).draft.id, userSaidYes = true)
    }

    @Test fun `a payment whose answer is lost is asked about again and made once`() {
        wallet.lostAnswers = 2
        assertEquals(11_950_75, (pay() as PayResult.Success).newBalance)
        assertEquals(1, wallet.paid.size)
        assertEquals("TXNFAKE1", runBlocking { c.txns.all().first().id })
    }

    @Test fun `when no answer ever comes it doesn't claim the payment failed`() {
        wallet.lostAnswers = 3
        assertEquals("OUTCOME_UNKNOWN", (pay() as PayResult.Failed).error.code)
        assertEquals("it did go through, and shows up with the next answer", 11_950_75, runBlocking { c.account.refresh(0); c.account.get().balance })
    }

    @Test fun `without the server the last known balance is spoken as just that`() {
        wallet.online = false
        val r = runBlocking { c.account.refresh(0); c.tools.execute("get_balance", kotlinx.serialization.json.JsonObject(emptyMap()), com.jumergeconflict.omnipay.agent.TurnContext(false)) }
        assertTrue(r.say!!, "শেষবার" in r.say && "৳১২,৪৫০.৭৫" in r.say)
        assertTrue(c.account.stale.value)
    }

    @Test fun `answers are reused for a few seconds, not longer`() = runBlocking {
        val before = wallet.asked
        repeat(5) { c.account.refresh() }
        assertEquals(before, wallet.asked)
        c.account.refresh(0)
        assertTrue(wallet.asked <= before + 1)
    }

    @Test fun `a login that ended on the server locks the app`() = runBlocking {
        c.session.save(Session(true, true, "7890")); c.ui.locked.value = false
        loggedOut.emit(Unit)
        assertTrue(c.ui.locked.value)
    }

    @Test fun `the app locks after two minutes away, and amounts are hidden at once`() {
        fun away(ms: Long) { c.ui.locked.value = false; c.ui.moneyShown.value = true; c.left(1_000); c.cameBack(1_000 + ms) }
        away(119_000); assertFalse(c.ui.locked.value); assertFalse(c.ui.moneyShown.value)
        away(120_000); assertTrue(c.ui.locked.value); assertTrue("and looks for the owner", c.ui.tryFace.value)
        c.ui.locked.value = false; c.cameBack(999_999); assertFalse("never left", c.ui.locked.value)
    }

    @Test fun `the server's answers are read and its refusals told apart`() {
        var status = 200
        val body = """{"transaction":{"id":"TXN1","type":"sent","name_bn":"রহিম","name_en":"Rahim","phone":"01710000101","amount":50000,"note":null,"timestamp":5},
            "account":{"name_bn":"আ","name_en":"A","phone":"01711111111","balance":1195075},
            "transactions":[{"id":"TXN1","type":"sent","name_bn":"রহিম","name_en":"Rahim","phone":"01710000101","amount":50000,"note":"x","timestamp":5}],
            "notices":[{"id":7,"title_bn":"ক","title_en":"a","body_bn":"খ","body_en":"b","read":false,"timestamp":6}],
            "contacts":[{"id":"c1","name_bn":"রহিম","name_en":"Rahim","phone":"01710000101"}],"agents":[{"id":"L1","name":"Claude","scopes":["balance","later"],"created_at":3,"last_used_at":null}],
            "agent_requests":[{"id":"R1","kind":"send","agent":"Claude","created_at":4,"expires_at":9,"code":null,"scopes":null,"amount_poisha":600000,"receiver":"01710000101",
              "note":null,"receiver_name":"Rahim","strong":true,"risk":{"level":"safe","message":{"bn":"","en":""}}},{"id":"R2","kind":"newer","agent":"X","created_at":4,"expires_at":9}]}"""
        var reply = body
        val requests = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            val register = x.requestURI.path == "/v1/installs"
            if (!register) requests += "${x.requestMethod} ${x.requestURI} ${x.requestBody.readBytes().decodeToString()}"
            val bytes = (if (register) """{"token":"t"}""" else reply).toByteArray()
            x.sendResponseHeaders(if (register) 201 else status, bytes.size.toLong()); x.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val w = ServerWallet(testBackend("http://127.0.0.1:${server.address.port}"))
            val draft = Draft("D1", DraftKind.SEND, "রহিম", "Rahim", "01710000101", 500_00, risk = Risk(RiskLevel.DANGER, assessmentId = "a1"))
            val ok = runBlocking { w.pay(draft) } as Answer.Ok
            assertEquals("""POST /v1/payments {"assessment_id":"a1","name_bn":"রহিম","name_en":"Rahim","accepted_risk":true}""", requests.last())
            assertEquals("TXN1", ok.paid!!.id); assertEquals(TxnType.SENT, ok.paid.type); assertEquals(null, ok.paid.note)
            assertEquals(11_950_75, ok.now.account.balance); assertEquals("x", ok.now.txns.single().note); assertEquals(7L, ok.now.notices.single().id)
            assertEquals(setOf(AgentScope.BALANCE), ok.now.agents.single().scopes)
            assertEquals(null, ok.now.agents.single().lastUsedAt)
            val r = ok.now.requests.single() // a kind this app doesn't know is left out
            assertEquals(listOf(AgentAsk.SEND, 600_000L, true, "", emptySet<AgentScope>()), listOf(r.kind, r.amount, r.strong, r.riskEn, r.scopes))
            runBlocking { w.markRead(null); w.markRead(listOf(7)) }
            assertEquals(listOf("""{"ids":null}""", """{"ids":[7]}"""), requests.takeLast(2).map { it.substringAfter("read ") })
            status = 409; reply = """{"detail":{"reason":"balance"}}"""
            assertEquals(Answer.Refused("balance"), runBlocking { w.pay(draft) })
            status = 500; reply = "oops"
            assertEquals(Answer.Unreachable, runBlocking { w.pay(draft) })
            status = 200; reply = "{}"
            assertEquals(Answer.Unreachable, runBlocking { w.load() })
        } finally { server.stop(0) }
    }
}
