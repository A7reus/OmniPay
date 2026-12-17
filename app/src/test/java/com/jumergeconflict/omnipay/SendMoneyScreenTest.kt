package com.jumergeconflict.omnipay

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.jumergeconflict.omnipay.ui.screens.send.SendMoneyScreen
import com.jumergeconflict.omnipay.ui.theme.OmniPayTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The manual send-money flow end to end, with only the biometric sensor and speech faked. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h914dp")
class SendMoneyScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `pick, type, confirm, verify, succeed`() {
        val bio = FakeBiometrics()
        val c = testContainer(bio)
        runBlocking { c.account.get() }
        rule.setContent { OmniPayTheme { SendMoneyScreen(c, {}, {}) } }

        rule.waitUntil(5_000) { rule.onAllNodes(hasText("করিম")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("করিম").performClick()
        listOf("৫", "০", "০").forEach { rule.onNodeWithContentDescription(it).performClick() }
        rule.onNodeWithText("৳৫০০").assertIsDisplayed()
        rule.onNodeWithText("পরের ধাপ").performScrollTo().performClick()

        rule.waitUntil(5_000) { rule.onAllNodes(hasText("কনফার্ম")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, bio.calls)
        assertEquals(12_450_75, runBlocking { c.account.balance() })
        rule.onNodeWithText("কনফার্ম").performScrollTo().performClick()

        rule.waitUntil(5_000) { rule.onAllNodes(hasText("সফল হয়েছে!")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, bio.calls)
        assertEquals(11_950_75, runBlocking { c.account.balance() })
    }
}
