package com.example.core.crypto

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object ProjectCryptoManager {
    private const val PBKDF2_ALGO = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 210_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS_PREFIX = "dbdfl_proj_bio_"

    private val secureRandom = SecureRandom()

    fun generateSalt(): ByteArray {
        val salt = ByteArray(SALT_BYTES)
        secureRandom.nextBytes(salt)
        return salt
    }

    fun deriveKey(password: CharArray, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_BITS)
        val factory = SecretKeyFactory.getInstance(PBKDF2_ALGO)
        val encoded = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(encoded, "AES")
    }

    fun encryptBytes(plain: ByteArray, key: SecretKey): ByteArray {
        val iv = ByteArray(GCM_IV_BYTES)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val cipherText = cipher.doFinal(plain)
        return ByteBuffer.allocate(4 + iv.size + cipherText.size).apply {
            putInt(iv.size)
            put(iv)
            put(cipherText)
        }.array()
    }

    fun decryptBytes(payload: ByteArray, key: SecretKey): ByteArray {
        val buf = ByteBuffer.wrap(payload)
        val ivLen = buf.int
        require(ivLen in 12..16) { "Invalid IV length" }
        val iv = ByteArray(ivLen)
        buf.get(iv)
        val cipherText = ByteArray(buf.remaining())
        buf.get(cipherText)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(cipherText)
    }

    fun hashPin(pin: String): String {
        val salt = generateSalt()
        val key = deriveKey(pin.toCharArray(), salt)
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        val hashB64 = Base64.encodeToString(key.encoded, Base64.NO_WRAP)
        return "$saltB64:$hashB64"
    }

    fun verifyPin(pin: String, stored: String): Boolean {
        val parts = stored.split(":")
        if (parts.size != 2) return false
        val salt = runCatching { Base64.decode(parts[0], Base64.NO_WRAP) }.getOrNull() ?: return false
        val expected = runCatching { Base64.decode(parts[1], Base64.NO_WRAP) }.getOrNull() ?: return false
        val derived = deriveKey(pin.toCharArray(), salt).encoded
        return constantTimeEquals(derived, expected)
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].toInt() xor b[i].toInt())
        }
        return diff == 0
    }

    fun ensureBiometricWrappingKey(projectId: String): SecretKey {
        val alias = "$KEY_ALIAS_PREFIX$projectId"
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val builder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        } else {
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(-1)
        }
        keyGen.init(builder.build())
        return keyGen.generateKey()
    }

    fun createEncryptCipherForBiometric(projectId: String): Cipher {
        val key = ensureBiometricWrappingKey(projectId)
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key)
        }
    }

    fun createDecryptCipherForBiometric(projectId: String, ivBase64: String): Cipher {
        val alias = "$KEY_ALIAS_PREFIX$projectId"
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val key = ks.getKey(alias, null) as SecretKey
        val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
    }

    fun wrapProjectKeyWithBiometricCipher(projectKey: SecretKey, authenticatedCipher: Cipher): Pair<String, String> {
        val wrapped = authenticatedCipher.doFinal(projectKey.encoded)
        val wrappedB64 = Base64.encodeToString(wrapped, Base64.NO_WRAP)
        val ivB64 = Base64.encodeToString(authenticatedCipher.iv, Base64.NO_WRAP)
        return wrappedB64 to ivB64
    }

    fun unwrapProjectKeyWithBiometricCipher(wrappedB64: String, authenticatedCipher: Cipher): SecretKey {
        val wrapped = Base64.decode(wrappedB64, Base64.NO_WRAP)
        val raw = authenticatedCipher.doFinal(wrapped)
        return SecretKeySpec(raw, "AES")
    }

    fun deleteBiometricKey(projectId: String) {
        runCatching {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            ks.deleteEntry("$KEY_ALIAS_PREFIX$projectId")
        }
    }
}
