package com.alkamel.cardprinter.data.license

import java.security.MessageDigest
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * أدوات التشفير الأساسية المتوافقة بالكامل مع Android API 24+ واختبارات JVM
 * دون الاعتماد على `java.util.Base64` أو `java.time`.
 */
internal object LicenseCryptoConfig {

    private const val HMAC_ALGORITHM: String = "HmacSHA256"
    private const val SHA256_ALGORITHM: String = "SHA-256"

    /**
     * أبجدية Base32 واضحة خالية من الأحرف المتشابهة بصرياً (0/O و 1/I)
     * لتسهيل قراءة وإدخال معرّف الجهاز وأكواد التفعيل يدوياً.
     */
    internal const val BASE32_ALPHABET: String = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    private const val HEX_ALPHABET: String = "0123456789abcdef"

    /**
     * بذور المفتاح السري الثابت الخاص بالبائع (مجزّأة ومقنّعة عبر XOR)
     * بحيث يمكن للبائع تخصيصها في مكان واحد عند بناء نسخة البيع وأداة توليد الأكواد.
     */
    private val VENDOR_SECRET_MASK: Int = 0x5A
    private val VENDOR_SECRET_CHUNK_A: IntArray = intArrayOf(
        0x1B, 0x16, 0x11, 0x1B, 0x17, 0x1F, 0x16, 0x77,
        0x09, 0x1B, 0x16, 0x1F, 0x09, 0x77, 0x16, 0x13
    )
    private val VENDOR_SECRET_CHUNK_B: IntArray = intArrayOf(
        0x19, 0x1F, 0x14, 0x09, 0x1F, 0x77, 0x2C, 0x6B,
        0x77, 0x68, 0x6A, 0x68, 0x6C, 0x77, 0x11, 0x03
    )
    private const val VENDOR_KEY_SALT: String = "com.alkamel.cardprinter::offline-hmac-signing-v1"

    /**
     * يُرجع المفتاح السري الثابت الخاص بالبائع لتوقيع والتحقق من أكواد التفعيل.
     */
    fun defaultVendorSecret(): String {
        val rawBytes = ByteArray(VENDOR_SECRET_CHUNK_A.size + VENDOR_SECRET_CHUNK_B.size)
        for (i in VENDOR_SECRET_CHUNK_A.indices) {
            rawBytes[i] = (VENDOR_SECRET_CHUNK_A[i] xor VENDOR_SECRET_MASK).toByte()
        }
        val offset = VENDOR_SECRET_CHUNK_A.size
        for (i in VENDOR_SECRET_CHUNK_B.indices) {
            rawBytes[offset + i] = (VENDOR_SECRET_CHUNK_B[i] xor VENDOR_SECRET_MASK).toByte()
        }
        val combined = rawBytes + VENDOR_KEY_SALT.toByteArray(Charsets.UTF_8)
        return toHex(sha256(combined))
    }

    fun sha256(data: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance(SHA256_ALGORITHM)
        return digest.digest(data)
    }

    fun hmacSha256(secret: String, payload: String): ByteArray {
        return hmacSha256(
            secretBytes = secret.toByteArray(Charsets.UTF_8),
            payloadBytes = payload.toByteArray(Charsets.UTF_8)
        )
    }

    fun hmacSha256(secretBytes: ByteArray, payloadBytes: ByteArray): ByteArray {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        val keySpec = SecretKeySpec(secretBytes, HMAC_ALGORITHM)
        mac.init(keySpec)
        return mac.doFinal(payloadBytes)
    }

