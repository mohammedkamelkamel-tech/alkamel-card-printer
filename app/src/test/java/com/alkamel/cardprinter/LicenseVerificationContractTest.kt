package com.alkamel.cardprinter

import com.alkamel.cardprinter.data.license.DeviceIdGenerator
import com.alkamel.cardprinter.data.license.InvalidLicenseReason
import com.alkamel.cardprinter.data.license.LicenseActivationVerifier
import com.alkamel.cardprinter.data.license.LicenseMessages
import com.alkamel.cardprinter.data.license.LicenseType
import com.alkamel.cardprinter.data.license.LicenseVerificationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * اختبارات العقد الأساسية لنظام التفعيل والتطابق 100% مع أداة البائع المستقلة
 * (`vendor-tools/alkamel-license-keygen.html`).
 */
class LicenseVerificationContractTest {

    private val utcZone: TimeZone = TimeZone.getTimeZone("UTC")

    private fun utcDateMillis(year: Int, month: Int, day: Int): Long {
        val cal = Calendar.getInstance(utcZone, Locale.US)
        cal.clear()
        cal.set(year, month - 1, day, 12, 0, 0)
        return cal.timeInMillis
    }

    /**
     * الاختبار 1: الكود المولّد لـ Device ID معيّن ينجح على نفس الجهاز
     * (ويطابق حرفياً الكود الصادر من أداة البائع المستقلة HTML/JS).
     */
    @Test
    fun activationCodeGeneratedForDeviceId_succeedsOnSameDevice() {
        val buyerDeviceId = DeviceIdGenerator.generateDeviceIdFromRaw("buyer-phone-android-id-001")
        assertEquals("ALK-PCRZ-EJCG-NF23", buyerDeviceId)

        val generatedLifetimeCode = LicenseActivationVerifier.generateActivationCode(
            deviceId = buyerDeviceId,
            licenseType = LicenseType.LIFETIME
        )
        // مطابقة كاملة مع مخرجات أداة البائع (vendor-tools/alkamel-license-keygen.html)
        assertEquals("ALK-LT-L4VW-H3N5-VJLJ", generatedLifetimeCode)

        val verification = LicenseActivationVerifier.verifyActivationCode(
            activationCode = generatedLifetimeCode,
            currentDeviceId = buyerDeviceId,
            currentDateMillis = utcDateMillis(2026, 12, 8),
            timeZone = utcZone
        )

        assertTrue(verification is LicenseVerificationResult.Valid)
        val valid = verification as LicenseVerificationResult.Valid
        assertEquals(LicenseType.LIFETIME, valid.licenseType)
        assertEquals(generatedLifetimeCode, valid.normalizedCode)
    }

    /**
     * الاختبار 2: نفس الكود يُرفض تماماً على أي Device ID مختلف.
     */
    @Test
    fun activationCodeGeneratedForDeviceId_isRejectedOnDifferentDeviceId() {
        val deviceA = DeviceIdGenerator.generateDeviceIdFromRaw("buyer-phone-android-id-001")
        val deviceB = DeviceIdGenerator.generateDeviceIdFromRaw("other-phone-android-id-999")
        assertEquals("ALK-V97F-Z7N4-RNDD", deviceB)

        val codeForDeviceA = LicenseActivationVerifier.generateActivationCode(
            deviceId = deviceA,
            licenseType = LicenseType.LIFETIME
        )

        val resultOnDifferentDevice = LicenseActivationVerifier.verifyActivationCode(
            activationCode = codeForDeviceA,
            currentDeviceId = deviceB,
            currentDateMillis = utcDateMillis(2026, 12, 8),
            timeZone = utcZone
        )

        assertTrue(resultOnDifferentDevice is LicenseVerificationResult.Invalid)
        val invalid = resultOnDifferentDevice as LicenseVerificationResult.Invalid
        assertEquals(InvalidLicenseReason.SIGNATURE_OR_DEVICE_MISMATCH, invalid.reason)
        assertEquals(LicenseMessages.INVALID_OR_WRONG_DEVICE, invalid.message)
    }

    /**
     * الاختبار 3: الكود ذو المدة المحددة (EXPIRING) يعمل قبل انتهائه
     * ويُرفض تلقائياً بعد مرور تاريخ انتهائه مع رسالة «انتهت صلاحية الاشتراك».
     */
    @Test
    fun expiringActivationCode_isAutomaticallyRejectedAfterExpiryDate() {
        val buyerDeviceId = DeviceIdGenerator.generateDeviceIdFromRaw("buyer-phone-android-id-001")
        val expiringCode = LicenseActivationVerifier.generateActivationCode(
            deviceId = buyerDeviceId,
            licenseType = LicenseType.EXPIRING,
            expiryDateIso = "2026-12-31"
        )
        // مطابقة كاملة مع مخرجات أداة البائع (vendor-tools/alkamel-license-keygen.html)
        assertEquals("ALK-EX-20261231-DYTP-92GS-A6G6", expiringCode)

        // قبل الانتهاء: ينجح
        val validBeforeExpiry = LicenseActivationVerifier.verifyActivationCode(
            activationCode = expiringCode,
            currentDeviceId = buyerDeviceId,
            currentDateMillis = utcDateMillis(2026, 12, 31),
            timeZone = utcZone
        )
        assertTrue(validBeforeExpiry is LicenseVerificationResult.Valid)
        assertEquals(0L, (validBeforeExpiry as LicenseVerificationResult.Valid).daysRemaining)

        // بعد مرور تاريخ الانتهاء (2027-01-01): يُرفض تلقائياً برسالة انتهاء الصلاحية
        val rejectedAfterExpiry = LicenseActivationVerifier.verifyActivationCode(
            activationCode = expiringCode,
            currentDeviceId = buyerDeviceId,
            currentDateMillis = utcDateMillis(2027, 1, 1),
            timeZone = utcZone
        )
        assertTrue(rejectedAfterExpiry is LicenseVerificationResult.Expired)
        val expired = rejectedAfterExpiry as LicenseVerificationResult.Expired
        assertEquals("2026-12-31", expired.expiryDateIso)
        assertEquals("انتهت صلاحية الاشتراك", expired.message)
    }
}
