package com.jumergeconflict.omnipay

import com.jumergeconflict.omnipay.agent.KeywordFallback
import android.app.Application
import com.jumergeconflict.omnipay.FakeLlm.Companion.call
import com.jumergeconflict.omnipay.FakeLlm.Companion.text
import com.jumergeconflict.omnipay.agent.AgentReply
import com.jumergeconflict.omnipay.agent.AssistantCard
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AgentOrchestratorTest {
    private val llm = FakeLlm()
    private val bio = FakeBiometrics()
    private val c = testContainer(bio, llm)
    private val cards = mutableListOf<AssistantCard>()

    private fun say(text: String): AgentReply = runBlocking { c.account.get(); c.orchestrator.handle(text) { cards += it } }
    private fun balance() = runBlocking { c.account.balance() }

    @Test fun `tool results go back to the model with the signature intact`() {
        llm.enqueue(call("get_balance"), text("আপনার ব্যালান্স ৳১২,৪৫০.৭৫।"))
        assertEquals("আপনার ব্যালান্স ৳১২,৪৫০.৭৫।", say("আমার একাউন্টে এখন ঠিক কত টাকা আছে বলো তো").text)
        assertEquals(listOf(AssistantCard.Balance(12_450_75)), cards)
        val second = llm.requests[1].map { it.toString() }
        assertTrue(second[1].contains("thoughtSignature"))
        assertTrue(second[2].contains("functionResponse") && second[2].contains("\"id\":\"x\""))
    }

    @Test fun `the demo send flow`() {
        llm.enqueue(call("prepare_send_money", """{"recipient":"রহিম","amount":500}"""))
        val which = say("রহিমকে ৫০০ টাকা পাঠাও")
        assertTrue(which.text, which.expectsReply && "রহিম উদ্দিন" in which.text)

        llm.enqueue(call("prepare_send_money", """{"recipient":"c2","amount":500}"""))
        val readBack = say("রহিম উদ্দিন")
        assertTrue(readBack.text, "রহিম উদ্দিন" in readBack.text && "৳৫০০" in readBack.text && readBack.expectsReply)
        assertEquals(12_450_75, balance())

        // The yes is handled in code: no model call.
        val before = llm.requests.size
        val done = say("হ্যাঁ")
        assertEquals(before, llm.requests.size)
        assertTrue(done.text, "৳১১,৯৫০.৭৫" in done.text)
        assertEquals(11_950_75, balance())
        assertEquals(1, bio.calls)
        assertTrue(cards.last() is AssistantCard.Success)
    }

    @Test fun `a model that confirms on its own cannot move money`() {
        llm.enqueue(call("prepare_send_money", """{"recipient":"c2","amount":500}""") + "," + call("confirm_transaction", """{"transaction_draft_id":"D1"}"""))
        say("রহিম উদ্দিনকে ৫০০ টাকা পাঠাও")
        llm.enqueue(call("confirm_transaction", """{"transaction_draft_id":"D1"}"""))
        say("আজকে কত তারিখ")
        assertEquals(12_450_75, balance())
        assertEquals(0, bio.calls)
    }

    @Test fun `a later yes does not confirm a draft the user moved on from`() {
        llm.enqueue(call("prepare_send_money", """{"recipient":"c2","amount":500}"""))
        say("রহিম উদ্দিনকে ৫০০ টাকা পাঠাও")
        llm.enqueue(text("আর কিছু লাগবে?"))
        say("আমার নাম কী")
        llm.enqueue(text("বলুন।"))
        say("হ্যাঁ")
        assertEquals(12_450_75, balance())
    }

    @Test fun `a yes to the model's own question can't pay a draft the user moved on from`() {
        llm.enqueue(call("prepare_send_money", """{"recipient":"c2","amount":500}"""))
        say("রহিম উদ্দিনকে ৫০০ টাকা পাঠাও")
        llm.enqueue(text("আপনার নাম ডেমো ইউজার। টাকাটা কি এখন পাঠাবো?"))
        say("আমার নাম কী")
        llm.enqueue(call("confirm_transaction", """{"transaction_draft_id":"D1"}"""))
        llm.enqueue(text("ঠিক আছে।"))
        say("হ্যাঁ")
        assertEquals(12_450_75, balance())
        assertEquals(0, bio.calls)
    }

    @Test fun `no cancels the draft`() {
        llm.enqueue(call("prepare_send_money", """{"recipient":"c2","amount":500}"""))
        say("রহিম উদ্দিনকে ৫০০ টাকা পাঠাও")
        say("না")
        assertEquals(null, runBlocking { c.drafts.get("D1") })
        assertEquals(12_450_75, balance())
    }

    @Test fun `offline falls back to keywords`() {
        assertTrue("৳১২,৪৫০.৭৫" in say("আমার ব্যালান্স কত?").text)
        assertTrue("কানেক্ট করতে পারছি না" in say("আজকে আবহাওয়া কেমন").text)
    }

    @Test fun `the account and comfort settings work without the AI`() = runBlocking {
        fun tool(text: String) = KeywordFallback.match(text)?.let { it.tool + it.args.values.joinToString("") { v -> " " + v.toString().trim('"') } }
        mapOf(
            "আমার অ্যাকাউন্ট মুছে ফেলো" to "delete_account", "আমার অ্যাকাউন্ট দেখাও" to "navigate_to account", "লগ আউট করো" to "log_out", "অ্যাপ লক করো" to "lock_app",
            "আমার পিন বদলাও" to "change_pin", "সাপোর্টে ফোন করো" to "call_support", "ফিঙ্গারপ্রিন্ট বন্ধ করো" to "set_fingerprint false", "হাই কনট্রাস্ট দাও" to "update_setting contrast high",
            "গ্যালারি থেকে QR স্ক্যান করো" to "pick_qr_image", "QR স্ক্যান করো" to "open_qr_scanner",
        ).forEach { (said, expected) -> assertEquals(said, expected, tool(said)) }
    }

    @Test fun `losing the network halfway asks for a retry instead of a stray word`() {
        llm.enqueue(call("find_contact", """{"name_or_number":"করিম"}"""))
        assertTrue("আরেকবার" in say("করিমকে টাকা পাঠাও").text)
    }

    @Test fun `losing the network after a tool ran still answers from its data`() {
        llm.enqueue(call("get_balance"))
        assertTrue("৳১২,৪৫০.৭৫" in say("ব্যালান্স").text)
    }

    @Test fun `a looping model is stopped after five rounds`() {
        repeat(9) { llm.enqueue(call("get_saved_contacts")) }
        say("ব্যালান্স")
        assertEquals(5, llm.requests.size)
    }

    @Test fun `history stays bounded and starts with a user message`() {
        repeat(14) { llm.enqueue(call("get_saved_contacts"), text("ঠিক আছে।")); say("ব্যালান্স $it") }
        val last = llm.requests.last()
        assertTrue(last.first().toString().contains("\"role\":\"user\"") && last.first().toString().contains("\"text\""))
        assertEquals(11, last.count { it.toString().contains("ব্যালান্স ") && it.toString().contains("\"role\":\"user\"") && !it.toString().contains("functionResponse") })
    }
}
