package com.alkamel.cardprinter.data.license

import android.content.Context
import java.util.TimeZone

/**
 * مدير التفعيل المحلي غير المتصل (Offline License Manager).
 *
 * يجمع بين:
 * 1. توليد معرّف الجهاز الفريد (`ALK-XXXX-XXXX-XXXX`).
 * 2. التحقق التشفيري من كود التفعيل (`HMAC-SHA256`).
 * 3. الحفظ المحلي المشفّر لحالة التفعيل ونوع الترخيص وتاريخ الانتهاء للعمل 100% بدون إنترنت.
 * 4. التحقق الدوري من صلاحية الاشتراكات محددة المدة ورصد التلاعب بساعة الجهاز.
 */
class LicenseManager internal constructor(
    private val deviceIdProvider: () -> String,
    private val storage: LicenseStore,
    vendorSecret: String? = null,
    private val onDeviceIdVerified: (String) -> Unit = {}
) {

    private val resolvedVendorSecret: String = vendorSecret ?: LicenseCryptoConfig.defaultVendorSecret()

    constructor(
        context: Context,
        vendorSecret: String? = null
    ) : this(
        deviceIdProvider = { DeviceIdGenerator.getDeviceId(context.applicationContext) },
        storage = EncryptedLicenseStorage(context.applicationContext),
        vendorSecret = vendorSecret,
        onDeviceIdVerified = { verifiedId ->
            DeviceIdGenerator.ensureDeviceIdPersisted(context.applicationContext, verifiedId)
        }
    )

    /**
     * يُرجع معرّف الجهاز الفريد الثابت بصيغة `ALK-XXXX-XXXX-XXXX`.
     */
    fun getDeviceId(): String = DeviceIdGenerator.normalizeDeviceId(deviceIdProvider())

    /**
     * يتحقق من كود التفعيل مقابل الجهاز الحالي، وإذا كان صحيحاً وسارياً يحفظه محلياً بشكل مشفّر.
     */
    @Synchronized
    fun activate(
        activationCode: String,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): LicenseVerificationResult {
        val currentDeviceId = getDeviceId()
        val result = LicenseActivationVerifier.verifyActivationCode(
            activationCode = activationCode,
            currentDeviceId = currentDeviceId,
            currentDateMillis = nowMillis,
            vendorSecret = resolvedVendorSecret,
            timeZone = timeZone
        )

        if (result is LicenseVerificationResult.Valid) {
            val record = VerifiedLicenseRecord(
                deviceId = currentDeviceId,
                licenseType = result.licenseType,
                expiryDateIso = result.expiryDateIso,
                activationCode = result.normalizedCode,
                activatedAtMillis = nowMillis,
                lastVerifiedAtMillis = nowMillis
            )
            val saved = storage.saveLicense(record)
            if (!saved) {
                return LicenseVerificationResult.Invalid(
                    reason = InvalidLicenseReason.SIGNATURE_OR_DEVICE_MISMATCH,
                    message = LicenseMessages.STORAGE_TAMPERED_OR_MOVED
                )
            }
            onDeviceIdVerified(currentDeviceId)
        }
        return result
    }

    /**
     * يتحقق محلياً (بدون إنترنت) من حالة التفعيل المخزنة على هذا الجهاز.
     *
     * - يعيد التحقق من التوقيع التشفيري مقابل `Device ID` الحالي لمنع نقل ملف التفعيل إلى جهاز آخر.
     * - بالنسبة لاشتراك المدة المحددة (`EXPIRING`) يتحقق من تاريخ اليوم ومن عدم إرجاع ساعة الجهاز،
     *   وعند انتهاء الصلاحية يُرجع [LocalLicenseStatus.Expired] بالرسالة «انتهت صلاحية الاشتراك»
     *   لقفل التطبيق تلقائياً وإعادة المستخدم إلى شاشة التفعيل.
     */
    @Synchronized
    fun checkLicenseStatus(
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): LocalLicenseStatus {
        val currentDeviceId = getDeviceId()
        val storedRecord = when (val read = storage.readLicense(currentDeviceId)) {
            is LicenseStorageReadResult.Empty -> return LocalLicenseStatus.NotActivated
            is LicenseStorageReadResult.TamperedOrCorrupted -> {
                return LocalLicenseStatus.InvalidOrTampered(LicenseMessages.STORAGE_TAMPERED_OR_MOVED)
            }

            is LicenseStorageReadResult.Loaded -> read.record
        }

        // التأكد من عدم العبث بسجل التفعيل أو اختلاف معرّف الجهاز عبر إعادة التحقق من التوقيع الكامل
        val effectiveCheckMillis = if (storedRecord.licenseType == LicenseType.EXPIRING) {
            maxOf(nowMillis, storedRecord.lastVerifiedAtMillis)
        } else {
            nowMillis
        }

        val verification = LicenseActivationVerifier.verifyActivationCode(
            activationCode = storedRecord.activationCode,
            currentDeviceId = currentDeviceId,
            currentDateMillis = effectiveCheckMillis,
            vendorSecret = resolvedVendorSecret,
            timeZone = timeZone
        )

        return when (verification) {
            is LicenseVerificationResult.Invalid -> {
                LocalLicenseStatus.InvalidOrTampered(LicenseMessages.STORAGE_TAMPERED_OR_MOVED)
            }

            is LicenseVerificationResult.Expired -> {
                if (nowMillis > storedRecord.lastVerifiedAtMillis) {
                    storage.updateLastVerifiedTimestamp(currentDeviceId, nowMillis)
                }
                val rollbackDetected = nowMillis + CLOCK_ROLLBACK_TOLERANCE_MILLIS < storedRecord.lastVerifiedAtMillis
                LocalLicenseStatus.Expired(
                    record = storedRecord,
                    expiryDateIso = verification.expiryDateIso,
                    message = LicenseMessages.SUBSCRIPTION_EXPIRED,
                    clockRollbackDetected = rollbackDetected
                )
            }

            is LicenseVerificationResult.Valid -> {
                // مطابقة الحقول المخزنة مع الحقول الموثّقة داخل التوقيع
                if (verification.licenseType != storedRecord.licenseType ||
                    verification.expiryDateIso != storedRecord.expiryDateIso
                ) {
                    return LocalLicenseStatus.InvalidOrTampered(LicenseMessages.STORAGE_TAMPERED_OR_MOVED)
                }

                // رصد إرجاع ساعة الجهاز بأكثر من 24 ساعة في الاشتراكات محددة المدة
                if (storedRecord.licenseType == LicenseType.EXPIRING &&
                    nowMillis + CLOCK_ROLLBACK_TOLERANCE_MILLIS < storedRecord.lastVerifiedAtMillis
                ) {
                    return LocalLicenseStatus.Expired(
                        record = storedRecord,
                        expiryDateIso = storedRecord.expiryDateIso,
                        message = LicenseMessages.SUBSCRIPTION_EXPIRED,
                        clockRollbackDetected = true
                    )
                }

                val updatedRecord = if (nowMillis > storedRecord.lastVerifiedAtMillis) {
                    storage.updateLastVerifiedTimestamp(currentDeviceId, nowMillis)
                    storedRecord.copy(lastVerifiedAtMillis = nowMillis)
                } else {
                    storedRecord
                }

                onDeviceIdVerified(currentDeviceId)
                LocalLicenseStatus.Active(
                    record = updatedRecord,
                    daysRemaining = verification.daysRemaining
                )
            }
        }
    }

    /**
     * دالة مختصرة لمعرفة هل التطبيق مفعّل وساري المفعول حالياً بدون إنترنت.
     */
    fun isActivated(
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        return checkLicenseStatus(nowMillis, timeZone) is LocalLicenseStatus.Active
    }

    /**
     * يمسح بيانات التفعيل المحلية (عند الحاجة لإعادة التفعيل بكود جديد).
     */
    @Synchronized
    fun clearLicense() {
        storage.clearLicense()
    }

    companion object {
        /** هامش سماح 24 ساعة لتفادي الإنذار الخاطئ عند السفر أو تعديل التوقيت الصيفي */
        private const val CLOCK_ROLLBACK_TOLERANCE_MILLIS: Long = 24L * 60L * 60L * 1000L
    }
}
