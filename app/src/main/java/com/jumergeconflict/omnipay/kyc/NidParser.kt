package com.jumergeconflict.omnipay.kyc

import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.util.BanglaFormat
import java.text.Normalizer
import java.time.DateTimeException
import java.time.LocalDate
import java.time.Period
import java.util.Locale

/** What could be read from the front of a card. Anything unreadable is null and the user fills it in. */
data class NidCard(val name: String?, val number: String?, val birth: LocalDate?)

/**
 * Reads the English text on a Bangladeshi National ID card: the old laminated one (13 or 17 digits) and the smart card (10 digits).
 * This checks the format only. Whether the card is real can only be confirmed by the Election Commission's service.
 */
object NidParser {
    const val MIN_AGE = 18

    val BAD_NUMBER = AppError("INVALID_NID", "NID নম্বর ১০, ১৩ বা ১৭ সংখ্যার হতে হবে।", "An NID number has 10, 13 or 17 digits.")
    val BAD_DATE = AppError("INVALID_BIRTH_DATE", "জন্মতারিখ ঠিক নেই। দিন, মাস, বছর এভাবে দিন।", "That date of birth isn't valid. Give the day, month and year.")
    val TOO_YOUNG = AppError("TOO_YOUNG", "অ্যাকাউন্ট খুলতে বয়স অন্তত ১৮ বছর হতে হবে।", "You must be at least 18 to open an account.")
    val MISMATCH = AppError("NID_BIRTH_MISMATCH", "NID নম্বরের সাথে জন্মসাল মিলছে না। আবার দেখে নিন।", "The birth year doesn't match the NID number. Please check both.")

    private val CARD = Regex("""national\s*id|republic\s+of\s+bangladesh""", RegexOption.IGNORE_CASE)
    private val NUMBER_LABEL = Regex("""\b(?:NID|ID)\s*N[O0o][.:\s]*(.*)""", RegexOption.IGNORE_CASE)
    private val NAME_LABEL = Regex("""^\W*name\b[:.;\s]*(.*)$""", RegexOption.IGNORE_CASE)
    private val NAME = Regex("""[A-Za-z][A-Za-z .'-]{2,48}""")
    private val PRINTED_DATE = Regex("""(\d{1,2})\s*([A-Za-z]{3,9})[.,]?\s*((?:19|20)\d{2})""")

    fun isCard(text: String) = CARD.containsMatchIn(text)

    fun parse(text: String): NidCard {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return NidCard(name(lines), number(lines), PRINTED_DATE.findAll(text).firstNotNullOfOrNull { parseDate(it.value) })
    }

    private fun number(lines: List<String>): String? {
        lines.forEachIndexed { i, line ->
            val label = NUMBER_LABEL.find(line) ?: return@forEachIndexed
            // The camera often confuses these letters with digits. Only safe to correct right after the label.
            listOfNotNull(label.groupValues[1], lines.getOrNull(i + 1)).forEach { value ->
                normalizeNumber(value.replace(Regex("[Oo]"), "0").replace(Regex("[Il|]"), "1"))?.let { return it }
            }
        }
        return lines.firstNotNullOfOrNull { normalizeNumber(it) }
    }

    private fun name(lines: List<String>): String? {
        val i = lines.indexOfFirst { NAME_LABEL.matches(it) }.takeIf { it >= 0 } ?: return null
        return listOfNotNull(NAME_LABEL.find(lines[i])?.groupValues?.get(1), lines.getOrNull(i + 1))
            .map { it.trim() }.firstOrNull { NAME.matches(it) && it.count(Char::isLetter) >= 3 }
            ?.let { tidyName(it) }
    }

