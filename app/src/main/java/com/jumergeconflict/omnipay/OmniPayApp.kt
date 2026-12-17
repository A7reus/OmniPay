package com.jumergeconflict.omnipay

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import android.provider.Settings
import com.jumergeconflict.omnipay.agent.AgentOrchestrator
import com.jumergeconflict.omnipay.agent.GeminiClient
import com.jumergeconflict.omnipay.agent.LlmClient
import com.jumergeconflict.omnipay.agent.PendingActions
import com.jumergeconflict.omnipay.agent.ToolExecutor
import com.jumergeconflict.omnipay.data.db.OmniPayDb
import com.jumergeconflict.omnipay.data.repo.AccountRepo
import com.jumergeconflict.omnipay.data.repo.AgentRepo
import com.jumergeconflict.omnipay.data.repo.ContactRepo
import com.jumergeconflict.omnipay.data.repo.NoticeRepo
import com.jumergeconflict.omnipay.data.repo.Session
import com.jumergeconflict.omnipay.data.repo.SessionRepo
import com.jumergeconflict.omnipay.data.repo.SettingsRepo
import com.jumergeconflict.omnipay.data.repo.TxnRepo
import com.jumergeconflict.omnipay.data.seed.SeedData
import com.jumergeconflict.omnipay.navigation.UiController
import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.net.Backend
import com.jumergeconflict.omnipay.security.BiometricAuthenticator
import com.jumergeconflict.omnipay.security.BiometricResult
import com.jumergeconflict.omnipay.security.DraftManager
import com.jumergeconflict.omnipay.security.FingerprintSensor
import com.jumergeconflict.omnipay.security.FraudShield
import com.jumergeconflict.omnipay.security.Identity
import com.jumergeconflict.omnipay.security.KeystoreFingerprint
import com.jumergeconflict.omnipay.security.KeystoreSealer
import com.jumergeconflict.omnipay.security.ServerIdentity
import com.jumergeconflict.omnipay.security.SwitchableBiometrics
import com.jumergeconflict.omnipay.security.Verdict
import com.jumergeconflict.omnipay.security.Verifier
import com.jumergeconflict.omnipay.security.VigilClient
import com.jumergeconflict.omnipay.security.error
import com.jumergeconflict.omnipay.voice.AndroidSpeechInput
import com.jumergeconflict.omnipay.voice.AndroidSpeechOutput
import com.jumergeconflict.omnipay.voice.SpeechInput
import com.jumergeconflict.omnipay.voice.SpeechOutput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore("settings")

class OmniPayApp : Application() {
    val fingerprint by lazy { KeystoreFingerprint(this) }

    private val backend by lazy { Backend(BuildConfig.BACKEND_URL, settingsStore, KeystoreSealer) }

    val container by lazy {
        AppContainer(
            db = Room.databaseBuilder(this, OmniPayDb::class.java, "omnipay.db").build(),
            store = settingsStore,
            identity = ServerIdentity(backend),
            fingerprint = fingerprint,
            speechInput = lazy { AndroidSpeechInput(this) },
            speechOutput = lazy { AndroidSpeechOutput(this) },
            llm = GeminiClient(backend),
            shield = { myPhone, scope -> if (backend.configured) VigilClient(backend, deviceId(), myPhone, scope) else FraudShield.Off },
        )
    }

    /** Random per phone and app signing key. Only used to notice an account being used on a new phone. */
    @android.annotation.SuppressLint("HardwareIds")
    private fun deviceId() = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"

    override fun onCreate() {
        super.onCreate()
        container.scope.launch { SeedData.seedIfEmpty(container.db) }
    }

    fun wakeServer() { container.scope.launch { backend.wake() } }
}

