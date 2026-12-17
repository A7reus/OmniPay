package com.jumergeconflict.omnipay

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.jumergeconflict.omnipay.data.repo.Session
import com.jumergeconflict.omnipay.kyc.FaceMath
import com.jumergeconflict.omnipay.kyc.NidCard
import com.jumergeconflict.omnipay.navigation.OmniPayRoot
import com.jumergeconflict.omnipay.security.BiometricResult
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.ui.screens.auth.AuthStep
import com.jumergeconflict.omnipay.ui.screens.auth.AuthViewModel
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.voice.SpeechState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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

private val FACE = FloatArray(192) { if (it == 0) 1f else 0f }
private val CARD = NidCard("Demo Rahman", "1234567890", LocalDate.of(1998, 3, 5))

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AuthViewModelTest {
    private val bio = FakeBiometrics()
    private val speech = FakeSpeechOutput()
    private lateinit var c: AppContainer
    private lateinit var vm: AuthViewModel

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        c = testContainer(bio, speech = speech)
        vm = AuthViewModel(c) { LocalDate.of(2026, 12, 17) }
        vm.begin(false)
    }

    @After fun tearDown() = Dispatchers.resetMain()

    private fun until(check: () -> Boolean) = runBlocking { withTimeout(5_000) { while (!check()) delay(10) } }
    private fun account() = runBlocking { c.account.get() }
    private val step get() = vm.state.value.step

    @Test fun `sign up by voice alone`() {
        vm.onSpoken("নতুন অ্যাকাউন্ট খুলব"); assertEquals(AuthStep.CONSENT, step)
        vm.onSpoken("হ্যাঁ"); assertEquals(AuthStep.PHONE, step)
        vm.onSpoken("শূন্য এক সাত এক এক এক এক এক এক এক এক")
        assertEquals("01711111111", vm.state.value.phone)
        assertTrue("০১৭১১১১১১১১" in vm.state.value.heard)
        vm.onSpoken("হ্যাঁ"); assertEquals(AuthStep.NID, step)
        vm.typeNid()
        vm.onSpoken("ডেমো রহমান")
        vm.onSpoken("১২৩৪৫৬৭৮৯০")
        assertFalse("the full NID is never read out", "১২৩৪৫৬৭৮৯০" in vm.state.value.heard)
        vm.onSpoken("৫ মার্চ ১৯৯৮")
        vm.onSpoken("হ্যাঁ"); assertEquals(AuthStep.FACE, step)
        vm.onSpoken("হ্যাঁ"); assertEquals("only the face scan moves on", AuthStep.FACE, step)
        vm.onFaceDone(FACE)
        assertTrue(c.ui.locked.value)
        vm.onSpoken("হ্যাঁ")
        until { !c.ui.locked.value && c.session.current.loggedIn }
        assertEquals("ডেমো রহমান", account().nameBn); assertEquals("01711111111", account().phone)
        assertEquals(Session(registered = true, loggedIn = true, nidLast4 = "7890", nidScanned = false), c.session.current)
        assertEquals(1f, FaceMath.similarity(FACE, runBlocking { c.faces.load()!! }), 1e-5f)
        assertEquals(1, bio.calls)
        assertEquals("the NID number is forgotten", "", vm.state.value.nid)
    }

    @Test fun `nothing changes when the fingerprint is cancelled`() {
        bio.result = BiometricResult.Cancelled
        scanTo(AuthStep.ACTIVATE); vm.next()
        until { !vm.state.value.busy }
        assertTrue(c.ui.locked.value); assertFalse(c.session.current.registered)
        assertEquals("no face is kept", null, runBlocking { c.faces.load() })
        assertEquals("01710000000", account().phone)
        assertEquals(AuthStep.ACTIVATE, step)
    }

    @Test fun `a phone without a screen lock can't activate`() {
        bio.result = BiometricResult.Failed(Errors.BIOMETRIC_NOT_SET)
        scanTo(AuthStep.ACTIVATE); vm.next()
        until { vm.state.value.error != null }
        assertEquals(Errors.BIOMETRIC_NOT_SET, vm.state.value.error)
        assertFalse(c.session.current.registered)
    }

    @Test fun `log out, then log in needs the right number and the fingerprint`() {
        scanTo(AuthStep.ACTIVATE); vm.next(); until { c.session.current.loggedIn }
        runBlocking { c.session.logOut() }; c.ui.locked.value = true
        vm.begin(true); assertEquals(AuthStep.LOGIN, step)
        vm.onSpoken("01722222222"); vm.next(); until { vm.state.value.error != null }
        assertEquals("NO_ACCOUNT", vm.state.value.error!!.code); assertEquals(1, bio.calls); assertTrue(c.ui.locked.value)
        vm.onSpoken("01711111111"); vm.onSpoken("হ্যাঁ"); until { !c.ui.locked.value }
        assertEquals(2, bio.calls); assertTrue(c.session.current.loggedIn)
    }

    @Test fun `log in by face, without a number or the fingerprint`() {
        vm.faceLogin(true); vm.onRecognised()
        assertTrue("nobody is registered yet", c.ui.locked.value)
        vm.faceLogin(false)
        scanTo(AuthStep.ACTIVATE); vm.next(); until { c.session.current.loggedIn }
        runBlocking { c.session.logOut() }; c.ui.locked.value = true
        vm.begin(true); vm.onRecognised()
        assertTrue("only counts while the face is being checked", c.ui.locked.value)
        vm.onSpoken("মুখ দেখিয়ে"); until { vm.state.value.faceLogin }
        vm.onRecognised(); until { !c.ui.locked.value }
        assertEquals(1, bio.calls)
    }

    @Test fun `face login stops after five refusals until the owner uses the phone's lock`() = runBlocking {
        c.faces.save(FACE); assertTrue(c.faces.ready.first())
        repeat(5) { c.faces.refused() }
        assertFalse(c.faces.ready.first()); assertTrue(c.faces.enrolled.first())
        c.faces.forgive(); assertTrue(c.faces.ready.first())
        c.faces.clear(); assertFalse(c.faces.enrolled.first())
    }

    @Test fun `resetting the sample data keeps who registered`() {
        scanTo(AuthStep.ACTIVATE); vm.next(); until { c.session.current.loggedIn }
        runBlocking { c.account.resetDemo(keepOwner = true) }
        assertEquals("Demo Rahman", account().nameEn); assertEquals("01711111111", account().phone)
    }

    @Test fun `bad details are explained and spoken`() {
        scanTo(AuthStep.DETAILS)
        vm.set(com.jumergeconflict.omnipay.ui.screens.auth.AuthField.BIRTH, "18/12/2008"); vm.next()
        assertEquals("TOO_YOUNG", vm.state.value.error!!.code); assertEquals(AuthStep.DETAILS, step)
        assertTrue(speech.spoken.last().contains("১৮"))
    }

    @Test fun `voice can go back, repeat and switch language`() {
        vm.onSpoken("new account"); vm.onSpoken("yes"); vm.onSpoken("go back"); assertEquals(AuthStep.CONSENT, step)
        val turn = vm.state.value.turn; vm.onSpoken("আবার বলো"); assertEquals(turn + 1, vm.state.value.turn)
        vm.onSpoken("English please"); until { c.settings.current.language == Lang.EN }
    }

    @Test fun `the assistant ignores speech while signed out`() {
        val assistant = com.jumergeconflict.omnipay.ui.screens.assistant.AssistantViewModel(c)
        (c.speechInput.state as kotlinx.coroutines.flow.MutableStateFlow<SpeechState>).value = SpeechState.Result("01711111111")
        assertTrue(assistant.state.value.items.isEmpty())
    }

    private fun scanTo(to: AuthStep) {
        vm.go(AuthStep.PHONE); vm.onSpoken("01711111111"); vm.next(); vm.onNid(CARD)
        if (to == AuthStep.DETAILS) return
        vm.next(); vm.onFaceDone(FACE)
        assertEquals(to, step)
    }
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
}