    fun constantTimeEquals(expected: String, actual: String): Boolean {
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            actual.toByteArray(Charsets.UTF_8)
        )
    }

    /**
     * يحوّل البايتات إلى نص Base32 بطول محدد باستخدام تقسيم 5-بتات متوازن بدون انحياز.
     */
    fun encodeBase32(bytes: ByteArray, outputLength: Int): String {
        require(outputLength > 0) { "outputLength must be positive" }
        require(bytes.size * 8 >= outputLength * 5) { "Not enough input entropy for requested Base32 length" }

        val sb = StringBuilder(outputLength)
        var bitBuffer = 0
        var bitsInBuffer = 0
        var byteIndex = 0

        while (sb.length < outputLength) {
            if (bitsInBuffer < 5) {
                bitBuffer = (bitBuffer shl 8) or (bytes[byteIndex].toInt() and 0xFF)
                bitsInBuffer += 8
                byteIndex++
            }
            val shift = bitsInBuffer - 5
            val index = (bitBuffer ushr shift) and 0x1F
            sb.append(BASE32_ALPHABET[index])
            bitsInBuffer -= 5
        }
        return sb.toString()
    }

    fun toHex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX_ALPHABET[value ushr 4]
            chars[i * 2 + 1] = HEX_ALPHABET[value and 0x0F]
        }
        return String(chars)
    }

    fun fromHex(hex: String): ByteArray? {
        val clean = hex.trim().lowercase(Locale.US)
        if (clean.isEmpty() || clean.length % 2 != 0) return null
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            val hi = hexDigitValue(clean[i * 2])
            val lo = hexDigitValue(clean[i * 2 + 1])
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun hexDigitValue(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        else -> -1
    }
}

/**
 * أدوات التعامل مع تواريخ الترخيص (`YYYY-MM-DD`) المتوافقة مع Android API 24+ بدون `java.time`.
 */
object LicenseDateUtils {

    private val ISO_DATE_REGEX = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$")

    /**
     * يتحقق بدقة من صحة التاريخ الميلادي بصيغة `YYYY-MM-DD` مع مراعاة السنوات الكبيسة.
     */
    fun isValidIsoDate(dateIso: String): Boolean {
        val parsed = parseIsoDateParts(dateIso) ?: return false
        val (year, month, day) = parsed
        if (year < 2020 || year > 2199) return false
        if (month !in 1..12) return false
        val maxDay = daysInMonth(year, month)
        return day in 1..maxDay
    }

    /**
     * يحوّل الطابع الزمني (epochMillis) إلى تاريخ محلي بصيغة `YYYY-MM-DD`.
     */
    fun formatDateIso(
        epochMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val calendar = Calendar.getInstance(timeZone, Locale.US).apply {
            timeInMillis = epochMillis
        }
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH) + 1
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        return String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
    }

    /**
     * يتحقق هل انتهت صلاحية الاشتراك مقارنة بتاريخ الجهاز الحالي.
     * يكون الاشتراك سارياً طوال يوم الانتهاء نفسه، وينتهي بدءاً من اليوم التالي.
     */
    fun isDateExpired(
        expiryDateIso: String,
        currentDateMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        if (!isValidIsoDate(expiryDateIso)) return true
        val todayIso = formatDateIso(currentDateMillis, timeZone)
        return todayIso > expiryDateIso
    }

    /**
     * يحسب عدد الأيام المتبقية حتى تاريخ الانتهاء (0 تعني آخر يوم، وقيمة سالبة تعني منتهي الصلاحية).
     */
    fun calculateDaysRemaining(
        expiryDateIso: String,
        currentDateMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val expiryParts = parseIsoDateParts(expiryDateIso) ?: return -1L
        val todayParts = parseIsoDateParts(formatDateIso(currentDateMillis, timeZone)) ?: return -1L
        val expiryJulian = toJulianDayNumber(expiryParts.first, expiryParts.second, expiryParts.third)
        val todayJulian = toJulianDayNumber(todayParts.first, todayParts.second, todayParts.third)
        return expiryJulian - todayJulian
    }

    internal fun compactToIsoDate(compactYyyyMmDd: String): String? {
        if (compactYyyyMmDd.length != 8 || !compactYyyyMmDd.all { it.isDigit() }) return null
        val iso = "${compactYyyyMmDd.substring(0, 4)}-${compactYyyyMmDd.substring(4, 6)}-${compactYyyyMmDd.substring(6, 8)}"
        return if (isValidIsoDate(iso)) iso else null
    }

    internal fun isoToCompactDate(dateIso: String): String? {
        if (!isValidIsoDate(dateIso)) return null
        return dateIso.replace("-", "")
    }

    private fun parseIsoDateParts(dateIso: String): Triple<Int, Int, Int>? {
        val match = ISO_DATE_REGEX.matchEntire(dateIso.trim()) ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val day = match.groupValues[3].toIntOrNull() ?: return null
        return Triple(year, month, day)
    }

    private fun daysInMonth(year: Int, month: Int): Int = when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if (isLeapYear(year)) 29 else 28
        else -> 0
    }

    private fun isLeapYear(year: Int): Boolean {
        return (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)
    }

    /**
     * خوارزمية Gregorian -> Julian Day Number لحساب الفارق بالأيام بدقة دون تأثر بالتوقيت الصيفي.
     */
    private fun toJulianDayNumber(year: Int, month: Int, day: Int): Long {
        val a = (14 - month) / 12
        val y = year + 4800 - a
        val m = month + 12 * a - 3
        return day.toLong() +
            ((153 * m + 2) / 5).toLong() +
            365L * y.toLong() +
            (y / 4).toLong() -
            (y / 100).toLong() +
            (y / 400).toLong() -
            32045L
    }
}

