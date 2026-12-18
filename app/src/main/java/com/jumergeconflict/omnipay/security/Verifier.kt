package com.jumergeconflict.omnipay.security

import com.jumergeconflict.omnipay.data.AppError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface BiometricResult {
    data object Success : BiometricResult
    data object Cancelled : BiometricResult
    data class Failed(val error: AppError) : BiometricResult
}

/** Asks the owner to prove who they are: by face, fingerprint or PIN, whichever works. */
interface BiometricAuthenticator {
    /** [approves] is the payment this is for (see [Identity.verify]). [strong] leaves out the face. [agentRequest] leaves out the PIN. */
    suspend fun authenticate(title: String, subtitle: String, approves: String? = null, strong: Boolean = false, agentRequest: String? = null): BiometricResult
}

/** Puts up OmniPay's own verify screen (see VerifyScreen) and waits for its answer. The server decides. */
class Verifier : BiometricAuthenticator {
    class Request(val title: String, val subtitle: String, val approves: String?, val strong: Boolean, val agentRequest: String? = null) { internal val answer = CompletableDeferred<BiometricResult>() }

    private val lock = Mutex()
    val request = MutableStateFlow<Request?>(null)

    override suspend fun authenticate(title: String, subtitle: String, approves: String?, strong: Boolean, agentRequest: String?): BiometricResult = lock.withLock {
        val r = Request(title, subtitle, approves, strong, agentRequest)
        request.value = r
        try { r.answer.await() } finally { request.value = null }
    }

    fun answer(result: BiometricResult) { request.value?.answer?.complete(result) }
}

/** The demo account of debug builds has no face or PIN to check, so there it always says yes. AppContainer decides when that is. */
class SwitchableBiometrics(private val real: BiometricAuthenticator, private val useFake: () -> Boolean) : BiometricAuthenticator {
    override suspend fun authenticate(title: String, subtitle: String, approves: String?, strong: Boolean, agentRequest: String?): BiometricResult =
        if (useFake()) { delay(500); BiometricResult.Success } else real.authenticate(title, subtitle, approves, strong, agentRequest)
}
