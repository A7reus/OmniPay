package com.jumergeconflict.omnipay.agent

/** Decides in code whether the user said yes or no. The model is never trusted with this. */
object Affirmation {
    private val YES = setOf(
        "হ্যাঁ", "হ্যা", "হাঁ", "হা", "হুম", "জি", "জ্বি", "জী", "জ্বী", "আচ্ছা", "ওকে", "কনফার্ম", "ইয়েস", "ঠিক", "অবশ্যই",
        "yes", "yeah", "yep", "yup", "ok", "okay", "confirm", "confirmed", "sure", "correct",
    ).map(::nfc).toSet()
    private val NO = setOf(
        "না", "নাহ", "নো", "বাতিল", "ক্যানসেল", "ক্যান্সেল", "থাক", "থামো", "থামুন", "নয়", "ভুল",
        "no", "nope", "cancel", "stop", "don't", "dont", "not", "wrong", "wait",
    ).map(::nfc).toSet()

    /** Words that may surround a yes/no without changing its meaning. */
    private val FILLER = setOf(
        "আছে", "পাঠাও", "পাঠান", "পাঠিয়ে", "দাও", "দিন", "দেন", "করো", "করুন", "করেন", "কর", "করে", "রাজি", "আমি", "ভাই", "এটা", "লাগবে",
        "please", "send", "it", "go", "ahead", "do", "that's", "that", "is", "right", "the", "transaction", "payment",
    ).map(::nfc).toSet()

    // Every word must be known. "হ্যাঁ কিন্তু ৬০০ টাকা" or "আচ্ছা সেটিংসে যাও" is therefore not a yes; the model handles it.
    fun isYes(text: String): Boolean = words(text).let { w -> w.any { it in YES } && w.all { it in YES || it in FILLER } }

    fun isNo(text: String): Boolean = words(text).let { w -> w.any { it in NO } && w.all { it in NO || it in YES || it in FILLER } }

    private fun words(text: String) = nfc(text.lowercase()).split(Regex("[\\s,.।!?\"“”-]+")).filter { it.isNotBlank() }
    private fun nfc(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC)
}