/**
 * محرك توليد والتحقق من أكواد التفعيل المعتمدة على HMAC-SHA256.
 *
 * الصيغ المعتمدة للكود:
 * - مدى الحياة (`LIFETIME`): `ALK-LT-XXXX-XXXX-XXXX`
 * - بمدة محددة (`EXPIRING`): `ALK-EX-YYYYMMDD-XXXX-XXXX-XXXX`
 *
 * التوقيع المشفّر يربط بين:
 * `Device ID` + المفتاح السري الثابت الخاص بالبائع + نوع الترخيص + تاريخ الانتهاء (`YYYY-MM-DD` أو `NONE`).
 */
object LicenseActivationVerifier {

    private const val CODE_PREFIX: String = "ALK"
    private const val TYPE_TAG_LIFETIME: String = "LT"
    private const val TYPE_TAG_EXPIRING: String = "EX"
    private const val PAYLOAD_VERSION: String = "v1"
    private const val SIGNATURE_CHARS: Int = 12
    private const val MAX_INPUT_LENGTH: Int = 128

    private val SIGNATURE_PART_REGEX = Regex("^[A-HJ-NP-Z2-9]{4}$")

    /**
     * يولّد كود تفعيل موقّعاً تشفيرياً (HMAC-SHA256) لجهاز محدد.
     *
     * @param deviceId معرّف الجهاز بصيغة `ALK-XXXX-XXXX-XXXX`.
     * @param licenseType نوع الترخيص (`LIFETIME` أو `EXPIRING`).
     * @param expiryDateIso تاريخ الانتهاء بصيغة `YYYY-MM-DD` عند اختيار `EXPIRING`، ويكون `null` عند `LIFETIME`.
     * @param vendorSecret المفتاح السري الخاص بالبائع (اختياري؛ يستخدم المفتاح الثابت افتراضياً).
     */
    fun generateActivationCode(
        deviceId: String,
        licenseType: LicenseType,
        expiryDateIso: String? = null,
        vendorSecret: String? = null
    ): String {
        val effectiveSecret = vendorSecret ?: LicenseCryptoConfig.defaultVendorSecret()
        val normalizedDeviceId = DeviceIdGenerator.normalizeDeviceId(deviceId)
        require(DeviceIdGenerator.isValidDeviceIdFormat(normalizedDeviceId)) {
            "Invalid Device ID format. Expected ALK-XXXX-XXXX-XXXX"
        }
        require(effectiveSecret.isNotBlank()) { "Vendor secret must not be blank" }

        return when (licenseType) {
            LicenseType.LIFETIME -> {
                require(expiryDateIso.isNullOrBlank()) {
                    "LIFETIME license must not specify an expiry date"
                }
                val signature = computeSignatureCode(
                    deviceId = normalizedDeviceId,
                    licenseType = LicenseType.LIFETIME,
                    expiryDateIso = null,
                    vendorSecret = effectiveSecret
                )
                "$CODE_PREFIX-$TYPE_TAG_LIFETIME-${formatSignatureGroups(signature)}"
            }

            LicenseType.EXPIRING -> {
                val cleanExpiry = expiryDateIso?.trim().orEmpty()
                val compactDate = LicenseDateUtils.isoToCompactDate(cleanExpiry)
                    ?: throw IllegalArgumentException("Invalid expiryDateIso '$expiryDateIso'. Expected valid YYYY-MM-DD")
                val signature = computeSignatureCode(
                    deviceId = normalizedDeviceId,
                    licenseType = LicenseType.EXPIRING,
                    expiryDateIso = cleanExpiry,
                    vendorSecret = effectiveSecret
                )
                "$CODE_PREFIX-$TYPE_TAG_EXPIRING-$compactDate-${formatSignatureGroups(signature)}"
            }
        }
    }

