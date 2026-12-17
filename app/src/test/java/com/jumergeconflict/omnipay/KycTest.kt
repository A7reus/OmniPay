package com.jumergeconflict.omnipay

import com.jumergeconflict.omnipay.kyc.FaceCheck
import com.jumergeconflict.omnipay.kyc.FaceCheck.Verdict
import com.jumergeconflict.omnipay.kyc.FaceGuide
import com.jumergeconflict.omnipay.kyc.FaceHint
import com.jumergeconflict.omnipay.kyc.FaceReading
import com.jumergeconflict.omnipay.kyc.Gesture
import com.jumergeconflict.omnipay.kyc.NidParser
import com.jumergeconflict.omnipay.kyc.SpokenDigits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** All card details here are made up. */
class NidParserTest {
    private val today = LocalDate.of(2026, 12, 17)

    @Test fun `smart card`() {
        val text = "Government of the People's Republic of Bangladesh\nNational ID Card\nTTN\nName\nMD. DEMO RAHMAN\nfo\nDate of Birth 05 Mar 1998\nNID No. 123 456 7890"
        assertTrue(NidParser.isCard(text))
        val card = NidParser.parse(text)
        assertEquals("Md. Demo Rahman", card.name)
        assertEquals("1234567890", card.number)
        assertEquals(LocalDate.of(1998, 3, 5), card.birth)
    }

    @Test fun `old laminated card, with letters misread for digits`() {
        val card = NidParser.parse("Government of the People's Republic of Bangladesh\nNATIONAL ID CARD\nName: DEMO KHATUN\nDate of Birth: 01 Jan 1990\nID NO: 199O12345678901I1")
        assertEquals("Demo Khatun", card.name)
        assertEquals("19901234567890111", card.number)
        assertEquals(LocalDate.of(1990, 1, 1), card.birth)
    }

    @Test fun `other documents are not accepted`() {
        assertFalse(NidParser.isCard("REPUBLIC OF INDIA\nPASSPORT\nName\nSOMEONE"))
        assertFalse(NidParser.isCard("Student ID Card\nName: Demo"))
    }

    @Test fun `a half-read card leaves gaps instead of guesses`() {
        val card = NidParser.parse("National ID Card\nName\n12 34\nNID No. 123 456 78")
        assertNull(card.name); assertNull(card.number); assertNull(card.birth)
    }

    @Test fun `dates typed, spoken and printed`() {
        val expected = LocalDate.of(1998, 3, 5)
        listOf("05/03/1998", "5-3-1998", "05031998", "৫ মার্চ ১৯৯৮", "5 Mar 1998", "৫ই মার্চ ১৯৯৮").forEach { assertEquals(it, expected, NidParser.parseDate(it)) }
        listOf("31/02/1998", "5/3/98", "মার্চ", "").forEach { assertNull(it, NidParser.parseDate(it)) }
    }

    @Test fun `eligibility`() {
        assertNull(NidParser.check("১২৩ ৪৫৬ ৭৮৯০", "05/03/1998", today))
        assertEquals(NidParser.BAD_NUMBER, NidParser.check("12345", "05/03/1998", today))
        assertEquals(NidParser.BAD_NUMBER, NidParser.check("1111111111", "05/03/1998", today))
        assertEquals(NidParser.BAD_DATE, NidParser.check("1234567890", "05/03/2090", today))
        assertEquals(NidParser.TOO_YOUNG, NidParser.check("1234567890", "18/12/2008", today))
        assertNull("18 today", NidParser.check("1234567890", "17/12/2008", today))
        assertEquals(NidParser.MISMATCH, NidParser.check("19901234567890111", "05/03/1998", today))
    }

    @Test fun `numbers read out digit by digit`() {
        assertEquals("01712345678", SpokenDigits.from("শূন্য এক সাত এক দুই তিন চার পাঁচ ছয় সাত আট"))
        assertEquals("01712345678", SpokenDigits.from("০১৭১২ ৩৪৫-৬৭৮"))
        assertEquals("0179", SpokenDigits.from("zero one seven nine"))
    }
}

class FaceGuideTest {
    private fun face(yaw: Float = 0f, smile: Float = 0f, eyes: Float = 1f, x: Float = 0.5f, y: Float = 0.5f, width: Float = 0.5f, id: Int = 1) = listOf(FaceReading(id, x, y, width, yaw, smile, eyes, eyes))
    private fun FaceGuide.straight() = repeat(4) { onFrame(face()) }

    @Test fun `straight, two gestures, straight again`() {
        val g = FaceGuide(listOf(Gesture.LEFT, Gesture.BLINK))
        g.straight()
        assertEquals(Gesture.LEFT, g.asking)
        g.onFrame(face()); repeat(2) { g.onFrame(face(yaw = 35f)) }
        assertNull(g.asking)
        g.straight()
        g.onFrame(face()); g.onFrame(face(eyes = 0.1f)); g.onFrame(face())
        assertFalse(g.done)
        g.straight()
        assertTrue(g.done)
        assertEquals(FaceHint.DONE, g.onFrame(emptyList()))
    }

