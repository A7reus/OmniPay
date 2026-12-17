package com.jumergeconflict.omnipay

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.jumergeconflict.omnipay.agent.LlmClient
import com.jumergeconflict.omnipay.agent.LlmException
import com.jumergeconflict.omnipay.agent.LlmReply
import com.jumergeconflict.omnipay.data.db.OmniPayDb
import com.jumergeconflict.omnipay.security.BiometricAuthenticator
import com.jumergeconflict.omnipay.security.BiometricResult
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.security.Draft
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.FingerprintSensor
import com.jumergeconflict.omnipay.security.FraudShield
import com.jumergeconflict.omnipay.security.Identity
import com.jumergeconflict.omnipay.security.Profile
import com.jumergeconflict.omnipay.security.Proof
import com.jumergeconflict.omnipay.security.SensorState
import com.jumergeconflict.omnipay.security.Signed
import com.jumergeconflict.omnipay.security.Verdict
import com.jumergeconflict.omnipay.security.ReportResult
import com.jumergeconflict.omnipay.security.Risk
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.voice.SpeechInput
import com.jumergeconflict.omnipay.voice.SpeechOutput
import com.jumergeconflict.omnipay.voice.SpeechState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.File

class FakeBiometrics(var result: BiometricResult = BiometricResult.Success) : BiometricAuthenticator {
    var calls = 0
    var onAuthenticate: () -> Unit = {}
    override suspend fun authenticate(title: String, subtitle: String): BiometricResult { calls++; onAuthenticate(); return result }
}

/** One account per number, with the server's rules that matter to the app. */
class FakeIdentity : Identity {
    class Person(val name: String, val nid: String, var pin: String, var face: FloatArray?, var finger: String? = null)
    val people = mutableMapOf<String, Person>()
    var online = true
    var asked = mutableListOf<String>()
    private var here: Person? = null

    private fun profile(p: Person) = Verdict.Ok(Profile(p.name, p.nid, p.face != null, p.finger != null))
    private fun change(block: (Person) -> Unit): Verdict { val p = here; return if (!online) Verdict.Unreachable else if (p == null) Verdict.TooLate else { block(p); profile(p) } }

    override suspend fun exists(phone: String) = if (online) phone in people else null
    override suspend fun signUp(phone: String, name: String, nidLast4: String, pin: String, face: FloatArray): Verdict {
        if (!online) return Verdict.Unreachable
        if (phone in people) return Verdict.Exists
        return profile(Person(name, nidLast4, pin, face).also { people[phone] = it; here = it })
    }
    override suspend fun verify(phone: String, proof: Proof): Verdict {
        asked += proof::class.simpleName!!
        if (!online) return Verdict.Unreachable
        val p = people[phone] ?: return Verdict.NoAccount
        val saved = p.face
        val ok = when (proof) {
            is Proof.Pin -> proof.pin == p.pin
            is Proof.Face -> if (saved == null) return Verdict.Off else proof.frames.count { com.jumergeconflict.omnipay.kyc.FaceMath.similarity(it, saved) > 0.6f } >= 3
            is Proof.Fingerprint -> if (p.finger == null) return Verdict.Off else proof.signature == "signed challenge"
        }
        if (!ok) return Verdict.Wrong(if (proof is Proof.Pin) 4 else null)
        here = p
        return profile(p)
    }
    override suspend fun challenge() = "challenge".takeIf { online }
    override suspend fun addFingerprint(publicKey: String, signature: String) = change { it.finger = publicKey }
    override suspend fun removeFingerprint() = online.also { here?.finger = null }
    override suspend fun saveFace(face: FloatArray) = change { it.face = face }
    override suspend fun removeFace() = change { it.face = null }
    override suspend fun changePin(pin: String) = change { it.pin = pin }
    override suspend fun deleteAccount() = online.also { people.values.remove(here) }
}

