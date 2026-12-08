package com.alkamel.cardprinter.data.license

/**
 * نوع الترخيص المدعوم في نظام التفعيل غير المتصل (Offline Licensing).
 */
enum class LicenseType {
    /** ترخيص دائم مدى الحياة مرتبط بمعرّف الجهاز */
    LIFETIME,

    /** ترخيص بمدة محددة ينتهي في تاريخ محدد بصيغة YYYY-MM-DD */
    EXPIRING
}

/**
 * أسباب رفض كود التفعيل أثناء التحقق التشفيري.
 */
enum class InvalidLicenseReason {
    EMPTY_CODE,
    MALFORMED_FORMAT,
    INVALID_DATE,
    SIGNATURE_OR_DEVICE_MISMATCH
}

/**
 * الرسائل النصية المعتمدة لنظام التفعيل.
 */
object LicenseMessages {
    const val SUBSCRIPTION_EXPIRED: String = "انتهت صلاحية الاشتراك"
    const val EMPTY_ACTIVATION_CODE: String = "يرجى إدخال كود التفعيل."
    const val MALFORMED_ACTIVATION_CODE: String = "صيغة كود التفعيل غير صحيحة."
    const val INVALID_EXPIRY_DATE: String = "تاريخ انتهاء الاشتراك في كود التفعيل غير صالح."
    const val INVALID_OR_WRONG_DEVICE: String = "كود التفعيل غير صالح أو مخصص لجهاز آخر."
    const val STORAGE_TAMPERED_OR_MOVED: String =
        "تعذر التحقق من بيانات التفعيل المحفوظة، يرجى إعادة إدخال كود التفعيل."
}

/**
 * سجل الترخيص الموثّق والمحفوظ محلياً بشكل مشفر للعمل بدون إنترنت.
 */
data class VerifiedLicenseRecord(
    val deviceId: String,
    val licenseType: LicenseType,
    val expiryDateIso: String?,
    val activationCode: String,
    val activatedAtMillis: Long,
    val lastVerifiedAtMillis: Long
)

/**
 * نتيجة التحقق من كود التفعيل المدخل مقابل معرّف الجهاز الحالي.
 */
sealed class LicenseVerificationResult {
    data class Valid(
        val licenseType: LicenseType,
        val expiryDateIso: String?,
        val normalizedCode: String,
        val daysRemaining: Long?
    ) : LicenseVerificationResult()

    data class Expired(
        val expiryDateIso: String,
        val message: String = LicenseMessages.SUBSCRIPTION_EXPIRED
    ) : LicenseVerificationResult()

    data class Invalid(
        val reason: InvalidLicenseReason,
        val message: String
    ) : LicenseVerificationResult()
}

/**
 * حالة التفعيل المحلية للتطبيق عند التشغيل أو أثناء الاستخدام بدون إنترنت.
 */
sealed class LocalLicenseStatus {
    /** التطبيق غير مفعّل بعد على هذا الجهاز */
    data object NotActivated : LocalLicenseStatus()

    /** الترخيص ساري المفعول ويمكن استخدام التطبيق بالكامل بدون إنترنت */
    data class Active(
        val record: VerifiedLicenseRecord,
        val daysRemaining: Long?
    ) : LocalLicenseStatus()

    /**
     * انتهت صلاحية الترخيص (أو تم رصد إرجاع لتاريخ الجهاز لتجاوز الانتهاء).
     * يجب قفل التطبيق وإعادة المستخدم إلى شاشة التفعيل مع عرض [message].
     */
    data class Expired(
        val record: VerifiedLicenseRecord?,
        val expiryDateIso: String?,
        val message: String = LicenseMessages.SUBSCRIPTION_EXPIRED,
        val clockRollbackDetected: Boolean = false
    ) : LocalLicenseStatus()

    /** بيانات التخزين المحلي تالفة أو منقولة من جهاز آخر */
    data class InvalidOrTampered(
        val message: String = LicenseMessages.STORAGE_TAMPERED_OR_MOVED
    ) : LocalLicenseStatus()
}
