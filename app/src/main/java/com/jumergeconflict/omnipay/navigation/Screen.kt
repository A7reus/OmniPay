package com.jumergeconflict.omnipay.navigation

import com.jumergeconflict.omnipay.util.Lang

/** [key] is both the nav route and the name the assistant uses in navigate_to. */
enum class Screen(val key: String, val bn: String, val en: String, val isTab: Boolean = false, val forAssistant: Boolean = true) {
    HOME("home", "হোম", "Home", isTab = true),
    ACTIVITIES("activities", "অ্যাক্টিভিটি", "Activity", isTab = true),
    SCAN_QR("scan_qr", "স্ক্যান QR", "Scan QR", isTab = true),
    CREDIT("credit", "ক্রেডিট", "Credit", isTab = true),
    SETTINGS("settings", "সেটিংস", "Settings", isTab = true),
    ACCOUNT("account", "আপনার অ্যাকাউন্ট", "Your account"),
    ACCOUNT_HEALTH("account_health", "অ্যাকাউন্ট হেলথ", "Account health"),
    AI_AGENT("ai_agent", "AI এজেন্ট", "AI agent"),
    SEND_MONEY("send_money", "টাকা পাঠান", "Send money"),
    REQUEST_MONEY("request_money", "টাকার অনুরোধ", "Request money"),
    MOBILE_RECHARGE("mobile_recharge", "মোবাইল রিচার্জ", "Mobile recharge"),
    MY_QR("my_qr", "আমার QR", "My QR"),
    QR_PAY("qr_pay", "QR পেমেন্ট", "QR payment", forAssistant = false),
    NOTIFICATIONS("notifications", "নোটিফিকেশন", "Notifications"),
    SUPPORT("support", "সাপোর্ট", "Support"),
    FACE_SETUP("face_setup", "ফেস স্ক্যান", "Face scan", forAssistant = false),
    BILL_PAYMENT("bill_payment", "বিল পেমেন্ট", "Bill payment"),
    SERVICES("services", "সব সেবা", "All services"),
    GROUP_SEND("group_send", "একসাথে কয়েকজনকে", "Group send"),
    SCHEDULES("schedules", "নিয়মিত পেমেন্ট", "Repeating payments"),
    LIMITS("limits", "লিমিট", "Limits"),
    OFFERS("offers", "অফার", "Offers"),
    STATEMENTS("statements", "স্টেটমেন্ট", "Statements"),
    STORE("store", "স্টোর", "Store"),
    DONATE("donate", "দান", "Donate"),
    PURCHASES("purchases", "আমার কেনাকাটা", "My purchases"),
    ADD_MONEY("add_money", "অ্যাড মানি", "Add money"),
    BANK_TRANSFER("bank_transfer", "ব্যাংকে পাঠান", "Transfer to bank"),
    CASH_OUT("cash_out", "ক্যাশ আউট", "Cash out"),
    CASH_IN("cash_in", "ক্যাশ ইন", "Cash in"),
    AGENTS("agents", "কাছের এজেন্ট", "Nearby agents"),
    REMITTANCE("remittance", "রেমিট্যান্স", "Remittance"),
    LOAN("loan", "লোন নিন", "Take a loan"),
    SAVINGS("savings", "সঞ্চয়", "Savings"),
    OPEN_SAVINGS("open_savings", "সঞ্চয় খুলুন", "Open savings"),
    IMPORT_CREDIT("import_credit", "ক্রেডিট ডেটা ইমপোর্ট", "Import credit data");

    /** Not built yet: the screen only says what it will do. */
    val isComingSoon get() = this == ACCOUNT_HEALTH || this == IMPORT_CREDIT

    fun title(lang: Lang) = lang.pick(bn, en)

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key }
    }
}
