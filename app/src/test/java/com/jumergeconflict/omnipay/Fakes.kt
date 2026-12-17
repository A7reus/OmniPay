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
import com.jumergeconflict.omnipay.security.BiometricStatus
import com.jumergeconflict.omnipay.security.Draft
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.FraudShield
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
    override fun status() = BiometricStatus(true, true, true)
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
    override fun speak(text: String, rate: Float, onDone: () -> Unit) { spoken += text }
    override fun stop() = Unit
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

fun testContainer(bio: FakeBiometrics = FakeBiometrics(), llm: LlmClient = FakeLlm(), speech: FakeSpeechOutput = FakeSpeechOutput(), shield: FraudShield = FraudShield.Off): AppContainer {
    val context = ApplicationProvider.getApplicationContext<Context>()
    return AppContainer(
        db = Room.inMemoryDatabaseBuilder(context, OmniPayDb::class.java).allowMainThreadQueries().build(),
        store = testStore(),
        realBiometrics = bio,
        speechInput = lazy { FakeSpeechInput() },
        speechOutput = lazy { speech },
        llm = llm,
        shield = { _, _ -> shield },
        sealer = FakeSealer,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
    )
}
