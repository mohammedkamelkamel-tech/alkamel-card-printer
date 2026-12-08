package com.alkamel.cardprinter.data.license

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import java.util.Locale

/**
 * مولّد معرّف الجهاز الفريد والثابت (Device ID) الخاص بتطبيق «الكامل-طباعة الكروت».
 *
 * يعتمد على `Settings.Secure.ANDROID_ID` مدمجاً مع معرّف الحزمة الثابت
 * `com.alkamel.cardprinter` عبر تجزئة SHA-256 لإنتاج معرّف قصير ومقروء بصيغة:
 * `ALK-XXXX-XXXX-XXXX`
 */
object DeviceIdGenerator {

    const val APP_PACKAGE_ID: String = "com.alkamel.cardprinter"
    private const val DEVICE_ID_PREFIX: String = "ALK"
    private const val DEVICE_ID_DOMAIN: String = "alkamel-device-id-v1"
    private const val DEVICE_ID_CODE_CHARS: Int = 12

    private val DEVICE_ID_REGEX = Regex(
        "^ALK-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}$"
    )

    /**
     * يولّد معرّف الجهاز الفريد والثابت على جهاز أندرويد بصيغة `ALK-XXXX-XXXX-XXXX`.
     */
    @SuppressLint("HardwareIds")
    fun getDeviceId(context: Context): String {
        val rawAndroidId = runCatching {
            Settings.Secure.getString(
                context.applicationContext.contentResolver,
                Settings.Secure.ANDROID_ID
            )
        }.getOrNull().orEmpty().trim()

        val stableSource = if (rawAndroidId.isNotEmpty()) {
            rawAndroidId
        } else {
            buildFallbackHardwareFingerprint()
        }

        return generateDeviceIdFromRaw(
            androidId = stableSource,
            packageName = APP_PACKAGE_ID
        )
    }

    /**
     * دالة نقية ومستقلة تولّد معرّف الجهاز بصيغة `ALK-XXXX-XXXX-XXXX`
     * انطلاقاً من `ANDROID_ID` ومعرّف الحزمة `com.alkamel.cardprinter`.
     */
    fun generateDeviceIdFromRaw(
        androidId: String,
        packageName: String = APP_PACKAGE_ID
    ): String {
        val cleanAndroidId = androidId.trim().lowercase(Locale.US)
        val cleanPackageName = packageName.trim().lowercase(Locale.US)
        require(cleanAndroidId.isNotEmpty()) { "ANDROID_ID must not be blank" }
        require(cleanPackageName.isNotEmpty()) { "Package name must not be blank" }

        val seed = "$cleanPackageName|$DEVICE_ID_DOMAIN|$cleanAndroidId"
        val digest = LicenseCryptoConfig.sha256(seed.toByteArray(Charsets.UTF_8))
        val encoded = LicenseCryptoConfig.encodeBase32(digest, DEVICE_ID_CODE_CHARS)

        return formatDeviceIdCode(encoded)
    }

    /**
     * يطبع معرّف الجهاز بصيغة موحدة (`ALK-XXXX-XXXX-XXXX`) بعد تنظيف المسافات والأحرف الصغيرة.
     */
    fun normalizeDeviceId(deviceId: String): String {
        val cleaned = deviceId
            .trim()
            .uppercase(Locale.US)
            .replace("\u2013", "-")
            .replace("\u2014", "-")
            .replace(" ", "")
            .replace("-", "")

        if (cleaned.startsWith(DEVICE_ID_PREFIX) && cleaned.length == DEVICE_ID_PREFIX.length + DEVICE_ID_CODE_CHARS) {
            val body = cleaned.substring(DEVICE_ID_PREFIX.length)
            return formatDeviceIdCode(body)
        }
        return deviceId.trim().uppercase(Locale.US)
    }

    /**
     * يتحقق من تطابق المعرّف مع الصيغة القياسية `ALK-XXXX-XXXX-XXXX`.
     */
    fun isValidDeviceIdFormat(deviceId: String): Boolean {
        return DEVICE_ID_REGEX.matches(normalizeDeviceId(deviceId))
    }

    private fun formatDeviceIdCode(twelveChars: String): String {
        val part1 = twelveChars.substring(0, 4)
        val part2 = twelveChars.substring(4, 8)
        val part3 = twelveChars.substring(8, 12)
        return "$DEVICE_ID_PREFIX-$part1-$part2-$part3"
    }

    private fun buildFallbackHardwareFingerprint(): String {
        return listOf(
            Build.BOARD,
            Build.BRAND,
            Build.DEVICE,
            Build.HARDWARE,
            Build.MANUFACTURER,
            Build.MODEL
        ).joinToString(separator = "|") { value ->
            value.orEmpty().trim().lowercase(Locale.US)
        }.ifBlank { "fallback-android-device" }
    }
}
