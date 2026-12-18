package com.jumergeconflict.omnipay.security

import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.net.Backend
import com.jumergeconflict.omnipay.net.HttpError
import com.jumergeconflict.omnipay.util.BanglaFormat
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException

/** What the server says about an account. [fingerprint] is about this phone only. */
data class Profile(val name: String, val nidLast4: String, val face: Boolean, val fingerprint: Boolean)

/** One way of proving who you are. */
sealed interface Proof {
    /** Several descriptions of one live face. Never a picture. */
    class Face(val frames: List<FloatArray>) : Proof
    class Pin(val pin: String) : Proof
    /** The server's challenge, signed by a key that only the owner's finger unlocks. */
    class Fingerprint(val signature: String) : Proof
}

sealed interface Verdict {
    data class Ok(val profile: Profile) : Verdict
    /** [triesLeft] is only known for the PIN. */
    data class Wrong(val triesLeft: Int? = null) : Verdict
    data class Locked(val minutes: Int) : Verdict
    /** This way isn't set up, or is off after too many wrong tries. */
    data object Off : Verdict
    data object NoAccount : Verdict
    data object Exists : Verdict
    /** More than ten minutes since the last proof. */
    data object TooLate : Verdict
    data object Unreachable : Verdict
}

/** OmniPay accounts on the server. The face, the PIN and the fingerprint key are checked there, not by the phone's own lock. */
interface Identity {
    /** Null when the server can't be reached. */
    suspend fun exists(phone: String): Boolean?
    suspend fun signUp(phone: String, name: String, nidLast4: String, pin: String, face: FloatArray): Verdict
    /**
     * [approves] is the payment this is for, as the fraud check's id. [agentRequest] is something an AI agent asked for; the server
     * takes only a face or a fingerprint for that. Without either, the proof only opens the account.
     */
    suspend fun verify(phone: String, proof: Proof, approves: String? = null, agentRequest: String? = null): Verdict
    suspend fun challenge(): String?

    // These need a successful [verify] within the last ten minutes.
    suspend fun addFingerprint(publicKey: String, signature: String): Verdict
    suspend fun removeFingerprint(): Boolean
    suspend fun saveFace(face: FloatArray): Verdict
    suspend fun removeFace(): Verdict
    suspend fun changePin(pin: String): Verdict
    suspend fun deleteAccount(): Boolean
}

class ServerIdentity(private val backend: Backend) : Identity {
    override suspend fun exists(phone: String): Boolean? = attempt { backend.call("v1/people/$phone", timeoutMs = WAIT).getValue("exists").jsonPrimitive.boolean }

    override suspend fun signUp(phone: String, name: String, nidLast4: String, pin: String, face: FloatArray) = ask("v1/people", buildJsonObject {
        put("phone", phone); put("name", name); put("nid_last4", nidLast4); put("pin", pin); put("face", face.json())
    })

    override suspend fun verify(phone: String, proof: Proof, approves: String?, agentRequest: String?) = ask("v1/verify", buildJsonObject {
        put("phone", phone)
        // A group send is approved as one: its payments' ids, joined by commas.
        approves?.split(",")?.let { ids -> if (ids.size == 1) put("assessment_id", ids[0]) else put("assessment_ids", JsonArray(ids.map { JsonPrimitive(it) })) }
        agentRequest?.let { put("agent_request_id", it) }
        when (proof) {
            is Proof.Face -> { put("method", "face"); put("frames", JsonArray(proof.frames.map { it.json() })) }
            is Proof.Pin -> { put("method", "pin"); put("pin", proof.pin) }
            is Proof.Fingerprint -> { put("method", "fingerprint"); put("signature", proof.signature) }
        }
    })

    override suspend fun challenge(): String? = attempt { backend.call("v1/challenge", NOTHING, WAIT).getValue("challenge").jsonPrimitive.content }

    override suspend fun addFingerprint(publicKey: String, signature: String) =
        ask("v1/me/fingerprint", buildJsonObject { put("public_key", publicKey); put("signature", signature) }, "PUT")
    override suspend fun removeFingerprint() = attempt { backend.call("v1/me/fingerprint", null, WAIT, "DELETE") } != null
    override suspend fun saveFace(face: FloatArray) = ask("v1/me/face", buildJsonObject { put("face", face.json()) }, "PUT")
    override suspend fun removeFace() = ask("v1/me/face", null, "DELETE")
    override suspend fun changePin(pin: String) = ask("v1/me/pin", buildJsonObject { put("pin", pin) }, "PUT")
    override suspend fun deleteAccount() = attempt { backend.call("v1/me", null, WAIT, "DELETE") } != null

