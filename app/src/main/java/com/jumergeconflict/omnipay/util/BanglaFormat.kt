package com.jumergeconflict.omnipay.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Lang(val code: String, val locale: Locale) {
    BN("bn", Locale.forLanguageTag("bn-BD")),
    EN("en", Locale.ENGLISH);

    /** Picks the copy for this language. Every user-facing string in the app goes through here. */
    fun pick(bn: String, en: String): String = if (this == BN) bn else en

    companion object {
        fun from(code: String?): Lang = entries.firstOrNull { it.code == code } ?: BN
    }
}

/** Money is always a Long in poisha (1 taka = 100 poisha), so there is no floating-point drift. */
object BanglaFormat {
    private const val BN_DIGITS = "০১২৩৪৫৬৭৮৯"
    private val BN_MONTHS = listOf(
        "জানুয়ারি", "ফেব্রুয়ারি", "মার্চ", "এপ্রিল", "মে", "জুন", "জুলাই", "আগস্ট", "সেপ্টেম্বর", "অক্টোবর", "নভেম্বর", "ডিসেম্বর",
    )

    fun digits(text: String, lang: Lang): String = if (lang == Lang.BN) toBangla(text) else toLatin(text)

    fun toBangla(text: String): String =
        buildString { text.forEach { append(if (it in '0'..'9') BN_DIGITS[it - '0'] else it) } }

    fun toLatin(text: String): String =
        buildString { text.forEach { c -> BN_DIGITS.indexOf(c).let { append(if (it >= 0) '0' + it else c) } } }

    /** Indian grouping: 1234567 -> 12,34,567. */
    fun group(value: Long): String {
        val s = value.toString()
        if (s.length <= 3) return s
        val head = s.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
        return "$head,${s.takeLast(3)}"
    }

    fun money(poisha: Long, lang: Lang): String {
        val abs = kotlin.math.abs(poisha)
        val fraction = (abs % 100).let { if (it == 0L) "" else ".%02d".format(Locale.ROOT, it) }
        return (if (poisha < 0) "-" else "") + "৳" + digits(group(abs / 100) + fraction, lang)
    }

    /** Parses "৫০০", "1,250.5" or "৳৫০০" into poisha. Returns null when it isn't a plain amount. */
    fun parseAmount(text: String): Long? {
        val clean = toLatin(text).replace(",", "").replace("৳", "").trim()
        if (!Regex("""\d{1,9}(\.\d{0,2})?""").matches(clean)) return null
        return clean.toBigDecimal().movePointRight(2).toLong()
    }

    /** Every date and day boundary is Bangladesh time, wherever the phone thinks it is: the server counts days and months that way. */
    val DHAKA: java.time.ZoneId = java.time.ZoneId.of("Asia/Dhaka")

    /** A formatter in Bangladesh time. */
    fun dhakaFormat(pattern: String) = SimpleDateFormat(pattern, Locale.ENGLISH).apply { timeZone = java.util.TimeZone.getTimeZone(DHAKA) }

    /** "১৫ ডিসেম্বর, রাত ৯:২৭" or "15 Dec, 9:27 PM". */
    fun dateTime(millis: Long, lang: Lang): String {
        val date = Date(millis)
        if (lang == Lang.EN) return dhakaFormat("d MMM, h:mm a").format(date)
        val (day, month, hour, time) = dhakaFormat("d|M|H|h:mm").format(date).split("|")
        val part = when (hour.toInt()) {
            in 4..5 -> "ভোর"; in 6..11 -> "সকাল"; in 12..14 -> "দুপুর"; in 15..17 -> "বিকাল"; in 18..19 -> "সন্ধ্যা"; else -> "রাত"
        }
        return toBangla("$day ${BN_MONTHS[month.toInt() - 1]}, $part $time")
    }

    /** "৫ মার্চ ১৯৯৮" or "5 March 1998". */
    fun date(day: java.time.LocalDate, lang: Lang): String =
        if (lang == Lang.BN) toBangla("${day.dayOfMonth} ${BN_MONTHS[day.monthValue - 1]} ${day.year}")
        else "${day.dayOfMonth} ${day.month.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)} ${day.year}"

    /** "১৮ জানুয়ারি" or "18 January": a day this year or next, where the year goes without saying. */
    fun dayMonth(millis: Long, lang: Lang, now: Long = System.currentTimeMillis()): String {
        val day = java.time.Instant.ofEpochMilli(millis).atZone(DHAKA).toLocalDate()
        // Another year's date gets its year, or a plan ending next December reads as if it ended last week.
        val year = if (day.year != java.time.Instant.ofEpochMilli(now).atZone(DHAKA).year) " ${day.year}" else ""
        return if (lang == Lang.BN) toBangla("${day.dayOfMonth} ${BN_MONTHS[day.monthValue - 1]}$year")
        else "${day.dayOfMonth} ${day.month.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)}$year"
    }

    /** Adds the Bangla object suffix: রহিমকে, but ০১৭…-কে. */
    fun ke(name: String): String = toBangla(name).let { if (it.lastOrNull() in '\u0981'..'\u09DF') "${it}কে" else "$it-কে" }

    /** Rewrites text so a TTS engine reads it naturally: ৳ becomes "taka", and phone numbers are read digit by digit. */
    fun spoken(text: String, lang: Lang): String {
        val taka = lang.pick("টাকা", "taka")
        val poisha = lang.pick("পয়সা", "poisha")
        return text
            .replace(Regex("""৳\s*([\d০-৯,]+)(?:\.([\d০-৯]{1,2}))?(?:\s*(?:টাকা|taka))?""")) { m ->
                val whole = m.groupValues[1].replace(",", "")
                val fraction = m.groupValues[2]
                val trailing = if (m.groupValues[1].endsWith(",")) "," else ""
                if (fraction.isEmpty()) "$whole $taka$trailing" else "$whole $taka $fraction $poisha"
            }
            .replace(Regex("""(?<![\d০-৯])[0০][1১][\d০-৯]{9}(?![\d০-৯])""")) { it.value.toList().joinToString(" ") }
            .replace(Regex("[*_#`]"), "")
    }
}
