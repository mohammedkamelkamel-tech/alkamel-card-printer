package com.alkamel.cardprinter.data.license

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import java.io.File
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
 * تنفيذ دائم عبر `SharedPreferences` في ملف مستقل مخصص لهوية الترخيص،
 * يستخدم `.commit()` للكتابة المتزامنة الفورية ولا يُمسح أثناء تحديث التطبيق
 * ولا يتأثر بمسح حالة التفعيل أو إعادة التفعيل.
 */
internal class SharedPreferencesDeviceIdStore(
    context: Context,
    prefsFileName: String = PREFS_FILE_NAME,
    private val prefKey: String = KEY_PERSISTED_DEVICE_ID
) : DeviceIdStore {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        prefsFileName,
        Context.MODE_PRIVATE
    )

    override fun readSavedDeviceId(): String? {
        return prefs.getString(prefKey, null)
    }

    override fun saveDeviceId(deviceId: String): Boolean {
        return prefs.edit()
            .putString(prefKey, deviceId)
            .commit()
    }

    companion object {
        const val PREFS_FILE_NAME: String = "alkamel_device_identity_v1"
        const val KEY_PERSISTED_DEVICE_ID: String = "persisted_device_id"
        const val LICENSE_VAULT_PREFS_NAME: String = "alkamel_license_vault_v1"
        const val KEY_VAULT_MIRROR_DEVICE_ID: String = "persisted_license_device_id"
    }
}

/**
 * نسخة احتياطية دائمة في ملف داخلي ضمن `noBackupFilesDir` لحماية معرّف الجهاز
 * في حال تعذر قراءة `SharedPreferences` أثناء الترقية أو إعادة التشغيل.
 */
