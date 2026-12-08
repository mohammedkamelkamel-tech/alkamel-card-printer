package com.alkamel.cardprinter.data.license

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * نتيجة قراءة سجل التفعيل من التخزين المحلي المشفّر.
 */
sealed class LicenseStorageReadResult {
    data object Empty : LicenseStorageReadResult()
    data class Loaded(val record: VerifiedLicenseRecord) : LicenseStorageReadResult()
    data object TamperedOrCorrupted : LicenseStorageReadResult()
}

/**
 * واجهة التخزين المحلي المشفّر لسجل التفعيل (تسهّل الاختبار والفصل النظيف).
 */
interface LicenseStore {
    fun saveLicense(record: VerifiedLicenseRecord): Boolean
    fun readLicense(expectedDeviceId: String): LicenseStorageReadResult
    fun updateLastVerifiedTimestamp(expectedDeviceId: String, lastVerifiedAtMillis: Long): Boolean
    fun clearLicense()
}

/**
 * نواة التشفير والتسلسل النقية (AES-256-GCM + AAD مرتبط بمعرّف الجهاز + ختم HMAC-SHA256)
 * المتوافقة بالكامل مع Android API 24+ واختبارات JVM.
 */
internal object LicenseVaultCrypto {

    private const val AES_GCM_TRANSFORMATION: String = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH_BITS: Int = 128
    private const val GCM_IV_LENGTH_BYTES: Int = 12
    private const val RECORD_SCHEMA_VERSION: String = "1"
    private const val FALLBACK_KEY_DOMAIN: String = "alkamel-license-vault-aes-v1"
    private const val SEAL_KEY_DOMAIN: String = "alkamel-license-vault-seal-v1"

    private val secureRandom = SecureRandom()

    fun buildAad(deviceId: String): ByteArray {
        val normalized = DeviceIdGenerator.normalizeDeviceId(deviceId)
        return "${DeviceIdGenerator.APP_PACKAGE_ID}|$normalized|license-vault-v1"
            .toByteArray(Charsets.UTF_8)
    }

    fun deriveDeviceFallbackAesKey(deviceId: String): SecretKey {
        val normalized = DeviceIdGenerator.normalizeDeviceId(deviceId)
        val material = "$FALLBACK_KEY_DOMAIN|${DeviceIdGenerator.APP_PACKAGE_ID}|$normalized|${LicenseCryptoConfig.defaultVendorSecret()}"
        val keyBytes = LicenseCryptoConfig.sha256(material.toByteArray(Charsets.UTF_8))
        return SecretKeySpec(keyBytes, "AES")
    }

    fun computeIntegritySeal(deviceId: String, encryptedEnvelope: String): String {
        val normalized = DeviceIdGenerator.normalizeDeviceId(deviceId)
        val macKey = LicenseCryptoConfig.sha256(
            "$SEAL_KEY_DOMAIN|${DeviceIdGenerator.APP_PACKAGE_ID}|$normalized|${LicenseCryptoConfig.defaultVendorSecret()}"
                .toByteArray(Charsets.UTF_8)
        )
        val tag = LicenseCryptoConfig.hmacSha256(
            secretBytes = macKey,
            payloadBytes = "$normalized|$encryptedEnvelope".toByteArray(Charsets.UTF_8)
        )
        return LicenseCryptoConfig.toHex(tag)
    }

    fun verifyIntegritySeal(deviceId: String, encryptedEnvelope: String, storedSeal: String): Boolean {
        if (storedSeal.isBlank()) return false
        val expected = computeIntegritySeal(deviceId, encryptedEnvelope)
        return LicenseCryptoConfig.constantTimeEquals(expected, storedSeal)
    }

    /**
     * يشفر السجل باستخدام مفتاح AES-256-GCM.
     * عند استخدام Android Keystore يكون [useKeystoreGeneratedIv] = true حتى يولّد الـ Keystore متجه IV تلقائياً.
     */
    fun encryptWithKey(
        plaintext: String,
        secretKey: SecretKey,
        deviceId: String,
        useKeystoreGeneratedIv: Boolean
    ): Pair<String, String> {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        val iv: ByteArray
        if (useKeystoreGeneratedIv) {
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            iv = cipher.iv?.takeIf { it.isNotEmpty() }
                ?: throw IllegalStateException("Keystore cipher did not generate a valid IV")
        } else {
            iv = ByteArray(GCM_IV_LENGTH_BYTES)
            secureRandom.nextBytes(iv)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        }
        cipher.updateAAD(buildAad(deviceId))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return LicenseCryptoConfig.toHex(iv) to LicenseCryptoConfig.toHex(ciphertext)
    }

