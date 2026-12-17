package com.jumergeconflict.omnipay.security

import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.util.Lang

/**
 * Makes a key that only the owner's finger unlocks and gives the public half to the server. The finger has to be used once, as proof that it
 * works. Returns what went wrong, or null.
 */
suspend fun setUpFingerprint(identity: Identity, sensor: FingerprintSensor, lang: Lang): AppError? {
    val challenge = identity.challenge() ?: return Verdict.Unreachable.error()
    val key = sensor.newKey() ?: return NOT_WORKING
    val signed = sensor.sign(
        challenge, lang.pick("ফিঙ্গারপ্রিন্ট যোগ করুন", "Add your fingerprint"),
        lang.pick("ফোনের সেন্সরে আঙুল রাখুন", "Put your finger on the phone's sensor"), lang.pick("পরে করব", "Later"),
    )
    return when (signed) {
        is Signed.Ok -> identity.addFingerprint(key, signed.signature).error()
        Signed.Cancelled -> NOT_ADDED
        else -> NOT_WORKING
    }
}

private val NOT_ADDED = AppError("FINGERPRINT_CANCELLED", "ফিঙ্গারপ্রিন্ট যোগ হয়নি। আবার চেষ্টা করুন, বা পরে আপনার অ্যাকাউন্ট থেকে করুন।", "Your fingerprint wasn't added. Try again, or do it later in your account.")
private val NOT_WORKING = AppError("FINGERPRINT_UNAVAILABLE", "এই ফোনের ফিঙ্গারপ্রিন্ট এখন কাজ করছে না। পরে আপনার অ্যাকাউন্ট থেকে চেষ্টা করুন।", "This phone's fingerprint isn't working right now. Try later in your account.")
