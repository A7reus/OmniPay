package com.jumergeconflict.omnipay.util

/** [network] is the operator's mobile network code, the one a SIM reports: country 470, then the operator. */
enum class PhoneOperator(val key: String, val bn: String, val en: String, private val prefixes: Set<String>, val network: String) {
    GRAMEENPHONE("grameenphone", "গ্রামীণফোন", "Grameenphone", setOf("013", "017"), "47001"),
    ROBI("robi", "রবি", "Robi", setOf("018"), "47002"),
    AIRTEL("airtel", "এয়ারটেল", "Airtel", setOf("016"), "47007"),
    BANGLALINK("banglalink", "বাংলালিংক", "Banglalink", setOf("014", "019"), "47003"),
    TELETALK("teletalk", "টেলিটক", "Teletalk", setOf("015"), "47004");

    companion object {
        fun detect(phone: String): PhoneOperator? =
            PhoneNumber.normalize(phone)?.let { n -> entries.firstOrNull { n.take(3) in it.prefixes } }

        fun fromKey(key: String?): PhoneOperator? = entries.firstOrNull { it.key == key?.lowercase() }
    }
}

object PhoneNumber {
    /** Returns an 11-digit local number (013-019), accepting Bangla digits, spaces, dashes and +880. Null if invalid. */
    fun normalize(raw: String): String? {
        var n = BanglaFormat.toLatin(raw).filter { it.isDigit() || it == '+' }
        n = n.removePrefix("+")
        if (n.startsWith("880") && n.length == 13) n = n.drop(2)
        return n.takeIf { Regex("01[3-9]\\d{8}").matches(it) }
    }
}