    /** "MD. RAHIM UDDIN" -> "Md. Rahim Uddin", so text-to-speech doesn't spell it out. */
    private fun tidyName(s: String) = s.lowercase(Locale.ROOT).split(Regex("\\s+")).joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.ROOT) } }

    /** The digits when the text is nothing but a 10, 13 or 17 digit number (spaces and dashes allowed), otherwise null. */
    fun normalizeNumber(raw: String): String? {
        val s = BanglaFormat.toLatin(raw).filterNot { it.isWhitespace() || it == '-' || it == '.' }
        return s.takeIf { it.length in setOf(10, 13, 17) && it.all(Char::isDigit) && it.toSet().size > 1 }
    }

    private val MONTHS = listOf(
        listOf("jan", "জানু"), listOf("feb", "ফেব্রু"), listOf("mar", "মার্চ"), listOf("apr", "এপ্রিল"), listOf("may", "মে"), listOf("jun", "জুন"),
        listOf("jul", "জুলাই"), listOf("aug", "আগস্ট", "অগাস্ট"), listOf("sep", "সেপ্টে"), listOf("oct", "অক্টো"), listOf("nov", "নভে"), listOf("dec", "ডিসে"),
    ).map { names -> names.map(::nfc) }

    /** Accepts "05/03/1998", "5 Mar 1998" and "৫ মার্চ ১৯৯৮", typed, spoken or printed. Day comes first, as in Bangladesh. */
    fun parseDate(raw: String): LocalDate? {
        val text = nfc(BanglaFormat.toLatin(raw).lowercase(Locale.ROOT))
        val numbers = Regex("\\d+").findAll(text).map { it.value }.toList()
        val named = Regex("[\\p{L}\\p{M}]+").findAll(text).firstNotNullOfOrNull { w -> MONTHS.indexOfFirst { m -> m.any { w.value.startsWith(it) } }.takeIf { it >= 0 } }
        val (day, month, year) = when {
            named != null && numbers.size == 2 -> Triple(numbers[0].toIntOrNull(), named + 1, numbers[1])
            named == null && numbers.size == 3 -> Triple(numbers[0].toIntOrNull(), numbers[1].toIntOrNull(), numbers[2])
            named == null && numbers.size == 1 && numbers[0].length == 8 -> numbers[0].let { Triple(it.take(2).toInt(), it.substring(2, 4).toInt(), it.drop(4)) }
            else -> return null
        }
        if (day == null || month == null || year.length != 4) return null
        return try { LocalDate.of(year.toInt(), month, day) } catch (_: DateTimeException) { null }
    }

    /** Null when the number and birth date can belong to an adult card holder. */
    fun check(number: String, birth: String, today: LocalDate): AppError? {
        val digits = normalizeNumber(number) ?: return BAD_NUMBER
        val date = parseDate(birth)?.takeIf { it.isBefore(today) && it.year >= 1900 } ?: return BAD_DATE
        return when {
            digits.length == 17 && digits.take(4) != date.year.toString() -> MISMATCH // 17-digit numbers start with the birth year
            Period.between(date, today).years < MIN_AGE -> TOO_YOUNG
            else -> null
        }
    }

    private fun nfc(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)
}

/** "শূন্য এক সাত এক" or "zero one seven" -> digits, for people who read a number out one digit at a time. */
object SpokenDigits {
    private val WORDS = listOf(
        listOf("শূন্য", "শুন্য", "জিরো", "zero", "oh"), listOf("এক", "ওয়ান", "one"), listOf("দুই", "টু", "two"), listOf("তিন", "থ্রি", "three"),
        listOf("চার", "ফোর", "four"), listOf("পাঁচ", "ফাইভ", "five"), listOf("ছয়", "সিক্স", "six"), listOf("সাত", "সেভেন", "seven"),
        listOf("আট", "এইট", "eight"), listOf("নয়", "নাইন", "nine"),
    ).flatMapIndexed { digit, names -> names.map { Normalizer.normalize(it, Normalizer.Form.NFC) to digit.toString() } }.toMap()

    fun from(text: String): String = Normalizer.normalize(BanglaFormat.toLatin(text).lowercase(Locale.ROOT), Normalizer.Form.NFC)
        .split(Regex("[\\s,.।-]+")).joinToString("") { WORDS[it] ?: it.filter { c -> c in '0'..'9' || c == '+' } }
}
