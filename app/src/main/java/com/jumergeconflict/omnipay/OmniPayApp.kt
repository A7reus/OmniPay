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
import com.jumergeconflict.omnipay.data.AndroidPhoneBook
import com.jumergeconflict.omnipay.data.PhoneBook
import com.jumergeconflict.omnipay.data.db.MIGRATIONS
import com.jumergeconflict.omnipay.data.db.OmniPayDb
import com.jumergeconflict.omnipay.data.repo.AccountRepo
import com.jumergeconflict.omnipay.data.repo.AgentRepo
import com.jumergeconflict.omnipay.data.repo.RequestRepo
import com.jumergeconflict.omnipay.data.repo.EverydayRepo
import com.jumergeconflict.omnipay.data.repo.StoreRepo
import com.jumergeconflict.omnipay.data.repo.ContactRepo
import com.jumergeconflict.omnipay.data.repo.NoticeRepo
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
import com.jumergeconflict.omnipay.notify.Alerts
import com.jumergeconflict.omnipay.notify.Push
import com.jumergeconflict.omnipay.security.BiometricAuthenticator
import com.jumergeconflict.omnipay.security.DraftManager
import com.jumergeconflict.omnipay.security.FingerprintSensor
import com.jumergeconflict.omnipay.security.FraudShield
import com.jumergeconflict.omnipay.security.Identity
import com.jumergeconflict.omnipay.security.KeystoreFingerprint
import com.jumergeconflict.omnipay.security.KeystoreSealer
import com.jumergeconflict.omnipay.security.OwnerActions
import com.jumergeconflict.omnipay.security.ServerIdentity
import com.jumergeconflict.omnipay.security.AndroidSimCards
import com.jumergeconflict.omnipay.security.SimCards
import com.jumergeconflict.omnipay.security.SimProof
import com.jumergeconflict.omnipay.security.SwitchableBiometrics
import com.jumergeconflict.omnipay.security.Verifier
import com.jumergeconflict.omnipay.security.VigilClient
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
    val sims by lazy { AndroidSimCards(this) }
    val push by lazy { Push(this, backend, CoroutineScope(SupervisorJob() + Dispatchers.IO)) }

    override fun onCreate() {
        super.onCreate()
        push.startFromSaved() // before a push that woke the app is handed over
    }

    val container by lazy {
        AppContainer(
            db = Room.databaseBuilder(this, OmniPayDb::class.java, "omnipay.db").addMigrations(*MIGRATIONS).fallbackToDestructiveMigration(dropAllTables = true).build(),
            store = settingsStore,
            identity = ServerIdentity(backend),
            fingerprint = fingerprint,
            speechInput = lazy { AndroidSpeechInput(this) },
            speechOutput = lazy { AndroidSpeechOutput(this) },
            llm = GeminiClient(backend),
            wallet = ServerWallet(backend),
            shield = VigilClient(backend, deviceId()),
            loggedOut = backend.loggedOut,
            phoneBook = AndroidPhoneBook(this),
            whereabouts = com.jumergeconflict.omnipay.util.AndroidWhereabouts(this),
            notificationsAllowed = { Alerts.allowed(this) },
            sims = sims,
        )
    }

    /** Random per phone and app signing key. Only used to notice an account being used on a new phone. */
    @android.annotation.SuppressLint("HardwareIds")
    private fun deviceId() = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"

    fun wakeServer() { container.scope.launch { backend.wake(); push.refresh() } }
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
    wallet: Wallet,
    val shield: FraudShield,
    loggedOut: Flow<Unit> = emptyFlow(),
    phoneBook: PhoneBook = PhoneBook.NONE,
    /** Where the phone roughly is, to find the nearest agent. */
    val whereabouts: com.jumergeconflict.omnipay.util.Whereabouts = com.jumergeconflict.omnipay.util.Whereabouts.NONE,
    /** Whether the phone lets OmniPay show notifications. */
    val notificationsAllowed: () -> Boolean = { false },
    /** The SIM cards in the phone. Tests get one that has every number. */
    val sims: SimCards,
    testBiometrics: BiometricAuthenticator? = null,
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    clock: () -> Long = System::currentTimeMillis,
) {
    val settings = SettingsRepo(store, scope)
    val session = SessionRepo(store, scope)
    private val books = Books(db, wallet, clock)
    val account = AccountRepo(db, books)
    val contacts = ContactRepo(db, phoneBook, books, clock)
    val txns = TxnRepo(db)
    val notices = NoticeRepo(db, books)
    val agents = AgentRepo(db, books, clock)
    val asks = RequestRepo(db, books, clock)
    val everyday = EverydayRepo(books)
    /** The sample store, charities and web-shop orders. (Not the DataStore of the same name passed in.) */
    val store = StoreRepo(books)
    /** The bank account, agents and remittance. */
    val banking = com.jumergeconflict.omnipay.data.repo.BankingRepo(books, whereabouts)
    val credit = com.jumergeconflict.omnipay.data.repo.CreditRepo(books)

    val speechInput by speechInput
    val speechOutput by speechOutput
    val ui = UiController()
    val pending = PendingActions()

    val simProof = SimProof(sims)
    val verifier = Verifier()
    /** The demo account of debug builds has no face or PIN. The server lets it pay without one, and nobody else. */
    val pretending get() = BuildConfig.DEBUG && session.current.isDemo
    val biometrics: BiometricAuthenticator = testBiometrics ?: SwitchableBiometrics(verifier) { pretending }
    val drafts = DraftManager(account, biometrics, shield, clock)
    val owner: OwnerActions = OwnerActions(identity, fingerprint, session, settings, biometrics, account, wallet, ui) { orchestrator.reset() }
    val tools = ToolExecutor(account, contacts, txns, notices, agents, asks, everyday, this.store, banking, credit, settings, session, drafts, biometrics, ui, pending, shield, owner, fingerprint, notificationsAllowed) { say(it) }
    val orchestrator: AgentOrchestrator = AgentOrchestrator(llm, tools, settings, ui, pending, clock)

    init {
        // The login on the server has run out, or was ended. Proving who you are starts a new one.
        scope.launch { loggedOut.collect { if (session.current.isDemo) account.openDemo() else ui.locked.value = true } }
    }

    private var leftAt: Long? = null
    /** On the screen now. A push about something the open app already shows is then left out. */
    @Volatile var inFront = false
        private set

    /** The app went to the background. [now] is time since the phone started, which nobody can change. */
    fun left(now: Long) { leftAt = now; inFront = false; ui.moneyShown.value = false }

    /** Locks again after a while away, so a phone left lying around doesn't show someone's money. */
    fun cameBack(now: Long) {
        val away = leftAt?.let { now - it } ?: 0
        leftAt = null
        inFront = true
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
        if (!settings.current.speaks) return
        if (settings.current.accessibilityMode) say(lang.pick("$bn কী করতে চান, বলুন।", "$en What would you like to do?")) { if (!ui.locked.value) ui.send(UiEvent.Speak(asked = false)) }
        else say(lang.pick("$bn ভলিউম বাড়ানোর বোতাম চেপে ধরে বলুন, কী করতে চান।", "$en Hold the volume-up button and tell me what you need."))
    }

    /**
     * Speaks in the user's chosen speech rate. With the voice assistant off it stays quiet and goes straight on, and so it does while the app
     * is in the background: an answer that comes after the phone was locked mustn't read out someone's money.
     */
    fun say(text: String, onDone: () -> Unit = {}) = if (settings.current.speaks && inFront) speechOutput.speak(text, settings.current.speechRate, onDone) else onDone()

    /** Holding volume-up. With the voice off, it first turns the voice back on, so nobody who can't see is left without it. */
    fun volumeKeyHeld() {
        if (settings.current.speaks) return ui.send(UiEvent.Speak(asked = true))
        scope.launch {
            settings.update { it.copy(voiceAssistant = true) }
            val lang = settings.current.language
            say(lang.pick("ভয়েস অ্যাসিস্ট্যান্ট আবার চালু হয়েছে। বলুন, কী করতে চান।", "The voice assistant is on again. What would you like to do?")) { ui.send(UiEvent.Speak(asked = true)) }
        }
    }

    companion object { const val LOCK_AFTER_MS = 2 * 60_000L }
}
