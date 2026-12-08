package com.alkamel.cardprinter

import com.alkamel.cardprinter.data.license.CompositeDeviceIdStore
import com.alkamel.cardprinter.data.license.DeviceIdGenerator
import com.alkamel.cardprinter.data.license.DeviceIdStore
import com.alkamel.cardprinter.data.license.FileBackupDeviceIdStore
import com.alkamel.cardprinter.data.license.InvalidLicenseReason
import com.alkamel.cardprinter.data.license.LicenseActivationVerifier
import com.alkamel.cardprinter.data.license.LicenseDateUtils
import com.alkamel.cardprinter.data.license.LicenseManager
import com.alkamel.cardprinter.data.license.LicenseMessages
import com.alkamel.cardprinter.data.license.LicenseStorageReadResult
import com.alkamel.cardprinter.data.license.LicenseStore
import com.alkamel.cardprinter.data.license.LicenseType
import com.alkamel.cardprinter.data.license.LicenseVaultCrypto
import com.alkamel.cardprinter.data.license.LicenseVerificationResult
import com.alkamel.cardprinter.data.license.LocalLicenseStatus
import com.alkamel.cardprinter.data.license.VerifiedLicenseRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class LicenseActivationEngineTest {

    private val utcZone: TimeZone = TimeZone.getTimeZone("UTC")

    private fun utcMillis(year: Int, month: Int, day: Int, hour: Int = 12): Long {
        val cal = Calendar.getInstance(utcZone, Locale.US)
        cal.clear()
        cal.set(year, month - 1, day, hour, 0, 0)
        return cal.timeInMillis
    }

    @Test
    fun deviceIdGenerator_isDeterministic_readableFormat_andPackageBound() {
        val id1 = DeviceIdGenerator.generateDeviceIdFromRaw("a1b2c3d4e5f60789")
        val id2 = DeviceIdGenerator.generateDeviceIdFromRaw("A1B2C3D4E5F60789  ")
        val idOtherDevice = DeviceIdGenerator.generateDeviceIdFromRaw("9988776655443322")
        val idOtherPkg = DeviceIdGenerator.generateDeviceIdFromRaw(
            androidId = "a1b2c3d4e5f60789",
            packageName = "com.other.app"
        )

        assertEquals(id1, id2)
        assertTrue(DeviceIdGenerator.isValidDeviceIdFormat(id1))
        assertTrue(id1.startsWith("ALK-"))
        assertEquals(18, id1.length)
        assertNotEquals(id1, idOtherDevice)
        assertNotEquals(id1, idOtherPkg)

        // التحقق من تطبيع المعرّف عند إدخاله بدون شرطات أو بأحرف صغيرة
        val compact = id1.replace("-", "").lowercase(Locale.US)
        assertEquals(id1, DeviceIdGenerator.normalizeDeviceId(compact))
    }

    @Test
    fun deviceIdGenerator_persistsAndReusesSavedIdAcrossAppUpdates_preservingLicenses() {
        var savedValue: String? = null
        val persistentStore = object : DeviceIdStore {
            override fun readSavedDeviceId(): String? = savedValue
            override fun saveDeviceId(deviceId: String): Boolean {
                savedValue = deviceId
                return true
            }
        }

        // التشغيل الأول: يُستخرج المعرّف من ANDROID_ID مع اسم الحزمة ويُحفظ دائماً
        var currentSystemAndroidId = "buyer-phone-android-id-001"
        val firstLaunchId = DeviceIdGenerator.resolveOrPersistDeviceId(
            store = persistentStore,
            rawAndroidIdProvider = { currentSystemAndroidId },
            packageName = DeviceIdGenerator.APP_PACKAGE_ID
        )
        assertEquals("ALK-PCRZ-EJCG-NF23", firstLaunchId)
        assertEquals("ALK-PCRZ-EJCG-NF23", savedValue)

        // تفعيل التطبيق بكود متوافق مع أداة البائع (alkamel-license-keygen.html)
        val encryptedStore = InMemoryEncryptedLicenseStore()
        val licenseManagerBeforeUpdate = LicenseManager(
            deviceIdProvider = {
                DeviceIdGenerator.resolveOrPersistDeviceId(
                    store = persistentStore,
                    rawAndroidIdProvider = { currentSystemAndroidId },
                    packageName = DeviceIdGenerator.APP_PACKAGE_ID
                )
            },
            storage = encryptedStore
        )
        val activation = licenseManagerBeforeUpdate.activate(
            activationCode = "ALK-LT-L4VW-H3N5-VJLJ",
            nowMillis = utcMillis(2026, 12, 8),
            timeZone = utcZone
        )
        assertTrue(activation is LicenseVerificationResult.Valid)

        // محاكاة تحديث التطبيق مع تغيّر ANDROID_ID من النظام: يجب إعادة استخدام المعرّف المحفوظ كما هو
        currentSystemAndroidId = "changed-android-id-after-update-999"
        var providerInvoked = false
        val afterUpdateId = DeviceIdGenerator.resolveOrPersistDeviceId(
            store = persistentStore,
            rawAndroidIdProvider = {
                providerInvoked = true
                currentSystemAndroidId
            },
            packageName = DeviceIdGenerator.APP_PACKAGE_ID
        )
        assertEquals(firstLaunchId, afterUpdateId)
        assertFalse(providerInvoked)

        // التحقق من بقاء الترخيص المحفوظ مفعّلاً 100% بعد التحديث
        val licenseManagerAfterUpdate = LicenseManager(
            deviceIdProvider = {
                DeviceIdGenerator.resolveOrPersistDeviceId(
                    store = persistentStore,
                    rawAndroidIdProvider = { currentSystemAndroidId },
                    packageName = DeviceIdGenerator.APP_PACKAGE_ID
                )
            },
            storage = encryptedStore
        )
        val statusAfterUpdate = licenseManagerAfterUpdate.checkLicenseStatus(
            nowMillis = utcMillis(2026, 12, 9),
            timeZone = utcZone
        )
        assertTrue(statusAfterUpdate is LocalLicenseStatus.Active)
        assertEquals(firstLaunchId, licenseManagerAfterUpdate.getDeviceId())

        // إذا كان هناك معرّف محفوظ مسبقاً بصيغته القياسية يُعاد استخدامه كما هو دون إعادة توليد
        savedValue = "ALK-Z92X-ZQJS-H7TE"
        var regeneratedExisting = false
        val reusedExistingId = DeviceIdGenerator.resolveOrPersistDeviceId(
            store = persistentStore,
            rawAndroidIdProvider = {
                regeneratedExisting = true
                "different-raw-id"
            },
            packageName = DeviceIdGenerator.APP_PACKAGE_ID
        )
        assertFalse(regeneratedExisting)
        assertEquals("ALK-Z92X-ZQJS-H7TE", reusedExistingId)
        val verifyExistingCode = LicenseActivationVerifier.verifyActivationCode(
            activationCode = "ALK-LT-R56E-ZKCH-66UD",
            currentDeviceId = reusedExistingId,
            currentDateMillis = utcMillis(2026, 12, 8),
            timeZone = utcZone
        )
        assertTrue(verifyExistingCode is LicenseVerificationResult.Valid)
    }

    @Test
    fun compositeDeviceIdStore_prioritizesSavedIdAcrossAllLayers_andSelfHeals() {
        var primarySaved: String? = null
        var vaultMirrorSaved: String? = null
        val tempFile = File.createTempFile("alkamel-device-id-test-", ".dat")
        tempFile.delete()

        try {
            val primaryStore = object : DeviceIdStore {
                override fun readSavedDeviceId(): String? = primarySaved
                override fun saveDeviceId(deviceId: String): Boolean {
                    primarySaved = deviceId
                    return true
                }
            }
            val vaultMirrorStore = object : DeviceIdStore {
                override fun readSavedDeviceId(): String? = vaultMirrorSaved
                override fun saveDeviceId(deviceId: String): Boolean {
                    vaultMirrorSaved = deviceId
                    return true
                }
            }
            val fileBackupStore = FileBackupDeviceIdStore(tempFile)
            val composite = CompositeDeviceIdStore(listOf(primaryStore, vaultMirrorStore, fileBackupStore))

            // 1. عند عدم وجود قيمة محفوظة: يُولّد مرة واحدة فقط ويُحفظ في جميع الطبقات
            val firstId = DeviceIdGenerator.resolveOrPersistDeviceId(
                store = composite,
                rawAndroidIdProvider = { "buyer-phone-android-id-001" },
                packageName = DeviceIdGenerator.APP_PACKAGE_ID
            )
            assertEquals("ALK-PCRZ-EJCG-NF23", firstId)
            assertEquals(firstId, primarySaved)
            assertEquals(firstId, vaultMirrorSaved)
            assertEquals(firstId, fileBackupStore.readSavedDeviceId())

            // 2. إذا فُقدت الطبقة الأولى فقط، يسترجع من النسخة الاحتياطية دون إعادة توليد
            primarySaved = null
            var providerCalledAfterPrimaryLoss = false
            val recoveredFromMirror = DeviceIdGenerator.resolveOrPersistDeviceId(
                store = composite,
                rawAndroidIdProvider = {
                    providerCalledAfterPrimaryLoss = true
                    "totally-different-android-id"
                },
                packageName = DeviceIdGenerator.APP_PACKAGE_ID
            )
            assertFalse(providerCalledAfterPrimaryLoss)
            assertEquals(firstId, recoveredFromMirror)
            assertEquals(firstId, primarySaved)

            // 3. إذا فُقدت الطبقتان الأولى والثانية، يسترجع من الملف الاحتياطي ويعيد تعبئتهما
            primarySaved = null
            vaultMirrorSaved = null
            var providerCalledAfterFileOnly = false
            val recoveredFromFile = DeviceIdGenerator.resolveOrPersistDeviceId(
                store = composite,
                rawAndroidIdProvider = {
                    providerCalledAfterFileOnly = true
                    "another-different-android-id"
                },
                packageName = DeviceIdGenerator.APP_PACKAGE_ID
            )
            assertFalse(providerCalledAfterFileOnly)
            assertEquals(firstId, recoveredFromFile)
            assertEquals(firstId, primarySaved)
            assertEquals(firstId, vaultMirrorSaved)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun deviceIdGenerator_nullOrBlankAndroidIdFallback_isDeterministicAndZeroRandomness() {
        val storeA = object : DeviceIdStore {
            var value: String? = null
            override fun readSavedDeviceId(): String? = value
            override fun saveDeviceId(deviceId: String): Boolean {
                value = deviceId
                return true
            }
        }
        val storeB = object : DeviceIdStore {
            var value: String? = null
            override fun readSavedDeviceId(): String? = value
            override fun saveDeviceId(deviceId: String): Boolean {
                value = deviceId
                return true
            }
        }

        val idFromBlank = DeviceIdGenerator.resolveOrPersistDeviceId(
            store = storeA,
            rawAndroidIdProvider = { "   " },
            packageName = DeviceIdGenerator.APP_PACKAGE_ID
        )
        val idFromLiteralNull = DeviceIdGenerator.resolveOrPersistDeviceId(
            store = storeB,
            rawAndroidIdProvider = { "null" },
            packageName = DeviceIdGenerator.APP_PACKAGE_ID
        )

        assertTrue(DeviceIdGenerator.isValidDeviceIdFormat(idFromBlank))
        assertEquals(idFromBlank, idFromLiteralNull)
        assertEquals(idFromBlank, storeA.value)
        assertEquals(idFromLiteralNull, storeB.value)
    }

    @Test
    fun compositeDeviceIdStore_recoversFromFourthBackupFile_andInvokesLicenseVerificationCallback() {
        val noBackupFile = File.createTempFile("alkamel-nobackup-", ".dat")
        val filesDirFile = File.createTempFile("alkamel-filesdir-", ".dat")
        noBackupFile.delete()
        filesDirFile.delete()

        try {
            var primarySaved: String? = null
            var vaultMirrorSaved: String? = null
            val primaryStore = object : DeviceIdStore {
                override fun readSavedDeviceId(): String? = primarySaved
                override fun saveDeviceId(deviceId: String): Boolean {
                    primarySaved = deviceId
                    return true
                }
            }
            val vaultMirrorStore = object : DeviceIdStore {
                override fun readSavedDeviceId(): String? = vaultMirrorSaved
                override fun saveDeviceId(deviceId: String): Boolean {
                    vaultMirrorSaved = deviceId
                    return true
                }
            }
            val noBackupStore = FileBackupDeviceIdStore(noBackupFile)
            val filesDirStore = FileBackupDeviceIdStore(filesDirFile)
            val composite = CompositeDeviceIdStore(
                listOf(primaryStore, vaultMirrorStore, noBackupStore, filesDirStore)
            )

            val initialId = DeviceIdGenerator.resolveOrPersistDeviceId(
                store = composite,
                rawAndroidIdProvider = { "stable-device-android-id-777" },
                packageName = DeviceIdGenerator.APP_PACKAGE_ID
            )
            assertTrue(DeviceIdGenerator.isValidDeviceIdFormat(initialId))
            assertEquals(initialId, filesDirStore.readSavedDeviceId())

            // محاكاة فقدان أول 3 طبقات وبقاء النسخة الرابعة فقط
            primarySaved = null
            vaultMirrorSaved = null
            noBackupFile.delete()

            var providerInvoked = false
            val recoveredId = DeviceIdGenerator.resolveOrPersistDeviceId(
                store = composite,
                rawAndroidIdProvider = {
                    providerInvoked = true
                    "changed-android-id-after-upgrade"
                },
                packageName = DeviceIdGenerator.APP_PACKAGE_ID
            )
            assertFalse(providerInvoked)
            assertEquals(initialId, recoveredId)
            assertEquals(initialId, primarySaved)
            assertEquals(initialId, vaultMirrorSaved)
            assertEquals(initialId, noBackupStore.readSavedDeviceId())

            // التحقق من استدعاء ردّ التثبيت عند نجاح التفعيل والفحص
            val encryptedStore = InMemoryEncryptedLicenseStore()
            val persistedCallbacks = mutableListOf<String>()
            val manager = LicenseManager(
                deviceIdProvider = { recoveredId },
                storage = encryptedStore,
                onDeviceIdVerified = { persistedCallbacks.add(it) }
            )
            val lifetimeCode = LicenseActivationVerifier.generateActivationCode(
                deviceId = recoveredId,
                licenseType = LicenseType.LIFETIME
            )
            val activation = manager.activate(lifetimeCode, utcMillis(2026, 12, 8), utcZone)
            assertTrue(activation is LicenseVerificationResult.Valid)
            assertEquals(listOf(recoveredId), persistedCallbacks)

            val status = manager.checkLicenseStatus(utcMillis(2026, 12, 9), utcZone)
            assertTrue(status is LocalLicenseStatus.Active)
            assertEquals(listOf(recoveredId, recoveredId), persistedCallbacks)
        } finally {
            noBackupFile.delete()
            filesDirFile.delete()
        }
    }

    @Test
    fun lifetimeCode_succeedsOnMatchingDevice_andFailsOnDifferentDevice() {
        val deviceA = DeviceIdGenerator.generateDeviceIdFromRaw("device-alpha-001")
        val deviceB = DeviceIdGenerator.generateDeviceIdFromRaw("device-beta-002")

        val codeForA = LicenseActivationVerifier.generateActivationCode(
            deviceId = deviceA,
            licenseType = LicenseType.LIFETIME
        )

        val validResult = LicenseActivationVerifier.verifyActivationCode(
            activationCode = codeForA,
            currentDeviceId = deviceA,
            currentDateMillis = utcMillis(2026, 12, 8),
            timeZone = utcZone
        )
        assertTrue(validResult is LicenseVerificationResult.Valid)
        val valid = validResult as LicenseVerificationResult.Valid
        assertEquals(LicenseType.LIFETIME, valid.licenseType)
        assertNull(valid.expiryDateIso)
        assertNull(valid.daysRemaining)
        assertEquals(codeForA, valid.normalizedCode)

        // التحقق بمدخلات مرنة (أحرف صغيرة وبدون شرطات)
        val looseResult = LicenseActivationVerifier.verifyActivationCode(
            activationCode = "  ${codeForA.replace("-", "").lowercase(Locale.US)}  ",
            currentDeviceId = deviceA,
            currentDateMillis = utcMillis(2026, 12, 8),
            timeZone = utcZone
        )
        assertTrue(looseResult is LicenseVerificationResult.Valid)
        assertEquals(codeForA, (looseResult as LicenseVerificationResult.Valid).normalizedCode)

        // نفس الكود على جهاز مختلف يجب أن يفشل تماماً
        val wrongDeviceResult = LicenseActivationVerifier.verifyActivationCode(
            activationCode = codeForA,
            currentDeviceId = deviceB,
            currentDateMillis = utcMillis(2026, 12, 8),
            timeZone = utcZone
        )
        assertTrue(wrongDeviceResult is LicenseVerificationResult.Invalid)
        assertEquals(
            InvalidLicenseReason.SIGNATURE_OR_DEVICE_MISMATCH,
            (wrongDeviceResult as LicenseVerificationResult.Invalid).reason
        )
    }

    @Test
    fun expiringCode_validUntilExpiryDay_expiresNextDay_andRejectsDateTampering() {
        val deviceA = DeviceIdGenerator.generateDeviceIdFromRaw("device-expiring-001")
        val code = LicenseActivationVerifier.generateActivationCode(
            deviceId = deviceA,
            licenseType = LicenseType.EXPIRING,
            expiryDateIso = "2026-12-10"
        )

        // قبل تاريخ الانتهاء بيومين
        val beforeExpiry = LicenseActivationVerifier.verifyActivationCode(
            activationCode = code,
            currentDeviceId = deviceA,
            currentDateMillis = utcMillis(2026, 12, 8),
            timeZone = utcZone
        )
        assertTrue(beforeExpiry is LicenseVerificationResult.Valid)
        assertEquals(2L, (beforeExpiry as LicenseVerificationResult.Valid).daysRemaining)
        assertEquals("2026-12-10", beforeExpiry.expiryDateIso)

        // قبول كود الاشتراك محدد المدة بدون شرطات وبأحرف صغيرة
        val looseExpiring = LicenseActivationVerifier.verifyActivationCode(
            activationCode = "  ${code.replace("-", "").lowercase(Locale.US)}  ",
            currentDeviceId = deviceA,
            currentDateMillis = utcMillis(2026, 12, 8),
            timeZone = utcZone
        )
        assertTrue(looseExpiring is LicenseVerificationResult.Valid)
        assertEquals(code, (looseExpiring as LicenseVerificationResult.Valid).normalizedCode)

        // في يوم الانتهاء نفسه (آخر يوم سارٍ)
        val onExpiryDay = LicenseActivationVerifier.verifyActivationCode(
            activationCode = code,
            currentDeviceId = deviceA,
            currentDateMillis = utcMillis(2026, 12, 10),
            timeZone = utcZone
        )
        assertTrue(onExpiryDay is LicenseVerificationResult.Valid)
        assertEquals(0L, (onExpiryDay as LicenseVerificationResult.Valid).daysRemaining)

        // بعد تاريخ الانتهاء بيوم واحد -> يجب أن ينتهي بالرسالة المطلوبة بالضبط
        val afterExpiry = LicenseActivationVerifier.verifyActivationCode(
            activationCode = code,
            currentDeviceId = deviceA,
            currentDateMillis = utcMillis(2026, 12, 11),
            timeZone = utcZone
        )
        assertTrue(afterExpiry is LicenseVerificationResult.Expired)
        val expired = afterExpiry as LicenseVerificationResult.Expired
        assertEquals("2026-12-10", expired.expiryDateIso)
        assertEquals("انتهت صلاحية الاشتراك", expired.message)

        // محاولة تعديل تاريخ الانتهاء داخل الكود يدوياً لتمديده -> يجب أن يفشل التوقيع فوراً
        val tamperedDateCode = code.replace("20261210", "20301210")
        val tamperedResult = LicenseActivationVerifier.verifyActivationCode(
            activationCode = tamperedDateCode,
            currentDeviceId = deviceA,
            currentDateMillis = utcMillis(2026, 12, 8),
            timeZone = utcZone
        )
        assertTrue(tamperedResult is LicenseVerificationResult.Invalid)
        assertEquals(
            InvalidLicenseReason.SIGNATURE_OR_DEVICE_MISMATCH,
            (tamperedResult as LicenseVerificationResult.Invalid).reason
        )

        // تاريخ تقويمي غير موجود (30 فبراير) -> يُرفض
        val invalidDateCode = code.replace("20261210", "20260230")
        val invalidDateResult = LicenseActivationVerifier.verifyActivationCode(
            activationCode = invalidDateCode,
            currentDeviceId = deviceA,
            currentDateMillis = utcMillis(2026, 12, 8),
            timeZone = utcZone
        )
        assertTrue(invalidDateResult is LicenseVerificationResult.Invalid)
        assertEquals(
            InvalidLicenseReason.INVALID_DATE,
            (invalidDateResult as LicenseVerificationResult.Invalid).reason
        )
    }

    @Test
    fun encryptedVaultCrypto_roundTrips_andRejectsTamperingOrWrongDevice() {
        val deviceA = DeviceIdGenerator.generateDeviceIdFromRaw("vault-device-a")
        val deviceB = DeviceIdGenerator.generateDeviceIdFromRaw("vault-device-b")
        val code = LicenseActivationVerifier.generateActivationCode(
            deviceId = deviceA,
            licenseType = LicenseType.EXPIRING,
            expiryDateIso = "2027-06-30"
        )
        val record = VerifiedLicenseRecord(
            deviceId = deviceA,
            licenseType = LicenseType.EXPIRING,
            expiryDateIso = "2027-06-30",
            activationCode = code,
            activatedAtMillis = utcMillis(2026, 12, 8),
            lastVerifiedAtMillis = utcMillis(2026, 12, 8)
        )

        val serialized = LicenseVaultCrypto.serializeRecord(record)
        val keyA = LicenseVaultCrypto.deriveDeviceFallbackAesKey(deviceA)
        val (ivHex, cipherHex) = LicenseVaultCrypto.encryptWithKey(
            plaintext = serialized,
            secretKey = keyA,
            deviceId = deviceA,
            useKeystoreGeneratedIv = false
        )

        val decrypted = LicenseVaultCrypto.decryptWithKey(ivHex, cipherHex, keyA, deviceA)
        assertNotNull(decrypted)
        assertEquals(record, LicenseVaultCrypto.deserializeRecord(decrypted!!))

        // فك التشفير على جهاز آخر يجب أن يفشل بسبب اختلاف المفتاح و AAD
        val keyB = LicenseVaultCrypto.deriveDeviceFallbackAesKey(deviceB)
        assertNull(LicenseVaultCrypto.decryptWithKey(ivHex, cipherHex, keyB, deviceB))
        assertNull(LicenseVaultCrypto.decryptWithKey(ivHex, cipherHex, keyA, deviceB))

        // تعديل بايت واحد من النص المشفّر يجب أن يفشل مصادقة GCM فوراً
        val flippedChar = if (cipherHex.first() == '0') '1' else '0'
        val tamperedCipher = flippedChar + cipherHex.substring(1)
        assertNull(LicenseVaultCrypto.decryptWithKey(ivHex, tamperedCipher, keyA, deviceA))
    }

    @Test
    fun licenseManager_offlineLifecycle_handlesActivationExpiryAndClockRollback() {
        val deviceA = DeviceIdGenerator.generateDeviceIdFromRaw("manager-device-a")
        val deviceB = DeviceIdGenerator.generateDeviceIdFromRaw("manager-device-b")
        val encryptedMemoryStore = InMemoryEncryptedLicenseStore()

        val managerA = LicenseManager(
            deviceIdProvider = { deviceA },
            storage = encryptedMemoryStore
        )

        // قبل التفعيل
        assertEquals(LocalLicenseStatus.NotActivated, managerA.checkLicenseStatus(utcMillis(2026, 12, 8), utcZone))
        assertFalse(managerA.isActivated(utcMillis(2026, 12, 8), utcZone))

        // تفعيل باشتراك محدد المدة ينتهي 2026-12-10
        val expiringCode = LicenseActivationVerifier.generateActivationCode(
            deviceId = deviceA,
            licenseType = LicenseType.EXPIRING,
            expiryDateIso = "2026-12-10"
        )
        val activateResult = managerA.activate(expiringCode, utcMillis(2026, 12, 8), utcZone)
        assertTrue(activateResult is LicenseVerificationResult.Valid)

        // العمل بدون إنترنت في اليوم التالي (ساري المفعول)
        val activeStatus = managerA.checkLicenseStatus(utcMillis(2026, 12, 9), utcZone)
        assertTrue(activeStatus is LocalLicenseStatus.Active)
        assertEquals(1L, (activeStatus as LocalLicenseStatus.Active).daysRemaining)
        assertTrue(managerA.isActivated(utcMillis(2026, 12, 9), utcZone))

        // عند تجاوز تاريخ الانتهاء (2026-12-11) يقفل التطبيق وتظهر رسالة «انتهت صلاحية الاشتراك»
        val expiredStatus = managerA.checkLicenseStatus(utcMillis(2026, 12, 11), utcZone)
        assertTrue(expiredStatus is LocalLicenseStatus.Expired)
        assertEquals(LicenseMessages.SUBSCRIPTION_EXPIRED, (expiredStatus as LocalLicenseStatus.Expired).message)
        assertFalse(managerA.isActivated(utcMillis(2026, 12, 11), utcZone))

        // إذا حاول المستخدم إرجاع ساعة الجهاز للخلف (2026-12-09) بعد الانتهاء -> يظل منتهياً ومقفلاً!
        val rollbackAfterExpiry = managerA.checkLicenseStatus(utcMillis(2026, 12, 9), utcZone)
        assertTrue(rollbackAfterExpiry is LocalLicenseStatus.Expired)
        assertTrue((rollbackAfterExpiry as LocalLicenseStatus.Expired).clockRollbackDetected)
        assertEquals("انتهت صلاحية الاشتراك", rollbackAfterExpiry.message)

        // إذا نُقلت البيانات المشفّرة نفسها إلى جهاز آخر -> يُرفض تماماً
        val managerB = LicenseManager(
            deviceIdProvider = { deviceB },
            storage = encryptedMemoryStore
        )
        val movedStatus = managerB.checkLicenseStatus(utcMillis(2026, 12, 8), utcZone)
        assertTrue(movedStatus is LocalLicenseStatus.InvalidOrTampered)
    }

    @Test
    fun dateUtils_handlesLeapYearsCorrectly() {
        assertTrue(LicenseDateUtils.isValidIsoDate("2028-02-29"))
        assertFalse(LicenseDateUtils.isValidIsoDate("2026-02-29"))
        assertFalse(LicenseDateUtils.isValidIsoDate("2026-13-01"))
        assertEquals("2026-12-08", LicenseDateUtils.formatDateIso(utcMillis(2026, 12, 8), utcZone))
    }

    @Test
    fun activationWhatsAppHelper_buildsStructuredMessageAndUrl_andLoginDefaultsHaveNoPrivateRouterData() {
        val deviceId = DeviceIdGenerator.generateDeviceIdFromRaw("whatsapp-test-device-1")
        val lifetimeMessage = com.alkamel.cardprinter.ui.activation.ActivationWhatsAppHelper
            .buildActivationMessage(
                deviceId = deviceId,
                plan = com.alkamel.cardprinter.ui.activation.RequestedPlanOption.LIFETIME,
                deviceModel = "TestPhone"
            )
        val expiringMessage = com.alkamel.cardprinter.ui.activation.ActivationWhatsAppHelper
            .buildActivationMessage(
                deviceId = deviceId,
                plan = com.alkamel.cardprinter.ui.activation.RequestedPlanOption.EXPIRING,
                deviceModel = "TestPhone"
            )

        assertTrue(lifetimeMessage.contains("الكامل-طباعة الكروت"))
        assertTrue(lifetimeMessage.contains(deviceId))
        assertTrue(lifetimeMessage.contains("LIFETIME"))
        assertTrue(expiringMessage.contains("الكامل-طباعة الكروت"))
        assertTrue(expiringMessage.contains(deviceId))
        assertTrue(expiringMessage.contains("EXPIRING"))

        // التحقق من اعتماد رقم واتساب البائع الرسمي (967772072056) وعدم وجود أي رقم افتراضي قديم
        assertEquals(
            "967772072056",
            com.alkamel.cardprinter.ui.activation.ActivationWhatsAppHelper.SELLER_WHATSAPP_NUMBER
        )

        // التحقق من تنظيف رقم الواتساب (رموز، أصفار دولية، وأرقام عربية)
        assertEquals(
            "967772072056",
            com.alkamel.cardprinter.ui.activation.ActivationWhatsAppHelper.sanitizePhoneNumber("+967 772-072-056")
        )
        assertEquals(
            "967772072056",
            com.alkamel.cardprinter.ui.activation.ActivationWhatsAppHelper.sanitizePhoneNumber("00967٧٧٢٠٧٢٠٥٦")
        )

        // التحقق من أن الرابط الافتراضي لطلب التفعيل يتجه مباشرة إلى 967772072056
        val defaultDirectUrl = com.alkamel.cardprinter.ui.activation.ActivationWhatsAppHelper.buildWhatsAppUrl(
            deviceId = deviceId,
            plan = com.alkamel.cardprinter.ui.activation.RequestedPlanOption.LIFETIME,
            deviceModel = "TestPhone"
        )
        assertTrue(defaultDirectUrl.startsWith("https://api.whatsapp.com/send?phone=967772072056&text="))
        assertTrue(defaultDirectUrl.contains(deviceId))

        val expiringDirectUrl = com.alkamel.cardprinter.ui.activation.ActivationWhatsAppHelper.buildWhatsAppUrl(
            deviceId = deviceId,
            plan = com.alkamel.cardprinter.ui.activation.RequestedPlanOption.EXPIRING,
            deviceModel = "TestPhone"
        )
        assertTrue(expiringDirectUrl.startsWith("https://api.whatsapp.com/send?phone=967772072056&text="))
        assertTrue(expiringDirectUrl.contains(deviceId))

        val genericUrl = com.alkamel.cardprinter.ui.activation.ActivationWhatsAppHelper.buildWhatsAppUrl(
            deviceId = deviceId,
            plan = com.alkamel.cardprinter.ui.activation.RequestedPlanOption.EXPIRING,
            sellerPhone = "",
            deviceModel = "TestPhone"
        )
        assertTrue(genericUrl.startsWith("https://api.whatsapp.com/send?text="))
        assertFalse(genericUrl.contains("phone="))

        val loginDefaults = com.alkamel.cardprinter.ui.login.LoginUiState()
        assertEquals("", loginDefaults.networkName)
        assertEquals("", loginDefaults.hostAddress)
        assertEquals("", loginDefaults.username)
        assertEquals("", loginDefaults.password)
    }

    /**
     * مخزن ذاكرة مشفّر حقيقي يستخدم [LicenseVaultCrypto] للتحقق من كامل دورة التشفير والتخزين على JVM.
     */
    private class InMemoryEncryptedLicenseStore : LicenseStore {
        private var encryptedEnvelope: String? = null
        private var integritySeal: String? = null

        override fun saveLicense(record: VerifiedLicenseRecord): Boolean {
            val normalizedDeviceId = DeviceIdGenerator.normalizeDeviceId(record.deviceId)
            val serialized = LicenseVaultCrypto.serializeRecord(record.copy(deviceId = normalizedDeviceId))
            val key = LicenseVaultCrypto.deriveDeviceFallbackAesKey(normalizedDeviceId)
            val (ivHex, cipherHex) = LicenseVaultCrypto.encryptWithKey(
                plaintext = serialized,
                secretKey = key,
                deviceId = normalizedDeviceId,
                useKeystoreGeneratedIv = false
            )
            val envelope = "DV1:$ivHex:$cipherHex"
            encryptedEnvelope = envelope
            integritySeal = LicenseVaultCrypto.computeIntegritySeal(normalizedDeviceId, envelope)
            return true
        }

        override fun readLicense(expectedDeviceId: String): LicenseStorageReadResult {
            val envelope = encryptedEnvelope
            val seal = integritySeal
            if (envelope == null && seal == null) return LicenseStorageReadResult.Empty
            if (envelope == null || seal == null) return LicenseStorageReadResult.TamperedOrCorrupted
            val normalizedDeviceId = DeviceIdGenerator.normalizeDeviceId(expectedDeviceId)
            if (!LicenseVaultCrypto.verifyIntegritySeal(normalizedDeviceId, envelope, seal)) {
                return LicenseStorageReadResult.TamperedOrCorrupted
            }
            val parts = envelope.split(":")
            if (parts.size != 3) return LicenseStorageReadResult.TamperedOrCorrupted
            val key = LicenseVaultCrypto.deriveDeviceFallbackAesKey(normalizedDeviceId)
            val plaintext = LicenseVaultCrypto.decryptWithKey(parts[1], parts[2], key, normalizedDeviceId)
                ?: return LicenseStorageReadResult.TamperedOrCorrupted
            val record = LicenseVaultCrypto.deserializeRecord(plaintext)
                ?: return LicenseStorageReadResult.TamperedOrCorrupted
            return LicenseStorageReadResult.Loaded(record)
        }

        override fun updateLastVerifiedTimestamp(expectedDeviceId: String, lastVerifiedAtMillis: Long): Boolean {
            val current = readLicense(expectedDeviceId)
            if (current !is LicenseStorageReadResult.Loaded) return false
            if (lastVerifiedAtMillis <= current.record.lastVerifiedAtMillis) return true
            return saveLicense(current.record.copy(lastVerifiedAtMillis = lastVerifiedAtMillis))
        }

        override fun clearLicense() {
            encryptedEnvelope = null
            integritySeal = null
        }
    }
}
