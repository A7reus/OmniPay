package com.jumergeconflict.omnipay

import android.app.Application
import com.jumergeconflict.omnipay.data.repo.ColorVision
import com.jumergeconflict.omnipay.agent.PendingAction
import com.jumergeconflict.omnipay.agent.ToolDeclarations
import com.jumergeconflict.omnipay.agent.ToolResult
import com.jumergeconflict.omnipay.agent.TurnContext
import com.jumergeconflict.omnipay.data.AgentKind
import com.jumergeconflict.omnipay.data.AgentPermission
import com.jumergeconflict.omnipay.data.repo.BiometricMethod
import com.jumergeconflict.omnipay.data.repo.Contrast
import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.security.BiometricResult
import com.jumergeconflict.omnipay.util.Lang
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ToolExecutorTest {
    private val bio = FakeBiometrics()
    private val c = testContainer(bio)
    private val events = mutableListOf<UiEvent>()

    @Before fun setUp() {
        c.scope.launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) { c.ui.events.collect { events += it } }
        runBlocking { c.account.get() } // seeds
    }

    private fun run(name: String, args: String = "{}", turn: TurnContext = TurnContext(false)): ToolResult =
        runBlocking { c.tools.execute(name, Json.parseToJsonElement(args).jsonObject, turn) }

    private fun ok(name: String, args: String = "{}", turn: TurnContext = TurnContext(false)) =
        run(name, args, turn).also { assertTrue("$name: ${it.error}", it.ok) }

    private fun error(name: String, args: String = "{}", turn: TurnContext = TurnContext(false)) = run(name, args, turn).error?.code
    private fun ToolResult.str(key: String) = data.getValue(key).jsonPrimitive.content
    private fun balance() = runBlocking { c.account.balance() }

    @Test fun `every declared tool has a handler and no future tool is declared`() {
        val declared = ToolDeclarations.all.map { it.jsonObject.getValue("name").jsonPrimitive.content }
        assertEquals(declared.toSet(), c.tools.toolNames)
        assertEquals(declared.size, declared.toSet().size)
        listOf("get_fraud_alerts", "get_credit_score", "get_account_health", "prepare_bill_payment").forEach { assertFalse(it in declared) }
        assertEquals("UNKNOWN_TOOL", error("get_credit_score"))
    }

    @Test fun navigation() {
        ok("navigate_to", """{"screen":"settings"}""")
        ok("go_back")
        ok("open_more_menu")
        assertEquals(listOf("Navigate(screen=SETTINGS)", "Back", "Navigate(screen=HOME)"), events.map { it.toString() })
        assertTrue(c.ui.moreExpanded.value)
        assertEquals("INVALID_ARGUMENT", error("navigate_to", """{"screen":"casino"}"""))
        assertEquals("INVALID_ARGUMENT", error("navigate_to"))
    }

    @Test fun voice() {
        ok("start_voice_listening"); ok("stop_voice_listening"); ok("switch_to_text_input")
        assertEquals(listOf(UiEvent.StartListening, UiEvent.StopListening, UiEvent.TextInput), events)
        c.ui.screenSummary.value = "হোম"
        assertEquals("হোম", ok("read_screen_aloud").str("summary"))
        ok("set_speech_rate", """{"rate":"1.5"}""")
        assertEquals(1.5f, c.settings.current.speechRate)
        assertEquals("OUT_OF_RANGE", error("set_speech_rate", """{"rate":5}"""))
        assertEquals("INVALID_ARGUMENT", error("set_speech_rate"))
        ok("set_voice_language", """{"language":"en"}""")
        assertEquals(Lang.EN to Lang.BN, c.settings.current.voiceLanguage to c.settings.current.language)
        assertEquals("INVALID_ARGUMENT", error("set_voice_language", """{"language":"fr"}"""))
    }

    @Test fun account() {
        val r = ok("get_balance")
        assertEquals(12450.75, r.data.getValue("balance").jsonPrimitive.double, 0.0)
        assertEquals("৳১২,৪৫০.৭৫", r.str("balance_text"))
        assertEquals("01710000000", ok("get_account_info").str("phone"))
    }

    @Test fun transactions() {
        assertEquals(5, ok("get_recent_transactions").data.getValue("count").jsonPrimitive.int)
        assertEquals(15, ok("get_recent_transactions", """{"limit":99}""").data.getValue("count").jsonPrimitive.int)
        assertEquals(3, ok("search_transactions", """{"type":"recharge"}""").data.getValue("count").jsonPrimitive.int)
        assertEquals(1, ok("search_transactions", """{"query":"করিম"}""").data.getValue("count").jsonPrimitive.int)
        assertEquals(2, ok("search_transactions", """{"min_amount":3000}""").data.getValue("count").jsonPrimitive.int)
        assertEquals(0, ok("search_transactions", """{"date_to":"2001-01-01"}""").data.getValue("count").jsonPrimitive.int)
        assertEquals("INVALID_ARGUMENT", error("search_transactions", """{"date_from":"yesterday"}"""))
        assertEquals("INVALID_ARGUMENT", error("search_transactions", """{"type":"loan"}"""))
        ok("get_transaction_details", """{"transaction_id":"txn7k2m15"}""")
        assertEquals("TRANSACTION_NOT_FOUND", error("get_transaction_details", """{"transaction_id":"TXN0"}"""))
        assertEquals(2, ok("read_transactions_aloud", """{"transaction_ids":["TXN7K2M15","TXN7K2M01"]}""").data.getValue("count").jsonPrimitive.int)
        assertEquals("TRANSACTION_NOT_FOUND", error("read_transactions_aloud", """{"transaction_ids":[]}"""))
    }

    @Test fun contacts() {
        val both = ok("find_contact", """{"name_or_number":"রহিম"}""")
        assertTrue(both.data.getValue("ambiguous").jsonPrimitive.boolean)
        assertEquals(2, both.data.getValue("contacts").jsonArray.size)
        assertFalse(ok("find_contact", """{"name_or_number":"Karim"}""").data.getValue("ambiguous").jsonPrimitive.boolean)
        assertEquals("CONTACT_NOT_FOUND", error("find_contact", """{"name_or_number":"জামাল"}"""))
        assertEquals(8, ok("get_saved_contacts").data.getValue("contacts").jsonArray.size)
    }

    @Test fun `send money needs a yes from a later turn and biometrics`() {
        val turn = TurnContext(userSaidYes = true)
        val id = ok("prepare_send_money", """{"recipient":"c2","amount":"৫০০"}""", turn).str("transaction_draft_id")
        assertEquals(PendingAction.Pay(id), c.pending.current.value)
        assertEquals(12_450_75, balance())

        val args = """{"transaction_draft_id":"$id"}"""
        // Same turn: the user hasn't heard the draft yet, whatever the model claims.
        assertEquals("CONFIRMATION_REQUIRED", error("confirm_transaction", args, turn))
        assertEquals("CONFIRMATION_REQUIRED", error("confirm_transaction", args, TurnContext(false)))
        assertEquals(0, bio.calls)

        bio.result = BiometricResult.Cancelled
        assertEquals("BIOMETRIC_CANCELLED", error("confirm_transaction", args, TurnContext(true)))
        assertEquals(12_450_75, balance())

        bio.result = BiometricResult.Success
        ok("confirm_transaction", args, TurnContext(true))
        assertEquals(11_950_75, balance())
        assertEquals("রহিম উদ্দিন", runBlocking { c.txns.all().first().nameBn })
        assertEquals("DRAFT_NOT_FOUND", error("confirm_transaction", args, TurnContext(true)))
    }

    @Test fun `send money errors`() {
        assertEquals("AMBIGUOUS_RECIPIENT", error("prepare_send_money", """{"recipient":"রহিম","amount":500}"""))
        assertEquals("CONTACT_NOT_FOUND", error("prepare_send_money", """{"recipient":"জামাল","amount":500}"""))
        assertEquals("INVALID_NUMBER", error("prepare_send_money", """{"recipient":"0171","amount":500}"""))
        assertEquals("INVALID_AMOUNT", error("prepare_send_money", """{"recipient":"c2"}"""))
        assertEquals("INVALID_AMOUNT", error("prepare_send_money", """{"recipient":"c2","amount":-5}"""))
        assertEquals("INSUFFICIENT_BALANCE", error("prepare_send_money", """{"recipient":"c2","amount":20000}"""))
        assertEquals("LIMIT_EXCEEDED", error("prepare_send_money", """{"recipient":"c2","amount":25001}"""))
        assertEquals("SELF_TRANSFER", error("prepare_send_money", """{"recipient":"01710000000","amount":5}"""))
        assertEquals("DRAFT_NOT_FOUND", error("cancel_transaction", """{"transaction_draft_id":"nope"}"""))
    }

    @Test fun `cancel removes the draft`() {
        val id = ok("prepare_send_money", """{"recipient":"01990000000","amount":10}""").str("transaction_draft_id")
        ok("cancel_transaction", """{"transaction_draft_id":"$id"}""")
        assertEquals(null, c.pending.current.value)
        assertEquals("DRAFT_NOT_FOUND", error("confirm_transaction", """{"transaction_draft_id":"$id"}""", TurnContext(true)))
    }

    @Test fun recharge() {
        val r = ok("prepare_mobile_recharge", """{"phone_number":"me","amount":100}""")
        assertEquals("01710000000", r.str("phone"))
        ok("confirm_transaction", """{"transaction_draft_id":"${r.str("transaction_draft_id")}"}""", TurnContext(true))
        assertEquals(12_350_75, balance())
        assertEquals("RECHARGE_LIMIT", error("prepare_mobile_recharge", """{"phone_number":"me","amount":5}"""))
        assertEquals("INVALID_NUMBER", error("prepare_mobile_recharge", """{"phone_number":"12","amount":50}"""))
    }

    @Test fun qr() {
        ok("open_qr_scanner")
        ok("prepare_qr_payment", """{"qr_data":"omnipay://pay?to=01510000105&name=Sumi&amount=250"}""")
        assertEquals("AMOUNT_REQUIRED", error("prepare_qr_payment", """{"qr_data":"omnipay://pay?to=01510000105&name=Sumi"}"""))
        ok("prepare_qr_payment", """{"qr_data":"omnipay://pay?to=01510000105&name=Sumi","amount":80}""")
        assertEquals("INVALID_QR", error("prepare_qr_payment", """{"qr_data":"https://example.com"}"""))
    }

    @Test fun biometrics() {
        ok("request_biometric_verification", """{"method":"face","purpose":"test"}""")
        bio.result = BiometricResult.Cancelled
        assertEquals("BIOMETRIC_CANCELLED", error("request_biometric_verification", """{"method":"face","purpose":"test"}"""))
        ok("get_biometric_status")
        ok("set_biometric_method", """{"method":"face"}""")
        assertEquals(BiometricMethod.FACE, c.settings.current.biometricMethod)
        assertEquals("INVALID_ARGUMENT", error("set_biometric_method", """{"method":"iris"}"""))
    }

    @Test fun `agents need consent and biometrics`() = runBlocking {
        ok("list_connected_agents")
        assertEquals("NOT_CONNECTED", error("set_agent_permissions", """{"agent":"grokbot","permissions":["view_balance"]}"""))
        ok("connect_agent", """{"agent":"grokbot"}""")
        assertFalse(c.agents.get(AgentKind.GROKBOT).connected)
        assertEquals(PendingAction.ConnectAgent(AgentKind.GROKBOT), c.pending.current.value)

        bio.result = BiometricResult.Cancelled
        assertFalse(c.tools.connectAgent(AgentKind.GROKBOT).ok)
        assertFalse(c.agents.get(AgentKind.GROKBOT).connected)
        bio.result = BiometricResult.Success
        assertTrue(c.tools.connectAgent(AgentKind.GROKBOT).ok)
        assertTrue(c.agents.get(AgentKind.GROKBOT).connected)

        ok("set_agent_permissions", """{"agent":"grokbot","permissions":["view_balance"]}""")
        assertEquals(setOf(AgentPermission.VIEW_BALANCE), c.agents.get(AgentKind.GROKBOT).permissions)
        assertEquals("INVALID_ARGUMENT", error("set_agent_permissions", """{"agent":"grokbot","permissions":["steal"]}"""))
        ok("disconnect_agent", """{"agent":"grokbot"}""")
        assertFalse(c.agents.get(AgentKind.GROKBOT).connected)
        assertEquals("INVALID_ARGUMENT", error("connect_agent", """{"agent":"other"}"""))
        assertEquals("INVALID_ARGUMENT", error("disconnect_agent"))
    }

    @Test fun notifications() {
        assertEquals(2, ok("get_notifications").data.getValue("unread_count").jsonPrimitive.int)
        ok("mark_notifications_read")
        assertEquals(0, ok("get_notifications").data.getValue("unread_count").jsonPrimitive.int)
    }

    @Test fun settings() {
        ok("get_settings")
        ok("update_setting", """{"key":"high_contrast","value":true}""")
        assertEquals(Contrast.HIGH, c.settings.current.contrast)
        ok("update_setting", """{"key":"reduced_motion","value":true}"""); ok("update_setting", """{"key":"color_vision","value":"blue_weak"}""")
        assertTrue(c.settings.current.reducedMotion); assertEquals(ColorVision.TRITAN, c.settings.current.colorVision)
        assertEquals("INVALID_ARGUMENT", error("update_setting", """{"key":"color_vision","value":"purple"}"""))
        assertEquals("UNKNOWN_SETTING", error("update_setting", """{"key":"fake_biometrics","value":true}"""))
        assertEquals("INVALID_ARGUMENT", error("update_setting", """{"key":"speech_rate","value":"fast"}"""))
        ok("set_app_language", """{"language":"en"}""")
        assertEquals(Lang.EN, c.settings.current.voiceLanguage)
        assertEquals("৳12,450.75", ok("get_balance").str("balance_text"))
        assertEquals("INVALID_ARGUMENT", error("set_app_language", """{"language":"xx"}"""))
        ok("set_accessibility_mode", """{"enabled":true}""")
        assertTrue(c.settings.current.accessibilityMode)
        assertEquals("INVALID_ARGUMENT", error("set_accessibility_mode"))
    }

    @Test fun `lock, log out and support`() {
        c.ui.locked.value = false
        ok("lock_app")
        assertTrue(c.ui.locked.value)
        c.ui.locked.value = false
        ok("log_out")
        assertTrue(c.ui.locked.value)
        ok("contact_support", """{"issue":"help"}""")
    }
}
