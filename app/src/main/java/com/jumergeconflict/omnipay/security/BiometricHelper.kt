package com.jumergeconflict.omnipay.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.jumergeconflict.omnipay.data.AppError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

sealed interface BiometricResult {
    data object Success : BiometricResult
    data object Cancelled : BiometricResult
    data class Failed(val error: AppError) : BiometricResult
}

data class BiometricStatus(val hardwareAvailable: Boolean, val enrolled: Boolean, val canAuthenticate: Boolean)

interface BiometricAuthenticator {
    suspend fun authenticate(title: String, subtitle: String): BiometricResult
    fun status(): BiometricStatus
}

/**
 * Android BiometricPrompt (face or fingerprint, Android picks the sensor) with the device PIN as fallback.
 * BIOMETRIC_WEAK is used because most phones' face unlock is Class 2, and it can be combined with
 * DEVICE_CREDENTIAL on every API level we support.
 */
class BiometricHelper(private val context: Context) : BiometricAuthenticator {
    private var activity = WeakReference<FragmentActivity>(null)

    fun attach(activity: FragmentActivity) { this.activity = WeakReference(activity) }

    override fun status(): BiometricStatus {
        val manager = BiometricManager.from(context)
        val bio = manager.canAuthenticate(BIOMETRIC_WEAK)
        return BiometricStatus(
            hardwareAvailable = bio == BiometricManager.BIOMETRIC_SUCCESS || bio == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED,
            enrolled = bio == BiometricManager.BIOMETRIC_SUCCESS,
            canAuthenticate = deviceSecure() || bio == BiometricManager.BIOMETRIC_SUCCESS,
        )
    }

    private fun deviceSecure() =
        context.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceSecure == true

    override suspend fun authenticate(title: String, subtitle: String): BiometricResult = withContext(Dispatchers.Main) {
        val host = activity.get()?.takeUnless { it.isFinishing || it.isDestroyed || it.supportFragmentManager.isStateSaved }
            ?: return@withContext BiometricResult.Cancelled
        if (!status().canAuthenticate) return@withContext BiometricResult.Failed(Errors.BIOMETRIC_NOT_SET)

        suspendCancellableCoroutine { cont ->
            val prompt = BiometricPrompt(
                host,
                ContextCompat.getMainExecutor(host),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (cont.isActive) cont.resume(BiometricResult.Success)
                    }

                    override fun onAuthenticationError(code: Int, message: CharSequence) {
                        if (!cont.isActive) return
                        cont.resume(
                            when (code) {
                                BiometricPrompt.ERROR_LOCKOUT, BiometricPrompt.ERROR_LOCKOUT_PERMANENT ->
                                    BiometricResult.Failed(Errors.BIOMETRIC_LOCKOUT)
                                BiometricPrompt.ERROR_NO_BIOMETRICS, BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL,
                                BiometricPrompt.ERROR_HW_NOT_PRESENT -> BiometricResult.Failed(Errors.BIOMETRIC_NOT_SET)
                                else -> BiometricResult.Cancelled
                            },
                        )
                    }
                },
            )
            prompt.authenticate(
                BiometricPrompt.PromptInfo.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setConfirmationRequired(true)
                    .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
                    .build(),
            )
            cont.invokeOnCancellation { ContextCompat.getMainExecutor(context).execute { prompt.cancelAuthentication() } }
        }
    }
}

/** Uses the fake only while [useFake] says so; AppContainer ties that to BuildConfig.DEBUG and the Settings switch. */
class SwitchableBiometrics(
    private val real: BiometricAuthenticator,
    private val useFake: () -> Boolean,
) : BiometricAuthenticator {
    override suspend fun authenticate(title: String, subtitle: String): BiometricResult =
        if (useFake()) { delay(500); BiometricResult.Success } else real.authenticate(title, subtitle)

    override fun status(): BiometricStatus = if (useFake()) BiometricStatus(true, true, true) else real.status()
}
