package com.jumergeconflict.omnipay

import com.jumergeconflict.omnipay.agent.Affirmation
import com.jumergeconflict.omnipay.agent.KeywordFallback
import com.jumergeconflict.omnipay.data.repo.ContactMatcher

import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.util.PhoneNumber
import com.jumergeconflict.omnipay.util.PhoneOperator
import com.jumergeconflict.omnipay.util.QrPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UtilTest {
    @Test fun `every kind of money is under exactly one Activity filter`() {
        val parts = com.jumergeconflict.omnipay.ui.screens.activities.ACTIVITY_FILTERS.drop(1) // after All
        com.jumergeconflict.omnipay.data.TxnType.entries.forEach { t -> assertEquals("$t", 1, parts.count { t in it.types }) }
    }

    @Test fun `money uses Bangla digits and Indian grouping`() {
        assertEquals("৳১২,৪৫০.৭৫", BanglaFormat.money(12_450_75, Lang.BN))
        assertEquals("৳12,450.75", BanglaFormat.money(12_450_75, Lang.EN))
        assertEquals("৳১২,৩৪,৫৬৭", BanglaFormat.money(1_234_567_00, Lang.BN))
        assertEquals("৳০.০৫", BanglaFormat.money(5, Lang.BN))
        assertEquals("৳৫০০", BanglaFormat.money(500_00, Lang.BN))
    }

    @Test fun `dates in another year say the year`() {
        val now = java.time.ZonedDateTime.of(2026, 12, 19, 12, 0, 0, 0, java.time.ZoneId.of("Asia/Dhaka")).toInstant().toEpochMilli()
        val day = 24 * 60 * 60 * 1000L
        assertEquals("24 December", BanglaFormat.dayMonth(now + 5 * day, Lang.EN, now))
        assertEquals("14 December 2027", BanglaFormat.dayMonth(now + 360 * day, Lang.EN, now))
        assertEquals("১৪ ডিসেম্বর ২০২৭", BanglaFormat.dayMonth(now + 360 * day, Lang.BN, now))
    }

    @Test fun `amounts parse from both scripts`() {
        assertEquals(500_00L, BanglaFormat.parseAmount("৫০০"))
        assertEquals(1250_50L, BanglaFormat.parseAmount("৳1,250.5"))
        assertNull(BanglaFormat.parseAmount(""))
        assertNull(BanglaFormat.parseAmount("-5"))
        assertNull(BanglaFormat.parseAmount("1.234"))
    }

    @Test fun `spoken text reads money and phone numbers naturally`() {
        assertEquals("ব্যালান্স ১২৪৫০ টাকা ৭৫ পয়সা।", BanglaFormat.spoken("ব্যালান্স ৳১২,৪৫০.৭৫।", Lang.BN))
        assertEquals("৫০০ টাকা পাঠান", BanglaFormat.spoken("৳৫০০ টাকা পাঠান", Lang.BN))
        assertEquals("রহিমকে", BanglaFormat.ke("রহিম"))
        assertEquals("০১৭১-কে", BanglaFormat.ke("0171"))
        assertEquals("০ ১ ৭ ১ ০ ০ ০ ০ ১ ০ ১", BanglaFormat.spoken("০১৭১০০০০১০১", Lang.BN))
    }

    @Test fun `operators come from the prefix`() {
        assertEquals(PhoneOperator.GRAMEENPHONE, PhoneOperator.detect("01710000000"))
        assertEquals(PhoneOperator.GRAMEENPHONE, PhoneOperator.detect("01310000000"))
        assertEquals(PhoneOperator.BANGLALINK, PhoneOperator.detect("01910000000"))
        assertEquals(PhoneOperator.BANGLALINK, PhoneOperator.detect("০১৪১০০০০০০০"))
        assertEquals(PhoneOperator.TELETALK, PhoneOperator.detect("01510000000"))
        assertEquals(PhoneOperator.AIRTEL, PhoneOperator.detect("01610000000"))
        assertEquals(PhoneOperator.ROBI, PhoneOperator.detect("+8801810000000"))
        assertNull(PhoneOperator.detect("01210000000"))
    }

    @Test fun `phone numbers normalise`() {
        assertEquals("01710000101", PhoneNumber.normalize("+880 1710-000101"))
        assertEquals("01710000101", PhoneNumber.normalize("০১৭১০০০০১০১"))
        assertNull(PhoneNumber.normalize("0171000010"))
    }

    @Test fun `qr payload round trips`() {
        val full = QrPayload("01510000105", "সুমি আক্তার", 250_50)
        assertEquals(full, QrPayload.parse(full.encode()))
        val open = QrPayload("01510000105", "Sumi")
        assertEquals("omnipay://pay?to=01510000105&name=Sumi", open.encode())
        assertEquals(open, QrPayload.parse(open.encode()))
    }

    @Test fun `bad qr payloads are rejected`() {
        listOf("", "hello", "https://example.com/?to=01510000105", "omnipay://pay?name=x", "omnipay://pay?to=123", "omnipay://pay?to=01510000105&amount=abc", "omnipay://pay?to=01510000105&amount=-5")
            .forEach { assertNull(it, QrPayload.parse(it)) }
    }

    @Test fun `contacts match fuzzily and report ambiguity`() {
        fun find(q: String) = ContactMatcher.find(q, SeedData.contacts).map { it.id }
        assertEquals(listOf("c1", "c2"), find("রহিম"))
        assertEquals(listOf("c1", "c2"), find("রহিমকে"))
        assertEquals(listOf("c1", "c2"), find("Rahim"))
        assertEquals(listOf("c2"), find("রহিম উদ্দিন"))
        assertEquals(listOf("c3"), find("করিম"))
        assertEquals(listOf("c4"), find("ফাতিমা"))
        assertEquals(listOf("c5"), find("সুমী"))
        assertEquals(listOf("c5"), find("01510000105"))
        assertEquals(emptyList<String>(), find("জামাল"))
        assertEquals(emptyList<String>(), find(""))
    }

    @Test fun `only an unqualified yes counts as a yes`() {
        listOf("হ্যাঁ", "হ্যাঁ, পাঠাও", "জি", "ঠিক আছে", "কনফার্ম করো", "Yes", "ok send it").forEach { assertTrue(it, Affirmation.isYes(it)) }
        listOf("না", "হ্যাঁ কিন্তু ৬০০ টাকা", "হ্যাঁ ছয়শো", "আচ্ছা সেটিংসে যাও", "পাঠাও", "হ্যাঁ না", "রহিমকে ৫০০ টাকা পাঠাও", "", "ok what's my balance")
            .forEach { assertFalse(it, Affirmation.isYes(it)) }
        listOf("না", "বাতিল করো", "cancel it", "না থাক").forEach { assertTrue(it, Affirmation.isNo(it)) }
        listOf("না করিমকে পাঠাও", "না, ৬০০ টাকা", "হ্যাঁ").forEach { assertFalse(it, Affirmation.isNo(it)) }
    }

    @Test fun `fix it and questions are not a yes`() {
        listOf("ঠিক করে দাও", "ঠিক করো", "is that right?", "is that right", "right?", "ঠিক আছে কি", "ঠিক আছে?", "কত টাকা? ঠিক আছে", "what, okay")
            .forEach { assertFalse(it, Affirmation.isYes(it)) }
        listOf("no?", "না কেন").forEach { assertFalse(it, Affirmation.isNo(it)) }
        listOf("ঠিক", "yes it is", "that's right").forEach { assertTrue(it, Affirmation.isYes(it)) }
    }

    @Test fun `a yes or no in the user's own words still counts`() {
        listOf(
            "Okay", "OK.", "okk", "okey", "ওকে", "ও কে", "ওক্কে", "okay go ahead", "go ahead", "sure, do it", "alright", "all right then", "sounds good", "of course",
            "yes please", "no problem", "that's fine", "send it", "approve", "ঠিক আছে, পাঠিয়ে দাও", "পাঠিয়ে দিন", "জি, করে দিন", "আচ্ছা ঠিকাছে", "অবশ্যই", "হুম চলবে",
        ).forEach { assertTrue(it, Affirmation.isYes(it)) }
        listOf("nope", "not now", "never mind", "no, don't send it", "wait", "later", "না, লাগবে না", "দরকার নেই", "বাদ দাও", "পরে").forEach { assertTrue(it, Affirmation.isNo(it)) }
        listOf("okay but make it 600", "okay open settings", "sure, what's my balance", "go", "send", "ok send 600 to karim").forEach { assertFalse(it, Affirmation.isYes(it)) }
        listOf("not good", "no worries").forEach { assertFalse(it, Affirmation.isYes(it) && Affirmation.isNo(it)) }
    }

    @Test fun `offline keywords map to safe tools only`() {
        assertEquals("get_balance", KeywordFallback.match("OmniPay, আমার ব্যালান্স কত?")?.tool)
        assertEquals("get_recent_transactions", KeywordFallback.match("আমার লাস্ট ট্রানজেকশনগুলো দেখাও")?.tool)
        assertEquals("navigate_to", KeywordFallback.match("রহিমকে ৫০০ টাকা পাঠাও")?.tool)
        assertEquals("open_qr_scanner", KeywordFallback.match("স্ক্যান QR খোলো")?.tool)
        assertEquals("set_app_language", KeywordFallback.match("ইংরেজিতে কথা বলো")?.tool)
        assertEquals("list_money_requests", KeywordFallback.match("কে কে টাকা চাইছে?")?.tool)
        assertEquals("""{"screen":"bill_payment"}""", KeywordFallback.match("বিদ্যুৎ বিল দেব")?.args.toString())
        assertNull(KeywordFallback.match("আজকে আবহাওয়া কেমন"))
    }
}
