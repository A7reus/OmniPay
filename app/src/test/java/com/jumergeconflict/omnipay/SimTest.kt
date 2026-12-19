package com.jumergeconflict.omnipay

import android.Manifest
import android.app.Application
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.jumergeconflict.omnipay.data.repo.Session
import com.jumergeconflict.omnipay.navigation.OmniPayRoot
import com.jumergeconflict.omnipay.security.SimProof
import com.jumergeconflict.omnipay.security.SimView
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val ME = "01711111111"

class SimProofTest {
    private val gp = "01711111111"

    @Test fun `Android saying the number is enough, but only when OmniPay may look`() {
        val sims = FakeSims(number = gp)
        assertEquals(1, SimProof(sims).quick(gp))
        assertNull(SimProof(sims).quick("01811111111"))
        sims.allowed = false
        assertNull(SimProof(sims).quick(gp))
    }

    @Test fun `the check goes from the SIMs of the number's operator and has to come back`() = runBlocking {
        val sims = FakeSims(number = null, sims = mapOf(3 to "47002", 7 to "47001"))
        assertEquals(SimProof.Result.Ok(7), SimProof(sims).byMessage(gp))
        assertEquals(listOf(7) to gp, sims.sent.single())
        sims.comesBack = { false }
        assertEquals(SimProof.Result.NotArrived, SimProof(sims).byMessage(gp))
    }

    @Test fun `with no SIM of that operator, it goes from all of them`() = runBlocking {
        val sims = FakeSims(number = null, sims = mapOf(3 to "47002", 4 to null))
        assertEquals(SimProof.Result.Ok(4), SimProof(sims).byMessage("01511111111"))
        assertEquals(listOf(3, 4), sims.sent.single().first)
    }

    @Test fun `the check only counts when it comes from the number itself`() = runBlocking {
        val sims = FakeSims(number = null, from = { "+8801999999999" })
        assertEquals(SimProof.Result.NotArrived, SimProof(sims).byMessage(gp))
        sims.from = { "+880" + it.drop(1) }
        assertEquals(SimProof.Result.Ok(1), SimProof(sims).byMessage(gp))
    }

    @Test fun `with two SIMs on one operator, the one with the number is found even when Android doesn't say`() = runBlocking {
        val sims = FakeSims(number = null, sims = mapOf(3 to "47001", 7 to "47001"))
        sims.holder = 3
        sims.saysSim = false
        assertEquals(SimProof.Result.Ok(3), SimProof(sims).byMessage(gp))
        sims.holder = 7
        assertEquals(SimProof.Result.Ok(7), SimProof(sims).byMessage(gp))
    }

    @Test fun `nothing is sent without permission`() = runBlocking {
        val sims = FakeSims(number = null, canText = false)
        assertEquals(SimProof.Result.NotAllowed, SimProof(sims).byMessage(gp))
        assertTrue(sims.sent.isEmpty())
    }

    @Test fun `the account's SIM has to be in a phone that has a working SIM`() {
        assertTrue(SimView(true, setOf(1, 2)).holds(2))
        assertFalse(SimView(true, setOf(1)).holds(2))
        assertFalse(SimView(true, setOf(1)).holds(null))
        assertFalse("OmniPay may not look", SimView(true, null).holds(1))
        assertFalse(SimView(false, setOf(1)).holds(1))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h914dp")
class SimScreenTest {
    @get:Rule val rule = createComposeRule()
    private val sims = FakeSims()
    private val server = FakeIdentity().apply { people[ME] = FakeIdentity.Person("Rahim", "7890", PIN, FACE) }

    private fun await(text: String) = rule.waitUntil(5_000) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    private fun loggedIn(sim: Int?) = testContainer(null, identity = server, sims = sims).also { c ->
        runBlocking { server.here = server.people[ME]; c.account.open(); c.session.save(Session(true, true, "7890", sim = sim)); c.ui.locked.value = false }
    }

    @Test fun `without a SIM nothing opens, not even sign-up`() {
        sims.present = false
        val c = testContainer(sims = sims)
        rule.setContent { OmniPayRoot(c) }
        await("SIM কার্ড নেই")
        assertTrue(rule.onAllNodes(hasText("লগ ইন করুন")).fetchSemanticsNodes().isEmpty())
        sims.present = true
        await("লগ ইন করুন")
    }

    @Test fun `taking the account's SIM out closes the app until it is back`() {
        val c = loggedIn(sim = 1)
        rule.setContent { OmniPayRoot(c) }
        rule.waitForIdle(); assertFalse(c.ui.locked.value)
        sims.sims = mapOf(2 to "47003"); sims.number = null
        await("অন্য অ্যাকাউন্টে লগ ইন করুন")
        assertTrue(c.ui.locked.value)
        sims.sims = mapOf(1 to "47001")
        await("আপনার ৫ সংখ্যার OmniPay PIN দিন") // back, and the owner has to show it's them
    }

    @Test fun `an account from before SIM checks proves its SIM by the check message`() {
        sims.number = null
        val c = loggedIn(sim = null)
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(
            Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS, Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS,
        )
        rule.setContent { OmniPayRoot(c) }
        await("যাচাইয়ের মেসেজ পাঠান")
        assertTrue(c.ui.locked.value)
        rule.onNodeWithText("যাচাইয়ের মেসেজ পাঠান").performScrollTo().performClick()
        rule.waitUntil(5_000) { c.session.current.sim == 1 }
        assertEquals(listOf(1) to ME, sims.sent.single())
        await("আপনার ৫ সংখ্যার OmniPay PIN দিন")
    }
}