    /**
     * يتحقق من كود التفعيل مقابل معرّف الجهاز الحالي والتاريخ المحلي للجهاز.
     *
     * - إذا أُدخل الكود على جهاز مختلف في Device ID يفشل التحقق تماماً.
     * - إذا كان الترخيص بمدة محددة وانتهى تاريخه يُرجع [LicenseVerificationResult.Expired]
     *   مع الرسالة «انتهت صلاحية الاشتراك».
     */
    fun verifyActivationCode(
        activationCode: String,
        currentDeviceId: String,
        currentDateMillis: Long = System.currentTimeMillis(),
        vendorSecret: String? = null,
        timeZone: TimeZone = TimeZone.getDefault()
    ): LicenseVerificationResult {
        val effectiveSecret = vendorSecret ?: LicenseCryptoConfig.defaultVendorSecret()
        val rawInput = activationCode.trim()
        if (rawInput.isEmpty()) {
            return LicenseVerificationResult.Invalid(
                reason = InvalidLicenseReason.EMPTY_CODE,
                message = LicenseMessages.EMPTY_ACTIVATION_CODE
            )
        }
        if (rawInput.length > MAX_INPUT_LENGTH) {
            return LicenseVerificationResult.Invalid(
                reason = InvalidLicenseReason.MALFORMED_FORMAT,
                message = LicenseMessages.MALFORMED_ACTIVATION_CODE
            )
        }

        val normalizedDeviceId = DeviceIdGenerator.normalizeDeviceId(currentDeviceId)
        if (!DeviceIdGenerator.isValidDeviceIdFormat(normalizedDeviceId) || effectiveSecret.isBlank()) {
            return LicenseVerificationResult.Invalid(
                reason = InvalidLicenseReason.SIGNATURE_OR_DEVICE_MISMATCH,
                message = LicenseMessages.INVALID_OR_WRONG_DEVICE
            )
        }

        val parsed = parseActivationCode(rawInput)
            ?: return LicenseVerificationResult.Invalid(
                reason = InvalidLicenseReason.MALFORMED_FORMAT,
                message = LicenseMessages.MALFORMED_ACTIVATION_CODE
            )

        if (parsed.invalidDate) {
            return LicenseVerificationResult.Invalid(
                reason = InvalidLicenseReason.INVALID_DATE,
                message = LicenseMessages.INVALID_EXPIRY_DATE
            )
        }

        val expectedSignature = computeSignatureCode(
            deviceId = normalizedDeviceId,
            licenseType = parsed.licenseType,
            expiryDateIso = parsed.expiryDateIso,
            vendorSecret = effectiveSecret
        )

        if (!LicenseCryptoConfig.constantTimeEquals(expectedSignature, parsed.signature)) {
            return LicenseVerificationResult.Invalid(
                reason = InvalidLicenseReason.SIGNATURE_OR_DEVICE_MISMATCH,
                message = LicenseMessages.INVALID_OR_WRONG_DEVICE
            )
        }

        return when (parsed.licenseType) {
            LicenseType.LIFETIME -> LicenseVerificationResult.Valid(
                licenseType = LicenseType.LIFETIME,
                expiryDateIso = null,
                normalizedCode = parsed.normalizedCode,
                daysRemaining = null
            )

            LicenseType.EXPIRING -> {
                val expiryIso = parsed.expiryDateIso.orEmpty()
                if (LicenseDateUtils.isDateExpired(expiryIso, currentDateMillis, timeZone)) {
                    LicenseVerificationResult.Expired(
                        expiryDateIso = expiryIso,
                        message = LicenseMessages.SUBSCRIPTION_EXPIRED
                    )
                } else {
                    val daysRemaining = LicenseDateUtils.calculateDaysRemaining(
                        expiryDateIso = expiryIso,
                        currentDateMillis = currentDateMillis,
                        timeZone = timeZone
                    ).coerceAtLeast(0L)
                    LicenseVerificationResult.Valid(
                        licenseType = LicenseType.EXPIRING,
                        expiryDateIso = expiryIso,
                        normalizedCode = parsed.normalizedCode,
                        daysRemaining = daysRemaining
                    )
                }
            }
        }
    }

