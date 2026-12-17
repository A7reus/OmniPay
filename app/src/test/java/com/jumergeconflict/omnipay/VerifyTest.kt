package com.jumergeconflict.omnipay

import android.app.Application
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.repo.BiometricMethod
import com.jumergeconflict.omnipay.data.repo.Session
import com.jumergeconflict.omnipay.navigation.OmniPayRoot
import com.jumergeconflict.omnipay.security.BiometricResult
import com.jumergeconflict.omnipay.security.Profile
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.security.Signed
import com.jumergeconflict.omnipay.ui.screens.auth.VerifyModel
import com.jumergeconflict.omnipay.ui.screens.auth.VerifyModel.Way
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val ME = "01711111111"
private val STRANGER = FloatArray(192) { if (it == 1) 1f else 0f }

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class VerifyModelTest {
    private val server = FakeIdentity().apply { people[ME] = FakeIdentity.Person("Rahim", "7890", PIN, FACE, "key") }
    private val sensor = FakeSensor(SensorState.READY)
    private val c = testContainer(null, identity = server, sensor = sensor)
    private var opened: Profile? = null
    private var gone: AppError? = null
    private fun model(session: Session = Session(true, true, "7890", face = true, fingerprint = true), known: Boolean = true, approves: String? = null, strong: Boolean = false): VerifyModel {
        runBlocking { c.session.save(session) }
        return VerifyModel(c, ME, known, approves, strong, { opened = it }, { gone = it })
    }

    @Test fun `the face is tried first and opens the app by itself`() = runBlocking {
        val m = model()
        assertEquals(Way.FACE, m.way)
        m.face(List(5) { FACE })
        assertEquals("Rahim", opened!!.name); assertEquals(0, sensor.prompts); assertEquals(listOf("Face"), server.asked)
    }

    @Test fun `a large payment goes to the fingerprint or the PIN, never the face`() = runBlocking {
        val m = model(approves = "a1", strong = true)
        assertTrue(m.fingerFirst); assertEquals(Way.PIN, m.way); assertFalse(m.offerFace)
        m.fingerprint("", "", ""); m.pin(PIN)
        assertEquals(listOf("a1", "a1"), server.approved)
        assertFalse(model(Session(true, true, "7890", face = true), strong = true).fingerFirst)
    }

    @Test fun `some bad frames don't refuse the owner`() = runBlocking {
        model().face(List(4) { STRANGER } + List(4) { FACE })
        assertTrue(opened != null)
    }

    @Test fun `after three refusals it asks for the PIN, never the phone's lock or the fingerprint`() = runBlocking {
        val m = model()
        repeat(2) { m.face(List(5) { STRANGER }); assertEquals(Way.FACE, m.way) }
        m.face(List(5) { STRANGER })
        assertEquals(Way.PIN, m.way); assertEquals("FACE_NOT_MATCHED", m.error!!.code); assertEquals(0, sensor.prompts); assertNull(opened)
        m.pin("00000"); assertEquals("WRONG_PIN", m.error!!.code); assertNull(opened)
        m.pin(PIN); assertTrue(opened != null)
    }

    @Test fun `the fingerprint works, and is only asked for first when that was chosen`() = runBlocking {
        c.settings.update { it.copy(biometricMethod = BiometricMethod.FINGERPRINT) }
        val m = model()
        assertTrue(m.fingerFirst); assertEquals(Way.PIN, m.way)
        sensor.result = Signed.Cancelled; m.fingerprint("", "", ""); assertNull(opened); assertNull(m.error)
        sensor.result = null; m.fingerprint("", "", ""); assertTrue(opened != null)
    }

    @Test fun `a lost fingerprint key turns the fingerprint off`() = runBlocking {
        val m = model(); sensor.result = Signed.KeyLost
        m.fingerprint("", "", "")
        assertFalse(c.session.current.fingerprint); assertFalse(m.canFinger); assertEquals(Way.PIN, m.way)
    }

    @Test fun `a new phone offers no fingerprint, and the PIN works when there is no face`() = runBlocking {
        server.people[ME]!!.face = null
        val m = model(Session(), known = false)
        assertFalse(m.canFinger); assertEquals(Way.FACE, m.way)
        m.face(List(5) { FACE }); assertEquals(Way.PIN, m.way); assertEquals("FACE_OFF", m.error!!.code)
        m.pin(PIN); assertFalse(opened!!.face)
    }

    @Test fun `no server means no entry`() = runBlocking {
        server.online = false
        val m = model()
        m.face(List(5) { FACE }); assertEquals("NO_SERVER", m.error!!.code)
        m.pin(PIN); m.fingerprint("", "", "")
        assertNull(opened)
    }

    @Test fun `a deleted account is noticed`() = runBlocking {
        server.people.clear()
        model().pin(PIN)
        assertEquals("NO_ACCOUNT", gone!!.code); assertNull(opened)
    }

    @Test fun `locking the app by hand waits for the owner to act`() {
        c.ui.lock()
        assertEquals(Way.PIN, model().way)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h914dp")
class VerifyScreenTest {
    @get:Rule val rule = createComposeRule()
    private val server = FakeIdentity().apply { people[ME] = FakeIdentity.Person("Rahim", "7890", PIN, FACE) }
    private val c = testContainer(null, identity = server).also { c -> runBlocking { server.here = server.people[ME]; c.account.open(); c.session.save(Session(true, true, "7890")) } }

    private fun await(text: String) = rule.waitUntil(5_000) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    private fun type(digits: String) = digits.forEach { d -> rule.onNodeWithContentDescription("${'০' + (d - '0')}").performScrollTo().performClick() }

    @Test fun `the PIN opens the app, then approves a payment`() {
        rule.setContent { OmniPayRoot(c) }
        await("আপনার ৫ সংখ্যার OmniPay PIN দিন")
        type("11223"); await("PIN ঠিক হয়নি। আর ৪ বার চেষ্টা করতে পারবেন।")
        assertTrue(c.ui.locked.value)
        type(PIN); rule.waitUntil(5_000) { !c.ui.locked.value }

        val answer = CoroutineScope(Dispatchers.Unconfined).async { c.biometrics.authenticate("পেমেন্ট ভেরিফাই করুন", "Rahim · ৳৫০০") }
        await("Rahim · ৳৫০০")
        rule.onNodeWithText("বাতিল").performScrollTo().performClick(); rule.waitUntil(5_000) { answer.isCompleted }
        assertEquals(BiometricResult.Cancelled, runBlocking { answer.await() })

        val second = CoroutineScope(Dispatchers.Unconfined).async { c.biometrics.authenticate("পেমেন্ট ভেরিফাই করুন", "Rahim · ৳৬০০") }
        await("Rahim · ৳৬০০"); assertFalse(second.isCompleted)
        type(PIN); rule.waitUntil(5_000) { second.isCompleted }
        assertEquals(BiometricResult.Success, runBlocking { second.await() })
    }
}
