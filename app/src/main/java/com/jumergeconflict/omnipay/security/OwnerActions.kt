package com.jumergeconflict.omnipay.security

import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.repo.AccountRepo
import com.jumergeconflict.omnipay.data.repo.Session
import com.jumergeconflict.omnipay.data.repo.SessionRepo
import com.jumergeconflict.omnipay.data.repo.SettingsRepo
import com.jumergeconflict.omnipay.navigation.UiController
import com.jumergeconflict.omnipay.net.Wallet
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What people can change about their account and how they are recognised. The Account screen and the assistant both use this, so both follow
 * the same rules: every change but turning the fingerprint off needs the owner to prove who they are first.
 * Each returns what went wrong, or null.
 */
class OwnerActions(
    private val identity: Identity,
    private val sensor: FingerprintSensor,
    private val session: SessionRepo,
    private val settings: SettingsRepo,
    private val biometrics: BiometricAuthenticator,
    private val account: AccountRepo,
    private val wallet: Wallet,
    private val ui: UiController,
    private val forgetChat: () -> Unit,
) {
    private val lang get() = settings.current.language

    /** The PIN or the fingerprint, never the face alone: a face can be a video, and these change how the account is proved (the server checks). */
    private suspend fun prove(bn: String, en: String): AppError? = when (val r = biometrics.authenticate(lang.pick(bn, en), "", strong = true)) {
        BiometricResult.Success -> null
        BiometricResult.Cancelled -> NOT_VERIFIED
        is BiometricResult.Failed -> r.error
    }

    /** Before scanning a face for [saveFace]. */
    suspend fun proveForFace() = prove("মুখ যোগ করুন", "Add your face")

    /** Before entering a new PIN for [changePin]. */
    suspend fun proveForPin() = prove("PIN বদলান", "Change your PIN")

    suspend fun saveFace(face: FloatArray): AppError? =
        identity.saveFace(face).error().also { if (it == null) session.save(session.current.copy(face = true)) }

    suspend fun removeFace(): AppError? {
        prove("মুখের তথ্য মুছুন", "Delete your face data")?.let { return it }
        return identity.removeFace().error().also { if (it == null) session.save(session.current.copy(face = false)) }
    }

    suspend fun addFingerprint(): AppError? {
        prove("ফিঙ্গারপ্রিন্ট চালু করুন", "Turn on your fingerprint")?.let { return it }
        return setUpFingerprint(identity, sensor, lang).also { if (it == null) session.save(session.current.copy(fingerprint = true)) }
    }

    suspend fun removeFingerprint(): AppError? {
        if (!identity.removeFingerprint()) return Verdict.Unreachable.error()
        session.save(session.current.copy(fingerprint = false))
        return null
    }

    suspend fun changePin(pin: String): AppError? = identity.changePin(pin).error()

    /** Back to the sample balance, history and AI agents. */
    suspend fun resetDemo(): AppError? {
        if (!session.current.isDemo) return DEMO_ONLY // a real account would get the sample balance again
        return account.reset().also { if (it == null) forgetChat() }
    }

    suspend fun logOut() {
        withTimeoutOrNull(3_000) { wallet.logOut() } // before the next login can start. Without internet, the server ends it within a day.
        ui.tryFace.value = false
        session.logOut()
        ui.lock()
    }

    suspend fun deleteAccount(): AppError? {
        prove("অ্যাকাউন্ট মুছুন", "Delete your account")?.let { return it }
        if (!identity.deleteAccount()) return Verdict.Unreachable.error()
        ui.tryFace.value = false
        session.save(Session())
        ui.lock()
        account.forget()
        forgetChat()
        return null
    }

    /** Bangla and English, shown or spoken before asking for a yes. */
    companion object {
        val DELETE_WARNING = "আমাদের সার্ভার আর এই ফোন থেকে আপনার নাম, মুখের তথ্য, PIN, ফিঙ্গারপ্রিন্টের চাবি, ব্যালান্স আর লেনদেনের তালিকা মুছে যাবে। প্রতারণা ঠেকাতে নম্বরের লেনদেনের রেকর্ড থেকে যাবে। এটা আর ফেরানো যাবে না।" to
            "Your name, face data, PIN, fingerprint key, balance and history are deleted from our server and this phone. Payment records about the number stay, to catch fraud. This can't be undone."
        val DEMO_ONLY = AppError("DEMO_ONLY", "শুধু ডেমো অ্যাকাউন্ট নতুন করে শুরু করা যায়।", "Only the demo account can start over.")
        val RESET_WARNING = "ব্যালান্স, লেনদেন আর AI এজেন্ট আগের অবস্থায় ফিরে যাবে।" to "The balance, transactions and AI agents go back to how they started."
        val NOT_VERIFIED = AppError("BIOMETRIC_CANCELLED", "ভেরিফাই হয়নি, তাই কিছু বদলাইনি।", "Not verified, so nothing was changed.")
        val ADD_A_FINGER = AppError("ADD_A_FINGER", "আগে ফোনের সেটিংসে আঙুলের ছাপ যোগ করুন, তারপর এখানে ফিরে আসুন।", "First add a finger in the phone's settings, then come back here.")
    }
}
