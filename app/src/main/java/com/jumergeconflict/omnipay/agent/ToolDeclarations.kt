package com.jumergeconflict.omnipay.agent

import com.jumergeconflict.omnipay.data.repo.ColorVision
import com.jumergeconflict.omnipay.data.Biller
import com.jumergeconflict.omnipay.data.TxnType
import com.jumergeconflict.omnipay.data.repo.BiometricMethod
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.util.PhoneOperator
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Function declarations sent to Gemini. Every name here must have a handler in ToolExecutor (a unit test checks this). */
object ToolDeclarations {
    private val LANGS = listOf("bn", "en")
    private val METHODS = BiometricMethod.entries.map { it.key }

    val all: JsonArray = JsonArray(
        listOf(
            // Navigation
            fn("navigate_to", "Open a screen of the app.", "screen!" to enum(Screen.entries.filter { it.forAssistant }.map { it.key })),
            fn("go_back", "Go back to the previous screen."),
            fn("open_more_menu", "Open or close the home screen's More menu (recharge, my QR, group send, repeating payments, offers, all services, account health, credit import).", "open" to prop("boolean", "Default true")),
            fn("close_assistant", "Close the assistant and show the screen behind it. This is what \"turn off the assistant\" (অ্যাসিস্ট্যান্ট বন্ধ করো) means."),
            fn("open_phone_settings", "Open the phone's own settings: OmniPay's camera and microphone permissions, its notification settings (to turn them off), the speech service, or adding a finger to the phone.", "page!" to enum(ToolExecutor.PHONE_PAGES.map { it.key })),
            // Voice
            fn("start_voice_listening", "Start listening to the user again after this reply."),
            fn("stop_voice_listening", "Stop listening and stop speaking after this reply."),
            fn("switch_to_text_input", "Show the keyboard so the user can type."),
            fn("read_screen_aloud", "Get a summary of what is on the current screen, to read it to the user."),
            fn("set_speech_rate", "Change how fast the assistant speaks.", "rate!" to num("0.5 (slow) to 2.0 (fast); 1.0 is normal")),
            fn("set_voice_language", "Change only the language the assistant listens for.", "language!" to enum(LANGS)),
            // Account
            fn("get_balance", "Get the current account balance."),
            fn("get_account_info", "Get the user's name, mobile number and balance.", "include_nid" to prop("boolean", "Also get the last 4 digits of the NID. Only if the user asks for them")),
            fn("change_name", "Change the name on the account.", "name!" to str("The new name, as the user said it")),
            fn("show_amounts", "Show or hide the balance on the Home screen's big card, the only amount the app hides. Not needed to answer questions about it.", "visible!" to prop("boolean")),
            // Transactions
            fn("get_recent_transactions", "Get the latest transactions.", "limit" to int("1 to 20, default 5")),
            fn(
                "search_transactions", "Search the transaction history.",
                "query" to str("Name, number or note to look for"),
                "type" to enum(TxnType.entries.map { it.key }),
                "date_from" to str("ISO-8601 date, inclusive"), "date_to" to str("ISO-8601 date, inclusive"),
                "min_amount" to num("Taka"), "max_amount" to num("Taka"),
            ),
            fn("get_transaction_details", "Get one transaction.", "transaction_id!" to str("Like TXN7K2M15")),
            fn("read_transactions_aloud", "Read specific transactions to the user in full.", "transaction_ids!" to strings("Transaction IDs")),
            // Send money
            fn("find_contact", "Find people in the phone's contacts by name (Bangla or English) or number. Returns every match, with on_omnipay: only OmniPay accounts can be asked for money, and money sent to other numbers waits for them to join.", "name_or_number!" to str("Without suffixes: রহিম, not রহিমকে")),
            fn("get_saved_contacts", "List the phone's contacts, OmniPay accounts first."),
            fn("allow_contacts", "Ask the phone to let OmniPay read the contacts, when the user wants names found or listed."),
            fn("allow_notifications", "Ask the phone to let OmniPay show notifications (an AI app waiting for approval, money received) while the app is closed."),
            fn(
                "prepare_send_money", "Create a send-money draft to any Bangladeshi mobile number. Does not move money. To a number without OmniPay, the money waits for it to join and the app says so.",
                "recipient!" to str("The contact's name as the user said it, a contact id, or an 11-digit number"), "amount!" to num("Taka"), "note" to str("Optional note"),
            ),
            fn("confirm_transaction", "Run a draft after the user said yes to it. OmniPay then checks who is paying, by face, fingerprint or PIN.", "transaction_draft_id!" to str("Draft id")),
            fn("cancel_transaction", "Cancel a draft.", "transaction_draft_id!" to str("Draft id")),
            // Fraud
            fn("check_number", "Look up whether a number has been reported or flagged for fraud. Use when the user asks if a person or number is safe.", "recipient!" to str("A contact's name or id, or an 11-digit number")),
            fn("report_number", "Start a fraud report about a number. The app asks the user to confirm.", "recipient!" to str("A contact's name or id, or an 11-digit number")),
            // Recharge
            fn(
                "prepare_mobile_recharge", "Create a mobile recharge draft. Does not move money.",
                "phone_number!" to str("11-digit number, or \"me\" for the user's own number"), "amount!" to num("Taka, 20 to 1000"),
                "operator" to enum(PhoneOperator.entries.map { it.key }),
            ),
            // Asking for money
            fn(
                "request_money", "Ask someone with an OmniPay account for money. Nothing moves; the app reads it back and asks the user for a yes first.",
                "recipient!" to str("The contact's name as the user said it, a contact id, or an 11-digit number"), "amount!" to num("Taka"), "note" to str("Optional: what it is for"),
            ),
            fn("list_money_requests", "Read out who is asking the user for money, and the user's own open requests. The app then asks whether to pay the first one."),
            fn(
                "answer_money_request", "Pay or decline someone's request for money, or cancel one of the user's own. Pay makes a payment draft that the app reads back.",
                "action!" to enum(listOf("pay", "decline", "cancel")), "request_id" to str("From list_money_requests; may be left out if only one fits"),
            ),
            fn("invite_to_omnipay", "Open the phone's messages app with an invitation to OmniPay for someone, mentioning money waiting for them. The user presses send.", "recipient!" to str("A contact's name or id, or an 11-digit number")),
            // Everyday
            fn(
                "prepare_group_send", "Send money to 2-7 people in one go: one draft read back once, one yes, one check of who is paying. Does not move money.",
                "recipients!" to strings("Each person as the user said the name, a contact id, or an 11-digit number"),
                "amount" to num("Taka each, when everyone gets the same"), "amounts" to strings("Taka for each person, in the same order, when they differ"), "note" to str("Optional"),
            ),
            fn(
                "scheduled_payments", "Repeating payments (rent, a parent's allowance). They never pay by themselves: when one is due the app asks the user, and it is paid only after their yes and a check of who is paying. list also offers to pay the first due one.",
                "action!" to enum(listOf("list", "create", "pay", "skip", "stop")),
                "recipient" to str("create: whom to pay; pay/skip/stop: whose one"), "amount" to num("create: taka each time"),
                "every" to enum(listOf("month", "week")), "day" to int("create: day of the month 1-28, or of the week 0-6 with 0 = Monday. Leave out for today"),
                "note" to str("create: optional"), "schedule_id" to str("pay/skip/stop: from list, if known"),
            ),
            fn("set_favourite", "Add someone to the user's favourites (প্রিয়), who come first when picking whom to pay, or take them off.", "recipient!" to str("A contact's name or id, or an 11-digit number"), "favourite" to prop("boolean", "Default true; false takes them off")),
            fn("get_limits", "How much more the user can send, pay and recharge today and this month."),
            fn("make_statement", "A month's statement: says the totals and opens a PDF to save or share.", "month" to str("\"last\" (default), \"this\", or YYYY-MM")),
            fn("list_offers", "The cashback offers, and which ones the user has already had this time. Cashback comes by itself after a payment."),
            // Store and donations
            fn(
                "list_store", "What the sample store sells: bus, train and cinema tickets, game top-ups, gift vouchers, and internet or minute packs. Without a category it lists the categories.",
                "category" to enum(listOf("bus", "train", "movie", "game", "voucher", "pack")),
            ),
            fn(
                "buy_item", "Order something from the store and create a payment draft for it. Does not move money. Call list_store first if the item is unclear.",
                "item!" to str("item_id from list_store, or the item's name"), "quantity" to int("Seats, 1-4; only for tickets. Default 1"),
                "player_id" to str("For game top-ups: the player ID, 6-12 digits"), "phone" to str("For packs: the 11-digit number it is for"),
            ),
            fn("list_purchases", "What the user has bought, with each ticket number (PNR), voucher code or reference."),
            fn(
                "donate", "Give to one of the sample charities. Without a charity or an amount it lists the charities. With both it creates a payment draft; it does not move money.",
                "charity" to str("Charity key or name from the list"), "amount" to num("Taka, at least 10"),
            ),
            // Money in and out (a sample bank and sample agents)
            fn(
                "add_money", "Add money to OmniPay from the user's own sample bank account or debit card. Without a source or amount it says the bank balance and asks. With both it creates a draft; it does not move money.",
                "source" to enum(listOf("account", "card")), "amount" to num("Taka"),
            ),
            fn("transfer_to_bank", "Send money from OmniPay to the user's own sample bank account. Creates a draft; it does not move money.", "amount" to num("Taka")),
            fn("find_agents", "List the nearest sample cash agents, whether they are open and how far, for cash in or cash out."),
            fn(
                "cash_out", "Cash out at a sample agent, with a 1.5% charge. Creates a draft that says the charge and total; it does not move money. Without an agent it uses the nearest open one if the location is known, otherwise lists them.",
                "agent" to str("Agent name, area or number, or \"nearest\""), "amount" to num("Taka"),
            ),
            fn(
                "cash_in", "Cash in at a sample agent: in real life the user hands over cash; in this demo the money simply arrives. Money only comes in, so no yes is needed.",
                "agent" to str("Agent name, area or number, or \"nearest\""), "amount" to num("Taka, at least 50"),
            ),
            fn("sample_remittance", "Get today's sample remittance from a relative abroad through a sample company, with the 2.5% government incentive. Once a day.", "partner" to enum(listOf("morupoth", "sagorpar", "duradesh"))),
            fn("allow_location", "Ask the phone to let OmniPay know its rough location, only to list the nearest agents first. It never leaves the phone."),
            // Credit score, loans and savings (sample, at the same sample bank)
            fn("credit_score", "The user's sample credit score with the reasons for it, how much they may borrow, their loan if one runs, and how to raise the score."),
            fn(
                "take_loan", "Borrow from the sample bank. Without an amount or months it says the limit, terms and rate, and asks. With both it creates a draft that says the total and monthly instalment; it does not move money.",
                "amount" to num("Taka"), "months" to int("1, 3 or 6"),
            ),
            fn(
                "repay_loan", "Repay the running loan: the next instalment, all of it (less interest when early), or an amount. Without how or an amount it says both and asks. Creates a draft.",
                "how" to enum(listOf("instalment", "full")), "amount" to num("Taka"),
            ),
            fn("my_savings", "The user's DPS and FDR savings plans: what is in each, profit so far and the next instalment."),
            fn(
                "open_savings", "Open a sample DPS (the same deposit each month, each one approved when asked) or FDR (one deposit for a fixed time). Without all of type, amount and months it says the options and asks. With all it creates a draft for the first deposit; it does not move money.",
                "type" to enum(listOf("dps", "fdr")), "amount" to num("Taka: a DPS's monthly deposit, or an FDR's whole amount"), "months" to int("DPS 6, 12 or 24; FDR 3, 6 or 12"),
            ),
            fn("savings_deposit", "Pay the next instalment of a DPS. Creates a draft.", "plan" to str("Plan code, \"dps\", or its monthly amount. Leave out if there is only one")),
            fn("close_savings", "Close a DPS or FDR and bring its money to OmniPay; before the end only part of the profit is paid. Creates a draft that says what comes back.", "plan" to str("Plan code, \"dps\", \"fdr\" or its amount. Leave out if there is only one")),
            // Bills
            fn(
                "prepare_bill_payment", "Look up last month's bill with a sample company and create a payment draft. Does not move money.",
                "biller!" to enum(Biller.entries.map { it.key }), "account_number" to str("Meter, customer or account number, 6-12 digits. Leave out to use the one paid last time"),
            ),
            // QR
            fn("open_qr_scanner", "Open the camera to scan a QR code."),
            fn("pick_qr_image", "Scan a QR code from a picture in the phone's gallery instead of the camera."),
            fn("prepare_qr_payment", "Create a payment draft from a scanned OmniPay QR code. Does not move money.", "qr_data!" to str("The omnipay:// text"), "amount" to num("Taka; needed if the QR has no amount")),
            // Biometrics
            fn("request_biometric_verification", "Ask the user to prove who they are by face, fingerprint or PIN. Not needed for payments, which do it themselves.", "method!" to enum(METHODS), "purpose!" to str("Short reason")),
            fn("get_biometric_status", "Check which ways of proving who they are the user has set up."),
            fn("set_biometric_method", "Choose what is tried first, face or fingerprint. The PIN is always the last resort.", "method!" to enum(METHODS)),
            fn("set_face_unlock", "Turn recognising the user's face (মুখ) on or off, including opening the app with the face (মুখ দিয়ে খোলা). On also scans the face again if it is already on. Off deletes the face data. The app checks who it is first.", "enabled!" to prop("boolean")),
            fn("set_fingerprint", "Turn the fingerprint on or off for this phone. The app checks who it is first.", "enabled!" to prop("boolean")),
            fn("change_pin", "Open the keypad for choosing a new OmniPay PIN. The app checks who it is first. Never ask for the PIN itself."),
            // AI agents
            fn("list_connected_agents", "List the AI apps (Claude and others) connected to the account over MCP, and how many requests are waiting."),
            fn("list_agent_requests", "Read out what a connected AI app is asking for (to connect, send money, recharge). The user then says yes or no."),
            fn(
                "answer_agent_request", "Answer an AI app's request. A yes is put to the user again and then needs their face or fingerprint; never approve without the user's own yes.",
                "request_id" to str("From list_agent_requests; may be left out if only one is waiting"), "approve!" to prop("boolean"),
            ),
            fn("disconnect_agent", "Disconnect a connected AI app, so it can't use the account any more.", "agent!" to str("Its name or id")),
            fn("how_to_connect_agent", "Explain how to connect Claude or another AI app to OmniPay, and open the AI agents page."),
            // Notifications
            fn("get_notifications", "Get notifications."),
            fn("mark_notifications_read", "Mark notifications as read. Without ids, marks all.", "notification_ids" to strings("Notification ids")),
            // Settings
            fn("get_settings", "Get the app settings and version."),
            fn("update_setting", "Change one setting.", "key!" to enum(ToolExecutor.SETTING_KEYS), "value!" to str("New value. true/false for switches (voice_assistant is this assistant's spoken voice: off only when the user plainly asks the app to stop talking or turn the voice off, never for the face), 0.5-2.0 for speech_rate, bn/en for languages, standard/medium/high for contrast, ${ColorVision.entries.joinToString("/") { it.key }} for color_vision (pick by which colours the user has trouble with)")),
            fn("set_app_language", "Switch the whole app, including voice, to Bangla or English.", "language!" to enum(LANGS)),
            fn("set_accessibility_mode", "Turn larger text, high contrast and more spoken detail on or off.", "enabled!" to prop("boolean")),
            fn("reset_demo_data", "Put the demo account's sample balance and history back to how they started. The app asks the user to confirm."),
            fn("lock_app", "Lock the app."),
            fn("log_out", "Log out. Logging in again needs the mobile number, then the face, fingerprint or OmniPay PIN."),
            fn("delete_account", "Delete the user's OmniPay account for good. The app explains what is deleted, asks for a yes and checks who it is."),
            // Help
            fn("contact_support", "Show the support screen with the hotline number.", "issue" to str("What the user needs help with")),
            fn("call_support", "Open the phone's dialer with the support number filled in."),
        ),
    )

    /** A trailing "!" on a parameter name marks it as required. */
    private fun fn(name: String, description: String, vararg params: Pair<String, JsonObject>) = buildJsonObject {
        put("name", name)
        put("description", description)
        if (params.isNotEmpty()) putJsonObject("parameters") {
            put("type", "object")
            putJsonObject("properties") { params.forEach { (key, schema) -> put(key.removeSuffix("!"), schema) } }
            val required = params.map { it.first }.filter { it.endsWith("!") }.map { JsonPrimitive(it.removeSuffix("!")) }
            if (required.isNotEmpty()) put("required", JsonArray(required))
        }
    }

    private fun prop(type: String, description: String? = null, values: List<String>? = null) = buildJsonObject {
        put("type", type)
        description?.let { put("description", it) }
        values?.let { v -> put("enum", JsonArray(v.map(::JsonPrimitive))) }
    }

    private fun str(description: String) = prop("string", description)
    private fun num(description: String) = prop("number", description)
    private fun int(description: String) = prop("integer", description)
    private fun enum(values: List<String>) = prop("string", values = values)
    private fun strings(description: String, values: List<String>? = null) = buildJsonObject {
        put("type", "array")
        put("description", description)
        put("items", prop("string", values = values))
    }
}
