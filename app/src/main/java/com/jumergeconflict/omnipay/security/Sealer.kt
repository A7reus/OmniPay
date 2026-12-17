package com.jumergeconflict.omnipay.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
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
    private const val ALIAS = "omnipay_face" // the name is from when it protected the face; changing it would lose saved tokens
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
