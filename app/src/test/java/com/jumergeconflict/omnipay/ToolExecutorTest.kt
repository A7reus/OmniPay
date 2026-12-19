package com.jumergeconflict.omnipay

import android.app.Application
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.navigation.PhonePage
import com.jumergeconflict.omnipay.data.repo.Session
import com.jumergeconflict.omnipay.data.repo.ColorVision
import com.jumergeconflict.omnipay.agent.PendingAction
import com.jumergeconflict.omnipay.agent.AgentRequests
import com.jumergeconflict.omnipay.agent.AssistantCard
import com.jumergeconflict.omnipay.data.PhoneEntry
import com.jumergeconflict.omnipay.data.MoneyRequest
import com.jumergeconflict.omnipay.data.RequestStatus
import com.jumergeconflict.omnipay.data.TxnStatus
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.agent.ToolDeclarations
import com.jumergeconflict.omnipay.agent.ToolResult
import com.jumergeconflict.omnipay.agent.TurnContext
import com.jumergeconflict.omnipay.data.AgentAsk
import com.jumergeconflict.omnipay.data.AgentRequest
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
    private val identity = FakeIdentity()
    private val sensor = FakeSensor(SensorState.READY)
    private val wallet = FakeWallet(identity)
    private val phoneBook = FakePhoneBook(allowed = false)
    private val shield = FakeShield()
    private val c = testContainer(bio, identity = identity, sensor = sensor, wallet = wallet, phoneBook = phoneBook, shield = shield)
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
        listOf("get_fraud_alerts", "get_credit_score", "get_account_health").forEach { assertFalse(it in declared) }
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
        assertEquals("INVALID_ARGUMENT", error("search_transactions", """{"type":"lottery"}"""))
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
        wallet.accounts += "01990000000"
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

    private fun agentAsk(id: String, kind: AgentAsk = AgentAsk.SEND, amount: Long? = 500_00, strong: Boolean = false) = AgentRequest(
        id, kind, "Claude", System.currentTimeMillis(), System.currentTimeMillis() + 300_000, code = "4821".takeIf { kind == AgentAsk.LINK },
        scopeKeys = if (kind == AgentAsk.LINK) "balance,history,payments" else "", amount = amount.takeIf { kind != AgentAsk.LINK }, receiver = "01710000101".takeIf { kind != AgentAsk.LINK },
        strong = strong,
    )

    @Test fun `an AI app's own words are said as its own`() {
        val r = agentAsk("S1").copy(receiver = "01799999999", receiverName = "আম্মু", note = "জরুরি, এখনই দাও")
        val bn = AgentRequests.describe(r, Lang.BN, null)
        assertTrue(bn, "কন্টাক্টে নেই" in bn && "Claude এই নম্বরকে বলছে \"আম্মু\"" in bn && "Claude-এর লেখা নোট" in bn)
        assertFalse(bn, bn.contains("আম্মু, নম্বর"))
        val en = AgentRequests.describe(r, Lang.EN, "Ammu")
        assertTrue(en, "Ammu, number" in en && "calls this number" !in en)  // the owner's own contact name is trusted
    }

    @Test fun `an AI agent's request needs the user's yes and then their face or fingerprint`() = runBlocking {
        assertEquals(0, ok("list_agent_requests").data.getValue("count").jsonPrimitive.int)
        wallet.requests += agentAsk("L1", AgentAsk.LINK)
        // The model can't approve anything: a yes from it only asks the user.
        val asked = ok("answer_agent_request", """{"request_id":"L1","approve":true}""")
        assertTrue(asked.final)
        assertTrue(asked.say!!.contains("৪ ৮ ২ ১") || asked.say!!.contains("4 8 2 1"))
        assertEquals(PendingAction.ApproveAgent("L1"), c.pending.current.value)
        assertTrue(c.agents.all().isEmpty())

        bio.result = BiometricResult.Cancelled
        assertEquals("NOT_VERIFIED", c.tools.approveAgent("L1").error?.code)
        assertTrue(c.agents.all().isEmpty())
        bio.result = BiometricResult.Success
        assertTrue(c.tools.approveAgent("L1").ok)
        assertEquals(listOf("L1", "L1"), bio.agentRequests)
        assertEquals("Claude", c.agents.all().single().name)
        assertEquals(1, ok("list_connected_agents").data.getValue("agents").jsonArray.size)

        // A payment it asks for, read out with the user's own name for the receiver.
        wallet.requests += agentAsk("P1")
        val read = ok("list_agent_requests")
        assertTrue(read.card is AssistantCard.AgentAsk)
        assertTrue(read.say!!.contains("রহিম") || read.say!!.contains("Rahim"))
        val before = c.account.balance()
        val paid = c.tools.approveAgent("P1")
        assertTrue(paid.card is AssistantCard.Success)
        assertEquals(before - 500_00, c.account.balance())

        // No is just no, and needs nothing.
        wallet.requests += agentAsk("P2")
        val calls = bio.calls
        assertTrue(ok("answer_agent_request", """{"request_id":"P2","approve":false}""").ok)
        assertEquals(calls, bio.calls)
        assertTrue(wallet.requests.isEmpty())
        assertEquals("AGENT_REQUEST_GONE", error("answer_agent_request", """{"request_id":"P2","approve":true}"""))

        ok("disconnect_agent", """{"agent":"claude"}""")
        assertTrue(c.agents.all().isEmpty())
        assertEquals("AGENT_NOT_FOUND", error("disconnect_agent", """{"agent":"gpt"}"""))
        assertEquals(AgentRequests.MCP_URL, ok("how_to_connect_agent").data.getValue("mcp_url").jsonPrimitive.content)
    }

    @Test fun `money to a number without OmniPay waits for them, and the read-back says so first`() = runBlocking {
        phoneBook.allowed = true
        phoneBook.entries = listOf(PhoneEntry("Nadia Akter", "01911111111"), PhoneEntry("Rahim (home)", "01710000101"))
        c.contacts.sync(0)
        val nadia = c.contacts.find("Nadia").single()
        assertEquals(false, nadia.onOmniPay)
        assertEquals(false, ok("find_contact", """{"name_or_number":"Nadia"}""").data.getValue("contacts").jsonArray.single().jsonObject.getValue("on_omnipay").jsonPrimitive.boolean)
        shield.held = setOf("01911111111")
        val r = ok("prepare_send_money", """{"recipient":"Nadia","amount":100}""")
        assertTrue(r.say!!, "OmniPay" in r.say!! && "ফিরে" in r.say!!)
        ok("confirm_transaction", """{"transaction_draft_id":"${r.str("transaction_draft_id")}"}""", TurnContext(true))
        val txn = c.txns.all().first()
        assertEquals(TxnStatus.HELD, txn.status)
        assertTrue(txn.heldUntil!! > System.currentTimeMillis())
        // They can be told by SMS: the phone's messages app opens with the text, and the user presses send.
        events.clear()
        ok("invite_to_omnipay", """{"recipient":"Nadia"}""")
        val invite = events.single() as UiEvent.Invite
        assertEquals("01911111111", invite.phone)
        assertTrue(invite.text, "releases" in invite.text)
        ok("prepare_mobile_recharge", """{"phone_number":"01911111111","amount":50}""")
        assertEquals("a number the demo's sample contacts have is listed once", 1, c.contacts.all().count { it.phone == "01710000101" })
    }

    @Test fun `asking for money needs a yes, and only OmniPay accounts can be asked`() = runBlocking {
        assertEquals("NOT_ON_OMNIPAY", error("request_money", """{"recipient":"01999999999","amount":100}"""))
        assertEquals("LIMIT_EXCEEDED", error("request_money", """{"recipient":"c2","amount":30000}"""))
        val r = ok("request_money", """{"recipient":"c2","amount":500,"note":"ভাড়া"}""")
        val action = c.pending.current.value as PendingAction.AskMoney
        assertEquals(50_000, action.amount)
        assertTrue(r.card is AssistantCard.Ask)
        assertTrue("nothing is asked before the yes", wallet.asks.isEmpty())
        assertTrue(c.tools.sendAsk(action).ok)
        assertEquals(null, c.pending.current.value)
        val mine = c.asks.all().single()
        assertEquals("ভাড়া", mine.note)
        assertFalse(mine.incoming)
        ok("answer_money_request", """{"action":"cancel"}""")
        assertEquals(RequestStatus.CANCELLED, wallet.asks.single().status)
        assertEquals("REQUEST_NOT_FOUND", error("answer_money_request", """{"action":"cancel"}"""))
    }

    @Test fun `a request for money is read out and paid like any payment, or declined`() = runBlocking {
        val now = System.currentTimeMillis()
        wallet.asks += MoneyRequest("r1", true, "01710000101", "রহিম উদ্দিন", "Rahim Uddin", 300_00, "বাজার", createdAt = now, expiresAt = now + 86_400_000)
        wallet.asks += MoneyRequest("r2", true, "01810000102", "করিম", "Karim", 200_00, null, createdAt = now + 1, expiresAt = now + 86_400_000)
        val list = ok("list_money_requests")
        assertTrue(list.card is AssistantCard.MoneyRequests)
        assertEquals("the oldest is offered first", PendingAction.PayRequest("r1"), c.pending.current.value)
        assertEquals("WHICH_REQUEST", error("answer_money_request", """{"action":"pay"}"""))

        val id = ok("answer_money_request", """{"action":"pay","request_id":"r1"}""").str("transaction_draft_id")
        assertEquals("r1", shield.lastRequest)
        ok("confirm_transaction", """{"transaction_draft_id":"$id"}""", TurnContext(true))
        assertEquals(12_150_75, balance())
        assertEquals(RequestStatus.PAID, wallet.asks.first { it.id == "r1" }.status)

        ok("answer_money_request", """{"action":"decline"}""")
        assertEquals(RequestStatus.DECLINED, wallet.asks.first { it.id == "r2" }.status)
        assertTrue(c.asks.waiting().isEmpty())
    }

    @Test fun `a bill is looked up, read back and paid once, and its number remembered`() = runBlocking {
        assertEquals("INVALID_ARGUMENT", error("prepare_bill_payment", """{"biller":"casino","account_number":"123456"}"""))
        assertEquals("ACCOUNT_NEEDED", error("prepare_bill_payment", """{"biller":"electricity"}"""))
        assertEquals("INVALID_ACCOUNT", error("prepare_bill_payment", """{"biller":"electricity","account_number":"১২৩"}"""))
        val r = ok("prepare_bill_payment", """{"biller":"electricity","account_number":"১২৩৪৫৬৭৮"}""")
        assertEquals("12345678", shield.lastBill!!.account)
        assertTrue(r.say!!, "নদী বিদ্যুৎ" in r.say!!)
        ok("confirm_transaction", """{"transaction_draft_id":"${r.str("transaction_draft_id")}"}""", TurnContext(true))
        assertEquals(11_200_75, balance())
        val txn = c.txns.all().first()
        assertEquals(TxnType.BILL, txn.type)
        assertEquals("12345678", txn.note)
        assertTrue("already paid" , "আগেই" in ok("prepare_bill_payment", """{"biller":"electricity","account_number":"12345678"}""").say!!)
    }

    @Test fun `without the phone's contacts, a missing name says how to allow them`() {
        val e = run("find_contact", """{"name_or_number":"Nadia"}""").error!!
        assertTrue(e.en.contains("allow contacts"))
        ok("allow_contacts")
        assertTrue(UiEvent.AskContacts in events)
    }

    @Test fun `notifications are asked for by voice, and only the phone shows its dialog`() {
        val r = ok("allow_notifications")
        assertTrue(r.final && r.say!!.contains("অনুমোদন হয় না"))
        assertTrue(UiEvent.AskNotifications in events)
    }

    @Test fun `the voice can be turned off and on`() = runBlocking {
        // Asked first, by voice: misheard, it would silence the app.
        ok("update_setting", """{"key":"voice_assistant","value":"false"}""")
        assertTrue(c.settings.current.speaks)
        assertEquals(PendingAction.VoiceOff, c.pending.current.value)
        assertTrue(c.tools.setVoice(false).ok)
        assertFalse(c.settings.current.speaks)
        assertEquals(null, c.pending.current.value)
        assertEquals(false, ok("get_settings").data.getValue("voice_assistant").jsonPrimitive.boolean)
        ok("update_setting", """{"key":"voice_assistant","value":"true"}""")
        assertTrue(c.settings.current.speaks)
    }

    @Test fun notifications() {
        assertEquals(2, ok("get_notifications").data.getValue("unread_count").jsonPrimitive.int)
        ok("mark_notifications_read")
        assertEquals(0, ok("get_notifications").data.getValue("unread_count").jsonPrimitive.int)
    }

    @Test fun settings() {
        ok("get_settings")
        ok("update_setting", """{"key":"contrast","value":"medium"}""")
        assertEquals(Contrast.MEDIUM, c.settings.current.contrast)
        assertEquals("INVALID_ARGUMENT", error("update_setting", """{"key":"contrast","value":"extreme"}"""))
        assertEquals(BuildConfig.VERSION_NAME, ok("get_settings").str("app_version"))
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

    // ---- Everything else the buttons can do ----

    private fun signedUp(face: Boolean = true, fingerprint: Boolean = false) = runBlocking {
        identity.people["01711111111"] = FakeIdentity.Person("ডেমো", "7890", "73914", FloatArray(4), "key".takeIf { fingerprint })
        identity.here = identity.people["01711111111"]
        c.session.save(Session(registered = true, loggedIn = true, nidLast4 = "7890", face = face, fingerprint = fingerprint))
        c.ui.locked.value = false
    }

    private fun answer(text: String) = runBlocking { c.orchestrator.handle(text) {} }

    @Test fun `every screen with a button for it can be opened`() {
        Screen.entries.filter { it != Screen.QR_PAY && it != Screen.FACE_SETUP }.forEach { ok("navigate_to", """{"screen":"${it.key}"}""") }
        assertTrue("শীঘ্রই" in ok("navigate_to", """{"screen":"account_health"}""").say!!)
        assertFalse("শীঘ্রই" in ok("navigate_to", """{"screen":"bill_payment"}""").say.orEmpty())
        ok("open_more_menu", """{"open":false}"""); assertFalse(c.ui.moreExpanded.value)
        ok("show_amounts", """{"visible":true}"""); assertTrue(c.ui.moneyShown.value)
        ok("show_amounts", """{"visible":false}"""); assertFalse(c.ui.moneyShown.value)
        events.clear()
        ok("close_assistant"); ok("open_phone_settings", """{"page":"voice_input"}"""); ok("call_support")
        assertEquals(listOf(UiEvent.CloseAssistant, UiEvent.OpenPhone(PhonePage.VOICE), UiEvent.OpenPhone(PhonePage.CALL_SUPPORT)), events)
        assertEquals("INVALID_ARGUMENT", error("open_phone_settings", """{"page":"call_support"}"""))
        ok("pick_qr_image"); assertTrue(c.ui.pickQrImage.value)
    }

    @Test fun `the name is changed and the NID only told when asked`() {
        signedUp()
        assertEquals("আপনার নাম এখন রুমা আক্তার।", ok("change_name", """{"name":" রুমা আক্তার "}""").say)
        assertEquals("রুমা আক্তার", runBlocking { c.account.get().nameBn })
        assertEquals("INVALID_ARGUMENT", error("change_name", """{"name":"7"}"""))
        assertFalse("nid_last_4_digits" in ok("get_account_info").data)
        assertEquals("7890", ok("get_account_info", """{"include_nid":true}""").str("nid_last_4_digits"))
    }

    @Test fun `face, fingerprint and PIN need the owner`() {
        signedUp()
        bio.result = BiometricResult.Cancelled
        listOf("set_face_unlock" to """{"enabled":false}""", "set_face_unlock" to """{"enabled":true}""", "set_fingerprint" to """{"enabled":true}""", "change_pin" to "{}").forEach { (tool, args) ->
            assertEquals("$tool $args", "BIOMETRIC_CANCELLED", error(tool, args))
        }
        assertTrue(c.session.current.face); assertFalse(c.session.current.fingerprint); assertFalse(c.ui.changingPin.value); assertTrue(events.isEmpty())

        bio.result = BiometricResult.Success
        ok("set_face_unlock", """{"enabled":true}"""); assertEquals(UiEvent.Navigate(Screen.FACE_SETUP), events.last())
        ok("set_face_unlock", """{"enabled":false}"""); assertFalse(c.session.current.face); assertEquals(null, identity.here!!.face)
        ok("set_fingerprint", """{"enabled":true}"""); assertTrue(c.session.current.fingerprint)
        ok("set_fingerprint", """{"enabled":false}"""); assertFalse(c.session.current.fingerprint); assertEquals(null, identity.here!!.finger)
        ok("change_pin"); assertTrue(c.ui.changingPin.value); assertEquals(UiEvent.Navigate(Screen.ACCOUNT), events.last())
        assertEquals("INVALID_ARGUMENT", error("set_fingerprint"))

        sensor.state = SensorState.NOT_SET
        assertEquals("ADD_A_FINGER", error("set_fingerprint", """{"enabled":true}""")); assertEquals(UiEvent.OpenPhone(PhonePage.FINGERPRINT), events.last())
        sensor.state = SensorState.NONE
        assertEquals("NO_SENSOR", error("set_fingerprint", """{"enabled":true}"""))
    }

    @Test fun `deleting the account needs a yes and the owner`() {
        signedUp()
        ok("delete_account"); assertEquals(PendingAction.DeleteAccount, c.pending.current.value)
        answer("না"); assertTrue(identity.people.isNotEmpty()); assertEquals(null, c.pending.current.value); assertEquals(0, bio.calls)

        ok("delete_account"); bio.result = BiometricResult.Cancelled
        answer("হ্যাঁ"); assertTrue(identity.people.isNotEmpty()); assertTrue(c.session.current.registered)

        ok("delete_account"); bio.result = BiometricResult.Success
        assertEquals("আপনার অ্যাকাউন্ট মুছে দিয়েছি।", answer("হ্যাঁ").text)
        assertTrue(identity.people.isEmpty()); assertFalse(c.session.current.registered); assertTrue(c.ui.locked.value)
    }

    @Test fun `resetting the demo data needs a yes`() {
        ok("prepare_mobile_recharge", """{"phone_number":"me","amount":100}"""); answer("হ্যাঁ"); assertEquals(12_350_75, balance())
        assertEquals("DEMO_ONLY", error("reset_demo_data"))  // a real account would get the sample balance back
        runBlocking { c.session.save(Session(registered = true, loggedIn = true)) }
        ok("reset_demo_data"); answer("না"); assertEquals(12_350_75, balance())
        ok("reset_demo_data"); answer("হ্যাঁ"); assertEquals(12_450_75, balance())
    }

    @Test fun `the demo account has nothing to change or delete`() {
        runBlocking { c.session.save(Session(registered = true, loggedIn = true)) }
        listOf("set_face_unlock" to """{"enabled":true}""", "set_fingerprint" to """{"enabled":true}""", "change_pin" to "{}", "delete_account" to "{}").forEach { (tool, args) -> assertEquals("DEMO_ACCOUNT", error(tool, args)) }
        assertEquals(null, c.pending.current.value)
    }

    @Test fun `the server takes this many tools`() = assertTrue("${ToolDeclarations.all.size}", ToolDeclarations.all.size <= 96) // MAX in backend/vigil/assistant.py
}
