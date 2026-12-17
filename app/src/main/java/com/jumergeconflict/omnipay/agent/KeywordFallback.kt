package com.jumergeconflict.omnipay.agent

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Tiny offline command matcher, used only when Gemini can't be reached. It never prepares payments. */
object KeywordFallback {
    data class Command(val tool: String, val args: JsonObject = JsonObject(emptyMap()))

    private fun nav(screen: String) = Command("navigate_to", JsonObject(mapOf("screen" to JsonPrimitive(screen))))
    private fun language(code: String) = Command("set_app_language", JsonObject(mapOf("language" to JsonPrimitive(code))))

    // First match wins, so specific phrases come before general ones.
    private val rules: List<Pair<List<String>, Command>> = listOf(
        listOf("ব্যালান্স", "ব্যালেন্স", "balance", "কত টাকা আছে") to Command("get_balance"),
        listOf("ইংরেজি", "ইংলিশ", "english") to language("en"),
        listOf("বাংলা", "bangla", "bengali") to language("bn"),
        listOf("ট্রানজেকশন", "ট্রানজ্যাকশন", "লেনদেন", "transaction", "history", "হিস্ট্রি") to Command("get_recent_transactions"),
        listOf("আমার qr", "আমার কিউআর", "my qr") to nav("my_qr"),
        listOf("স্ক্যান", "কিউআর", "scan", "qr") to Command("open_qr_scanner"),
        listOf("সেটিং", "setting") to nav("settings"),
        listOf("আমার অ্যাকাউন্ট", "আমার একাউন্ট", "my account", "প্রোফাইল", "profile") to nav("account"),
        listOf("রিচার্জ", "recharge") to nav("mobile_recharge"),
        listOf("পাঠা", "সেন্ড", "send") to nav("send_money"),
        listOf("এজেন্ট", "agent", "grokbot", "dots", "গ্রকবট") to nav("ai_agent"),
        listOf("অ্যাক্টিভিটি", "activit") to nav("activities"),
        listOf("নোটিফিকেশন", "notification") to Command("get_notifications"),
        listOf("সাপোর্ট", "হেল্প", "support", "help") to Command("contact_support"),
        listOf("লক", "lock") to Command("lock_app"),
        listOf("হোম", "home") to nav("home"),
        listOf("পেছনে", "ফিরে", "back") to Command("go_back"),
    ).map { (keys, command) -> keys.map(::nfc) to command }

    fun match(text: String): Command? {
        val t = nfc(text.lowercase())
        return rules.firstOrNull { (keys, _) -> keys.any { it in t } }?.second
    }

    private fun nfc(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC)
}