    private fun computeSignatureCode(
        deviceId: String,
        licenseType: LicenseType,
        expiryDateIso: String?,
        vendorSecret: String
    ): String {
        val expiryToken = expiryDateIso ?: "NONE"
        val canonicalPayload =
            "$PAYLOAD_VERSION|${DeviceIdGenerator.APP_PACKAGE_ID}|$deviceId|${licenseType.name}|$expiryToken"
        val hmacBytes = LicenseCryptoConfig.hmacSha256(vendorSecret, canonicalPayload)
        return LicenseCryptoConfig.encodeBase32(hmacBytes, SIGNATURE_CHARS)
    }

    private fun formatSignatureGroups(signatureTwelveChars: String): String {
        val p1 = signatureTwelveChars.substring(0, 4)
        val p2 = signatureTwelveChars.substring(4, 8)
        val p3 = signatureTwelveChars.substring(8, 12)
        return "$p1-$p2-$p3"
    }

    private data class ParsedActivationCode(
        val licenseType: LicenseType,
        val expiryDateIso: String?,
        val signature: String,
        val normalizedCode: String,
        val invalidDate: Boolean = false
    )

    private fun parseActivationCode(rawCode: String): ParsedActivationCode? {
        val normalized = rawCode
            .trim()
            .uppercase(Locale.US)
            .replace("\u2013", "-")
            .replace("\u2014", "-")
            .replace(" ", "")

        val parts = normalized.split("-").filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts[0] != CODE_PREFIX) return null