internal class FileBackupDeviceIdStore(
    private val file: File
) : DeviceIdStore {

    override fun readSavedDeviceId(): String? {
        return runCatching {
            if (!file.exists()) return null
            file.readText(Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    override fun saveDeviceId(deviceId: String): Boolean {
        return runCatching {
            file.parentFile?.mkdirs()
            val tempFile = File(file.parentFile, "${file.name}.tmp")
            tempFile.writeText(deviceId, Charsets.UTF_8)
            if (!tempFile.renameTo(file)) {
                file.writeText(deviceId, Charsets.UTF_8)
                tempFile.delete()
            }
            true
        }.getOrDefault(false)
    }
}

/**
 * مخزن مركّب متعدد الطبقات يقرأ بأولوية صارمة من أول مخزن يحتوي على معرّف صالح،
 * ويعيد مزامنة بقية الطبقات تلقائياً لضمان عدم ضياع المعرّف أو إعادة توليده أبداً.
 */
internal class CompositeDeviceIdStore(
    private val stores: List<DeviceIdStore>
) : DeviceIdStore {

    override fun readSavedDeviceId(): String? {
        var foundValid: String? = null
        for (store in stores) {
            val candidate = runCatching { store.readSavedDeviceId() }.getOrNull()?.trim()
            if (!candidate.isNullOrEmpty() && DeviceIdGenerator.isValidDeviceIdFormat(candidate)) {
                foundValid = DeviceIdGenerator.normalizeDeviceId(candidate)
                break
            }
        }
        if (foundValid != null) {
            // مزامنة تلقائية لأي طبقة ناقصة دون تغيير القيمة المحفوظة
            for (store in stores) {
                val existing = runCatching { store.readSavedDeviceId() }.getOrNull()?.trim()
                if (existing != foundValid) {
                    runCatching { store.saveDeviceId(foundValid) }
                }
            }
        }
        return foundValid
    }

    override fun saveDeviceId(deviceId: String): Boolean {
        var anySaved = false
        for (store in stores) {
            val saved = runCatching { store.saveDeviceId(deviceId) }.getOrDefault(false)
            if (saved) anySaved = true
        }
        return anySaved
    }
}

/**
 * مولّد معرّف الجهاز الفريد والثابت (Device ID) الخاص بتطبيق «الكامل-طباعة الكروت».
 *
 * سياسة الثبات الصارمة:
 * 1. أولوية القراءة دائماً من التخزين الدائم المخصص للتراخيص (`SharedPreferences` + النسخ الاحتياطية).
 *    إذا وُجد معرّف محفوظ مسبقاً يُعاد فوراً كما هو دون إعادة توليد أو قراءة `ANDROID_ID`.
 * 2. عند عدم وجود معرّف محفوظ فقط، يُولّد مرة واحدة بشكل حتمي (دون أي عشوائية) باستخدام
 *    `Settings.Secure.ANDROID_ID` مع اسم الحزمة الثابت `com.alkamel.cardprinter`
 *    بصيغة `ALK-XXXX-XXXX-XXXX` ويُحفظ فوراً في جميع طبقات التخزين الدائم.
 */
object DeviceIdGenerator {

    const val APP_PACKAGE_ID: String = "com.alkamel.cardprinter"
    private const val DEVICE_ID_PREFIX: String = "ALK"
    private const val DEVICE_ID_DOMAIN: String = "alkamel-device-id-v1"
    private const val DEVICE_ID_CODE_CHARS: Int = 12
    private const val BACKUP_FILE_NAME: String = "alkamel_license_device_id.dat"

    private val DEVICE_ID_REGEX = Regex(
        "^ALK-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}$"
    )

    @Volatile
    private var processCachedDeviceId: String? = null

    /**
     * نقطة الدخول الموحدة لطلب معرّف الجهاز في كامل التطبيق:
     * 1. يتحقق أولاً من الذاكرة والتخزين الدائم المخصص للتراخيص، وإذا وُجد معرّف محفوظ يُعيده فوراً كما هو.
     * 2. وإلا يولّده مرة واحدة من `ANDROID_ID` مع اسم الحزمة `com.alkamel.cardprinter` بصيغة `ALK-XXXX-XXXX-XXXX`
     *    ويحفظه فوراً بشكل متزامن في التخزين الدائم.
     */
    @SuppressLint("HardwareIds")
    @Synchronized
    fun getDeviceId(context: Context): String {
        val cached = processCachedDeviceId
        if (!cached.isNullOrEmpty() && DEVICE_ID_REGEX.matches(cached)) {
            return cached
        }

        val appContext = context.applicationContext
        val persistentStore = buildPersistentStore(appContext)
        val resolved = resolveOrPersistDeviceId(
            store = persistentStore,
            rawAndroidIdProvider = {
                Settings.Secure.getString(
                    appContext.contentResolver,
                    Settings.Secure.ANDROID_ID
                ).orEmpty()
            },
            packageName = APP_PACKAGE_ID
        )
        processCachedDeviceId = resolved
        return resolved
    }

    /**
     * يحفظ معرّف الجهاز الموثّق في جميع طبقات التخزين الدائم عند نجاح التفعيل لتأكيد بقائه محفوظاً.
     */
    @Synchronized
    internal fun ensureDeviceIdPersisted(context: Context, deviceId: String) {
        val normalized = normalizeDeviceId(deviceId)
        if (!DEVICE_ID_REGEX.matches(normalized)) return
        val store = buildPersistentStore(context.applicationContext)
        runCatching { store.saveDeviceId(normalized) }
        processCachedDeviceId = normalized
    }

    private fun buildPersistentStore(appContext: Context): DeviceIdStore {
        val primaryPrefs = SharedPreferencesDeviceIdStore(
            context = appContext,
            prefsFileName = SharedPreferencesDeviceIdStore.PREFS_FILE_NAME,
            prefKey = SharedPreferencesDeviceIdStore.KEY_PERSISTED_DEVICE_ID
        )
        val vaultMirrorPrefs = SharedPreferencesDeviceIdStore(
            context = appContext,
            prefsFileName = SharedPreferencesDeviceIdStore.LICENSE_VAULT_PREFS_NAME,
            prefKey = SharedPreferencesDeviceIdStore.KEY_VAULT_MIRROR_DEVICE_ID
        )
        val noBackupFile = FileBackupDeviceIdStore(
            File(appContext.noBackupFilesDir, BACKUP_FILE_NAME)
        )
        val filesDirBackupFile = FileBackupDeviceIdStore(
            File(appContext.filesDir, BACKUP_FILE_NAME)
        )
        return CompositeDeviceIdStore(
            listOf(primaryPrefs, vaultMirrorPrefs, noBackupFile, filesDirBackupFile)
        )
    }

    /**
     * يحسم معرّف الجهاز بشكل حتمي وآمن ضد التغيّر أثناء التحديثات:
     * 1. إذا وُجد معرّف صالح محفوظ مسبقاً في المخزن الدائم يُعاد كما هو فوراً دون استدعاء `rawAndroidIdProvider`.
     * 2. وإلا يُولّد مرة واحدة فقط من `ANDROID_ID` مع اسم الحزمة `com.alkamel.cardprinter` ويُحفظ فوراً.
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
        val stableSource = if (
            rawAndroidId.isNotEmpty() &&
            !rawAndroidId.equals("null", ignoreCase = true)
        ) {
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
     * دالة نقية ومستقلة وحتمية 100% تولّد معرّف الجهاز بصيغة `ALK-XXXX-XXXX-XXXX`
     * انطلاقاً من `ANDROID_ID` ومعرّف الحزمة `com.alkamel.cardprinter` (بدون أي عشوائية).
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
