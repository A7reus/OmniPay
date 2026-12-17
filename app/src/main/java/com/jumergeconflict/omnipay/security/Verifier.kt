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
    suspend fun authenticate(title: String, subtitle: String): BiometricResult
}

/** Puts up OmniPay's own verify screen (see VerifyScreen) and waits for its answer. The server decides. */
class Verifier : BiometricAuthenticator {
    class Request(val title: String, val subtitle: String) { internal val answer = CompletableDeferred<BiometricResult>() }

    private val lock = Mutex()
    val request = MutableStateFlow<Request?>(null)

    override suspend fun authenticate(title: String, subtitle: String): BiometricResult = lock.withLock {
        val r = Request(title, subtitle)
        request.value = r
        try { r.answer.await() } finally { request.value = null }
    }

    fun answer(result: BiometricResult) { request.value?.answer?.complete(result) }
}

/** Uses the fake only while [useFake] says so; AppContainer ties that to BuildConfig.DEBUG and the Settings switch. */
class SwitchableBiometrics(private val real: BiometricAuthenticator, private val useFake: () -> Boolean) : BiometricAuthenticator {
    override suspend fun authenticate(title: String, subtitle: String): BiometricResult =
        if (useFake()) { delay(500); BiometricResult.Success } else real.authenticate(title, subtitle)
}
