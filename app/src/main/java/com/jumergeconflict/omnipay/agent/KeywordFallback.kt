package com.jumergeconflict.omnipay.agent

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Tiny offline command matcher, used only when Gemini can't be reached. It never prepares payments. */
object KeywordFallback {
    data class Command(val tool: String, val args: JsonObject = JsonObject(emptyMap()))

    private fun nav(screen: String) = Command("navigate_to", JsonObject(mapOf("screen" to JsonPrimitive(screen))))
    private fun switch(tool: String, on: Boolean) = Command(tool, JsonObject(mapOf("enabled" to JsonPrimitive(on))))
    private fun setting(key: String, value: String) = Command("update_setting", JsonObject(mapOf("key" to JsonPrimitive(key), "value" to JsonPrimitive(value))))
    private fun language(code: String) = Command("set_app_language", JsonObject(mapOf("language" to JsonPrimitive(code))))

    // First match wins, so specific phrases come before general ones.
    private val rules: List<Pair<List<String>, Command>> = listOf(
        listOf("অ্যাকাউন্ট মুছ", "একাউন্ট মুছ", "অ্যাকাউন্ট ডিলিট", "একাউন্ট ডিলিট", "delete my account", "delete account") to Command("delete_account"),
        listOf("পিন বদল", "পিন চেঞ্জ", "pin বদল", "change pin", "change my pin", "new pin") to Command("change_pin"),
        listOf("লগ আউট", "লগআউট", "log out", "logout", "sign out") to Command("log_out"),
        listOf("সাপোর্টে কল", "সাপোর্টে ফোন", "হটলাইনে কল", "হটলাইনে ফোন", "call support", "call the hotline") to Command("call_support"),
        listOf("ফিঙ্গারপ্রিন্ট বন্ধ", "fingerprint off", "turn off my fingerprint", "turn off fingerprint") to switch("set_fingerprint", false),
        listOf("ফিঙ্গারপ্রিন্ট চালু", "ফিঙ্গারপ্রিন্ট যোগ", "fingerprint on", "turn on my fingerprint", "turn on fingerprint", "add my fingerprint") to switch("set_fingerprint", true),
        listOf("ভয়েস বন্ধ", "ভয়েস অ্যাসিস্ট্যান্ট বন্ধ", "চুপ থাকো", "voice off", "turn off the voice", "turn off voice", "stop talking") to setting("voice_assistant", "false"),
        listOf("ভয়েস চালু", "ভয়েস অ্যাসিস্ট্যান্ট চালু", "voice on", "turn on the voice", "turn on voice") to setting("voice_assistant", "true"),
        listOf("কন্টাক্ট দেখার অনুমতি", "কন্টাক্টের অনুমতি", "কন্টাক্ট দেখ", "allow contacts", "allow my contacts", "contacts permission", "see my contacts") to Command("allow_contacts"),
        listOf("নোটিফিকেশন চালু", "নোটিফিকেশনের অনুমতি", "নোটিফিকেশন দেখানোর অনুমতি", "allow notifications", "turn on notifications", "notifications on", "notification permission") to Command("allow_notifications"),
        listOf("লোকেশন", "অবস্থান", "location") to Command("allow_location"),
        listOf("কাছের এজেন্ট", "এজেন্ট কোথায়", "এজেন্ট খুঁজ", "nearest agent", "nearby agent", "find an agent", "cash agent") to Command("find_agents"),
        listOf("ক্যাশ আউট", "ক্যাশআউট", "cash out", "cashout") to nav("cash_out"),
        listOf("ক্যাশ ইন", "ক্যাশইন", "cash in") to nav("cash_in"),
        listOf("অ্যাড মানি", "এড মানি", "add money") to nav("add_money"),
        listOf("ব্যাংকে", "to bank", "to my bank", "bank transfer") to nav("bank_transfer"),
        listOf("রেমিট্যান্স", "রেমিটেন্স", "বিদেশ থেকে", "remittance") to nav("remittance"),
        listOf("ক্রেডিট স্কোর", "আমার স্কোর", "credit score", "my score") to Command("credit_score"),
        listOf("লোন শোধ", "কিস্তি দেব", "repay", "loan instalment", "pay my loan") to Command("repay_loan"),
        listOf("লোন", "ঋণ", "loan", "borrow") to nav("loan"),
        listOf("ডিপিএস", "এফডিআর", "সঞ্চয়", "dps", "fdr", "savings") to nav("savings"),
        listOf("এজেন্টের অনুরোধ", "এজেন্ট কী চায়", "agent request", "agent wants", "what does claude want") to Command("list_agent_requests"),
        listOf("ভয়েস গাইড", "অ্যাক্সেসিবিলিটি মোড চালু", "voice guide", "accessibility mode on", "turn on accessibility") to switch("set_accessibility_mode", true),
        listOf("হাই কনট্রাস্ট", "high contrast") to setting("contrast", "high"),
        listOf("নড়াচড়া কম", "কম নড়াচড়া", "less motion", "reduced motion", "reduce motion") to setting("reduced_motion", "true"),
        listOf("ডেমো ডেটা রিসেট", "reset demo", "reset the demo") to Command("reset_demo_data"),
        listOf("গ্যালারি", "gallery") to Command("pick_qr_image"),
        listOf("নিয়মিত পেমেন্ট", "প্রতি মাসে", "repeating payment", "scheduled payment", "every month") to Command("scheduled_payments"),
        listOf("লিমিট", "limit") to Command("get_limits"),
        listOf("স্টেটমেন্ট", "statement") to nav("statements"),
        listOf("অফার", "ক্যাশব্যাক", "offer", "cashback") to Command("list_offers"),
        listOf("কেনাকাটা", "টিকিট নম্বর", "ভাউচার কোড", "my purchases", "purchases", "ticket number", "voucher code") to Command("list_purchases"),
        listOf("স্টোর", "টিকিট", "ভাউচার", "টপ-আপ", "টপআপ", "store", "ticket", "voucher", "top-up", "top up") to nav("store"),
        listOf(" দান কর", " দান দি", "ডোনেট", "donate", "donation", "charity") to Command("donate"),
        listOf("সব সেবা", "সার্ভিস", "all services", "services") to nav("services"),
        listOf("একসাথে কয়েকজন", "গ্রুপ", "group send", "several people") to nav("group_send"),
        listOf("ব্যালান্স", "ব্যালেন্স", "balance", "কত টাকা আছে") to Command("get_balance"),
        listOf("ইংরেজি", "ইংলিশ", "english") to language("en"),
        listOf("বাংলা", "bangla", "bengali") to language("bn"),
        listOf("ট্রানজেকশন", "ট্রানজ্যাকশন", "লেনদেন", "transaction", "history", "হিস্ট্রি") to Command("get_recent_transactions"),
        listOf("আমার qr", "আমার কিউআর", "my qr") to nav("my_qr"),
        listOf("স্ক্যান", "কিউআর", "scan", "qr") to Command("open_qr_scanner"),
        listOf("সেটিং", "setting") to nav("settings"),
        listOf("আমার অ্যাকাউন্ট", "আমার একাউন্ট", "my account", "প্রোফাইল", "profile") to nav("account"),
        listOf("রিচার্জ", "recharge") to nav("mobile_recharge"),
        listOf("টাকা চা", "টাকার অনুরোধ", "রিকোয়েস্ট", "request money", "money request", "ask for money") to Command("list_money_requests"),
        listOf("বিল", "bill") to nav("bill_payment"),
        listOf("পাঠা", "সেন্ড", "send") to nav("send_money"),
        listOf("এজেন্ট", "agent", "claude", "ক্লড", "mcp") to nav("ai_agent"),
        listOf("অ্যাক্টিভিটি", "activit") to nav("activities"),
        listOf("নোটিফিকেশন", "notification") to Command("get_notifications"),
        listOf("সাপোর্ট", "হেল্প", "support", "help") to Command("contact_support"),
        listOf("লক", "lock") to Command("lock_app"),
        listOf("হোম", "home") to nav("home"),
        listOf("পেছনে", "ফিরে", "back") to Command("go_back"),
    ).map { (keys, command) -> keys.map(::nfc) to command }

    fun match(text: String): Command? {
        val t = nfc(" " + text.lowercase()) // a key starting with a space only matches a whole word: " দান" but not "প্রদান"
        return rules.firstOrNull { (keys, _) -> keys.any { it in t } }?.second
    }

    private fun nfc(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC)
}