    fun decryptWithKey(
        ivHex: String,
        ciphertextHex: String,
        secretKey: SecretKey,
        deviceId: String
    ): String? {
        val iv = LicenseCryptoConfig.fromHex(ivHex) ?: return null
        val ciphertext = LicenseCryptoConfig.fromHex(ciphertextHex) ?: return null
        if (iv.isEmpty() || ciphertext.size < 16) return null

        return runCatching {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            cipher.updateAAD(buildAad(deviceId))
            val plainBytes = cipher.doFinal(ciphertext)
            String(plainBytes, Charsets.UTF_8)
        }.getOrNull()
    }

    fun serializeRecord(record: VerifiedLicenseRecord): String {
        val safeDeviceId = sanitizeField(DeviceIdGenerator.normalizeDeviceId(record.deviceId))
        val safeCode = sanitizeField(record.activationCode)
        val safeExpiry = sanitizeField(record.expiryDateIso.orEmpty())
        return buildString {
            append("v=").append(RECORD_SCHEMA_VERSION).append('\n')
            append("deviceId=").append(safeDeviceId).append('\n')
            append("licenseType=").append(record.licenseType.name).append('\n')
            append("expiryDateIso=").append(safeExpiry).append('\n')
            append("activationCode=").append(safeCode).append('\n')
            append("activatedAtMillis=").append(record.activatedAtMillis).append('\n')
            append("lastVerifiedAtMillis=").append(record.lastVerifiedAtMillis)
        }
    }

    fun deserializeRecord(serialized: String): VerifiedLicenseRecord? {
        val map = LinkedHashMap<String, String>()
        for (line in serialized.lineSequence()) {
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).trim()
            val value = line.substring(eq + 1).trim()
            map[key] = value
        }

        if (map["v"] != RECORD_SCHEMA_VERSION) return null
        val deviceId = map["deviceId"]?.takeIf { it.isNotBlank() } ?: return null
        val licenseType = runCatching {
            LicenseType.valueOf(map["licenseType"].orEmpty())
        }.getOrNull() ?: return null
        val expiryRaw = map["expiryDateIso"].orEmpty()
        val expiryDateIso = expiryRaw.takeIf { it.isNotBlank() }
        val activationCode = map["activationCode"]?.takeIf { it.isNotBlank() } ?: return null
        val activatedAtMillis = map["activatedAtMillis"]?.toLongOrNull() ?: return null
        val lastVerifiedAtMillis = map["lastVerifiedAtMillis"]?.toLongOrNull() ?: return null

        if (licenseType == LicenseType.EXPIRING && (expiryDateIso == null || !LicenseDateUtils.isValidIsoDate(expiryDateIso))) {
            return null
        }
        if (licenseType == LicenseType.LIFETIME && expiryDateIso != null) {
            return null
        }

        return VerifiedLicenseRecord(
            deviceId = deviceId,
            licenseType = licenseType,
            expiryDateIso = expiryDateIso,
            activationCode = activationCode,
            activatedAtMillis = activatedAtMillis,
            lastVerifiedAtMillis = lastVerifiedAtMillis
        )
    }

    private fun sanitizeField(value: String): String {
        return value.replace("\r", "").replace("\n", "").trim()
    }
}

/**
 * مخزن محلي مشفّر لحالة التفعيل يعمل بدون إنترنت بالكامل (Offline).
 *
 * يستخدم AES-256-GCM مع Android Keystore (API 24+) وربط AAD بمعرّف الجهاز + ختم سلامة HMAC-SHA256،
 * مع بديل تلقائي آمن مرتبط بمعرّف الجهاز في حال تعذّر الوصول إلى Android Keystore على بعض الأجهزة.
 */