/** Manual DI: one object graph. Tests build it with an in-memory DB and fakes. */
class AppContainer(
    val db: OmniPayDb,
    store: DataStore<Preferences>,
    val identity: Identity,
    val fingerprint: FingerprintSensor,
    speechInput: Lazy<SpeechInput>,
    speechOutput: Lazy<SpeechOutput>,
    llm: LlmClient,
    shield: (myPhone: suspend () -> String, scope: CoroutineScope) -> FraudShield = { _, _ -> FraudShield.Off },
    testBiometrics: BiometricAuthenticator? = null,
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    clock: () -> Long = System::currentTimeMillis,
) {
    val settings = SettingsRepo(store, scope)
    val session = SessionRepo(store, scope)
    val account = AccountRepo(db, clock)
    val contacts = ContactRepo(db)
    val txns = TxnRepo(db)
    val notices = NoticeRepo(db)
    val agents = AgentRepo(db)

    val speechInput by speechInput
    val speechOutput by speechOutput
    val ui = UiController()
    val pending = PendingActions()

    val verifier = Verifier()
    /** Debug builds can pretend, for the demo account, which the server doesn't know. */
    val pretending get() = BuildConfig.DEBUG && settings.current.fakeBiometrics
    val biometrics: BiometricAuthenticator = testBiometrics ?: SwitchableBiometrics(verifier) { pretending }
    val shield: FraudShield = shield({ account.get().phone }, scope)
    val drafts = DraftManager(account, biometrics, this.shield, clock)
    val tools = ToolExecutor(account, contacts, txns, notices, agents, settings, session, drafts, biometrics, ui, pending, this.shield)
    val orchestrator = AgentOrchestrator(llm, tools, settings, ui, pending, clock)

    /** The owner has proved who they are. */
    fun welcomeBack() {
        ui.tryFace.value = true // for payments from here on
        ui.locked.value = false
        greet("OmniPay-তে স্বাগতম।", "Welcome to OmniPay.")
    }

    /** In accessibility mode the mic then opens by itself, so using the app never starts with finding a button. */
    fun greet(bn: String, en: String) {
        val lang = settings.current.language
        if (settings.current.accessibilityMode) say(lang.pick("$bn কী করতে চান, বলুন।", "$en What would you like to do?")) { if (!ui.locked.value) ui.send(UiEvent.Speak(asked = false)) }
        else say(lang.pick("$bn ভলিউম বাড়ানোর বোতাম চেপে ধরে বলুন, কী করতে চান।", "$en Hold the volume-up button and tell me what you need."))
    }

    suspend fun changePin(pin: String) {
        val lang = settings.current.language
        say(identity.changePin(pin).error()?.text(lang) ?: lang.pick("PIN বদলে গেছে।", "Your PIN has been changed."))
    }

    /** Asks the owner to prove who they are first. */
    suspend fun deleteAccount() {
        val lang = settings.current.language
        if (biometrics.authenticate(lang.pick("অ্যাকাউন্ট মুছুন", "Delete your account"), "") != BiometricResult.Success) return
        if (!identity.deleteAccount()) return say(checkNotNull(Verdict.Unreachable.error()).text(lang))
        ui.tryFace.value = false
        session.save(Session())
        ui.lock()
        account.resetDemo(keepOwner = false)
        orchestrator.reset()
        say(lang.pick("আপনার অ্যাকাউন্ট মুছে দিয়েছি।", "Your account has been deleted."))
    }

    /** Replaces the face on the server. Needs a verification just before. */
    suspend fun saveFace(face: FloatArray) {
        val error = identity.saveFace(face).error()
        if (error == null) session.save(session.current.copy(face = true))
        val lang = settings.current.language
        say(error?.text(lang) ?: lang.pick("হয়েছে। এখন থেকে মুখ দেখেই আপনাকে চিনব।", "Done. I'll recognise your face from now on."))
    }

    /** Speaks in the user's chosen speech rate. */
    fun say(text: String, onDone: () -> Unit = {}) = speechOutput.speak(text, settings.current.speechRate, onDone)
}
