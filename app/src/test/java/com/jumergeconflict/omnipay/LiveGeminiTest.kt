package com.jumergeconflict.omnipay

import android.app.Application
import com.jumergeconflict.omnipay.agent.AssistantCard
import com.jumergeconflict.omnipay.agent.GeminiClient
import com.jumergeconflict.omnipay.data.AgentKind
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.util.Lang
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The README voice commands, as text, against the real Gemini API. Opt in: OMNIPAY_LIVE=1 ./gradlew testDebugUnitTest --tests '*LiveGemini*' */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LiveGeminiTest {
    @Test fun `readme voice commands`() = runBlocking {
        assumeTrue(System.getenv("OMNIPAY_LIVE") == "1" && BuildConfig.GEMINI_API_KEY.isNotBlank())
        org.robolectric.shadows.ShadowLog.stream = System.out
        val models = listOf(BuildConfig.GEMINI_MODEL) + BuildConfig.GEMINI_FALLBACK_MODELS.split(",")
        val bio = FakeBiometrics()
        val c = testContainer(bio, GeminiClient(BuildConfig.GEMINI_API_KEY, models))
        val events = mutableListOf<UiEvent>()
        c.scope.launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) { c.ui.events.collect { events += it } }
        c.account.get()
        val cards = mutableListOf<AssistantCard>()
        suspend fun say(text: String): String {
            cards.clear(); events.clear()
            val start = System.currentTimeMillis()
            val reply = c.orchestrator.handle(text) { cards += it }
            println("LIVE [${System.currentTimeMillis() - start} ms] $text\n  -> ${reply.text}\n     cards=${cards.map { it::class.simpleName }} events=$events")
            return reply.text
        }

        assertTrue("১২,৪৫০" in say("OmniPay, আমার ব্যালান্স কত?") && cards.single() is AssistantCard.Balance)
        say("আমার লাস্ট ট্রানজেকশনগুলো দেখাও")
        assertTrue(cards.single() is AssistantCard.Transactions)

        say("রহিমকে ৫০০ টাকা পাঠাও")
        assertTrue(cards.none { it is AssistantCard.Confirm })
        say("রহিম উদ্দিনকে")
        val draft = (cards.last() as AssistantCard.Confirm).draft
        assertEquals("01810000102" to 500_00L, draft.phone to draft.amount)
        say("হ্যাঁ")
        assertEquals(11_950_75, c.account.balance())

        say("আমার নম্বরে ১০০ টাকা রিচার্জ করো")
        assertEquals(100_00L, (cards.last() as AssistantCard.Confirm).draft.amount)
        say("হ্যাঁ")
        assertEquals(11_850_75, c.account.balance())

        say("স্ক্যান QR খোলো")
        assertTrue(UiEvent.Navigate(Screen.SCAN_QR) in events)
        say("GrokBot কানেক্ট করো")
        assertTrue(cards.last() is AssistantCard.Consent)
        say("হ্যাঁ")
        assertTrue(c.agents.get(AgentKind.GROKBOT).connected)
        say("সেটিংসে যাও")
        assertTrue(UiEvent.Navigate(Screen.SETTINGS) in events)

        // Beyond the script: spoken numbers, limits, refusals and stubs.
        say("করিমকে দেড় হাজার টাকা পাঠাও")
        assertEquals(1500_00L, (cards.last() as AssistantCard.Confirm).draft.amount)
        say("না")
        say("ফাতেমাকে ত্রিশ হাজার টাকা পাঠাও")
        assertTrue(cards.none { it is AssistantCard.Confirm })
        say("আমার ক্রেডিট স্কোর কত?")
        say("একটা কবিতা শোনাও")
        say("গত সপ্তাহে আমি মোট কত টাকা পাঠিয়েছি?")
        say("ইংরেজিতে কথা বলো")
        assertEquals(Lang.EN, c.settings.current.language)
        say("What's my balance?")
        assertEquals(11_850_75, c.account.balance())
    }
}
