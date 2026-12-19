package com.jumergeconflict.omnipay.agent

/**
 * Decides in code whether the user said yes or no. The model is never trusted with this.
 *
 * People answer in their own words ("okay", "go ahead", "ঠিক আছে, পাঠিয়ে দাও"), so the lists are long. But every word must be
 * known, so anything that adds something ("yes but 600", "okay, go to settings") is neither, and the model hears it instead.
 */
object Affirmation {
    private val YES = known(
        "হ্যাঁ", "হ্যা", "হাঁ", "হা", "হুম", "হুঁ", "হু", "জি", "জ্বি", "জী", "জ্বী", "আচ্ছা", "ঠিক", "ঠিকাছে", "অবশ্যই", "নিশ্চয়ই", "নিশ্চয়ই", "রাজি", "সম্মত",
        "চলবে", "বেশ", "ভালো", "দারুণ", "সঠিক", "কনফার্ম", "কনফার্মড", "ইয়েস", "ইয়া", "ইয়াপ", "পারফেক্ট", "শিওর", "অ্যাপ্রুভ",
        "yes", "yeah", "yea", "ya", "yah", "yep", "yup", "aye", "sure", "confirm", "confirmed", "correct", "right", "alright", "fine", "good", "great",
        "perfect", "absolutely", "definitely", "certainly", "agreed", "agree", "approve", "approved", "accept", "deal", "affirmative",
    )

    /** Verbs that may come with a yes ("ok, send it"). Alone they are not an answer, because a cut-off command starts the same way. */
    private val GO = known(
        "পাঠাও", "পাঠান", "পাঠিয়ে", "পাঠায়ে", "দাও", "দিন", "দেন", "দে", "করো", "করুন", "করেন", "কর", "করে", "চালাও", "চালান", "চলো", "চলুন", "এগোও", "এগিয়ে",
        "send", "pay", "do", "go", "proceed", "continue", "carry", "on",
    )
    private val NO = known(
        "না", "নাহ", "নাহ্‌", "নো", "বাতিল", "ক্যানসেল", "ক্যান্সেল", "থাক", "থাকুক", "থামো", "থামুন", "নয়", "ভুল", "নেই", "বাদ", "রাখো", "রাখুন", "পরে", "স্টপ",
        "no", "nope", "nah", "never", "negative", "cancel", "stop", "don't", "dont", "not", "wrong", "wait", "later", "abort", "decline", "deny", "reject", "refuse",
    )

    /** Words that may surround a yes or no without changing its meaning. */
    private val FILLER = known(
        "আছে", "আমি", "ভাই", "আপু", "এটা", "ওটা", "সেটা", "লাগবে", "চাই", "এখন", "তাহলে", "তো", "প্লিজ", "একদম", "সব", "টাকা", "দরকার", "হয়েছে", "হবে",
        "please", "it", "ahead", "that's", "thats", "that", "this", "is", "it's", "its", "the", "transaction", "payment", "money", "now", "then", "just", "sounds",
        "looks", "all", "ok", "i", "do", "go", "let's", "lets", "thanks", "thank", "you", "very", "much", "so", "really", "want", "to", "with", "for", "me", "need",
    )

    /** Said as one word. Checked before the text is split. */
    private val PHRASES = listOf(
        // "ঠিক করে দাও" is "fix it", not "right, do it": made one word that is neither. First, before "করে দাও" becomes a yes.
        "ঠিক করে" to "ঠিককরা", "ঠিক করো" to "ঠিককরা", "ঠিক করুন" to "ঠিককরা", "ঠিক কর" to "ঠিককরা", "ঠিক করেন" to "ঠিককরা",
        "go ahead" to "yes", "do it" to "yes", "send it" to "yes", "pay it" to "yes", "পাঠিয়ে দাও" to "হ্যাঁ", "পাঠিয়ে দিন" to "হ্যাঁ", "করে দাও" to "হ্যাঁ",
        "করে দিন" to "হ্যাঁ", "চালিয়ে যাও" to "হ্যাঁ", "চালিয়ে যান" to "হ্যাঁ", "of course" to "yes", "why not" to "yes", "no problem" to "yes", "no worries" to "yes", "all right" to "yes", "go for it" to "yes", "sounds good" to "yes",
        "never mind" to "no", "nevermind" to "no", "forget it" to "no", "not now" to "no", "ও কে" to "ওকে", "ঠিক আছে" to "ঠিকাছে", "করে ফেলো" to "করো",
    )

    /** A question is never an answer, even one made of yes-words ("is that right?", "ঠিক আছে কি?"). Recognisers often leave out the "?". */
    private val ASKING_FIRST = known("is", "are", "was", "were", "does", "did", "can", "could", "will", "would", "should", "shall", "what", "how", "why", "which", "who", "when", "where")
    private val ASKING = known("কি", "কী", "নাকি", "কেন", "কত", "কোন", "কোনটা", "কিভাবে", "কীভাবে", "কবে", "কোথায়", "কে")

    fun isYes(text: String): Boolean = words(text).let { w -> !asks(text, w) && w.any { yes(it) } && w.all { yes(it) || it in GO || it in FILLER } }

    fun isNo(text: String): Boolean = words(text).let { w -> !asks(text, w) && w.any { it in NO } && w.all { it in NO || yes(it) || it in GO || it in FILLER } }

    private fun asks(text: String, words: List<String>) = '?' in text || '？' in text || words.firstOrNull() in ASKING_FIRST || words.any { it in ASKING }

    /** "ok", "okay", "okk", "okey", "ওকে", "ওক্কে": speech recognisers spell it many ways. */
    private fun yes(word: String) = word in YES || OKAY.matches(word)
    private val OKAY = Regex("ok+(ay|ey|ie|ays)?|k+|ও+(ক|ক্ক)েই?")

    private fun words(text: String): List<String> {
        var t = nfc(text.lowercase())
        PHRASES.forEach { (from, to) -> t = t.replace(Regex("(?<![\\p{L}\\p{M}])${Regex.escape(nfc(from))}(?![\\p{L}\\p{M}])"), to) }
        return t.split(Regex("[\\s,.।!?\"“”-]+")).filter { it.isNotBlank() }.map { it.replace('’', '\'').trim('\'', '‘') }
    }

    private fun known(vararg list: String) = list.map(::nfc).toSet()
    private fun nfc(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC)
}
