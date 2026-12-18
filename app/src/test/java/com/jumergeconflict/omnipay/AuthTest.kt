package com.jumergeconflict.omnipay

import android.app.Application
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.jumergeconflict.omnipay.data.repo.AppSettings
import com.jumergeconflict.omnipay.data.repo.ColorVision
import com.jumergeconflict.omnipay.data.repo.Contrast
import com.jumergeconflict.omnipay.data.repo.Session
import com.jumergeconflict.omnipay.kyc.NidCard
import com.jumergeconflict.omnipay.navigation.OmniPayRoot
import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.security.Profile
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.security.Signed
import com.jumergeconflict.omnipay.ui.screens.auth.AuthField
import com.jumergeconflict.omnipay.ui.screens.auth.AuthStep
import com.jumergeconflict.omnipay.ui.screens.auth.AuthViewModel
import com.jumergeconflict.omnipay.ui.components.DateField
import com.jumergeconflict.omnipay.ui.theme.OmniPayTheme
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.voice.SpeechState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

internal val FACE = FloatArray(192) { if (it == 0) 1f else 0f }
internal const val PIN = "73914"
private val CARD = NidCard("Demo Rahman", "1234567890", LocalDate.of(1998, 3, 5))

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AuthViewModelTest {
    private val server = FakeIdentity()
    private val wallet = FakeWallet(server)
    private val sensor = FakeSensor()
    private val speech = FakeSpeechOutput()
    private val sims = FakeSims()
    private lateinit var c: AppContainer
    private lateinit var vm: AuthViewModel

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        c = testContainer(null, identity = server, sensor = sensor, speech = speech, wallet = wallet, sims = sims)
        vm = AuthViewModel(c) { LocalDate.of(2026, 12, 17) }
        vm.begin(false)
    }

    @After fun tearDown() = Dispatchers.resetMain()

    private fun until(check: () -> Boolean) = runBlocking { withTimeout(5_000) { while (!check()) delay(10) } }
    private fun account() = runBlocking { c.account.get() }
    private val step get() = vm.state.value.step

    @Test fun `sign up by voice alone`() {
        vm.onSpoken("নতুন অ্যাকাউন্ট খুলব"); assertEquals(AuthStep.CONSENT, step)
        vm.onSpoken("হ্যাঁ"); assertEquals(AuthStep.VOICE, step)
        vm.onSpoken("হ্যাঁ"); until { step == AuthStep.COMFORT }
        assertTrue(c.settings.current.speaks)
        vm.onSpoken("হাই কনট্রাস্ট"); until { c.settings.current.contrast == Contrast.HIGH }
        vm.onSpoken("কম নড়াচড়া"); until { c.settings.current.reducedMotion }
        vm.onSpoken("লাল চিনতে পারি না"); until { c.settings.current.colorVision == ColorVision.PROTAN && "লাল কম দেখি" in vm.state.value.heard }
        vm.onSpoken("কিছু একটা"); assertEquals("not a guess", AuthStep.COMFORT, step)
        vm.onSpoken("পরের ধাপ"); assertEquals(AuthStep.PHONE, step)
        vm.onSpoken("শূন্য এক সাত এক এক এক এক এক এক এক এক")
        assertEquals("01711111111", vm.state.value.phone)
        assertTrue("০১৭১১১১১১১১" in vm.state.value.heard)
        vm.onSpoken("হ্যাঁ"); until { step == AuthStep.NID }
        vm.typeNid()
        vm.onSpoken("ডেমো রহমান")
        vm.onSpoken("১২৩৪৫৬৭৮৯০")
        assertFalse("the full NID is never read out", "১২৩৪৫৬৭৮৯০" in vm.state.value.heard)
        vm.onSpoken("৫ মার্চ ১৯৯৮")
        vm.onSpoken("হ্যাঁ"); assertEquals(AuthStep.FACE, step)
        vm.onSpoken("হ্যাঁ"); assertEquals("only the face scan moves on", AuthStep.FACE, step)
        vm.onFaceDone(FACE)
        assertEquals(AuthStep.PIN, step)
        vm.onSpoken("৭ ৩ ৯ ১ ৪"); vm.listen()
        assertEquals("a PIN is never taken from speech", "", vm.state.value.pin); assertEquals(SpeechState.Idle, c.speechInput.state.value)
        vm.onPinFull(PIN); vm.onPinFull(PIN)
        until { !c.ui.locked.value && c.session.current.loggedIn }
        assertEquals("ডেমো রহমান", account().nameBn); assertEquals("01711111111", account().phone)
        assertEquals(Session(registered = true, loggedIn = true, nidLast4 = "7890", nidScanned = false, face = true, sim = 1), c.session.current)
        assertEquals(PIN, server.people["01711111111"]!!.pin)
        assertEquals("the NID number is forgotten", "", vm.state.value.nid); assertEquals(null, vm.state.value.chosenPin)
    }

    @Test fun `sign up adds the fingerprint`() {
        sensor.state = SensorState.READY
        signUp()
        until { step == AuthStep.FINGERPRINT && !vm.state.value.busy }
        assertTrue("still signing up", c.ui.locked.value); assertTrue(c.session.current.registered); assertFalse(c.session.current.loggedIn)
        assertTrue("nothing to go back to", vm.back(true)); assertEquals(AuthStep.FINGERPRINT, step)
        sensor.result = Signed.Cancelled; vm.next(); until { vm.state.value.error != null }
        assertEquals("FINGERPRINT_CANCELLED", vm.state.value.error!!.code); assertTrue(c.ui.locked.value)
        sensor.result = null; vm.onSpoken("হ্যাঁ"); until { c.session.current.loggedIn }
        assertTrue(c.session.current.fingerprint); assertEquals("key", server.people["01711111111"]!!.finger)
    }

    @Test fun `the fingerprint can wait`() {
        sensor.state = SensorState.NOT_SET
        signUp(); until { step == AuthStep.FINGERPRINT && !vm.state.value.busy }
        vm.next(); assertEquals("ADD_A_FINGER", vm.state.value.error!!.code); assertEquals(0, sensor.prompts)
        vm.onSpoken("পরে করব"); until { c.session.current.loggedIn }
        assertFalse(c.session.current.fingerprint)
    }

    @Test fun `the PIN must be entered twice and not be easy`() {
        scanTo(AuthStep.PIN)
        vm.onPinFull("12345"); assertEquals("PIN_TOO_EASY", vm.state.value.error!!.code); assertEquals(null, vm.state.value.chosenPin)
        vm.onPinFull(PIN); assertEquals(PIN, vm.state.value.chosenPin)
        vm.onPinFull("73915"); assertEquals("PIN_DIFFERENT", vm.state.value.error!!.code); assertEquals(null, vm.state.value.chosenPin)
        assertTrue(server.people.isEmpty())
    }

    @Test fun `nothing changes on the phone when the server can't be reached`() {
        scanTo(AuthStep.PIN); server.online = false
        vm.onPinFull(PIN); vm.onPinFull(PIN); until { vm.state.value.error != null && !vm.state.value.busy }
        assertEquals("NO_SERVER", vm.state.value.error!!.code); assertEquals(AuthStep.PIN, step)
        assertFalse(c.session.current.registered); assertEquals("01710000000", account().phone)
        server.online = true; vm.onPinFull(PIN); until { c.session.current.loggedIn }
    }

    @Test fun `a number that has an account goes to login before any scanning`() {
        server.people["01711111111"] = FakeIdentity.Person("Rahim", "1111", PIN, FACE)
        vm.go(AuthStep.PHONE); vm.onSpoken("01711111111"); vm.next(); until { step == AuthStep.LOGIN }
        assertEquals("ACCOUNT_EXISTS", vm.state.value.error!!.code); assertEquals("01711111111", vm.state.value.phone)
    }

    @Test fun `logging in works on a phone that has never seen the account`() {
        server.people["01711111111"] = FakeIdentity.Person("Rahim", "1111", PIN, FACE)
        vm.go(AuthStep.LOGIN)
        vm.set(AuthField.PHONE, "01722222222"); vm.next(); until { vm.state.value.error != null }
        assertEquals("NO_ACCOUNT", vm.state.value.error!!.code); assertFalse(vm.state.value.verifying)
        vm.set(AuthField.PHONE, "01711111111"); vm.next(); until { vm.state.value.verifying }
        server.here = server.people["01711111111"]
        vm.onVerified(Profile("Rahim", "1111", face = true, fingerprint = false)); until { !c.ui.locked.value }
        assertEquals("Rahim", account().nameEn); assertEquals("01711111111", account().phone)
        assertEquals(Session(registered = true, loggedIn = true, nidLast4 = "1111", face = true, sim = 1), c.session.current)
    }

    @Test fun `nothing is checked for a number whose SIM isn't shown to be here`() {
        server.people["01711111111"] = FakeIdentity.Person("Rahim", "1111", PIN, FACE)
        sims.number = null // the SIM doesn't say its number
        vm.go(AuthStep.LOGIN); vm.set(AuthField.PHONE, "01711111111"); vm.next(); until { vm.state.value.checkingSim }
        assertFalse("no face check yet", vm.state.value.verifying)
        vm.onSpoken("হ্যাঁ"); assertFalse("the SIM screen listens for itself", vm.state.value.verifying)
        assertTrue(vm.back(true)); assertFalse(vm.state.value.checkingSim); assertEquals(AuthStep.LOGIN, step)
        vm.next(); until { vm.state.value.checkingSim }
        vm.onSim(1); assertTrue(vm.state.value.verifying)
        server.here = server.people["01711111111"]
        vm.onVerified(Profile("Rahim", "1111", face = true, fingerprint = false)); until { !c.ui.locked.value }
        assertEquals(1, c.session.current.sim)
    }

    @Test fun `sign-up waits for the SIM of the number`() {
        sims.number = "01799999999" // the SIM says it has another number
        vm.go(AuthStep.PHONE); vm.set(AuthField.PHONE, "01711111111"); vm.next(); until { vm.state.value.checkingSim }
        assertEquals(AuthStep.PHONE, step)
        vm.stopSim(); assertEquals(AuthStep.PHONE, step)
        sims.number = "01711111111"; vm.next(); until { step == AuthStep.NID }
        assertEquals(1, vm.state.value.sim)
    }

    @Test fun `after logging out the face isn't looked for until the app is opened again`() {
        signUp(); until { c.session.current.loggedIn }
        c.ui.tryFace.value = false; runBlocking { c.session.logOut() }; c.ui.lock()
        vm.begin(true); until { vm.state.value.phone.isNotEmpty() }
        assertEquals(AuthStep.LOGIN, step); assertFalse(vm.state.value.verifying)
        c.ui.tryFace.value = true
        val reopened = AuthViewModel(c); reopened.begin(true); until { reopened.state.value.verifying }
        assertEquals("01711111111", reopened.state.value.phone)
        val txns = runBlocking { c.txns.all().size }
        reopened.onVerified(Profile("Demo Rahman", "7890", face = true, fingerprint = false)); until { !c.ui.locked.value }
        assertEquals("their transactions are still there", txns, runBlocking { c.txns.all().size })
    }

    @Test fun `nobody gets in without the server's answer`() {
        signUp(); until { c.session.current.loggedIn }
        c.ui.tryFace.value = false; runBlocking { c.session.logOut() }; c.ui.lock()
        vm.begin(true); vm.onVerified(Profile("x", "0000", face = true, fingerprint = true))
        assertTrue(c.ui.locked.value); assertFalse(c.session.current.loggedIn)
    }

    @Test fun `resetting the sample data keeps who registered`() {
        signUp(); until { c.session.current.loggedIn }
        runBlocking { c.account.reset() }
        assertEquals("Demo Rahman", account().nameEn); assertEquals("01711111111", account().phone)
    }

    @Test fun `an account that can't be loaded after sign-up is there to log in to`() {
        scanTo(AuthStep.PIN); wallet.online = false
        vm.onPinFull(PIN); vm.onPinFull(PIN); until { step == AuthStep.LOGIN && !vm.state.value.busy }
        assertEquals("NO_SERVER", vm.state.value.error!!.code); assertTrue("01711111111" in server.people); assertFalse(c.session.current.registered)
        vm.next(); until { vm.state.value.verifying }
        vm.onVerified(Profile("Demo Rahman", "7890", face = true, fingerprint = false)); until { !vm.state.value.verifying }
        assertEquals("still nothing to show", "NO_SERVER", vm.state.value.error!!.code); assertTrue(c.ui.locked.value)
        wallet.online = true; vm.next(); until { vm.state.value.verifying }
        vm.onVerified(Profile("Demo Rahman", "7890", face = true, fingerprint = false)); until { !c.ui.locked.value }
        assertEquals("01711111111", account().phone)
    }

    @Test fun `bad details are explained and spoken`() {
        scanTo(AuthStep.DETAILS)
        vm.set(AuthField.BIRTH, "18/12/2008"); vm.next()
        assertEquals("TOO_YOUNG", vm.state.value.error!!.code); assertEquals(AuthStep.DETAILS, step)
        assertTrue(speech.spoken.last().contains("১৮"))
    }

    @Test fun `voice can go back, repeat and switch language`() {
        vm.onSpoken("new account"); vm.onSpoken("yes"); vm.onSpoken("go back"); assertEquals(AuthStep.CONSENT, step)
        val turn = vm.state.value.turn; vm.onSpoken("আবার বলো"); assertEquals(turn + 1, vm.state.value.turn)
        vm.onSpoken("English please"); until { c.settings.current.language == Lang.EN }
    }

    @Test fun `someone who can't see the switch turns on accessibility mode by voice`() {
        vm.onSpoken("ভয়েস গাইড চালু করো"); until { c.settings.current.accessibilityMode && vm.state.value.turn == 1 }
        assertTrue(vm.state.value.heard.startsWith("ভয়েস গাইড চালু হয়েছে")); assertEquals(AuthStep.WELCOME, step)
    }

    @Test fun `the NID can be said instead of scanned`() {
        vm.go(AuthStep.NID); vm.onSpoken("মুখে বলব"); assertEquals(AuthStep.DETAILS, step)
    }

    @Test fun `a misread detail is corrected by voice`() {
        vm.go(AuthStep.NID); vm.onNid(CARD)
        val before = vm.state.value
        vm.onSpoken("নামটা ভুল"); assertEquals("", vm.state.value.name); assertEquals(before.turn + 1, vm.state.value.turn)
        vm.onSpoken("আমার নাম না, রুমা আক্তার"); assertEquals("only a name is expected now", "আমার নাম না, রুমা আক্তার", vm.state.value.name)
        vm.onSpoken("date of birth is wrong"); assertEquals("", vm.state.value.birth)
        vm.onSpoken("৫ মার্চ ১৯৯৮"); assertEquals("05/03/1998", vm.state.value.birth); assertEquals(before.nid, vm.state.value.nid)
        vm.onSpoken("আবার স্ক্যান"); assertEquals(AuthStep.NID, step)
    }

    @Test fun `in accessibility mode the mic opens after the greeting, otherwise the key is explained`() {
        val asked = mutableListOf<UiEvent>()
        val job = CoroutineScope(Dispatchers.Unconfined).launch { c.ui.events.collect { asked += it } }
        c.welcomeBack(); speech.finish()
        assertTrue("ভলিউম বাড়ানোর বোতাম" in speech.spoken.last()); assertEquals(emptyList<UiEvent>(), asked)
        runBlocking { c.settings.update { it.copy(accessibilityMode = true) } }; until { c.settings.current.accessibilityMode }
        c.welcomeBack(); speech.finish(); assertEquals(listOf<UiEvent>(UiEvent.Speak(asked = false)), asked)
        c.welcomeBack(); c.ui.lock(); speech.finish(); assertEquals("not after locking again", 1, asked.size)
        job.cancel()
    }

    @Test fun `the assistant ignores speech while signed out`() {
        val assistant = com.jumergeconflict.omnipay.ui.screens.assistant.AssistantViewModel(c)
        (c.speechInput.state as kotlinx.coroutines.flow.MutableStateFlow<SpeechState>).value = SpeechState.Result("01711111111")
        assertTrue(assistant.state.value.items.isEmpty())
    }

    private fun scanTo(to: AuthStep) {
        vm.go(AuthStep.PHONE); vm.onSpoken("01711111111"); vm.next(); until { step == AuthStep.NID }; vm.onNid(CARD)
        if (to == AuthStep.DETAILS) return
        vm.next(); vm.onFaceDone(FACE)
        assertEquals(to, step)
    }

    private fun signUp() { scanTo(AuthStep.PIN); vm.onPinFull(PIN); vm.onPinFull(PIN) }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h914dp")
class AuthScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun await(text: String) = rule.waitUntil(5_000) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun `first launch offers sign-up and login, and checks the number`() {
        rule.setContent { OmniPayRoot(testContainer()) }
        await("লগ ইন করুন")
        rule.onNodeWithText("নতুন অ্যাকাউন্ট খুলুন").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("লগ ইন করুন").performScrollTo().performClick()
        rule.onNode(hasSetTextAction()).performTextInput("123")
        rule.onNodeWithText("লগ ইন করুন").performScrollTo().performClick()
        await(Errors.INVALID_NUMBER.bn)
    }

    @Test fun `every kind of colour vision is offered during sign-up`() {
        val c = testContainer()
        rule.setContent { OmniPayRoot(c) }
        await("লগ ইন করুন")
        rule.onNodeWithText("নতুন অ্যাকাউন্ট খুলুন").performScrollTo().performClick()
        rule.onNodeWithText("রাজি আছি, শুরু করুন").performScrollTo().performClick()
        rule.onNodeWithText("না, চুপ থাকুক").performScrollTo().performClick()
        await(ColorVision.entries.last().bn)
        assertFalse("no voice, as asked", c.settings.current.speaks)
        ColorVision.entries.reversed().forEach { v ->
            rule.onNodeWithText(v.bn).performScrollTo().performClick()
            rule.waitUntil(5_000) { c.settings.current.colorVision == v }
        }
    }

    @Test fun `the date of birth is chosen from a calendar`() {
        var picked: LocalDate? = null
        rule.setContent { OmniPayTheme(AppSettings()) { DateField("জন্মতারিখ", LocalDate.of(1998, 3, 5), LocalDate.of(2026, 12, 17), { picked = it }, {}) } }
        rule.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        rule.onNodeWithContentDescription("জন্মতারিখ").assert(hasStateDescription("৫ মার্চ ১৯৯৮")).performClick()
        rule.onNode(hasText("১৬", substring = true) and hasClickAction()).performClick()
        rule.onNodeWithText("ঠিক আছে").performClick()
        assertEquals(LocalDate.of(1998, 3, 16), picked)
    }
}