    @Test fun `turning the wrong way doesn't count`() {
        val g = FaceGuide(listOf(Gesture.LEFT, Gesture.RIGHT)); g.straight(); g.onFrame(face())
        repeat(10) { g.onFrame(face(yaw = -35f)) }
        assertEquals(Gesture.LEFT, g.asking)
    }

    @Test fun `a photo of a smile never passes`() {
        val g = FaceGuide(listOf(Gesture.SMILE, Gesture.SMILE))
        repeat(50) { g.onFrame(face(smile = 1f)) }
        assertFalse(g.done); assertEquals(Gesture.SMILE, g.asking)
    }

    @Test fun `another person, a second face or leaving starts over`() {
        val changes = listOf<(FaceGuide) -> Unit>({ it.onFrame(face(id = 2)) }, { it.onFrame(face() + face(id = 2)) }, { g -> repeat(20) { g.onFrame(emptyList()) } })
        changes.forEach { change ->
            val g = FaceGuide(listOf(Gesture.LEFT, Gesture.BLINK)); g.straight(); g.onFrame(face()); repeat(2) { g.onFrame(face(yaw = 35f)) }
            assertTrue(g.progress > 0f)
            change(g)
            assertEquals(0f, g.progress)
        }
    }

    @Test fun `the saved face comes from one person only`() {
        val me = floatArrayOf(1f, 0f); val other = floatArrayOf(0f, 1f)
        val g = FaceGuide(listOf(Gesture.LEFT, Gesture.RIGHT))
        repeat(4) { g.onFrame(face(), me) }; g.onFrame(face()); repeat(2) { g.onFrame(face(yaw = 35f)) }
        assertNull(g.owner)
        g.onFrame(face(), other)
        assertEquals("same tracking id, different face", 0f, g.progress)
    }

    @Test fun `any gesture can be swapped`() {
        val g = FaceGuide(listOf(Gesture.BLINK, Gesture.LEFT)); g.straight()
        g.swap()
        assertEquals(Gesture.LEFT, g.asking)
    }

    @Test fun `directions move the phone towards the face`() {
        val g = FaceGuide()
        assertEquals(FaceHint.UP, g.onFrame(face(y = 0.1f)))
        assertEquals(FaceHint.PHONE_RIGHT, g.onFrame(face(x = 0.1f)))
        assertEquals(FaceHint.CLOSER, g.onFrame(face(width = 0.1f)))
        assertEquals(FaceHint.NO_FACE, g.onFrame(emptyList()))
    }
}

class FaceCheckTest {
    private val me = floatArrayOf(1f, 0f)
    private val stranger = floatArrayOf(0.5f, 0.866f) // similarity 0.5, under the limit
    private fun face(yaw: Float = 0f, eyes: Float = 1f, id: Int = 1) = listOf(FaceReading(id, 0.5f, 0.5f, 0.5f, yaw, 0f, eyes, eyes))

    @Test fun `the owner gets in after a blink`() {
        val c = FaceCheck(me)
        repeat(5) { c.onFrame(face(), me) }
        assertEquals("a photo stops here", Verdict.NEEDS_MOVEMENT, c.onFrame(face(), me))
        assertEquals(Verdict.NEEDS_MOVEMENT, c.onFrame(face(eyes = 0.1f), me))
        assertEquals(Verdict.MATCH, c.onFrame(face(), me))
    }

    @Test fun `one flickering eye in a still photo isn't a blink`() {
        val c = FaceCheck(me)
        listOf(0.06f, 0.82f, 0.6f, 0.87f, 0.02f, 0.83f, 0.13f, 0.9f).forEach { right ->
            assertFalse(c.onFrame(listOf(FaceReading(1, 0.5f, 0.5f, 0.5f, 1f, 0f, 0.03f, right)), me) == Verdict.MATCH)
        }
    }

    @Test fun `a turn of the head works for people who can't blink`() {
        val c = FaceCheck(me)
        repeat(3) { c.onFrame(face(eyes = 0f), me) }
        assertEquals(Verdict.MATCH, c.onFrame(face(yaw = 20f, eyes = 0f), null))
    }

    @Test fun `a stranger is refused however much they move`() {
        val c = FaceCheck(me)
        c.onFrame(face(yaw = -20f), null); c.onFrame(face(eyes = 0f), stranger)
        assertEquals(Verdict.STRANGER, (1..12).map { c.onFrame(face(yaw = 10f), stranger) }.last())
    }

    @Test fun `movement by one person doesn't count for another`() {
        val c = FaceCheck(me)
        c.onFrame(face(id = 2), stranger); c.onFrame(face(id = 2, yaw = 30f), null)
        repeat(5) { assertFalse(c.onFrame(face(id = 1), me) == Verdict.MATCH) }
    }

    @Test fun `two people at once is never a match`() {
        val c = FaceCheck(me)
        repeat(20) { assertEquals(Verdict.LOOKING, c.onFrame(face() + face(id = 2), null)) }
    }
}
