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
import com.jumergeconflict.omnipay.data.repo.Books
import com.jumergeconflict.omnipay.net.ServerWallet
import com.jumergeconflict.omnipay.net.Wallet
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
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
import kotlinx.coroutines.withTimeoutOrNull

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
            wallet = ServerWallet(backend),
            shield = VigilClient(backend, deviceId()),
            loggedOut = backend.loggedOut,
        )
    }

    /** Random per phone and app signing key. Only used to notice an account being used on a new phone. */
    @android.annotation.SuppressLint("HardwareIds")
    private fun deviceId() = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"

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
    private val wallet: Wallet,
    val shield: FraudShield,
    loggedOut: Flow<Unit> = emptyFlow(),
    testBiometrics: BiometricAuthenticator? = null,
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    clock: () -> Long = System::currentTimeMillis,
) {
    val settings = SettingsRepo(store, scope)
    val session = SessionRepo(store, scope)
    private val books = Books(db, wallet, clock)
    val account = AccountRepo(db, books)
    val contacts = ContactRepo(db)
    val txns = TxnRepo(db)
    val notices = NoticeRepo(db, books)
    val agents = AgentRepo(db, books)

    val speechInput by speechInput
    val speechOutput by speechOutput
    val ui = UiController()
    val pending = PendingActions()

    val verifier = Verifier()
    /** The demo account of debug builds has no face or PIN. The server lets it pay without one, and nobody else. */
    val pretending get() = BuildConfig.DEBUG && session.current.isDemo
    val biometrics: BiometricAuthenticator = testBiometrics ?: SwitchableBiometrics(verifier) { pretending }
    val drafts = DraftManager(account, biometrics, shield, clock)
    val tools = ToolExecutor(account, contacts, txns, notices, agents, settings, session, drafts, biometrics, ui, pending, shield, ::logOut)
    val orchestrator = AgentOrchestrator(llm, tools, settings, ui, pending, clock)

    init {
        // The login on the server has run out, or was ended. Proving who you are starts a new one.
        scope.launch { loggedOut.collect { if (session.current.isDemo) account.openDemo() else ui.locked.value = true } }
    }

    private var leftAt: Long? = null

    /** The app went to the background. [now] is time since the phone started, which nobody can change. */
    fun left(now: Long) { leftAt = now; ui.moneyShown.value = false }

    /** Locks again after a while away, so a phone left lying around doesn't show someone's money. */
    fun cameBack(now: Long) {
        val away = leftAt?.let { now - it } ?: 0
        leftAt = null
        if (away >= LOCK_AFTER_MS) ui.locked.value = true
        if (ui.locked.value) ui.tryFace.value = true
        else scope.launch { account.refresh() }
    }

    /** The owner has proved who they are. */
    fun welcomeBack() {
        ui.tryFace.value = true // for payments from here on
        ui.locked.value = false
        scope.launch { account.refresh(0) }
        greet("OmniPay-তে স্বাগতম।", "Welcome to OmniPay.")
    }

    /** In accessibility mode the mic then opens by itself, so using the app never starts with finding a button. */
    fun greet(bn: String, en: String) {
        val lang = settings.current.language
        if (settings.current.accessibilityMode) say(lang.pick("$bn কী করতে চান, বলুন।", "$en What would you like to do?")) { if (!ui.locked.value) ui.send(UiEvent.Speak(asked = false)) }
        else say(lang.pick("$bn ভলিউম বাড়ানোর বোতাম চেপে ধরে বলুন, কী করতে চান।", "$en Hold the volume-up button and tell me what you need."))
    }

    suspend fun logOut() {
        withTimeoutOrNull(3_000) { wallet.logOut() } // before the next login can start. Without internet, the server ends it within a day.
        ui.tryFace.value = false
        session.logOut()
        ui.lock()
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
        account.forget()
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

    companion object { const val LOCK_AFTER_MS = 2 * 60_000L }
}
