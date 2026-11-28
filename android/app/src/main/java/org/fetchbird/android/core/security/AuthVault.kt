package org.fetchbird.android.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Arrays
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface KeyProvider {
    fun getOrCreateKey(): SecretKey
}

class AndroidKeyStoreProvider(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : KeyProvider {

    companion object {
        const val DEFAULT_KEY_ALIAS = "fetchbird_auth_vault_key"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }

    override fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(keyAlias)) {
            val entry = keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry
            if (entry != null) return entry.secretKey
        }

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()

        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }
}

class TestKeyProvider(
    private val secretKey: SecretKey = generateInMemoryKey()
) : KeyProvider {
    companion object {
        fun generateInMemoryKey(): SecretKey {
            val keyGen = KeyGenerator.getInstance("AES")
            keyGen.init(256)
            return keyGen.generateKey()
        }
    }

    override fun getOrCreateKey(): SecretKey = secretKey
}

data class EncryptedPayload(
    val iv: ByteArray,
    val ciphertext: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EncryptedPayload) return false
        return iv.contentEquals(other.iv) && ciphertext.contentEquals(other.ciphertext)
    }

    override fun hashCode(): Int = 31 * iv.contentHashCode() + ciphertext.contentHashCode()

    fun encodeToString(): String {
        val encoder = Base64.getEncoder()
        return "${encoder.encodeToString(iv)}:${encoder.encodeToString(ciphertext)}"
    }

    companion object {
        fun parse(encoded: String): EncryptedPayload {
            val parts = encoded.split(":")
            require(parts.size == 2) { "Malformed encrypted payload format" }
            val decoder = Base64.getDecoder()
            val iv = decoder.decode(parts[0])
            val ciphertext = decoder.decode(parts[1])
            require(iv.size == 12) { "Invalid GCM IV length: ${iv.size}" }
            require(ciphertext.size >= 16) { "Invalid GCM ciphertext length" }
            return EncryptedPayload(iv, ciphertext)
        }
    }
}

class AuthVault(
    private val keyProvider: KeyProvider = AndroidKeyStoreProvider()
) {
    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val GCM_IV_LENGTH_BYTES = 12
    }

    private val secureRandom = SecureRandom()

    fun encrypt(plaintext: ByteArray): EncryptedPayload {
        val key = keyProvider.getOrCreateKey()
        val iv = ByteArray(GCM_IV_LENGTH_BYTES)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedPayload(iv, ciphertext)
    }

    fun encryptString(plaintext: String): String {
        val bytes = plaintext.toByteArray(StandardCharsets.UTF_8)
        return try {
            encrypt(bytes).encodeToString()
        } finally {
            Arrays.fill(bytes, 0.toByte())
        }
    }

    fun decrypt(payload: EncryptedPayload): ByteArray {
        val key = keyProvider.getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, payload.iv))
        return try {
            cipher.doFinal(payload.ciphertext)
        } catch (e: GeneralSecurityException) {
            throw SecurityException("Authentication tag mismatch or key unavailable", e)
        }
    }

    fun decryptString(encoded: String): String {
        val payload = EncryptedPayload.parse(encoded)
        val decrypted = decrypt(payload)
        return try {
            String(decrypted, StandardCharsets.UTF_8)
        } finally {
            Arrays.fill(decrypted, 0.toByte())
        }
    }
}
