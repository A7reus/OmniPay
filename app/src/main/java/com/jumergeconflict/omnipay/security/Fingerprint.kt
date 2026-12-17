package com.jumergeconflict.omnipay.security

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.ProviderException
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import kotlin.coroutines.resume

/** [NOT_SET]: there is a sensor, but no finger has been added in the phone's settings. */
enum class SensorState { NONE, NOT_SET, READY }

sealed interface Signed {
    /** Base64. */
    data class Ok(val signature: String) : Signed
    data object Cancelled : Signed
    /** Too many wrong fingers, or the sensor isn't working. */
    data object Blocked : Signed
    /** The key is gone, for example because a finger was added to the phone. It has to be set up again. */
    data object KeyLost : Signed
}

/**
 * Android never gives an app the fingerprint itself, so it can't be sent anywhere. Instead the phone's secure chip makes a key that only
 * the owner's finger unlocks. The server keeps the public half and checks what the key signs.
 */
interface FingerprintSensor {
    fun state(): SensorState
    /** Replaces any earlier key. Returns the public half in base64, or null when the phone refuses. */
    suspend fun newKey(): String?
    fun hasKey(): Boolean
    /** Shows Android's fingerprint prompt, then signs [text]. */
    suspend fun sign(text: String, title: String, subtitle: String, cancel: String): Signed
}

class KeystoreFingerprint(private val context: Context) : FingerprintSensor {
    private var activity = WeakReference<FragmentActivity>(null)
    private val keys get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun attach(activity: FragmentActivity) { this.activity = WeakReference(activity) }

    override fun state(): SensorState = when {
        !context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) -> SensorState.NONE
        else -> when (BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG)) {
            BiometricManager.BIOMETRIC_SUCCESS -> SensorState.READY
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> SensorState.NOT_SET
            else -> SensorState.NONE
        }
    }

    override fun hasKey() = runCatching { keys.containsAlias(ALIAS) }.getOrDefault(false)

    override suspend fun newKey(): String? = withContext(Dispatchers.IO) { makeKey() }

    private fun makeKey(): String? = try {
        val pair = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
            initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_SHA256)
                    .setUserAuthenticationRequired(true).setInvalidatedByBiometricEnrollment(true)
                    .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG) }
                    .build(),
            )
        }.generateKeyPair()
        Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP)
    } catch (_: GeneralSecurityException) { null } catch (_: ProviderException) { null } catch (_: IllegalStateException) { null }

    override suspend fun sign(text: String, title: String, subtitle: String, cancel: String): Signed = withContext(Dispatchers.Main) {
        val host = activity.get()?.takeUnless { it.isFinishing || it.isDestroyed || it.supportFragmentManager.isStateSaved } ?: return@withContext Signed.Cancelled
        val signer = try {
            Signature.getInstance("SHA256withECDSA").apply { initSign(keys.getKey(ALIAS, null) as? PrivateKey ?: return@withContext Signed.KeyLost) }
        } catch (_: GeneralSecurityException) { // includes KeyPermanentlyInvalidatedException
            return@withContext Signed.KeyLost
        }
        suspendCancellableCoroutine { cont ->
            fun done(r: Signed) { if (cont.isActive) cont.resume(r) }
            val prompt = BiometricPrompt(host, ContextCompat.getMainExecutor(host), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done(
                    try {
                        val unlocked = checkNotNull(result.cryptoObject?.signature)
                        unlocked.update(text.toByteArray())
                        Signed.Ok(Base64.encodeToString(unlocked.sign(), Base64.NO_WRAP))
                    } catch (_: GeneralSecurityException) { Signed.KeyLost } catch (_: IllegalStateException) { Signed.KeyLost },
                )

                override fun onAuthenticationError(code: Int, message: CharSequence) = done(
                    when (code) {
                        BiometricPrompt.ERROR_LOCKOUT, BiometricPrompt.ERROR_LOCKOUT_PERMANENT, BiometricPrompt.ERROR_HW_UNAVAILABLE -> Signed.Blocked
                        BiometricPrompt.ERROR_NO_BIOMETRICS -> Signed.KeyLost
                        else -> Signed.Cancelled
                    },
                )
            })
            prompt.authenticate(
                BiometricPrompt.PromptInfo.Builder().setTitle(title).setSubtitle(subtitle).setNegativeButtonText(cancel)
                    .setAllowedAuthenticators(BIOMETRIC_STRONG).setConfirmationRequired(false).build(),
                BiometricPrompt.CryptoObject(signer),
            )
            cont.invokeOnCancellation { ContextCompat.getMainExecutor(context).execute { prompt.cancelAuthentication() } }
        }
    }

    companion object {
        private const val ALIAS = "omnipay_fingerprint"

        /** The phone's own screen for adding a finger. */
        fun settings(): Intent = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> Intent(Settings.ACTION_BIOMETRIC_ENROLL).putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, BIOMETRIC_STRONG)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> @Suppress("DEPRECATION") Intent(Settings.ACTION_FINGERPRINT_ENROLL)
            else -> Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
    }
}
