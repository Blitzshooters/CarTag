package com.tanilink.cartag.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Generates and protects a 256-bit SQLCipher database passphrase using Android Keystore
 * (AES-256-GCM) so the key never appears in plaintext on disk or in source code.
 */
class KeyStorePassphraseProvider(private val context: Context) {

    private val prefsName = "cartag_keystore_prefs"
    private val keyWrapped = "wrapped_db_passphrase"
    private val keyIv = "wrapped_db_iv"
    private val keyAlias = "CarTagSqlCipherMasterKey"

    fun getOrCreatePassphrase(): ByteArray {
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val existingCipher = prefs.getString(keyWrapped, null)
        val existingIv = prefs.getString(keyIv, null)

        val secretKey = getOrCreateAesKey()

        if (existingCipher != null && existingIv != null) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val spec = GCMParameterSpec(128, Base64.decode(existingIv, Base64.NO_WRAP))
            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
            return cipher.doFinal(Base64.decode(existingCipher, Base64.NO_WRAP))
        }

        val rawPassphrase = ByteArray(32)
        SecureRandom().nextBytes(rawPassphrase)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val encrypted = cipher.doFinal(rawPassphrase)

        prefs.edit()
            .putString(keyWrapped, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(keyIv, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .apply()

        return rawPassphrase
    }

    private fun getOrCreateAesKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }
}

