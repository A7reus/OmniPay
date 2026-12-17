package com.jumergeconflict.omnipay.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.byteArrayPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts with a key that never leaves the phone's secure hardware. */
interface Sealer {
    fun seal(plain: ByteArray): ByteArray
    fun open(sealed: ByteArray): ByteArray
}

object KeystoreSealer : Sealer {
    private const val ALIAS = "omnipay_face"
    private const val IV = 12

    private fun key(): SecretKey = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(ALIAS, null) as? SecretKey
        ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
            )
        }.generateKey()

    private fun cipher() = Cipher.getInstance("AES/GCM/NoPadding")
    override fun seal(plain: ByteArray) = cipher().run { init(Cipher.ENCRYPT_MODE, key()); iv + doFinal(plain) }
    override fun open(sealed: ByteArray): ByteArray = cipher().run { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, IV)); doFinal(sealed, IV, sealed.size - IV) }
}

/** The owner's face as 192 encrypted numbers. No picture is kept, and it never leaves the phone. */
class FaceVault(private val store: DataStore<Preferences>, private val sealer: Sealer) {
    /** Face login can be offered: a face is saved and it hasn't been refused too often. */
    val ready: Flow<Boolean> = store.data.map { it[FACE] != null && (it[FAILS] ?: 0) < MAX_FAILS }
    val enrolled: Flow<Boolean> = store.data.map { it[FACE] != null }

    suspend fun save(face: FloatArray) {
        val bytes = ByteBuffer.allocate(face.size * 4).apply { face.forEach { putFloat(it) } }.array()
        store.edit { it[FACE] = sealer.seal(bytes); it[FAILS] = 0 }
    }

    suspend fun load(): FloatArray? = store.data.first()[FACE]?.let {
        try { ByteBuffer.wrap(sealer.open(it)).run { FloatArray(remaining() / 4) { getFloat() } } } catch (_: GeneralSecurityException) { null }
    }

    suspend fun clear() { store.edit { it -= FACE; it -= FAILS } }

    /** Counted across restarts, so closing the app doesn't buy more tries. */
    suspend fun refused() { store.edit { it[FAILS] = (it[FAILS] ?: 0) + 1 } }

    /** The owner proved themselves with the phone's own lock. */
    suspend fun forgive() { store.edit { it -= FAILS } }

    private companion object {
        const val MAX_FAILS = 5
        val FACE = byteArrayPreferencesKey("face")
        val FAILS = intPreferencesKey("face_fails")
    }
}
