package com.jumergeconflict.omnipay

import android.app.Application
import com.jumergeconflict.omnipay.agent.AssistantCard
import com.jumergeconflict.omnipay.agent.PendingAction
import com.jumergeconflict.omnipay.security.ReportResult
import com.jumergeconflict.omnipay.security.Risk
import com.jumergeconflict.omnipay.security.RiskLevel
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.VigilClient
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FraudShieldTest {
    private val bio = FakeBiometrics()
    private val shield = FakeShield()
    private val llm = FakeLlm()
    private val c = testContainer(bio, llm, shield = shield).also { runBlocking { it.account.get() } }
    private val cards = mutableListOf<AssistantCard>()
    private val start = 12_450_75L

    private fun risk(level: RiskLevel) = Risk(level, "সাবধান বার্তা।", "Warning text.")
    private fun say(text: String) = runBlocking { c.orchestrator.handle(text) { cards += it } }
    private fun balance() = runBlocking { c.account.balance() }
    private fun sendKarim() { llm.enqueue(FakeLlm.call("prepare_send_money", """{"recipient":"করিম","amount":500}""")) }

    @Test fun `a safe payment says nothing about risk and is added to the records`() {
        shield.risk = Risk(RiskLevel.SAFE)
        sendKarim()
        assertTrue(say("করিমকে ৫০০ টাকা পাঠাও").text.startsWith("করিম"))
        say("হ্যাঁ")
        assertEquals(start - 500_00, balance())
        assertEquals(listOf("01910000103"), shield.paid.map { it.second.phone })
    }

    @Test fun `a caution is spoken before the question and one yes is enough`() {
        shield.risk = risk(RiskLevel.CAUTION)
        sendKarim()
        assertTrue(say("করিমকে ৫০০ টাকা পাঠাও").text.startsWith("সাবধান বার্তা। করিম"))
        say("হ্যাঁ")
        assertEquals(start - 500_00, balance())
    }

    @Test fun `a dangerous payment needs a second yes before the fingerprint`() {
        shield.risk = risk(RiskLevel.DANGER)
        sendKarim()
        say("করিমকে ৫০০ টাকা পাঠাও")
        val first = say("হ্যাঁ")
        assertTrue("প্রতারণা" in first.text && first.expectsReply)
        assertEquals(0, bio.calls)
        assertEquals(start, balance())
        say("হ্যাঁ")
        assertEquals(1, bio.calls)
        assertEquals(start - 500_00, balance())
    }

    @Test fun `saying no to the second question cancels`() {
        shield.risk = risk(RiskLevel.DANGER)
        sendKarim()
        say("করিমকে ৫০০ টাকা পাঠাও"); say("হ্যাঁ"); say("না")
        assertNull(c.pending.current.value)
        assertEquals(start, balance())
        assertTrue(shield.paid.isEmpty())
    }

    @Test fun `the model cannot answer both questions from one yes`() {
        shield.risk = risk(RiskLevel.DANGER)
        sendKarim()
        say("করিমকে ৫০০ টাকা পাঠাও")
        val id = (c.pending.current.value as PendingAction.Pay).draftId
        c.pending.current.value = null // force the yes through the model
        val confirm = FakeLlm.call("confirm_transaction", """{"transaction_draft_id":"$id"}""")
        llm.enqueue("$confirm,$confirm,$confirm")
        say("হ্যাঁ")
        assertEquals(0, bio.calls)
        assertEquals(start, balance())
    }

    @Test fun `a blocked payment never becomes a draft and the reason is spoken as is`() {
        shield.risk = risk(RiskLevel.BLOCKED)
        sendKarim()
        assertEquals("সাবধান বার্তা।", say("করিমকে ৫০০ টাকা পাঠাও").text)
        assertTrue(cards.none { it is AssistantCard.Confirm })
        assertNull(c.pending.current.value)
    }

    @Test fun `when the check fails the user is told but can still pay`() {
        shield.risk = Risk.UNCHECKED
        sendKarim()
        assertTrue("চেক করা যায়নি" in say("করিমকে ৫০০ টাকা পাঠাও").text)
        say("হ্যাঁ")
        assertEquals(start - 500_00, balance())
    }

    @Test fun `a report is only sent after a yes`() {
        llm.enqueue(FakeLlm.call("report_number", """{"recipient":"01740000301"}"""))
        assertTrue(say("০১৭৪০০০০৩০১ নম্বরটা প্রতারক, অভিযোগ করো").expectsReply)
        assertTrue(shield.reported.isEmpty())
        say("হ্যাঁ")
        assertEquals(listOf("01740000301"), shield.reported)
    }

    @Test fun `no warnings is never described as safe`() {
        shield.risk = Risk(RiskLevel.SAFE)
        llm.enqueue(FakeLlm.call("check_number", """{"recipient":"01740000301"}"""))
        val reply = say("০১৭৪০০০০৩০১ নম্বরটা কি নিরাপদ?").text
        assertTrue("নিশ্চিত হয়ে নিন" in reply)
        assertFalse("নিরাপদ" in reply)
    }

    // ---- The real client against a local server ----

    private fun withServer(status: Int, body: String, block: suspend (VigilClient, MutableList<String>) -> Unit) {
        val requests = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            val sent = x.requestBody.readBytes().decodeToString()
            val register = x.requestURI.path == "/v1/installs"
            if (!register) requests += "${x.requestURI} ${x.requestHeaders.getFirst("Authorization")} $sent"
            val bytes = (if (register) """{"token":"t1"}""" else body).toByteArray()
            x.sendResponseHeaders(if (register) 201 else status, bytes.size.toLong()); x.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            runBlocking { block(VigilClient(testBackend("http://127.0.0.1:${server.address.port}/"), "dev", { "01710000000" }, CoroutineScope(Dispatchers.IO)), requests) }
        } finally {
            server.stop(0)
        }
    }

    @Test fun `client sends poisha and reads the verdict`() = withServer(200, """{"assessment_id":"a1","level":"danger","reasons":[],"message":{"bn":"বাংলা","en":"English"}}""") { client, requests ->
        assertEquals(Risk(RiskLevel.DANGER, "বাংলা", "English", "a1"), client.assess(DraftKind.QR_PAYMENT, "01910000103", 250_50))
        val sent = requests.single()
        assertTrue(sent, sent.startsWith("/v1/assess Bearer t1 ") && "\"amount_poisha\":25050" in sent && "\"kind\":\"payment\"" in sent)
    }

    @Test fun `server trouble is reported as unchecked, never as safe`() {
        for ((status, body) in listOf(500 to "", 401 to "{}", 200 to "<html>", 200 to """{"level":"new-level"}""", 200 to "{}")) {
            withServer(status, body) { client, _ -> assertEquals("$status $body", Risk.UNCHECKED, client.assess(DraftKind.SEND, "01910000103", 100)) }
        }
        val dead = VigilClient(testBackend("http://127.0.0.1:1"), "d", { "01710000000" }, CoroutineScope(Dispatchers.IO))
        assertEquals(Risk.UNCHECKED, runBlocking { dead.assess(DraftKind.SEND, "01910000103", 100) })
        assertNull(runBlocking { dead.lookUp("01910000103") })
    }

    @Test fun `report outcomes are told apart`() {
        withServer(201, """{"recorded":true}""") { client, _ -> assertEquals(ReportResult.SENT, client.report("01910000103")) }
        withServer(201, """{"recorded":false}""") { client, _ -> assertEquals(ReportResult.ALREADY_REPORTED, client.report("01910000103")) }
        withServer(429, "{}") { client, _ -> assertEquals(ReportResult.LIMIT_REACHED, client.report("01910000103")) }
    }
}