class FakeSensor(var state: SensorState = SensorState.NONE, var result: Signed? = null) : FingerprintSensor {
    var prompts = 0
    private var key = false
    override fun state() = state
    override suspend fun newKey() = "key".also { key = true }
    override fun hasKey() = key
    override suspend fun sign(text: String, title: String, subtitle: String, cancel: String): Signed { prompts++; return result ?: Signed.Ok("signed $text") }
}

class FakeSpeechInput : SpeechInput {
    override val state = MutableStateFlow<SpeechState>(SpeechState.Idle)
    override fun start(lang: Lang) { state.value = SpeechState.Listening() }
    override fun stop() { state.value = SpeechState.Idle }
    override fun destroy() = Unit
}

class FakeSpeechOutput : SpeechOutput {
    val spoken = mutableListOf<String>()
    override val speaking = MutableStateFlow(false)
    private var done: (() -> Unit)? = null
    /** The voice has finished the last sentence. */
    fun finish() { done?.invoke(); done = null }
    override fun speak(text: String, rate: Float, onDone: () -> Unit) { spoken += text; done = onDone }
    override fun stop() { done = null }
}

/** Replays scripted replies. Throws as if offline when the script runs out. */
class FakeLlm(vararg replies: String) : LlmClient {
    private val queue = ArrayDeque(replies.toList())
    val requests = mutableListOf<List<JsonObject>>()
    fun enqueue(vararg replies: String) = queue.addAll(replies)

    override suspend fun generate(system: String, contents: List<JsonObject>, tools: JsonArray): LlmReply {
        requests += contents
        val next = queue.removeFirstOrNull() ?: throw LlmException("offline")
        return com.jumergeconflict.omnipay.agent.GeminiClient.parse("""{"candidates":[{"content":{"role":"model","parts":[$next]}}]}""")
    }

    companion object {
        fun text(t: String) = """{"text":"$t"}"""
        fun call(name: String, args: String = "{}") = """{"functionCall":{"id":"x","name":"$name","args":$args},"thoughtSignature":"sig"}"""
    }
}

class FakeShield(var risk: Risk? = null) : FraudShield {
    val paid = mutableListOf<Pair<Draft, Txn>>()
    val reported = mutableListOf<String>()
    override suspend fun assess(kind: DraftKind, phone: String, amount: Long) = risk
    override suspend fun lookUp(phone: String) = risk
    override suspend fun report(phone: String): ReportResult { reported += phone; return ReportResult.SENT }
    override fun paid(draft: Draft, txn: Txn) { paid += draft to txn }
}

/** The Android keystore doesn't exist in unit tests. Flips the bits, so a test can tell sealed from plain. */
object FakeSealer : com.jumergeconflict.omnipay.security.Sealer {
    override fun seal(plain: ByteArray) = ByteArray(plain.size) { plain[it].toInt().inv().toByte() }
    override fun open(sealed: ByteArray) = seal(sealed)
}

fun testStore() = PreferenceDataStoreFactory.create { File.createTempFile("settings", ".preferences_pb").apply { delete() } }

fun testBackend(url: String) = com.jumergeconflict.omnipay.net.Backend(url, testStore(), FakeSealer)

/** [bio] null uses the real verify screen. */
fun testContainer(
    bio: FakeBiometrics? = FakeBiometrics(), llm: LlmClient = FakeLlm(), speech: FakeSpeechOutput = FakeSpeechOutput(), shield: FraudShield = FraudShield.Off,
    identity: Identity = FakeIdentity(), sensor: FingerprintSensor = FakeSensor(),
): AppContainer {
    val context = ApplicationProvider.getApplicationContext<Context>()
    return AppContainer(
        db = Room.inMemoryDatabaseBuilder(context, OmniPayDb::class.java).allowMainThreadQueries().build(),
        store = testStore(),
        identity = identity,
        fingerprint = sensor,
        speechInput = lazy { FakeSpeechInput() },
        speechOutput = lazy { speech },
        llm = llm,
        shield = { _, _ -> shield },
        testBiometrics = bio,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
    )
}