    private suspend fun ask(path: String, body: JsonObject?, method: String = "POST"): Verdict = try {
        val r = backend.call(path, body, WAIT, method)
        Verdict.Ok(Profile(r.getValue("name").jsonPrimitive.content, r.getValue("nid_last4").jsonPrimitive.content, r.getValue("face").jsonPrimitive.boolean, r.getValue("fingerprint").jsonPrimitive.boolean))
    } catch (e: HttpError) {
        when (e.reason) {
            "wrong" -> Verdict.Wrong(e.body?.get("left")?.jsonPrimitive?.int)
            "locked" -> Verdict.Locked(e.body?.get("minutes")?.jsonPrimitive?.int ?: 15)
            "face_off", "fingerprint_off", "face_not_enough", "biometric_only" -> Verdict.Off
            "no_account" -> Verdict.NoAccount
            "exists" -> Verdict.Exists
            "verify_first" -> Verdict.TooLate
            else -> Verdict.Unreachable
        }
    } catch (_: IOException) {
        Verdict.Unreachable
    } catch (e: CancellationException) {
        throw e
    } catch (_: RuntimeException) { // unexpected JSON
        Verdict.Unreachable
    }

    private suspend fun <T : Any> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (_: IOException) { null } catch (e: CancellationException) { throw e } catch (_: RuntimeException) { null }

    private fun FloatArray.json() = JsonArray(map { JsonPrimitive(it) })

    private companion object {
        const val WAIT = 12_000L
        val NOTHING = JsonObject(emptyMap())
    }
}

/** The OmniPay PIN. Only ever typed on the app's own keypad, never spoken. */
object PinRules {
    const val LENGTH = 5
    /** 11111, 12345 and 54321. The server refuses these too. */
    fun tooEasy(pin: String) = pin.zipWithNext { a, b -> (b - a + 10) % 10 }.toSet() in setOf(setOf(0), setOf(1), setOf(9))

    val TOO_EASY = AppError("PIN_TOO_EASY", "এই PIN সহজেই আন্দাজ করা যায়। অন্য একটা দিন।", "That PIN is easy to guess. Choose another one.")
    val DIFFERENT = AppError("PIN_DIFFERENT", "দুইবার একই PIN হয়নি। আবার শুরু থেকে দিন।", "The two PINs weren't the same. Start again.")
}

/** What to tell the user. Null for a success. */
fun Verdict.error(): AppError? = when (this) {
    is Verdict.Ok -> null
    is Verdict.Wrong -> if (triesLeft == null) AppError("NOT_RECOGNISED", "চেনা যায়নি। আবার চেষ্টা করুন।", "That didn't match. Please try again.")
        else AppError("WRONG_PIN", "PIN ঠিক হয়নি। আর ${BanglaFormat.toBangla("$triesLeft")} বার চেষ্টা করতে পারবেন।", "Wrong PIN. You can try $triesLeft more ${if (triesLeft == 1) "time" else "times"}.")
    is Verdict.Locked -> AppError("PIN_LOCKED", "অনেকবার ভুল PIN দেওয়া হয়েছে। ${BanglaFormat.toBangla("$minutes")} মিনিট পর আবার চেষ্টা করুন।", "Too many wrong PINs. Try again in $minutes ${if (minutes == 1) "minute" else "minutes"}.")
    Verdict.Off -> AppError("METHOD_OFF", "এটা এখন বন্ধ আছে। PIN দিন।", "This is turned off right now. Use your PIN.")
    Verdict.NoAccount -> AppError("NO_ACCOUNT", "এই নম্বরে কোনো অ্যাকাউন্ট নেই। নম্বর মিলিয়ে দেখুন, অথবা নতুন অ্যাকাউন্ট খুলুন।", "There's no account for this number. Check it, or open a new account.")
    Verdict.Exists -> AppError("ACCOUNT_EXISTS", "এই নম্বরে আগে থেকেই অ্যাকাউন্ট আছে। লগ ইন করুন।", "This number already has an account. Log in instead.")
    Verdict.TooLate -> AppError("TOO_LATE", "অনেক সময় পার হয়ে গেছে। নিরাপত্তার জন্য আপনার অ্যাকাউন্ট থেকে আবার শুরু করুন।", "That took a while. For your safety, start again from your account.")
    Verdict.Unreachable -> Errors.NO_SERVER
}
