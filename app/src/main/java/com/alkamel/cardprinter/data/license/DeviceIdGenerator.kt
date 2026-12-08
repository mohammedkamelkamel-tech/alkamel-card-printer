package com.alkamel.cardprinter.data.license

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import java.util.Locale

/**
 * مخزن دائم لحفظ معرّف الجهاز الفريد (`Device ID`) محلياً بحيث يبقى ثابتاً
 * ولا يتغير عند تحديث التطبيق إلى نسخ جديدة.
 */
internal interface DeviceIdStore {
    fun readSavedDeviceId(): String?
    fun saveDeviceId(deviceId: String): Boolean
}

/**
 * تنفيذ دائم عبر `SharedPreferences` في ملف مستقل لا يُمسح أثناء تحديث التطبيق
 * ولا يتأثر بمسح حالة الترخيص أو إعادة التفعيل.
 */
internal class SharedPreferencesDeviceIdStore(
    context: Context
) : DeviceIdStore {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_FILE_NAME,
        Context.MODE_PRIVATE
    )

    override fun readSavedDeviceId(): String? {
        return prefs.getString(KEY_PERSISTED_DEVICE_ID, null)
    }

    override fun saveDeviceId(deviceId: String): Boolean {
        return prefs.edit()
            .putString(KEY_PERSISTED_DEVICE_ID, deviceId)
            .commit()
    }

    companion object {
        const val PREFS_FILE_NAME: String = "alkamel_device_identity_v1"
        const val KEY_PERSISTED_DEVICE_ID: String = "persisted_device_id"
    }
}

/**
 * مولّد معرّف الجهاز الفريد والثابت (Device ID) الخاص بتطبيق «الكامل-طباعة الكروت».
 *
 * يعتمد على `Settings.Secure.ANDROID_ID` مدمجاً مع اسم الحزمة (`packageName` / `com.alkamel.cardprinter`)
 * عبر تجزئة SHA-256 لإنتاج معرّف قصير ومقروء بصيغة `ALK-XXXX-XXXX-XXXX`،
 * ويُحفظ محلياً في مخزن دائم (`SharedPreferences`) حتى يُعاد استخدامه كما هو عند تحديث التطبيق
 * دون إعادة توليده أو تغيير صيغته.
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
     * يقرأ معرّف الجهاز المحفوظ مسبقاً على الجهاز كما هو دون تغيير،
     * أو يولّده مرة واحدة من `ANDROID_ID` مع اسم الحزمة ويحفظه محلياً بشكل دائم
     * بصيغة `ALK-XXXX-XXXX-XXXX`.
     */
    @SuppressLint("HardwareIds")
    fun getDeviceId(context: Context): String {
        val appContext = context.applicationContext
        val store = SharedPreferencesDeviceIdStore(appContext)
        val resolvedPackageName = appContext.packageName
            .orEmpty()
            .trim()
            .ifEmpty { APP_PACKAGE_ID }

        return resolveOrPersistDeviceId(
            store = store,
            rawAndroidIdProvider = {
                Settings.Secure.getString(
                    appContext.contentResolver,
                    Settings.Secure.ANDROID_ID
                ).orEmpty()
            },
            packageName = resolvedPackageName
        )
    }

    /**
     * يحسم معرّف الجهاز بشكل حتمي وآمن ضد التغيّر أثناء التحديثات:
     * 1. إذا وُجد معرّف صالح محفوظ مسبقاً في المخزن الدائم يُعاد كما هو فوراً دون إعادة توليد.
     * 2. وإلا يُولّد من مصدر النظام المعتمد (`ANDROID_ID`) مع اسم الحزمة ويُحفظ دائماً.
     */
    @Synchronized
    internal fun resolveOrPersistDeviceId(
        store: DeviceIdStore,
        rawAndroidIdProvider: () -> String,
        packageName: String = APP_PACKAGE_ID
    ): String {
        val saved = runCatching { store.readSavedDeviceId() }.getOrNull()?.trim()
        if (!saved.isNullOrEmpty()) {
            if (DEVICE_ID_REGEX.matches(saved)) {
                return saved
            }
            if (isValidDeviceIdFormat(saved)) {
                val normalized = normalizeDeviceId(saved)
                runCatching { store.saveDeviceId(normalized) }
                return normalized
            }
        }

        val rawAndroidId = runCatching { rawAndroidIdProvider() }.getOrNull().orEmpty().trim()
        val stableSource = if (rawAndroidId.isNotEmpty()) {
            rawAndroidId
        } else {
            buildFallbackHardwareFingerprint()
        }

        val effectivePackage = packageName.trim().ifEmpty { APP_PACKAGE_ID }
        val generated = generateDeviceIdFromRaw(
            androidId = stableSource,
            packageName = effectivePackage
        )

        runCatching { store.saveDeviceId(generated) }
        return generated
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
