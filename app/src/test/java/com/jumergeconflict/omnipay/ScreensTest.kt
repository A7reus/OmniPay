package com.jumergeconflict.omnipay

import android.app.Application
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.jumergeconflict.omnipay.data.repo.ColorVision
import com.jumergeconflict.omnipay.data.repo.Session
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.ui.components.HeldTouch
import com.jumergeconflict.omnipay.ui.components.hideMoney
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.performTouchInput
import com.jumergeconflict.omnipay.ui.screens.notifications.NotificationsScreen
import com.jumergeconflict.omnipay.ui.screens.activities.ActivitiesScreen
import com.jumergeconflict.omnipay.ui.screens.home.HomeScreen
import com.jumergeconflict.omnipay.ui.screens.settings.AccountScreen
import com.jumergeconflict.omnipay.ui.screens.settings.SettingsScreen
import com.jumergeconflict.omnipay.ui.theme.OmniPayTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h914dp")
class ScreensTest {
    @get:Rule val rule = createComposeRule()
    private val c = testContainer(FakeBiometrics())
    private fun wait(text: String) = rule.waitUntil(5_000) { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    private fun state(value: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

    @Test fun `the balance stays hidden until it is tapped, and the name opens the account`() {
        val opened = mutableListOf<Screen>()
        rule.setContent { OmniPayTheme { HomeScreen(c) { opened += it } } }
        wait("ডেমো")
        val slider = rule.onNodeWithContentDescription("বর্তমান ব্যালান্স")
        slider.assert(state("টেনে ব্যালান্স দেখুন"))
        slider.performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("৳১২,৪৫০.৭৫").assertExists()
        rule.onNodeWithContentDescription("ব্যালান্স লুকান").performClick(); rule.waitForIdle()
        slider.assert(state("টেনে ব্যালান্স দেখুন"))
        slider.performTouchInput { swipeRight() }; rule.waitForIdle()
        rule.onNodeWithContentDescription("৳১২,৪৫০.৭৫").assertExists()
        rule.runOnIdle { c.left(0) }; rule.waitForIdle()
        slider.assert(state("টেনে ব্যালান্স দেখুন"))
        rule.onNode(hasText("ডেমো", substring = true)).performClick()
        assertEquals(listOf(Screen.ACCOUNT), opened)
    }

    @Test fun `Activity always shows its amounts`() {
        rule.setContent { OmniPayTheme { ActivitiesScreen(c) {} } }
        wait("৳")
        rule.onNodeWithContentDescription("টাকার অঙ্ক দেখান").assertDoesNotExist()
    }

    @Test fun `notifications always show their amounts`() {
        rule.setContent { OmniPayTheme { NotificationsScreen(c) {} } }
        wait("আব্বু আপনাকে ৳৩,০০০ পাঠিয়েছেন")
        rule.onNodeWithContentDescription("টাকার অঙ্ক দেখান").assertDoesNotExist()
    }

    @Test fun `colours and movement are chosen in Settings`() {
        rule.setContent { OmniPayTheme { SettingsScreen(c) {} } }
        ColorVision.entries.forEach { rule.onNodeWithText(it.bn).performScrollTo() }
        rule.onNodeWithText("সবুজ কম দেখি").performScrollTo().performClick()
        rule.waitUntil(5_000) { c.settings.current.colorVision == ColorVision.DEUTAN }
        rule.onNodeWithText("কম নড়াচড়া").performScrollTo().performClick()
        rule.waitUntil(5_000) { c.settings.current.reducedMotion }
    }

    @Test fun `the account has the ways in and the way out`() {
        runBlocking { c.session.save(Session(registered = true, loggedIn = true, nidLast4 = "7890", face = true)) }
        rule.setContent { OmniPayTheme { AccountScreen(c, {}) {} } }
        wait("৭৮৯০")
        listOf("মুখ", "PIN বদলান", "লগ আউট", "অ্যাকাউন্ট মুছুন").forEach { rule.onNodeWithText(it).performScrollTo() }
    }

    @Test fun `only amounts are taken out of a sentence`() {
        assertEquals("রহিম লুকানো পাঠিয়েছেন, ৩টায়।", hideMoney("রহিম ৳১,২৫০.৫০ পাঠিয়েছেন, ৩টায়।", "লুকানো"))
        assertEquals("Your balance is hidden. Send to 01712345678.", hideMoney("Your balance is ৳12,450.75. Send to 01712345678.", "hidden"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun `a quick tap looks pressed for long enough to see`() = runTest {
        var now = 0L
        val touch = HeldTouch(this) { now * 1_000_000 }
        val seen = mutableListOf<Interaction>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { touch.interactions.collect { seen += it } }
        val quick = PressInteraction.Press(Offset.Zero)
        touch.tryEmit(quick); now = 40; touch.tryEmit(PressInteraction.Release(quick)); runCurrent()
        assertEquals("still pressed", 1, seen.size)
        advanceTimeBy(121); runCurrent(); assertEquals(2, seen.size)
        val long = PressInteraction.Press(Offset.Zero)
        touch.tryEmit(long); now += 500; touch.tryEmit(PressInteraction.Release(long)); runCurrent()
        assertEquals("a long press ends at once", 4, seen.size)
    }

    @Test fun `all services lists every feature and opens it`() {
        val opened = mutableListOf<Screen>()
        rule.setContent { OmniPayTheme { com.jumergeconflict.omnipay.ui.screens.everyday.ServicesScreen(c, { opened += it }) {} } }
        wait("একসাথে কয়েকজনকে")
        rule.onNode(hasText("লিমিট")).performScrollTo().performClick()
        assertEquals(listOf(Screen.LIMITS), opened)
    }

    @Test fun `a group send starts with choosing at least two people`() {
        rule.setContent { OmniPayTheme { com.jumergeconflict.omnipay.ui.screens.everyday.GroupSendScreen(c, {}) {} } }
        wait("করিম")
        rule.onNode(hasText("করিম")).performClick()
        rule.onNode(hasText("জনকে পাঠান", substring = true)).assertIsNotEnabled()
        rule.onNode(hasText("ফাতেমা")).performClick()
        rule.onNode(hasText("জনকে পাঠান", substring = true)).assertIsEnabled().performClick()
        wait("প্রত্যেককে কত")
    }

    @Test fun `repeating payments say they never pay by themselves`() {
        rule.setContent { OmniPayTheme { com.jumergeconflict.omnipay.ui.screens.everyday.SchedulesScreen(c, {}) {} } }
        wait("নিজে থেকে যাবে না")
        rule.onNode(hasText("নতুন নিয়মিত পেমেন্ট")).assertExists()
    }
}
