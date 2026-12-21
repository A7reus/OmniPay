package com.jumergeconflict.omnipay.agent

import com.jumergeconflict.omnipay.data.repo.ColorVision
import com.jumergeconflict.omnipay.data.AgentAsk
import com.jumergeconflict.omnipay.data.AgentLink
import com.jumergeconflict.omnipay.data.AgentRequest
import com.jumergeconflict.omnipay.BuildConfig
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.Biller
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.MoneyRequest
import com.jumergeconflict.omnipay.data.RequestStatus
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.data.TxnStatus
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.data.repo.AccountRepo
import com.jumergeconflict.omnipay.data.repo.AgentRepo
import com.jumergeconflict.omnipay.data.repo.BiometricMethod
import com.jumergeconflict.omnipay.data.repo.ContactRepo
import com.jumergeconflict.omnipay.data.repo.Contrast
import com.jumergeconflict.omnipay.data.repo.NoticeRepo
import com.jumergeconflict.omnipay.data.repo.RequestRepo
import com.jumergeconflict.omnipay.data.repo.EverydayRepo
import com.jumergeconflict.omnipay.data.repo.StoreRepo
import com.jumergeconflict.omnipay.data.repo.SessionRepo
import com.jumergeconflict.omnipay.data.repo.SettingsRepo
import com.jumergeconflict.omnipay.data.repo.TxnRepo
import com.jumergeconflict.omnipay.data.repo.error
import com.jumergeconflict.omnipay.net.Answer
import com.jumergeconflict.omnipay.navigation.PhonePage
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.navigation.UiController
import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.security.BiometricAuthenticator
import com.jumergeconflict.omnipay.security.BiometricResult
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.DraftManager
import com.jumergeconflict.omnipay.security.DraftResult
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.security.FraudShield
import com.jumergeconflict.omnipay.security.FingerprintSensor
import com.jumergeconflict.omnipay.security.OwnerActions
import com.jumergeconflict.omnipay.security.PayResult
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.security.ReportResult
import com.jumergeconflict.omnipay.security.RiskLevel
import com.jumergeconflict.omnipay.ui.components.CONTACTS_REASON
import com.jumergeconflict.omnipay.ui.components.NOTIFICATIONS_REASON
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.util.PhoneNumber
import com.jumergeconflict.omnipay.util.PhoneOperator
import com.jumergeconflict.omnipay.util.QrPayload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate

/**
 * Runs the tools the model asks for. To add one: declare it in ToolDeclarations and add a handler to one of the maps below.
 */
