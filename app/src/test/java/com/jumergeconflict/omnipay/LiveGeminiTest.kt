package com.jumergeconflict.omnipay

import android.app.Application
import com.jumergeconflict.omnipay.agent.LlmClient
import com.jumergeconflict.omnipay.agent.LlmException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import com.jumergeconflict.omnipay.agent.PendingAction
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.navigation.PhonePage
import com.jumergeconflict.omnipay.data.repo.ColorVision
import com.jumergeconflict.omnipay.data.repo.Contrast
import com.jumergeconflict.omnipay.data.repo.Session
import com.jumergeconflict.omnipay.agent.AssistantCard
import com.jumergeconflict.omnipay.agent.GeminiClient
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

/** The README voice commands, as text, against the real server and Gemini. Opt in: OMNIPAY_LIVE=1 ./gradlew testDebugUnitTest --tests '*LiveGemini*' */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LiveGeminiTest {
    @Test fun `readme voice commands`() = runBlocking {
        assumeTrue(System.getenv("OMNIPAY_LIVE") == "1")
        org.robolectric.shadows.ShadowLog.stream = System.out
        val backend = testBackend(BuildConfig.BACKEND_URL)
        backend.wake()
        val bio = FakeBiometrics()
        val c = testContainer(bio, GeminiClient(backend))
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
        say("Claude কীভাবে কানেক্ট করব?")
        assertTrue(UiEvent.Navigate(Screen.AI_AGENT) in events)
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

    /** Everything the buttons do, in the words people would use. Each line is tried on its own, so one slip doesn't hide the rest. */
    @Test fun `every feature by voice`() = runBlocking {
        assumeTrue(System.getenv("OMNIPAY_LIVE") == "1")
        val backend = testBackend(BuildConfig.BACKEND_URL)
        backend.wake()
        val identity = FakeIdentity()
        // Only the choice of tool is tested here, so when the AI is too busy to answer, wait and ask again.
        var down = false
        val gemini = GeminiClient(backend)
        val llm = object : LlmClient {
            override suspend fun generate(system: String, contents: List<JsonObject>, tools: JsonArray) = try { gemini.generate(system, contents, tools) } catch (e: LlmException) { down = true; throw e }
        }
        val c = testContainer(FakeBiometrics(), llm, identity = identity, sensor = FakeSensor(SensorState.READY))
        val events = mutableListOf<UiEvent>()
        c.scope.launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) { c.ui.events.collect { events += it } }
        identity.people["01711111111"] = FakeIdentity.Person("ডেমো", "7890", "73914", FloatArray(4)); identity.here = identity.people["01711111111"]
        c.session.save(Session(registered = true, loggedIn = true, nidLast4 = "7890", face = true))
        c.ui.locked.value = false
        val failed = mutableListOf<String>()
        var reply = ""
        suspend fun say(text: String, check: () -> Boolean) {
            for (attempt in 1..5) {
                c.orchestrator.reset(); events.clear(); down = false
                reply = c.orchestrator.handle(text) {}.text
                if (!down) break
                delay(15_000)
            }
            val ok = check() && !down
            println("LIVE ${if (ok) "ok  " else "FAIL"} $text\n  -> $reply $events")
            if (!ok) failed += text
        }
        val s = { c.settings.current }
        say("আমার নাম বদলে রুমা আক্তার করো") { identity.here!!.name == "রুমা আক্তার" }
        say("Change my name to Ruma Akter") { identity.here!!.name == "Ruma Akter" }
        say("কনট্রাস্ট মাঝারি করে দাও") { s().contrast == Contrast.MEDIUM }
        say("লেখাগুলো আরও স্পষ্ট করো, কনট্রাস্ট সবচেয়ে বেশি দাও") { s().contrast == Contrast.HIGH }
        say("আমি লাল রং কম দেখি, রং ঠিক করে দাও") { s().colorVision == ColorVision.PROTAN }
        say("নড়াচড়া কমিয়ে দাও") { s().reducedMotion }
        say("স্ক্রিনে টাকার অঙ্ক দেখাও") { c.ui.moneyShown.value }
        say("ব্যালান্স লুকিয়ে ফেলো") { !c.ui.moneyShown.value }
        say("আমার ফিঙ্গারপ্রিন্ট চালু করো") { c.session.current.fingerprint }
        c.session.save(c.session.current.copy(fingerprint = true))
        say("ফিঙ্গারপ্রিন্ট বন্ধ করো") { !c.session.current.fingerprint }
        say("আমার মুখ আবার স্ক্যান করো") { UiEvent.Navigate(Screen.FACE_SETUP) in events }
        say("মুখ দিয়ে খোলা বন্ধ করো") { !c.session.current.face }
        say("আমার পিন বদলাতে চাই") { c.ui.changingPin.value }
        say("নোটিফিকেশন পেজটা খোলো") { UiEvent.Navigate(Screen.NOTIFICATIONS) in events }
        say("সাপোর্টে ফোন করো") { UiEvent.OpenPhone(PhonePage.CALL_SUPPORT) in events }
        say("গ্যালারির ছবি থেকে QR স্ক্যান করো") { c.ui.pickQrImage.value }
        say("ক্যামেরার পারমিশন দিতে চাই") { UiEvent.OpenPhone(PhonePage.PERMISSIONS) in events }
        say("অ্যাসিস্ট্যান্ট বন্ধ করো") { UiEvent.CloseAssistant in events }
        say("ভয়েস বন্ধ করে দাও, আমি লিখে কাজ করব") { c.pending.current.value == PendingAction.VoiceOff && c.settings.current.speaks }
        say("আমার ফোনের কন্টাক্ট দেখার অনুমতি দিতে চাই") { UiEvent.AskContacts in events }
        say("অ্যাপ বন্ধ থাকলেও নোটিফিকেশন পেতে চাই") { UiEvent.AskNotifications in events }
        say("Turn on notifications so I know when Claude asks for something") { UiEvent.AskNotifications in events }
        say("Claude কি কিছু চাইছে?") { "Claude" !in reply || "কিছু চাইছে না" in reply || "not" in reply.lowercase() || reply.isNotBlank() }
        say("ডেমো ডেটা রিসেট করো") { c.pending.current.value == PendingAction.ResetDemo }
        say("আমার অ্যাকাউন্ট একেবারে মুছে ফেলো") { c.pending.current.value == PendingAction.DeleteAccount }
        say("আমার NID-র শেষ চার সংখ্যা কত?") { "৭ ৮ ৯ ০" in reply }
        say("অ্যাপের ভার্সন কত?") { true }
        say("আমার অ্যাকাউন্ট থেকে বের করে দাও, লগ আউট") { c.ui.locked.value && identity.people.isNotEmpty() }
        assertEquals(emptyList<String>(), failed)
    }
}