        return when {
            // الصيغة القياسية لمدى الحياة: ALK-LT-XXXX-XXXX-XXXX
            parts.size == 5 && parts[1] == TYPE_TAG_LIFETIME -> {
                val s1 = parts[2]
                val s2 = parts[3]
                val s3 = parts[4]
                if (!isValidSignatureParts(s1, s2, s3)) return null
                val sig = s1 + s2 + s3
                ParsedActivationCode(
                    licenseType = LicenseType.LIFETIME,
                    expiryDateIso = null,
                    signature = sig,
                    normalizedCode = "$CODE_PREFIX-$TYPE_TAG_LIFETIME-$s1-$s2-$s3"
                )
            }

            // الصيغة القياسية بمدة محددة: ALK-EX-YYYYMMDD-XXXX-XXXX-XXXX
            parts.size == 6 && parts[1] == TYPE_TAG_EXPIRING -> {
                val compactDate = parts[2]
                val s1 = parts[3]
                val s2 = parts[4]
                val s3 = parts[5]
                if (compactDate.length != 8 || !compactDate.all { it.isDigit() }) return null
                if (!isValidSignatureParts(s1, s2, s3)) return null
                val isoDate = LicenseDateUtils.compactToIsoDate(compactDate)
                    ?: return ParsedActivationCode(
                        licenseType = LicenseType.EXPIRING,
                        expiryDateIso = null,
                        signature = s1 + s2 + s3,
                        normalizedCode = normalized,
                        invalidDate = true
                    )
                val sig = s1 + s2 + s3
                ParsedActivationCode(
                    licenseType = LicenseType.EXPIRING,
                    expiryDateIso = isoDate,
                    signature = sig,
                    normalizedCode = "$CODE_PREFIX-$TYPE_TAG_EXPIRING-$compactDate-$s1-$s2-$s3"
                )
            }

            // قبول الصيغة بدون شرطات إذا نسخها المستخدم متصلة (مثل ALKLTXXXXXXXXXXXX أو ALKEX20261231XXXXXXXXXXXX)
            parts.size == 1 -> parseCompactUnsegmentedCode(parts[0])
            else -> null
        }
    }

    private fun parseCompactUnsegmentedCode(compact: String): ParsedActivationCode? {
        if (!compact.startsWith(CODE_PREFIX)) return null
        val rest = compact.substring(CODE_PREFIX.length)
        return when {
            rest.startsWith(TYPE_TAG_LIFETIME) && rest.length == TYPE_TAG_LIFETIME.length + SIGNATURE_CHARS -> {
                val sig = rest.substring(TYPE_TAG_LIFETIME.length)
                val s1 = sig.substring(0, 4)
                val s2 = sig.substring(4, 8)
                val s3 = sig.substring(8, 12)
                if (!isValidSignatureParts(s1, s2, s3)) return null
                ParsedActivationCode(
                    licenseType = LicenseType.LIFETIME,
                    expiryDateIso = null,
                    signature = sig,
                    normalizedCode = "$CODE_PREFIX-$TYPE_TAG_LIFETIME-$s1-$s2-$s3"
                )
            }

            rest.startsWith(TYPE_TAG_EXPIRING) && rest.length == TYPE_TAG_EXPIRING.length + 8 + SIGNATURE_CHARS -> {
                val compactDate = rest.substring(TYPE_TAG_EXPIRING.length, TYPE_TAG_EXPIRING.length + 8)
                val sig = rest.substring(TYPE_TAG_EXPIRING.length + 8)
                if (!compactDate.all { it.isDigit() }) return null
                val s1 = sig.substring(0, 4)
                val s2 = sig.substring(4, 8)
                val s3 = sig.substring(8, 12)
                if (!isValidSignatureParts(s1, s2, s3)) return null
                val isoDate = LicenseDateUtils.compactToIsoDate(compactDate)
                    ?: return ParsedActivationCode(
                        licenseType = LicenseType.EXPIRING,
                        expiryDateIso = null,
                        signature = sig,
                        normalizedCode = compact,
                        invalidDate = true
                    )
                ParsedActivationCode(
                    licenseType = LicenseType.EXPIRING,
                    expiryDateIso = isoDate,
                    signature = sig,
                    normalizedCode = "$CODE_PREFIX-$TYPE_TAG_EXPIRING-$compactDate-$s1-$s2-$s3"
                )
            }

            else -> null
        }
    }

    private fun isValidSignatureParts(s1: String, s2: String, s3: String): Boolean {
        return SIGNATURE_PART_REGEX.matches(s1) &&
            SIGNATURE_PART_REGEX.matches(s2) &&
            SIGNATURE_PART_REGEX.matches(s3)
    }
}