class ToolExecutor(
    private val account: AccountRepo,
    private val contacts: ContactRepo,
    private val txns: TxnRepo,
    private val notices: NoticeRepo,
    private val agents: AgentRepo,
    private val asks: RequestRepo,
    private val everydayRepo: EverydayRepo,
    private val storeRepo: StoreRepo,
    private val bankingRepo: com.jumergeconflict.omnipay.data.repo.BankingRepo,
    private val creditRepo: com.jumergeconflict.omnipay.data.repo.CreditRepo,
    private val settings: SettingsRepo,
    private val session: SessionRepo,
    private val drafts: DraftManager,
    private val biometrics: BiometricAuthenticator,
    private val ui: UiController,
    private val pending: PendingActions,
    private val shield: FraudShield,
    private val owner: OwnerActions,
    private val sensor: FingerprintSensor,
    private val notificationsAllowed: () -> Boolean = { false },
    /** Out loud, now, without waiting for the answer to be read. */
    private val speak: (String) -> Unit = {},
) {
    internal val lang get() = settings.current.language
    internal fun money(amount: Long) = BanglaFormat.money(amount, lang)

    private val navigation = handlers(
        "navigate_to" to { a, _ ->
            val screen = Screen.fromKey(a.str("screen"))?.takeIf { it.forAssistant }
            if (screen == null) fail(INVALID_ARGUMENT) else open(screen)
        },
        "go_back" to { _, _ -> ui.send(UiEvent.Back); done(lang.pick("আগের স্ক্রিনে ফিরে গেছি।", "Went back.")) },
        "open_more_menu" to { a, _ ->
            val on = a.bool("open") ?: true
            ui.moreExpanded.value = on
            ui.navigate(Screen.HOME)
            if (!on) done(lang.pick("আরও মেনু বন্ধ করেছি।", "The More menu is closed."))
            else done(lang.pick("আরও মেনু খুলেছি: মোবাইল রিচার্জ, আমার QR, অ্যাকাউন্ট হেলথ আর ক্রেডিট ডেটা ইমপোর্ট।", "The More menu is open: recharge, My QR, account health and credit data import."))
        },
        "close_assistant" to { _, _ -> ui.send(UiEvent.CloseAssistant); done(lang.pick("ঠিক আছে।", "Okay."), final = true) },
        "open_phone_settings" to { a, _ ->
            PHONE_PAGES.firstOrNull { it.key == a.str("page") }?.let { leaveFor(it, lang.pick("ফোনের সেটিংস খুলছি। কাজ শেষ হলে OmniPay-তে ফিরে আসুন।", "Opening the phone's settings. Come back to OmniPay when you're done.")) } ?: fail(INVALID_ARGUMENT)
        },
    )

    private val voice = handlers(
        "start_voice_listening" to { _, _ -> ui.send(UiEvent.StartListening); done(lang.pick("বলুন, শুনছি।", "I'm listening.")) },
        "stop_voice_listening" to { _, _ -> ui.send(UiEvent.StopListening); done(lang.pick("ঠিক আছে।", "Okay.")) },
        "switch_to_text_input" to { _, _ -> ui.send(UiEvent.TextInput); done(lang.pick("এখন লিখতে পারেন।", "You can type now.")) },
        "read_screen_aloud" to { _, _ ->
            val summary = ui.screenSummary.value.ifBlank { ui.currentScreen.value.title(lang) }
            ok(say = summary) { put("screen", ui.currentScreen.value.key); put("summary", summary) }
        },
        "set_speech_rate" to { a, _ -> a.num("rate")?.let { setSpeechRate(it) } ?: fail(INVALID_ARGUMENT) },
        "set_voice_language" to { a, _ -> a.lang("language")?.let { setVoiceLanguage(it) } ?: fail(INVALID_ARGUMENT) },
    )

    private val accountTools = handlers(
        "get_balance" to { _, _ ->
            val balance = account.balance()
            val old = account.stale.value
            val say = if (old) lang.pick("এখন সার্ভারে কানেক্ট করা যাচ্ছে না। শেষবার আপনার ব্যালান্স ছিল ${money(balance)}।", "I can't reach the server right now. Your balance was ${money(balance)} when I last checked.")
                else lang.pick("আপনার ব্যালান্স ${money(balance)}।", "Your balance is ${money(balance)}.")
            ok(AssistantCard.Balance(balance), say) {
                amount("balance", balance)
                if (old) put("note", "Could not reach the server. This is the last known balance, so say that it may be out of date.")
            }.copy(quick = true)
        },
        "get_account_info" to { args, _ ->
            val a = account.get()
            val nid = session.current.nidLast4.takeIf { args.bool("include_nid") == true && it.isNotEmpty() }
            val digits = nid?.let { BanglaFormat.digits(it, lang).toList().joinToString(" ") }
            // Digits are worded here: the model has been seen to drop one.
            ok(say = if (digits != null) lang.pick("আপনার NID-র শেষ চার সংখ্যা $digits।", "Your NID ends in $digits.") else "${a.name(lang)}, ${BanglaFormat.digits(a.phone, lang)}", final = digits != null) {
                put("name", a.name(lang)); put("phone", a.phone); amount("balance", a.balance); nid?.let { put("nid_last_4_digits", it) }
            }
        },
        "change_name" to { a, _ -> changeName(a.str("name").orEmpty().take(MAX_NAME).trim()) },
        "show_amounts" to { a, _ ->
            a.bool("visible")?.let { on ->
                ui.moneyShown.value = on
                done(if (on) lang.pick("হোমে ব্যালান্স এখন দেখা যাচ্ছে।", "Your balance is showing on Home now.") else lang.pick("হোমে ব্যালান্স লুকিয়েছি।", "Your balance is hidden on Home."))
            } ?: fail(INVALID_ARGUMENT)
        },
    )

    private val transactionTools = handlers(
        "get_recent_transactions" to { a, _ -> account.refresh(); listTransactions(txns.all().take((a.num("limit")?.toInt() ?: 5).coerceIn(1, 20))) },
        "search_transactions" to { a, _ -> account.refresh(); search(a) },
        "get_transaction_details" to { a, _ ->
            txns.get(a.str("transaction_id").orEmpty())?.let { listTransactions(listOf(it), detailed = true) } ?: fail(TXN_NOT_FOUND)
        },
        "read_transactions_aloud" to { a, _ ->
            val found = a.strings("transaction_ids").mapNotNull { txns.get(it) }
            if (found.isEmpty()) fail(TXN_NOT_FOUND) else listTransactions(found, detailed = true)
        },
    )

    private val sendTools = handlers(
        "find_contact" to { a, _ -> contactsResult(contacts.find(a.str("name_or_number").orEmpty())) },
        "get_saved_contacts" to { _, _ -> contactsResult(contacts.all(), listing = true) },
        "allow_contacts" to { _, _ ->
            if (contacts.allowed()) { contacts.sync(0); done(lang.pick("আপনার কন্টাক্ট আগে থেকেই দেখা যাচ্ছে।", "I can already see your contacts.")) }
            else {
                // The screen says where to tap once this has been said; nothing is allowed until the user taps.
                ui.send(UiEvent.AskContacts)
                done(lang.pick(CONTACTS_REASON.first, CONTACTS_REASON.second), final = true)
            }
        },
        "allow_notifications" to { _, _ ->
            if (notificationsAllowed()) done(lang.pick("নোটিফিকেশন আগে থেকেই চালু আছে।", "Notifications are already on."))
            else {
                ui.send(UiEvent.AskNotifications) // as with contacts: where to tap is said once this has been
                done(lang.pick(NOTIFICATIONS_REASON.first, NOTIFICATIONS_REASON.second), final = true)
            }
        },
        "prepare_send_money" to { a, turn -> prepareSend(a, turn) },
        "confirm_transaction" to { a, turn ->
            val id = a.str("transaction_draft_id").orEmpty()
            // Only the draft whose read-back was the last thing said. (A plain yes to it never reaches the model: AgentOrchestrator answers it.)
            if (pending.current.value != PendingAction.Pay(id)) return@to fail(Errors.DRAFT_NOT_FOUND)
            // The yes must answer a draft the user has already heard, so it can't come from the turn that created it.
            confirmPayment(id, userSaidYes = turn.userSaidYes && id !in turn.draftsAskedThisTurn)
                .also { if (it.error == Errors.RISK_SECOND_YES) turn.draftsAskedThisTurn += id }
        },
        "cancel_transaction" to { a, _ -> cancelPayment(a.str("transaction_draft_id").orEmpty()) },
    )

    private val fraudTools = handlers(
        "check_number" to { a, _ -> withPerson(a.str("recipient").orEmpty()) { checkNumber(it) } },
        "report_number" to { a, _ -> withPerson(a.str("recipient").orEmpty()) { askToReport(it) } },
    )

    private val rechargeTools = handlers("prepare_mobile_recharge" to { a, turn -> prepareRecharge(a, turn) })

    private val requestTools = handlers(
        "request_money" to { a, _ -> requestMoney(a) },
        "list_money_requests" to { _, _ -> listAsks() },
        "answer_money_request" to { a, turn -> answerAsk(a, turn) },
        "invite_to_omnipay" to { a, _ -> withPerson(a.str("recipient").orEmpty()) { invite(it) } },
    )

    private val billTools = handlers("prepare_bill_payment" to { a, turn -> prepareBill(a, turn) })

    private val qrTools = handlers(
        "open_qr_scanner" to { _, _ ->
            open(Screen.SCAN_QR, lang.pick("QR স্ক্যানার খুলেছি। ক্যামেরা QR কোডের দিকে ধরুন।", "The QR scanner is open. Point the camera at a QR code."))
        },
        "pick_qr_image" to { _, _ ->
            ui.navigate(Screen.SCAN_QR)
            ui.pickQrImage.value = true
            done(lang.pick("গ্যালারি খুলছি। QR কোডের ছবিটা বেছে নিন।", "Opening your gallery. Choose the picture of the QR code."), final = true)
        },
        "prepare_qr_payment" to { a, turn -> prepareQr(a, turn) },
    )

    private val biometricTools = handlers(
        "request_biometric_verification" to { a, _ ->
            when (val r = biometrics.authenticate(lang.pick("ভেরিফাই করুন", "Verify it's you"), a.str("purpose").orEmpty().take(60))) {
                BiometricResult.Success -> done(lang.pick("ভেরিফাই হয়েছে।", "Verified."))
                BiometricResult.Cancelled -> fail(Errors.BIOMETRIC_CANCELLED.copy(bn = "ভেরিফাই বাতিল হয়েছে।", en = "Verification was cancelled."))
                is BiometricResult.Failed -> fail(r.error)
            }
        },
        "get_biometric_status" to { _, _ ->
            val s = session.current
            val on = listOfNotNull(lang.pick("মুখ", "face").takeIf { s.face }, lang.pick("ফিঙ্গারপ্রিন্ট", "fingerprint").takeIf { s.fingerprint }, "PIN").joinToString(", ")
            ok(say = lang.pick("চালু আছে: $on।", "Set up: $on.")) {
                put("face", s.face); put("fingerprint", s.fingerprint); put("omnipay_pin", true)
                put("preferred_method", settings.current.biometricMethod.key)
            }
        },
        "set_biometric_method" to { a, _ -> setBiometricMethod(a.str("method")) },
        "set_face_unlock" to { a, _ -> a.bool("enabled")?.let { setFace(it) } ?: fail(INVALID_ARGUMENT) },
        "set_fingerprint" to { a, _ -> a.bool("enabled")?.let { setFingerprint(it) } ?: fail(INVALID_ARGUMENT) },
        "change_pin" to { _, _ -> changePin() },
    )

    private val agentTools = handlers(
        "list_connected_agents" to { _, _ ->
            agents.poll()
            val all = agents.all()
            val waiting = agents.requests()
            val names = all.joinToString(", ") { it.name }
            val say = (if (all.isEmpty()) lang.pick("কোনো AI এজেন্ট কানেক্ট করা নেই।", "No AI agent is connected.")
            else lang.pick("কানেক্ট করা আছে: $names।", "Connected: $names.")) +
                if (waiting.isEmpty()) "" else lang.pick(" ${BanglaFormat.digits(waiting.size.toString(), lang)}টা অনুরোধ অপেক্ষায় আছে।", " ${waiting.size} request(s) are waiting for you.")
            ok(AssistantCard.Agents(all), say) {
                put("agents", JsonArray(all.map { it.toJson() }))
                put("waiting_requests", waiting.size)
            }
        },
        "list_agent_requests" to { _, _ -> nextAgentRequest() },
        "answer_agent_request" to { a, _ ->
            agents.poll()
            val id = a.str("request_id")
            val approve = a.bool("approve")
            val r = id?.let { agents.get(it) } ?: agents.requests().singleOrNull().takeIf { id == null }
            when {
                approve == null -> fail(INVALID_ARGUMENT)
                r == null -> fail(AGENT_REQUEST_GONE)
                // A yes always goes back to the user first: the model can't approve anything by itself.
                approve -> askAgent(r)
                else -> declineAgent(r.id)
            }
        },
        "disconnect_agent" to { a, _ ->
            val q = a.str("agent").orEmpty().lowercase()
            val all = agents.all()
            val link = all.firstOrNull { it.id == q } ?: all.filter { it.name.lowercase().contains(q) && q.isNotEmpty() }.singleOrNull()
                ?: all.singleOrNull().takeIf { q.isEmpty() }
            if (link == null) fail(AppError("AGENT_NOT_FOUND", "এই নামে কোনো AI এজেন্ট কানেক্ট করা নেই।", "No connected AI agent has that name."))
            else result(agents.disconnect(link.id), "${link.name} ডিসকানেক্ট করেছি। ও আর আপনার অ্যাকাউন্টে কিছু করতে পারবে না।", "${link.name} is disconnected. It can't use your account any more.")
        },
        "how_to_connect_agent" to { _, _ ->
            ui.navigate(Screen.AI_AGENT)
            ok(say = AgentRequests.connectSteps(lang)) { put("mcp_url", AgentRequests.MCP_URL); put("message", AgentRequests.connectSteps(lang)) }
        },
    )

    private val notificationTools = handlers(
        "get_notifications" to { _, _ ->
            account.refresh()
            val all = notices.all().take(10)
            val unread = all.count { !it.read }
            ok(
                AssistantCard.Notices(all.take(5)),
                lang.pick("${BanglaFormat.toBangla("$unread")}টা নতুন নোটিফিকেশন আছে। ", "You have $unread new notifications. ") +
                    all.firstOrNull()?.let { lang.pick(it.bodyBn, it.bodyEn) }.orEmpty(),
            ) {
                put("unread_count", unread)
                put("notifications", JsonArray(all.map { n ->
                    buildJsonObject { put("id", n.id.toString()); put("text", lang.pick(n.bodyBn, n.bodyEn)); put("read", n.read); put("time", BanglaFormat.dateTime(n.timestamp, lang)) }
                }))
            }
        },
        "mark_notifications_read" to { a, _ ->
            val error = notices.markRead(a.strings("notification_ids").mapNotNull { it.toLongOrNull() }.ifEmpty { null })
            if (error != null) fail(error) else done(lang.pick("নোটিফিকেশন পড়া হয়েছে হিসেবে মার্ক করেছি।", "Notifications marked as read."))
        },
    )

    private val settingsTools = handlers(
        "get_settings" to { _, _ ->
            val s = settings.current
            ok(say = lang.pick("অ্যাপের ভাষা বাংলা, কথার স্পিড ${BanglaFormat.toBangla("${s.speechRate}")}।", "The app is in English and the speech rate is ${s.speechRate}.")) {
                put("language", s.language.code); put("voice_language", s.voiceLanguage.code); put("speech_rate", s.speechRate)
                put("contrast", s.effectiveContrast.name.lowercase()); put("accessibility_mode", s.accessibilityMode); put("voice_assistant", s.speaks)
                put("reduced_motion", s.reducedMotion); put("color_vision", s.colorVision.key); put("biometric_method", s.biometricMethod.key)
                put("app_version", BuildConfig.VERSION_NAME)
            }
        },
        "update_setting" to { a, _ -> updateSetting(a) },
        "set_app_language" to { a, _ -> a.lang("language")?.let { setAppLanguage(it) } ?: fail(INVALID_ARGUMENT) },
        "set_accessibility_mode" to { a, _ -> a.bool("enabled")?.let { setAccessibility(it) } ?: fail(INVALID_ARGUMENT) },
        "reset_demo_data" to { _, _ -> if (!session.current.isDemo) fail(OwnerActions.DEMO_ONLY).copy(final = true) else askFirst(PendingAction.ResetDemo, "ডেমো ডেটা রিসেট করবেন?" to "Reset demo data?", OwnerActions.RESET_WARNING, "রিসেট" to "Reset") },
        "delete_account" to { _, _ ->
            if (session.current.isDemo) fail(DEMO_ACCOUNT)
            else askFirst(PendingAction.DeleteAccount, "অ্যাকাউন্ট মুছবেন?" to "Delete your account?", OwnerActions.DELETE_WARNING, "মুছুন" to "Delete")
        },
        "lock_app" to { _, _ -> ui.lock(); done(lang.pick("অ্যাপ লক করেছি।", "The app is locked."), final = true).copy(locks = true) },
        "log_out" to { _, _ -> owner.logOut(); done(lang.pick("লগ আউট করেছি।", "You're logged out."), final = true).copy(locks = true) },
    )

    private val helpTools = handlers(
        "contact_support" to { _, _ ->
            ui.navigate(Screen.SUPPORT)
            ok(say = lang.pick("সাপোর্টের হটলাইন ${BanglaFormat.toBangla(HOTLINE)}।", "The support hotline is $HOTLINE.")) {
                put("hotline", HOTLINE); put("note", "Demo number")
            }
        },
        "call_support" to { _, _ -> leaveFor(PhonePage.CALL_SUPPORT, lang.pick("হটলাইনের নম্বর বসিয়ে ফোনের ডায়ালার খুলছি। কল করার বোতাম চাপুন।", "Opening the phone's dialer with the hotline number. Press the call button.")) },
    )

    /** Group sends, favourites, repeating payments, limits, statements and offers. */
    val everyday = EverydayTools(this, everydayRepo, account, contacts, drafts, pending, ui)

    /** The store, purchases, donations and web-shop orders. */
    val store = StoreTools(this, storeRepo, account, drafts)

    /** Add money, transfer to bank, cash out and in, agents and remittance. */
    val banking = BankingTools(this, bankingRepo, account, drafts, ui)
    val credit = CreditTools(this, creditRepo, bankingRepo, account, drafts)

    private val all: Map<String, Handler> =
        navigation + voice + accountTools + transactionTools + sendTools + fraudTools + rechargeTools + requestTools + billTools + qrTools +
            biometricTools + agentTools + notificationTools + settingsTools + helpTools + everyday.handlers + store.handlers + banking.handlers + credit.handlers

    val toolNames: Set<String> get() = all.keys

    suspend fun execute(name: String, args: JsonObject, turn: TurnContext): ToolResult {
        val handler = all[name] ?: return fail(AppError("UNKNOWN_TOOL", "এই কাজটা এখনো করা যায় না।", "That isn't supported yet."))
        return try {
            handler(Args(args), turn)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(AppError("INTERNAL", "একটা সমস্যা হয়েছে। আবার চেষ্টা করুন।", "Something went wrong. Please try again."))
        }
    }

    // ---- Used by both the tools and the Confirm/Cancel buttons ----

    suspend fun confirmPayment(draftId: String, userSaidYes: Boolean, sayBalance: Boolean = true): ToolResult {
        val draft = drafts.get(draftId) // gone once paid, and cash out's charge and the bank's digits are in it
        return when (val r = drafts.confirm(draftId, userSaidYes, lang)) {
            is PayResult.Success -> {
                pending.clear(PendingAction.Pay(draftId))
                val t = r.txn
                val number = BanglaFormat.digits(t.phone, lang)
                val group = listOf(t) + r.more
                val what = when {
                    r.more.isNotEmpty() -> lang.pick(
                        "${BanglaFormat.toBangla("${group.size}")} জনকে মোট ${money(group.sumOf { it.amount })} পাঠানো হয়েছে।",
                        "Sent ${money(group.sumOf { it.amount })} in all to ${group.size} people.",
                    )
                    t.type == TxnType.RECHARGE -> lang.pick("$number নম্বরে ${money(t.amount)} রিচার্জ হয়েছে।", "${money(t.amount)} recharged to $number.")
                    t.type == TxnType.PAYMENT -> lang.pick("${BanglaFormat.ke(t.nameBn)} ${money(t.amount)} পেমেন্ট হয়েছে।", "Paid ${money(t.amount)} to ${t.name(lang)}.")
                    t.type == TxnType.BILL -> lang.pick("${t.nameBn}-এর বিল ${money(t.amount)} দেওয়া হয়েছে।", "Paid the ${money(t.amount)} bill to ${t.name(lang)}.")
                    t.type == TxnType.PURCHASE -> lang.pick("${t.nameBn} থেকে কেনা হয়েছে, ${money(t.amount)}।", "Bought from ${t.name(lang)} for ${money(t.amount)}.") +
                        (t.note?.let { code -> lang.pick(" কোড: ${StoreTools.spell(code, lang)}। এটা \"আমার কেনাকাটা\"-য় থাকবে।", " Your code is ${StoreTools.spell(code, lang)}. It stays in My purchases.") } ?: "")
                    t.type == TxnType.DONATION -> lang.pick("${BanglaFormat.ke(t.nameBn)} ${money(t.amount)} দান করা হয়েছে। ধন্যবাদ।", "Gave ${money(t.amount)} to ${t.name(lang)}. Thank you.")
                    t.type == TxnType.ADD_MONEY -> lang.pick("${t.nameBn} থেকে ${money(t.amount)} আপনার OmniPay-তে এসেছে।", "Added ${money(t.amount)} from ${t.name(lang)}.")
                    t.type == TxnType.BANK -> lang.pick("${t.nameBn}-এ আপনার হিসাবে ${money(t.amount)} পাঠানো হয়েছে।", "Sent ${money(t.amount)} to your ${t.name(lang)} account.")
                    t.type == TxnType.CASH_OUT -> {
                        val fee = draft?.risk?.fee ?: 0
                        lang.pick(
                            "${t.nameBn} থেকে ${money(t.amount)} নগদ নিন। চার্জ ${money(fee)}, মোট কাটা হয়েছে ${money(t.amount + fee)}।",
                            "Collect ${money(t.amount)} in cash from ${t.name(lang)}. The charge was ${money(fee)}, ${money(t.amount + fee)} in all.",
                        )
                    }
                    draft != null && draft.kind in setOf(DraftKind.LOAN, DraftKind.LOAN_REPAY, DraftKind.SAVINGS, DraftKind.SAVINGS_OUT) ->
                        CreditTools.done(draft.kind, t.amount, draft.savings, creditRepo.loan(), lang)
                    t.status == TxnStatus.HELD -> lang.pick(
                        "${BanglaFormat.ke(t.nameBn)} ${money(t.amount)} পাঠানো হয়েছে। ওনার OmniPay খোলা পর্যন্ত টাকাটা অপেক্ষা করবে। মেসেজ দিয়ে জানাতে চাইলে বলুন \"ওনাকে জানাও\"।",
                        "Sent ${money(t.amount)} to ${t.name(lang)}. It waits until they join OmniPay. To text them about it, say \"tell them\".",
                    )
                    else -> lang.pick("${BanglaFormat.ke(t.nameBn)} ${money(t.amount)} পাঠানো হয়েছে।", "Sent ${money(t.amount)} to ${t.name(lang)}.")
                } + if (r.missed.isEmpty()) "" else lang.pick( // part of a group that didn't go: said, so nobody thinks it did
                    " ${r.missed.joinToString(", ") { it.first.nameBn }}-এর টাকা যায়নি: ${r.missed.first().second.bn}",
                    " Not sent to ${r.missed.joinToString(", ") { it.first.nameEn }}: ${r.missed.first().second.en}",
                )
                ok(
                    AssistantCard.Success(t, r.newBalance, r.more, r.missed.map { it.first.payee(lang) }),
                    what + if (sayBalance) lang.pick(" এখন ব্যালান্স ${money(r.newBalance)}।", " Your balance is now ${money(r.newBalance)}.") else "",
                    final = true,
                ) { put("status", "success"); put("transaction", t.toJson()); amount("new_balance", r.newBalance) }
            }
            is PayResult.Failed -> {
                if (drafts.get(draftId) == null) pending.clear(PendingAction.Pay(draftId))
                fail(r.error).copy(say = r.error.text(lang), final = true)
            }
        }
    }

    fun cancelPayment(draftId: String): ToolResult {
        pending.clear(PendingAction.Pay(draftId))
        return if (drafts.cancel(draftId)) done(lang.pick("ঠিক আছে, বাতিল করেছি। টাকা কাটা হয়নি।", "Okay, cancelled. No money was moved."))
        else fail(Errors.DRAFT_NOT_FOUND)
    }

    /** Reads out the oldest request an AI agent is waiting on, and makes it what a bare "yes" refers to. */
    suspend fun nextAgentRequest(id: String? = null): ToolResult {
        if (id == null) agents.poll()
        val r = (id?.let { agents.get(it) } ?: agents.requests().minByOrNull { it.createdAt })
            ?: return ok(say = lang.pick("কোনো AI এজেন্ট এখন কিছু চাইছে না।", "No AI agent is asking for anything right now.")) { put("count", 0) }
        return askAgent(r)
    }

    private suspend fun askAgent(r: AgentRequest): ToolResult {
        val action = PendingAction.ApproveAgent(r.id)
        pending.current.value = action
        val text = AgentRequests.describe(r, lang, receiverName(r))
        return ok(AssistantCard.AgentAsk(r, text), text + " " + lang.pick("\"হ্যাঁ\" বা \"না\" বলুন।", "Say \"yes\" or \"no\"."), final = true) {
            put("request_id", r.id); put("kind", r.kind.name.lowercase()); put("agent", r.agent); put("status", "waiting_for_user_yes")
        }
    }

    private suspend fun receiverName(r: AgentRequest) = r.receiver?.let { phone -> contacts.all().firstOrNull { it.phone == phone }?.name(lang) }

    /**
     * The user's yes to an AI agent's request. The server only accepts it with a fresh face or fingerprint proof made for
     * this very request, so a model, a stray tap or a PIN can't approve anything.
     */
    suspend fun approveAgent(id: String): ToolResult {
        pending.clear(PendingAction.ApproveAgent(id))
        val r = agents.get(id) ?: return fail(AGENT_REQUEST_GONE).copy(final = true)
        val title = AgentRequests.title(r, lang)
        val subtitle = r.amount?.let { money(it) } ?: lang.pick("মুখ বা ফিঙ্গারপ্রিন্ট দিয়ে অনুমতি দিন", "Approve with your face or fingerprint")
        return when (val v = biometrics.authenticate(title, subtitle, strong = r.strong, agentRequest = r.id)) {
            BiometricResult.Success -> when (val a = agents.answer(r.id, true, receiverName(r))) {
                is Answer.Ok -> a.paid?.let { t ->
                    ok(
                        AssistantCard.Success(t, a.now.account.balance),
                        lang.pick("${r.agent}-এর অনুরোধে ${BanglaFormat.ke(t.nameBn)} ${money(t.amount)} গেছে। এখন ব্যালান্স ${money(a.now.account.balance)}।",
                            "Done: ${money(t.amount)} went to ${t.name(lang)} for ${r.agent}. Your balance is now ${money(a.now.account.balance)}."),
                        final = true,
                    ) { put("status", "success"); put("transaction", t.toJson()) }
                } ?: done(
                    if (r.kind == AgentAsk.LINK) lang.pick("${r.agent} কানেক্ট হয়েছে। টাকা পাঠাতে চাইলে প্রতিবার আপনার অনুমতি লাগবে।", "${r.agent} is connected. It will still need your approval for every payment.") +
                        // Its requests would otherwise only be seen with OmniPay open.
                        (if (notificationsAllowed()) "" else lang.pick(" অ্যাপ বন্ধ থাকলেও অনুরোধ জানতে চাইলে বলুন \"নোটিফিকেশন চালু করো\"।", " To hear about its requests while OmniPay is closed, say \"turn on notifications\"."))
                    else lang.pick("অনুমতি দিয়েছি।", "Approved."),
                    final = true,
                )
                else -> fail(a.error() ?: Errors.NO_SERVER).copy(final = true)
            }
            BiometricResult.Cancelled -> fail(Errors.NOT_VERIFIED).copy(final = true)
            is BiometricResult.Failed -> fail(v.error).copy(final = true)
        }
    }

    suspend fun declineAgent(id: String): ToolResult {
        pending.clear(PendingAction.ApproveAgent(id))
        val r = agents.get(id) ?: return fail(AGENT_REQUEST_GONE).copy(final = true)
        return result(agents.answer(id, false).error(), "ঠিক আছে, ${r.agent}-কে না বলেছি।", "Okay, ${r.agent} was told no.")
    }

    fun askToReport(person: Contact): ToolResult {
        val action = PendingAction.Report(person.phone, person.nameBn, person.nameEn)
        pending.current.value = action
        return ok(AssistantCard.Report(action), reportQuestion(action), final = true) { put("status", "waiting_for_user_yes") }
    }

    fun reportQuestion(r: PendingAction.Report): String {
        val number = BanglaFormat.digits(r.phone, lang)
        return lang.pick(
            (if (r.nameBn == r.phone) number else "${r.nameBn}, নম্বর $number") + "। এই নম্বরের নামে প্রতারণার অভিযোগ করবেন? \"হ্যাঁ\" বা \"না\" বলুন।",
            "Report ${if (r.nameEn == r.phone) number else "${r.nameEn}, number $number"}, for fraud? Say \"yes\" or \"no\".",
        )
    }

    suspend fun sendReport(r: PendingAction.Report): ToolResult {
        pending.clear(r)
        return when (shield.report(r.phone)) {
            ReportResult.SENT -> done(lang.pick("অভিযোগ জমা হয়েছে। অন্যদের সতর্ক করতে এটা কাজে লাগবে।", "Your report is in. It will help warn others."), final = true)
            ReportResult.ALREADY_REPORTED -> done(lang.pick("আপনি এই নম্বরের নামে আগেই অভিযোগ করেছেন।", "You've already reported this number."), final = true)
            ReportResult.LIMIT_REACHED -> fail(AppError("REPORT_LIMIT", "আজ আর অভিযোগ করা যাবে না। কাল আবার চেষ্টা করুন।", "You've reached today's report limit. Please try again tomorrow."))
            ReportResult.FAILED -> fail(AppError("REPORT_FAILED", "অভিযোগ জমা দেওয়া যায়নি। একটু পরে আবার চেষ্টা করুন।", "The report couldn't be sent. Please try again later."))
        }
    }

    fun cancelReport(r: PendingAction.Report): ToolResult {
        pending.clear(r)
        return done(lang.pick("ঠিক আছে, অভিযোগ করিনি।", "Okay, nothing was reported."))
    }

    // ---- Asking for money. The Request money screen uses these too, so both say the same. ----

    fun askQuestion(a: PendingAction.AskMoney): String {
        val who = if (a.nameBn == a.phone) BanglaFormat.digits(a.phone, lang) else lang.pick("${a.nameBn}, নম্বর ${BanglaFormat.digits(a.phone, lang)}", "${a.nameEn}, number ${a.phone}")
        val note = a.note?.let { lang.pick(" নোট: $it।", " Note: $it.") }.orEmpty()
        return lang.pick("$who। ওনার কাছে ${money(a.amount)} চাইবেন?$note \"হ্যাঁ\" বা \"না\" বলুন।", "Ask $who for ${money(a.amount)}?$note Say \"yes\" or \"no\".")
    }

    /** Every request for money that went out, so the Request money screen notices one that was said yes to by voice. */
    val asked = MutableSharedFlow<PendingAction.AskMoney>(extraBufferCapacity = 4)

    suspend fun sendAsk(a: PendingAction.AskMoney): ToolResult {
        pending.clear(a)
        val error = asks.ask(a.phone, a.amount, a.note, a.nameBn, a.nameEn)
        if (error == null) asked.emit(a)
        return result(error, "${a.nameBn}-এর কাছে ${money(a.amount)} চেয়েছি। উনি OmniPay-তে জানতে পারবেন।", "Asked ${a.nameEn} for ${money(a.amount)}. They'll see it in OmniPay.")
    }

    fun dropAsk(a: PendingAction.AskMoney): ToolResult {
        pending.clear(a)
        return done(lang.pick("ঠিক আছে, টাকা চাইনি।", "Okay, nothing was asked."))
    }

    /** A payment draft for someone's request: exactly what they asked, to them. It is read back and confirmed like any other. */
    suspend fun payAsk(r: MoneyRequest, turn: TurnContext = TurnContext(userSaidYes = false)): ToolResult {
        pending.clear(PendingAction.PayRequest(r.id))
        return drafted(drafts.create(DraftKind.SEND, r.nameBn, r.nameEn, r.phone, r.amount, r.note, requestId = r.id), turn)
    }

    /** The yes or no to "Pay it now?". */
    suspend fun answerPayRequest(id: String, yes: Boolean): ToolResult {
        if (!yes) return keepAsk(id)
        val r = asks.waiting().firstOrNull { it.id == id } ?: return fail(REQUEST_GONE).copy(final = true)
        return payAsk(r)
    }

    fun keepAsk(id: String): ToolResult {
        pending.clear(PendingAction.PayRequest(id))
        return done(lang.pick("ঠিক আছে, এখন দিইনি। পরে দিতে বা নাকচ করতে বলবেন।", "Okay, I haven't paid it. You can pay or decline it later."))
    }

    suspend fun declineAsk(r: MoneyRequest): ToolResult {
        pending.clear(PendingAction.PayRequest(r.id))
        return result(asks.decline(r.id), "${r.nameBn}-এর অনুরোধ নাকচ করেছি।", "Declined ${r.nameEn}'s request.")
    }

    suspend fun withdrawAsk(r: MoneyRequest): ToolResult =
        result(asks.withdraw(r.id), "${r.nameBn}-এর কাছে চাওয়া ${money(r.amount)} বাতিল করেছি।", "Took back your request to ${r.nameEn} for ${money(r.amount)}.")

    /** "Rahim asks you for ৳500 for rent." */
    fun describeAsk(r: MoneyRequest): String {
        val note = r.note?.let { lang.pick(", নোট: $it", ", note: $it") }.orEmpty()
        return lang.pick("${r.nameBn} আপনার কাছে ${money(r.amount)} চেয়েছেন$note।", "${r.nameEn} asks you for ${money(r.amount)}$note.")
    }

    // ---- The account itself. Words and checks are the same whether it is tapped or spoken. ----

    internal fun askFirst(action: PendingAction, title: Pair<String, String>, text: Pair<String, String>, yes: Pair<String, String>): ToolResult {
        pending.current.value = action
        val t = lang.pick(title.first, title.second)
        val body = lang.pick(text.first, text.second)
        return ok(AssistantCard.Ask(action, t, body, lang.pick(yes.first, yes.second)), "$t $body " + lang.pick("\"হ্যাঁ\" বা \"না\" বলুন।", "Say \"yes\" or \"no\"."), final = true) { put("status", "waiting_for_user_yes") }
    }

    fun leaveAsIs(action: PendingAction): ToolResult {
        pending.clear(action)
        return done(lang.pick("ঠিক আছে, কিছু বদলাইনি।", "Okay, nothing was changed."))
    }

    suspend fun deleteAccount(): ToolResult {
        pending.clear(PendingAction.DeleteAccount)
        return result(owner.deleteAccount(), "আপনার অ্যাকাউন্ট মুছে দিয়েছি।", "Your account has been deleted.").let { it.copy(locks = it.ok) }
    }

    suspend fun resetDemo(): ToolResult {
        pending.clear(PendingAction.ResetDemo)
        return result(owner.resetDemo(), "ডেমো ডেটা রিসেট হয়েছে।", "Demo data has been reset.")
    }

    suspend fun changeName(name: String): ToolResult {
        if (name.count(Char::isLetter) < 2) return fail(INVALID_ARGUMENT)
        return result(account.rename(name), "আপনার নাম এখন $name।", "Your name is now $name.")
    }

    suspend fun setFace(on: Boolean): ToolResult = when {
        session.current.isDemo -> fail(DEMO_ACCOUNT)
        on -> owner.proveForFace()?.let { fail(it).copy(final = true) } ?: run {
            ui.navigate(Screen.FACE_SETUP)
            done(lang.pick("ফোনটা মুখের সামনে ধরুন।", "Hold the phone in front of your face."), final = true)
        }
        !session.current.face -> done(lang.pick("মুখ চেনা আগে থেকেই বন্ধ।", "Face recognition is already off."))
        else -> result(owner.removeFace(), "মুখের তথ্য মুছে দিয়েছি।", "Your face data is deleted.")
    }

    /** Opens the keypad. The PIN itself never passes through here. */
    suspend fun changePin(): ToolResult {
        (if (session.current.isDemo) DEMO_ACCOUNT else owner.proveForPin())?.let { return fail(it).copy(final = true) }
        ui.navigate(Screen.ACCOUNT)
        ui.changingPin.value = true
        return done(lang.pick("কিপ্যাড খুলেছি। নতুন ৫ সংখ্যার PIN দিন। PIN মুখে বলবেন না।", "The keypad is open. Enter a new 5-digit PIN. Don't say it out loud."), final = true)
    }

    suspend fun setFingerprint(on: Boolean): ToolResult = when {
        session.current.isDemo -> fail(DEMO_ACCOUNT)
        on == session.current.fingerprint -> done(if (on) lang.pick("ফিঙ্গারপ্রিন্ট আগে থেকেই চালু আছে।", "Your fingerprint is already on.") else lang.pick("ফিঙ্গারপ্রিন্ট আগে থেকেই বন্ধ।", "Your fingerprint is already off."))
        !on -> result(owner.removeFingerprint(), "ফিঙ্গারপ্রিন্ট বন্ধ করেছি।", "Your fingerprint is off.")
        else -> when (sensor.state()) {
            SensorState.READY -> result(owner.addFingerprint(), "ফিঙ্গারপ্রিন্ট চালু হয়েছে।", "Your fingerprint is on.")
            SensorState.NOT_SET -> { ui.send(UiEvent.OpenPhone(PhonePage.FINGERPRINT)); fail(OwnerActions.ADD_A_FINGER).copy(final = true) }
            else -> fail(NO_SENSOR)
        }
    }

    /** These end in code's own words: the model must not be able to say that something was deleted when it wasn't. */
    private fun result(error: AppError?, bn: String, en: String) = (if (error != null) fail(error) else done(lang.pick(bn, en))).copy(final = true)

    private fun leaveFor(page: PhonePage, say: String): ToolResult { ui.send(UiEvent.OpenPhone(page)); return done(say, final = true) }

    // ---- Handlers that need more than a line ----

    private suspend fun checkNumber(person: Contact): ToolResult {
        val risk = shield.lookUp(person.phone)
            ?: return fail(AppError("CHECK_FAILED", "এখন নম্বরটা চেক করা যাচ্ছে না। নিশ্চিত না হয়ে টাকা পাঠাবেন না।", "The number can't be checked right now. Don't send money unless you're sure.")).copy(final = true)
        // "Nothing reported" isn't the same as safe, so don't say it is.
        val say = if (risk.level == RiskLevel.SAFE) lang.pick("এই নম্বরের নামে এখনো কোনো সতর্কতা নেই। তবু অচেনা কাউকে টাকা পাঠানোর আগে নিশ্চিত হয়ে নিন।", "There are no warnings about this number yet. Still, make sure you know who you're paying.")
        else lang.pick("সাবধান। ", "Be careful. ") + risk.text(lang)
        return ok(say = say, final = true) { put("level", risk.level.name.lowercase()); put("reasons", risk.text(lang)) }
    }

    /** Finds the one person or number meant, or asks which. */
    internal suspend fun withPerson(recipient: String, block: suspend (Contact) -> ToolResult): ToolResult {
        val matches = contacts.find(recipient)
        if (matches.size > 1) {
            return fail(AppError("AMBIGUOUS_RECIPIENT", whichOne(matches), whichOne(matches)))
                .copy(card = AssistantCard.Contacts(matches), data = contactsResult(matches).data, final = true)
        }
        val person = matches.firstOrNull()
            ?: PhoneNumber.normalize(recipient)?.let { Contact(it, it, it, it) }
            ?: return fail(if (recipient.any { it.isDigit() }) Errors.INVALID_NUMBER else notFound())
        return if (person.phone == account.get().phone) fail(AppError("OWN_NUMBER", "এটা আপনার নিজের নম্বর।", "That's your own number.")) else block(person)
    }

    internal fun open(screen: Screen, say: String = lang.pick("${screen.bn} খুলেছি।", "Opened ${screen.en}.") + if (screen.isComingSoon) lang.pick(" এটা শীঘ্রই আসছে।", " It's coming soon.") else ""): ToolResult {
        ui.navigate(screen)
        return ok(say = say) { put("opened", screen.key) }.copy(quick = true)
    }

    private suspend fun search(a: Args): ToolResult {
        val type = a.str("type")?.let { TxnType.fromKey(it) ?: return fail(INVALID_ARGUMENT) }
        val from = a.str("date_from")?.let { parseDate(it, endOfDay = false) ?: return fail(INVALID_ARGUMENT) }
        val to = a.str("date_to")?.let { parseDate(it, endOfDay = true) ?: return fail(INVALID_ARGUMENT) }
        val min = a.money("min_amount")
        val max = a.money("max_amount")
        val query = a.str("query")?.trim().orEmpty()
        val people = if (query.isEmpty()) emptySet() else contacts.find(query).map { it.phone }.toSet()
        val found = txns.all().filter { t ->
            (type == null || t.type == type) &&
                (from == null || t.timestamp >= from) && (to == null || t.timestamp <= to) &&
                (min == null || t.amount >= min) && (max == null || t.amount <= max) &&
                (query.isEmpty() || t.phone in people ||
                    listOf(t.nameBn, t.nameEn, t.phone, t.note.orEmpty(), t.id).any { it.contains(BanglaFormat.toLatin(query), true) || it.contains(query, true) })
        }
        return listTransactions(found)
    }

    private fun listTransactions(items: List<Txn>, detailed: Boolean = false): ToolResult {
        if (items.isEmpty()) return ok(say = lang.pick("কোনো লেনদেন পাওয়া যায়নি।", "No transactions found.")) { put("count", 0) }
        val spoken = items.take(if (detailed) 5 else 3).joinToString(" ") { t ->
            val m = money(t.amount)
            when (t.type) {
                TxnType.SENT -> lang.pick("${BanglaFormat.ke(t.nameBn)} পাঠিয়েছেন $m।", "Sent $m to ${t.nameEn}.")
                TxnType.RECEIVED -> lang.pick("${t.nameBn} থেকে পেয়েছেন $m।", "Received $m from ${t.nameEn}.")
                TxnType.RECHARGE -> lang.pick("রিচার্জ করেছেন $m।", "Recharged $m.")
                TxnType.PAYMENT -> lang.pick("${t.nameBn}-এ পেমেন্ট করেছেন $m।", "Paid $m to ${t.nameEn}.")
                TxnType.BILL -> lang.pick("${t.nameBn}-এর বিল দিয়েছেন $m।", "Paid a $m bill to ${t.nameEn}.")
                TxnType.CASHBACK -> lang.pick("ক্যাশব্যাক পেয়েছেন $m।", "Got $m cashback.")
                TxnType.PURCHASE -> lang.pick("${t.nameBn} থেকে কিনেছেন $m।", "Bought from ${t.nameEn} for $m.")
                TxnType.DONATION -> lang.pick("${BanglaFormat.ke(t.nameBn)} দান করেছেন $m।", "Gave $m to ${t.nameEn}.")
                else -> lang.pick("${t.type.bn}, ${t.nameBn}, $m।", "${t.type.en}, ${t.nameEn}, $m.")
            } + when (t.status) {
                TxnStatus.HELD -> lang.pick(" টাকাটা ওনার OmniPay খোলার অপেক্ষায়।", " It's waiting for them to join OmniPay.")
                TxnStatus.RETURNED -> lang.pick(" উনি OmniPay না খোলায় টাকাটা ফেরত এসেছে।", " They didn't join OmniPay, so it came back.")
                else -> ""
            } + if (detailed) " ${BanglaFormat.dateTime(t.timestamp, lang)}।" else ""
        }
        return ok(AssistantCard.Transactions(items.take(20)), spoken) {
            put("count", items.size)
            val (credit, debit) = items.filter { it.status != TxnStatus.RETURNED }.partition { it.type.isCredit }
            amount("total_in", credit.sumOf { it.amount })
            amount("total_out", debit.sumOf { it.amount })
            put("transactions", JsonArray(items.take(20).map { it.toJson() }))
        }
    }

    private fun contactsResult(found: List<Contact>, listing: Boolean = false): ToolResult {
        if (found.isEmpty()) return fail(notFound())
        val names = found.joinToString(", ") { it.name(lang) }
        val ambiguous = !listing && found.size > 1
        return ok(
            card = if (listing || ambiguous) AssistantCard.Contacts(found) else null,
            // A single match is only a step towards something else, so it has nothing to say by itself.
            say = if (ambiguous) whichOne(found) else names.takeIf { listing },
        ) {
            put("ambiguous", ambiguous)
            if (ambiguous) put("instruction", "Ask the user which one. Do not choose for them.")
            put("contacts", JsonArray(found.map { c ->
                buildJsonObject { put("id", c.id); put("name", c.name(lang)); put("phone", c.phone); c.onOmniPay?.let { put("on_omnipay", it) } }
            }))
        }
    }

    /** Without the phone's contacts there are no names to find, so say how to allow them. */
    private fun notFound() = if (contacts.allowed()) CONTACT_NOT_FOUND else AppError(
        "CONTACT_NOT_FOUND",
        "আপনার ফোনের কন্টাক্ট দেখার অনুমতি নেই, তাই নামে খুঁজতে পারছি না। নম্বর বলুন, অথবা বলুন \"কন্টাক্ট দেখার অনুমতি দাও\"।",
        "I can't see your phone's contacts, so I can't find names. Say the number, or say \"allow contacts\".",
    )

    private fun whichOne(found: List<Contact>) = lang.pick(
        "কাকে? ${found.joinToString(" নাকি ") { "${it.nameBn}, শেষে ${BanglaFormat.toBangla(it.phone.takeLast(3))}" }}?",
        "Which one? ${found.joinToString(" or ") { "${it.nameEn}, ending ${it.phone.takeLast(3)}" }}?",
    )

    private suspend fun prepareSend(a: Args, turn: TurnContext): ToolResult {
        val amount = a.money("amount") ?: return fail(Errors.INVALID_AMOUNT)
        val mine = account.get().phone
        return if (PhoneNumber.normalize(a.str("recipient").orEmpty()) == mine) fail(Errors.SELF_TRANSFER)
        else withPerson(a.str("recipient").orEmpty()) { p ->
            // To a number without OmniPay the money waits for it to join. The read-back says so, from the server's check.
            drafted(drafts.create(DraftKind.SEND, p.nameBn, p.nameEn, p.phone, amount, a.str("note")?.take(80)), turn)
        }
    }

    private suspend fun requestMoney(a: Args): ToolResult {
        val amount = a.money("amount") ?: return fail(Errors.INVALID_AMOUNT)
        if (amount > DraftManager.MAX_TXN) return fail(Errors.LIMIT_EXCEEDED)
        return withPerson(a.str("recipient").orEmpty()) { p ->
            if (p.onOmniPay == false || (p.onOmniPay == null && contacts.hasOmniPay(p.phone) == false)) return@withPerson fail(Errors.NOT_ON_OMNIPAY)
            val action = PendingAction.AskMoney(p.phone, p.nameBn, p.nameEn, amount, a.str("note")?.take(80))
            pending.current.value = action
            val question = askQuestion(action)
            ok(AssistantCard.Ask(action, lang.pick("টাকা চাওয়া", "Request money"), question, lang.pick("চান", "Ask")), question, final = true) { put("status", "waiting_for_user_yes") }
        }
    }

    private suspend fun listAsks(): ToolResult {
        account.refresh(0)
        val waiting = asks.waiting()
        val mine = asks.all().filter { !it.incoming && it.status == RequestStatus.PENDING }
        val say = when {
            waiting.isEmpty() && mine.isEmpty() -> lang.pick("কেউ আপনার কাছে টাকা চায়নি, আর আপনার কোনো অনুরোধ খোলা নেই।", "Nobody is asking you for money, and none of your requests are open.")
            waiting.isEmpty() -> lang.pick("কেউ আপনার কাছে টাকা চায়নি। আপনি চেয়েছেন: ", "Nobody is asking you for money. You asked: ") +
                mine.joinToString(", ") { lang.pick("${it.nameBn}-এর কাছে ${money(it.amount)}", "${it.nameEn} for ${money(it.amount)}") } + lang.pick("।", ".")
            else -> {
                // The oldest comes first, and a bare yes pays it.
                val first = waiting.first()
                pending.current.value = PendingAction.PayRequest(first.id)
                (if (waiting.size > 1) lang.pick("${BanglaFormat.toBangla("${waiting.size}")}টা অনুরোধ আছে। প্রথমটা: ", "${waiting.size} people are asking. First: ") else "") +
                    describeAsk(first) + lang.pick(" এখন দেবেন? \"হ্যাঁ\" বা \"না\" বলুন।", " Pay it now? Say \"yes\" or \"no\".")
            }
        }
        val shown = waiting + mine
        return ok(AssistantCard.MoneyRequests(shown).takeIf { shown.isNotEmpty() }, say, final = waiting.isNotEmpty()) {
            put("asking_you", JsonArray(waiting.map { it.toJson() }))
            put("you_asked", JsonArray(mine.map { it.toJson() }))
        }
    }

    private suspend fun answerAsk(a: Args, turn: TurnContext): ToolResult {
        val action = a.str("action")
        val id = a.str("request_id")
        account.refresh(0)
        val open = if (action == "cancel") asks.all().filter { !it.incoming && it.status == RequestStatus.PENDING } else asks.waiting()
        val r = id?.let { i -> open.firstOrNull { it.id == i } } ?: open.singleOrNull().takeIf { id == null }
            ?: return fail(if (open.size > 1 && id == null) AppError("WHICH_REQUEST", "কোনটা? " + open.joinToString(" নাকি ") { "${it.nameBn}, ${money(it.amount)}" } + "?",
                "Which one? " + open.joinToString(" or ") { "${it.nameEn}, ${money(it.amount)}" } + "?") else REQUEST_GONE)
        return when (action) {
            "pay" -> payAsk(r, turn)
            "decline" -> declineAsk(r)
            "cancel" -> withdrawAsk(r)
            else -> fail(INVALID_ARGUMENT)
        }
    }

    private suspend fun invite(p: Contact): ToolResult {
        val waiting = txns.all().firstOrNull { it.phone == p.phone && it.status == TxnStatus.HELD }
        ui.send(UiEvent.Invite(p.phone, inviteText(waiting)))
        return done(lang.pick("মেসেজ অ্যাপ খুলছি, লেখা বসানো আছে। পাঠাতে সেন্ড চাপুন।", "Opening your messages with the text filled in. Press send to send it."), final = true)
    }

    /** What the owner texts someone without OmniPay. Sent from their own phone, so OmniPay pays for no messages. */
    fun inviteText(waiting: Txn?): String {
        val until = waiting?.heldUntil?.let { BanglaFormat.dateTime(it, lang).substringBefore(',') }
        return if (waiting != null) lang.pick(
            "আমি OmniPay দিয়ে আপনাকে ${money(waiting.amount)} পাঠিয়েছি। ${until?.let { "$it-এর মধ্যে " }.orEmpty()}এই নম্বরে OmniPay খুললেই টাকাটা পেয়ে যাবেন। $DOWNLOAD_URL",
            "I sent you ${money(waiting.amount)} with OmniPay. Open OmniPay with this number${until?.let { " by $it" }.orEmpty()} and it's yours. $DOWNLOAD_URL",
        ) else lang.pick(
            "OmniPay দিয়ে কথা বলেই টাকা পাঠানো যায়। এই নম্বরে খুলে নিন: $DOWNLOAD_URL",
            "With OmniPay you can send money just by talking. Get it for this number: $DOWNLOAD_URL",
        )
    }

    private suspend fun prepareBill(a: Args, turn: TurnContext): ToolResult {
        val biller = Biller.fromKey(a.str("biller")) ?: return fail(INVALID_ARGUMENT)
        val number = a.str("account_number")?.let { BanglaFormat.toLatin(it).filter(Char::isDigit) } ?: account.get().billAccount(biller)
            ?: return fail(AppError("ACCOUNT_NEEDED", "${biller.bn}-এর ${biller.numberBn} বলুন।", "What's the ${biller.numberEn.lowercase()} for ${biller.en}?"))
        if (!Biller.validAccount(number)) return fail(AppError("INVALID_ACCOUNT", "${biller.numberBn} ৬ থেকে ১২ সংখ্যার হয়। আবার বলুন।", "A ${biller.numberEn.lowercase()} has 6 to 12 digits. Please say it again."))
        val bill = account.bill(biller, number) ?: return fail(Errors.NO_SERVER)
        if (bill.paid) return done(lang.pick("${biller.bn}-এর ${bill.monthBn} মাসের বিল আগেই দেওয়া হয়েছে।", "The ${bill.monthEn} bill for ${biller.en} is already paid."), final = true)
        return drafted(drafts.create(DraftKind.BILL, biller.bn, biller.en, bill.phone, bill.amount, note = number, bill = bill), turn)
    }

    private suspend fun prepareRecharge(a: Args, turn: TurnContext): ToolResult {
        val raw = a.str("phone_number").orEmpty()
        val phone = if (raw.lowercase() in setOf("me", "self", "my", "mine")) account.get().phone
        else PhoneNumber.normalize(raw) ?: contacts.find(raw).singleOrNull()?.phone ?: return fail(Errors.INVALID_NUMBER)
        val amount = a.money("amount") ?: return fail(Errors.INVALID_AMOUNT)
        // The operator follows the number unless the user named one (numbers can be ported).
        val operator = PhoneOperator.fromKey(a.str("operator")) ?: PhoneOperator.detect(phone)
        val contact = contacts.find(phone).firstOrNull()
        return drafted(drafts.create(DraftKind.RECHARGE, contact?.nameBn ?: phone, contact?.nameEn ?: phone, phone, amount, operator = operator), turn)
    }

    private suspend fun prepareQr(a: Args, turn: TurnContext): ToolResult {
        val qr = QrPayload.parse(a.str("qr_data").orEmpty()) ?: return fail(Errors.INVALID_QR)
        if (qr.to == account.get().phone) return fail(Errors.SELF_TRANSFER)
        qr.orderId?.let { return store.payOrder(it, turn) }
        val amount = qr.amount ?: a.money("amount")
            ?: return fail(AppError("AMOUNT_REQUIRED", "${BanglaFormat.ke(qr.name)} কত টাকা দেবেন?", "How much do you want to pay ${qr.name}?"))
        val known = contacts.find(qr.to).firstOrNull()
        return drafted(drafts.create(DraftKind.QR_PAYMENT, known?.nameBn ?: qr.name, known?.nameEn ?: qr.name, qr.to, amount), turn)
    }

    internal fun drafted(result: DraftResult, turn: TurnContext): ToolResult = when (result) {
        is DraftResult.Rejected -> fail(result.error).copy(final = result.error.code == Errors.RISK_BLOCKED)
        is DraftResult.Ok -> {
            val d = result.draft
            turn.draftsAskedThisTurn += d.id
            pending.current.value = PendingAction.Pay(d.id)
            ok(AssistantCard.Confirm(d), d.readBack(lang), final = true) {
                put("transaction_draft_id", d.id); put("recipient", d.name(lang)); put("phone", d.phone); amount("amount", d.amount)
                put("status", "waiting_for_user_yes"); put("expires_in_seconds", DraftManager.TTL_MS / 1000)
                put("fraud_risk", d.risk.level.name.lowercase())
            }
        }
    }

    private suspend fun updateSetting(a: Args): ToolResult = when (a.str("key")) {
        "language" -> a.lang("value")?.let { setAppLanguage(it) }
        "voice_language" -> a.lang("value")?.let { setVoiceLanguage(it) }
        "speech_rate" -> a.num("value")?.let { setSpeechRate(it) }
        "accessibility_mode" -> a.bool("value")?.let { setAccessibility(it) }
        "voice_assistant" -> a.bool("value")?.let { on ->
            if (on && !settings.current.accessibilityMode) fail(ACCESSIBILITY_REQUIRED)
            else if (on || !settings.current.accessibilityMode) setVoice(on)
            else askFirst(
                PendingAction.VoiceOff, "ভয়েস বন্ধ করবেন?" to "Turn the voice off?",
                "অ্যাক্সেসিবিলিটি মোড বন্ধ করলে স্বয়ংক্রিয় কথা বলা ও মাইক বন্ধ হবে।" to "Turning off accessibility mode also stops spoken guidance and automatic listening.",
                "বন্ধ করুন" to "Turn off",
            )
        }
        "biometric_method" -> setBiometricMethod(a.str("value"))
        "contrast" -> Contrast.entries.firstOrNull { it.name.equals(a.str("value"), ignoreCase = true) }?.let { v ->
            settings.update { it.copy(contrast = v) }
            if (settings.current.effectiveContrast != v) done(lang.pick("সেভ করেছি। তবে অ্যাক্সেসিবিলিটি মোড চালু থাকলে কনট্রাস্ট সবসময় বেশি থাকে।", "Saved. While accessibility mode is on, contrast stays high."))
            else done(when (v) {
                Contrast.STANDARD -> lang.pick("কনট্রাস্ট সাধারণ করেছি।", "Contrast is standard.")
                Contrast.MEDIUM -> lang.pick("কনট্রাস্ট মাঝারি করেছি।", "Contrast is medium.")
                Contrast.HIGH -> lang.pick("কনট্রাস্ট বেশি করেছি।", "Contrast is high.")
            })
        }
        "reduced_motion" -> a.bool("value")?.let { on ->
            settings.update { it.copy(reducedMotion = on) }
            done(if (on) lang.pick("নড়াচড়া কমিয়েছি।", "Reduced motion is on.") else lang.pick("নড়াচড়া আগের মতো করেছি।", "Reduced motion is off."))
        }
        "color_vision" -> ColorVision.fromKey(a.str("value")?.lowercase())?.let { v ->
            settings.update { it.copy(colorVision = v) }
            done(lang.pick("রং বদলেছি: ${v.bn}।", "Colours changed: ${v.en}."))
        }
        // Anything else is deliberately out of the model's reach.
        else -> fail(AppError("UNKNOWN_SETTING", "এই সেটিংটা বদলানো যায় না।", "That setting can't be changed."))
    } ?: fail(INVALID_ARGUMENT)

    private suspend fun setSpeechRate(rate: Double): ToolResult {
        if (rate !in 0.5..2.0) return fail(AppError("OUT_OF_RANGE", "স্পিড ০.৫ থেকে ২ এর মধ্যে হতে হবে।", "The rate must be between 0.5 and 2."))
        settings.update { it.copy(speechRate = rate.toFloat()) }
        return done(lang.pick("কথার স্পিড বদলেছি।", "Speech rate changed."))
    }

    private suspend fun setVoiceLanguage(l: Lang): ToolResult {
        settings.update { it.copy(voiceLanguage = l) }
        return done(if (l == Lang.BN) lang.pick("এখন বাংলায় বলুন।", "You can speak Bangla now.") else lang.pick("এখন ইংরেজিতে বলুন।", "You can speak English now."))
    }

    private suspend fun setAppLanguage(l: Lang): ToolResult {
        settings.update { it.copy(language = l, voiceLanguage = l) }
        return done(l.pick("এখন থেকে বাংলায় কথা বলব।", "I'll speak English from now on."))
    }

    /** Compatibility path for the old voice switch. It cannot enable speech outside accessibility mode. */
    suspend fun setVoice(on: Boolean): ToolResult {
        pending.clear(PendingAction.VoiceOff)
        if (on && !settings.current.accessibilityMode) return fail(ACCESSIBILITY_REQUIRED)
        val text = if (on) lang.pick("ভয়েস অ্যাসিস্ট্যান্ট চালু করেছি।", "The voice assistant is on.")
            else lang.pick("অ্যাক্সেসিবিলিটি মোড বন্ধ করছি।", "Turning accessibility mode off.")
        if (!on && settings.current.speaks) speak(text)
        settings.update { it.copy(voiceAssistant = on, accessibilityMode = it.accessibilityMode && on) }
        return done(text, final = true)
    }

    private suspend fun setAccessibility(on: Boolean): ToolResult {
        settings.update { it.copy(accessibilityMode = on) }
        return done(if (on) lang.pick("অ্যাক্সেসিবিলিটি মোড চালু করেছি।", "Accessibility mode is on.") else lang.pick("অ্যাক্সেসিবিলিটি মোড বন্ধ করেছি।", "Accessibility mode is off."))
    }

    private suspend fun setBiometricMethod(key: String?): ToolResult {
        val method = BiometricMethod.entries.firstOrNull { it.key == key } ?: return fail(INVALID_ARGUMENT)
        settings.update { it.copy(biometricMethod = method) }
        return done(lang.pick("${method.bn} সেট করেছি।", "${method.en} is now your preference."))
    }

    // ---- Helpers ----

    internal fun handlers(vararg h: Pair<String, Handler>): Map<String, Handler> = mapOf(*h)
    internal fun fail(error: AppError) = ToolResult(error = error, say = error.text(lang))
    internal fun done(say: String, final: Boolean = false) = ok(say = say, final = final) { put("message", say) }
    internal fun ok(card: AssistantCard? = null, say: String? = null, final: Boolean = false, data: JsonObjectBuilder.() -> Unit) =
        ToolResult(buildJsonObject(data), card = card, say = say, final = final)

    /** Adds both a number the model can compare and a ready-formatted string it can speak. */
    internal fun JsonObjectBuilder.amount(key: String, poisha: Long) {
        put(key, poisha / 100.0)
        put("${key}_text", money(poisha))
    }

    internal fun Txn.toJson() = buildJsonObject {
        put("id", id); put("type", type.key); put("name", name(lang)); put("phone", phone); amount("amount", amount)
        put("time", BanglaFormat.dateTime(timestamp, lang)); put("status", status.name.lowercase()); note?.let { put("note", it) }
    }

    private fun MoneyRequest.toJson() = buildJsonObject {
        put("request_id", id); put("name", name(lang)); put("phone", phone); amount("amount", amount)
        note?.let { put("note", it) }; put("status", status.key)
    }

    private fun AgentLink.toJson() = buildJsonObject {
        put("id", id); put("name", name)
        put("permissions", JsonArray(scopes.map { JsonPrimitive(it.key) }))
        lastUsedAt?.let { put("last_used", BanglaFormat.dateTime(it, lang)) }
    }

    private fun parseDate(text: String, endOfDay: Boolean): Long? = runCatching {
        if ("T" in text && text.endsWith("Z")) return Instant.parse(text).toEpochMilli()
        val day = LocalDate.parse(text.take(10)).let { if (endOfDay) it.plusDays(1) else it }
        day.atStartOfDay(BanglaFormat.DHAKA).toInstant().toEpochMilli() - if (endOfDay) 1 else 0
    }.getOrNull()

    companion object {
        const val HOTLINE = "09600000000"
        val SETTING_KEYS = listOf("language", "voice_language", "speech_rate", "contrast", "accessibility_mode", "voice_assistant", "reduced_motion", "color_vision", "biometric_method")

        /** The pages the assistant may open as settings. Calling support is its own tool. */
        val PHONE_PAGES = PhonePage.entries - PhonePage.CALL_SUPPORT
        const val MAX_NAME = 40

        private val DEMO_ACCOUNT = AppError("DEMO_ACCOUNT", "ডেমো অ্যাকাউন্টে মুখ, ফিঙ্গারপ্রিন্ট বা PIN নেই, আর এটা মোছাও যায় না।", "The demo account has no face, fingerprint or PIN, and can't be deleted.")
        private val NO_SENSOR = AppError("NO_SENSOR", "এই ফোনে ফিঙ্গারপ্রিন্ট সেন্সর নেই।", "This phone has no fingerprint sensor.")
        private val ACCESSIBILITY_REQUIRED = AppError("ACCESSIBILITY_REQUIRED", "ভয়েস গাইড শুধু অ্যাক্সেসিবিলিটি মোডে চালু হয়।", "Spoken guidance is only available in accessibility mode.")
        internal val INVALID_ARGUMENT = AppError("INVALID_ARGUMENT", "ঠিক বুঝতে পারিনি। আবার বলুন।", "I didn't get that. Please say it again.")
        private val CONTACT_NOT_FOUND = AppError("CONTACT_NOT_FOUND", "এই নামে কাউকে পাইনি। নামটা আবার বলুন, অথবা নম্বর বলুন।", "I couldn't find that contact. Say the name again, or give a number.")
        private val AGENT_REQUEST_GONE = Errors.AGENT_REQUEST_GONE
        private val TXN_NOT_FOUND = AppError("TRANSACTION_NOT_FOUND", "লেনদেনটা পাওয়া যায়নি।", "I couldn't find that transaction.")
        private val REQUEST_GONE = AppError("REQUEST_NOT_FOUND", "এমন কোনো খোলা অনুরোধ নেই।", "There's no open request like that.")
        /** Where someone without OmniPay can get it. */
        const val DOWNLOAD_URL = "https://github.com/A7reus/OmniPay/releases/latest"
    }
}

internal typealias Handler = suspend (Args, TurnContext) -> ToolResult

/** Lenient argument reader: models sometimes send numbers as strings, or in Bangla digits. */
internal class Args(private val json: JsonObject) {
    fun str(key: String): String? = (json[key] as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null }
    fun num(key: String): Double? = str(key)?.let { BanglaFormat.toLatin(it).replace(",", "").toDoubleOrNull() }?.takeIf { it.isFinite() }
    fun money(key: String): Long? = num(key)?.takeIf { it > 0 && it < 1e9 }?.let { Math.round(it * 100) }
    fun int(key: String): Int? = num(key)?.takeIf { it > 0 && it < 1000 && it == Math.floor(it) }?.toInt()
    fun bool(key: String): Boolean? = when (str(key)?.lowercase()) { "true", "on", "1" -> true; "false", "off", "0" -> false; else -> null }
    fun lang(key: String): Lang? = Lang.entries.firstOrNull { it.code == str(key)?.lowercase() }
    fun strings(key: String): List<String> = (json[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
}
