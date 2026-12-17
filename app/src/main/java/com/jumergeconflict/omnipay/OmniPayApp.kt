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
import com.jumergeconflict.omnipay.data.repo.SessionRepo
import com.jumergeconflict.omnipay.data.repo.SettingsRepo
import com.jumergeconflict.omnipay.data.repo.TxnRepo
import com.jumergeconflict.omnipay.data.seed.SeedData
import com.jumergeconflict.omnipay.navigation.UiController
import com.jumergeconflict.omnipay.security.BiometricAuthenticator
import com.jumergeconflict.omnipay.security.BiometricHelper
import com.jumergeconflict.omnipay.security.DraftManager
import com.jumergeconflict.omnipay.security.FaceVault
import com.jumergeconflict.omnipay.security.FraudShield
import com.jumergeconflict.omnipay.security.KeystoreSealer
import com.jumergeconflict.omnipay.security.Sealer
import com.jumergeconflict.omnipay.security.SwitchableBiometrics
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
    val biometricHelper by lazy { BiometricHelper(this) }

    val container by lazy {
        AppContainer(
            db = Room.databaseBuilder(this, OmniPayDb::class.java, "omnipay.db").build(),
            store = settingsStore,
            realBiometrics = biometricHelper,
            speechInput = lazy { AndroidSpeechInput(this) },
            speechOutput = lazy { AndroidSpeechOutput(this) },
            llm = GeminiClient(
                BuildConfig.GEMINI_API_KEY,
                (listOf(BuildConfig.GEMINI_MODEL) + BuildConfig.GEMINI_FALLBACK_MODELS.split(",")).filter { it.isNotBlank() }.distinct(),
            ),
            shield = { myPhone, scope ->
                if (BuildConfig.VIGIL_URL.isBlank()) FraudShield.Off
                else VigilClient(BuildConfig.VIGIL_URL, BuildConfig.VIGIL_APP_KEY, deviceId(), myPhone, scope)
            },
        )
    }

    /** Random per phone and app signing key. Only used to notice an account being used on a new phone. */
    @android.annotation.SuppressLint("HardwareIds")
    private fun deviceId() = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"

    override fun onCreate() {
        super.onCreate()
        container.scope.launch { SeedData.seedIfEmpty(container.db) }
        container.shield.wake()
    }
}

/** Manual DI: one object graph. Tests build it with an in-memory DB and fakes. */
class AppContainer(
    val db: OmniPayDb,
    store: DataStore<Preferences>,
    realBiometrics: BiometricAuthenticator,
    speechInput: Lazy<SpeechInput>,
    speechOutput: Lazy<SpeechOutput>,
    llm: LlmClient,
    shield: (myPhone: suspend () -> String, scope: CoroutineScope) -> FraudShield = { _, _ -> FraudShield.Off },
    sealer: Sealer = KeystoreSealer,
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    clock: () -> Long = System::currentTimeMillis,
) {
    val settings = SettingsRepo(store, scope)
    val session = SessionRepo(store, scope)
    val faces = FaceVault(store, sealer)
    val account = AccountRepo(db, clock)
    val contacts = ContactRepo(db)
    val txns = TxnRepo(db)
    val notices = NoticeRepo(db)
    val agents = AgentRepo(db)

    val speechInput by speechInput
    val speechOutput by speechOutput
    val ui = UiController()
    val pending = PendingActions()

    val biometrics: BiometricAuthenticator =
        SwitchableBiometrics(realBiometrics) { BuildConfig.DEBUG && settings.current.fakeBiometrics }
    val shield: FraudShield = shield({ account.get().phone }, scope)
    val drafts = DraftManager(account, biometrics, this.shield, clock)
    val tools = ToolExecutor(account, contacts, txns, notices, agents, settings, session, drafts, biometrics, ui, pending, this.shield)
    val orchestrator = AgentOrchestrator(llm, tools, settings, ui, pending, clock)

    /** The owner has proved who they are on the lock screen. */
    fun welcomeBack() {
        ui.locked.value = false
        say(settings.current.language.pick("OmniPay-তে স্বাগতম। মাইক চেপে বলুন, কী করতে চান।", "Welcome to OmniPay. Tap the mic and tell me what you need."))
    }

    /** Speaks in the user's chosen speech rate. */
    fun say(text: String, onDone: () -> Unit = {}) = speechOutput.speak(text, settings.current.speechRate, onDone)
}
