package com.alkamel.cardprinter.data.network

import android.content.Context
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts and decrypts optional local network device login passwords offline using AES-256-GCM.
 * Uses Android Keystore hardware-backed key when available (`KS1:`) and falls back seamlessly
 * to a device-bound AES-256-GCM key (`DV1:`) so credentials remain protected on API 24+ and
 * deterministic pure-JVM unit tests work cleanly.
 */
object NetworkDeviceCredentialCipher {

    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "alkamel_netdev_cred_aes_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_LENGTH_BYTES = 12
    private const val PREFIX_KEYSTORE = "KS1:"
    private const val PREFIX_DEVICE = "DV1:"
    private const val FALLBACK_DOMAIN = "ALKAMEL_NETDEV_CRED_V1_2026"

    private val secureRandom = SecureRandom()

    fun encrypt(context: Context, plainPassword: String): String {
        if (plainPassword.isEmpty()) return ""
        val ksEncrypted = runCatching { encryptWithKeystore(plainPassword) }.getOrNull()
        if (!ksEncrypted.isNullOrBlank()) return ksEncrypted
        return encryptWithKey(plainPassword, deriveDeviceKey(context))
    }

    fun decrypt(context: Context, storedCiphertext: String): String {
        if (storedCiphertext.isBlank()) return ""
        return when {
            storedCiphertext.startsWith(PREFIX_KEYSTORE) -> {
                runCatching { decryptWithKeystore(storedCiphertext) }.getOrDefault("")
            }
            storedCiphertext.startsWith(PREFIX_DEVICE) -> {
                runCatching { decryptWithKey(storedCiphertext, deriveDeviceKey(context)) }.getOrDefault("")
            }
            else -> ""
        }
    }

    internal fun encryptWithKey(plainText: String, keyBytes: ByteArray): String {
        if (plainText.isEmpty()) return ""
        val iv = ByteArray(IV_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val keySpec = SecretKeySpec(keyBytes, "AES")
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return "$PREFIX_DEVICE${toHex(iv)}:${toHex(encrypted)}"
    }

    internal fun decryptWithKey(storedCiphertext: String, keyBytes: ByteArray): String {
        if (!storedCiphertext.startsWith(PREFIX_DEVICE)) return ""
        val payload = storedCiphertext.removePrefix(PREFIX_DEVICE)
        val parts = payload.split(':')
        if (parts.size != 2) return ""
        val iv = fromHex(parts[0]) ?: return ""
        val cipherBytes = fromHex(parts[1]) ?: return ""
        if (iv.size != IV_LENGTH_BYTES || cipherBytes.size < 16) return ""
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val keySpec = SecretKeySpec(keyBytes, "AES")
        cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }

    private fun encryptWithKeystore(plainText: String): String {
        val secretKey = getOrCreateKeystoreKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // Do NOT pass an explicit IV when setRandomizedEncryptionRequired(true) is enabled.
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return "$PREFIX_KEYSTORE${toHex(iv)}:${toHex(encrypted)}"
    }

    private fun decryptWithKeystore(storedCiphertext: String): String {
        val payload = storedCiphertext.removePrefix(PREFIX_KEYSTORE)
        val parts = payload.split(':')
        if (parts.size != 2) return ""
        val iv = fromHex(parts[0]) ?: return ""
        val cipherBytes = fromHex(parts[1]) ?: return ""
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val secretKey = keyStore.getKey(KEY_ALIAS, null) as? SecretKey ?: return ""
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }

    private fun getOrCreateKeystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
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

    private fun deriveDeviceKey(context: Context): ByteArray {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val pkg = runCatching { context.packageName }.getOrDefault("com.alkamel.cardprinter")
        val seed = "$FALLBACK_DOMAIN|$pkg|$androidId"
        return MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
    }

    private fun toHex(bytes: ByteArray): String {
        val hexChars = "0123456789abcdef"
        val out = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            out.append(hexChars[v ushr 4])
            out.append(hexChars[v and 0x0F])
        }
        return out.toString()
    }

    private fun fromHex(hex: String): ByteArray? {
        if (hex.isEmpty() || hex.length % 2 != 0) return null
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = hex[i * 2].digitToIntOrNull(16) ?: return null
            val lo = hex[i * 2 + 1].digitToIntOrNull(16) ?: return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }
}