class EncryptedLicenseStorage(
    context: Context
) : LicenseStore {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_FILE_NAME,
        Context.MODE_PRIVATE
    )

    @Synchronized
    override fun saveLicense(record: VerifiedLicenseRecord): Boolean {
        val normalizedDeviceId = DeviceIdGenerator.normalizeDeviceId(record.deviceId)
        val cleanRecord = record.copy(deviceId = normalizedDeviceId)
        val serialized = LicenseVaultCrypto.serializeRecord(cleanRecord)

        val envelope = encryptEnvelope(serialized, normalizedDeviceId) ?: return false
        val seal = LicenseVaultCrypto.computeIntegritySeal(normalizedDeviceId, envelope)

        return prefs.edit()
            .putString(KEY_ENCRYPTED_ENVELOPE, envelope)
            .putString(KEY_INTEGRITY_SEAL, seal)
            .putString(SharedPreferencesDeviceIdStore.KEY_VAULT_MIRROR_DEVICE_ID, normalizedDeviceId)
            .commit()
    }

    @Synchronized
    override fun readLicense(expectedDeviceId: String): LicenseStorageReadResult {
        val envelope = prefs.getString(KEY_ENCRYPTED_ENVELOPE, null)
        val storedSeal = prefs.getString(KEY_INTEGRITY_SEAL, null)

        if (envelope.isNullOrBlank() && storedSeal.isNullOrBlank()) {
            return LicenseStorageReadResult.Empty
        }
        if (envelope.isNullOrBlank() || storedSeal.isNullOrBlank()) {
            return LicenseStorageReadResult.TamperedOrCorrupted
        }

        val normalizedDeviceId = DeviceIdGenerator.normalizeDeviceId(expectedDeviceId)
        if (!LicenseVaultCrypto.verifyIntegritySeal(normalizedDeviceId, envelope, storedSeal)) {
            return LicenseStorageReadResult.TamperedOrCorrupted
        }

        val plaintext = decryptEnvelope(envelope, normalizedDeviceId)
            ?: return LicenseStorageReadResult.TamperedOrCorrupted

        val record = LicenseVaultCrypto.deserializeRecord(plaintext)
            ?: return LicenseStorageReadResult.TamperedOrCorrupted

        if (!LicenseCryptoConfig.constantTimeEquals(
                DeviceIdGenerator.normalizeDeviceId(record.deviceId),
                normalizedDeviceId
            )
        ) {
            return LicenseStorageReadResult.TamperedOrCorrupted
        }

        return LicenseStorageReadResult.Loaded(record)
    }

    @Synchronized
    override fun updateLastVerifiedTimestamp(
        expectedDeviceId: String,
        lastVerifiedAtMillis: Long
    ): Boolean {
        val current = readLicense(expectedDeviceId)
        if (current !is LicenseStorageReadResult.Loaded) return false
        if (lastVerifiedAtMillis <= current.record.lastVerifiedAtMillis) return true
        return saveLicense(current.record.copy(lastVerifiedAtMillis = lastVerifiedAtMillis))
    }

    @Synchronized
    override fun clearLicense() {
        prefs.edit()
            .remove(KEY_ENCRYPTED_ENVELOPE)
            .remove(KEY_INTEGRITY_SEAL)
            .apply()
    }

    private fun encryptEnvelope(plaintext: String, deviceId: String): String? {
        val keystoreKey = getOrCreateKeystoreSecretKey()
        if (keystoreKey != null) {
            val keystoreEncrypted = runCatching {
                LicenseVaultCrypto.encryptWithKey(
                    plaintext = plaintext,
                    secretKey = keystoreKey,
                    deviceId = deviceId,
                    useKeystoreGeneratedIv = true
                )
            }.getOrNull()
            if (keystoreEncrypted != null) {
                return "$MODE_KEYSTORE:${keystoreEncrypted.first}:${keystoreEncrypted.second}"
            }
        }

        val fallbackKey = LicenseVaultCrypto.deriveDeviceFallbackAesKey(deviceId)
        val fallbackEncrypted = runCatching {
            LicenseVaultCrypto.encryptWithKey(
                plaintext = plaintext,
                secretKey = fallbackKey,
                deviceId = deviceId,
                useKeystoreGeneratedIv = false
            )
        }.getOrNull() ?: return null

        return "$MODE_DEVICE_BOUND:${fallbackEncrypted.first}:${fallbackEncrypted.second}"
    }

    private fun decryptEnvelope(envelope: String, deviceId: String): String? {
        val parts = envelope.split(":")
        if (parts.size != 3) return null
        val mode = parts[0]
        val ivHex = parts[1]
        val cipherHex = parts[2]

        return when (mode) {
            MODE_KEYSTORE -> {
                val key = getExistingKeystoreSecretKey() ?: return null
                LicenseVaultCrypto.decryptWithKey(ivHex, cipherHex, key, deviceId)
            }

            MODE_DEVICE_BOUND -> {
                val key = LicenseVaultCrypto.deriveDeviceFallbackAesKey(deviceId)
                LicenseVaultCrypto.decryptWithKey(ivHex, cipherHex, key, deviceId)
            }

            else -> null
        }
    }

    private fun getExistingKeystoreSecretKey(): SecretKey? {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE_PROVIDER)
            keyStore.load(null)
            keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        }.getOrNull()
    }

    private fun getOrCreateKeystoreSecretKey(): SecretKey? {
        getExistingKeystoreSecretKey()?.let { return it }
        return runCatching {
            val keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE_PROVIDER
            )
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            keyGenerator.init(spec)
            keyGenerator.generateKey()
        }.getOrNull()
    }

    companion object {
        private const val PREFS_FILE_NAME: String = "alkamel_license_vault_v1"
        private const val KEY_ENCRYPTED_ENVELOPE: String = "enc_license_envelope"
        private const val KEY_INTEGRITY_SEAL: String = "enc_license_seal"
        private const val ANDROID_KEYSTORE_PROVIDER: String = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS: String = "alkamel_cardprinter_license_aes_v1"
        private const val MODE_KEYSTORE: String = "KS1"
        private const val MODE_DEVICE_BOUND: String = "DV1"
    }
}
