package com.alkamel.cardprinter.ui.activation

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.alkamel.cardprinter.data.license.DeviceIdGenerator
import java.net.URLEncoder

/**
 * خيارات باقة الترخيص التي يختارها المشتري عند إرسال طلب التفعيل عبر واتساب.
 */
enum class RequestedPlanOption(
    val arabicTitle: String,
    val arabicSubtitle: String,
    val planLabel: String
) {
    LIFETIME(
        arabicTitle = "ترخيص مدى الحياة",
        arabicSubtitle = "تفعيل دائم للجهاز بدون تاريخ انتهاء",
        planLabel = "مدى الحياة (LIFETIME)"
    ),
    EXPIRING(
        arabicTitle = "اشتراك بمدة محددة",
        arabicSubtitle = "تفعيل لمدة زمنية محددة حسب الاتفاق",
        planLabel = "اشتراك بمدة محددة (EXPIRING)"
    )
}

/**
 * نتيجة محاولة فتح واتساب أو نافذة المشاركة لإرسال طلب التفعيل.
 */
enum class WhatsAppLaunchResult {
    OPENED_WHATSAPP,
    OPENED_WHATSAPP_BUSINESS,
    OPENED_SHARE_SHEET,
    FAILED
}

/**
 * مساعد إرسال طلب التفعيل عبر واتساب (WhatsApp / WhatsApp Business) مباشرة من جهاز المستخدم
 * مع انتقال سلس إلى نافذة المشاركة العامة إذا لم يكن واتساب مثبتاً على الجهاز.
 */
object ActivationWhatsAppHelper {

    /**
     * رقم واتساب البائع لاستقبال طلبات التفعيل بالصيغة الدولية (أرقام فقط بدون + أو 00، مثل: 9677XXXXXXXX).
     * يمكن تعديل هذا الثابت مباشرة برقم البائع الفعلي قبل إصدار النسخة، أو تركه فارغاً ليختار المشتري المحادثة يدوياً.
     */
    const val SELLER_WHATSAPP_NUMBER: String = "967770000000"

    private const val WHATSAPP_PACKAGE_NAME: String = "com.whatsapp"
    private const val WHATSAPP_BUSINESS_PACKAGE_NAME: String = "com.whatsapp.w4b"
    private const val APP_DISPLAY_NAME: String = "الكامل-طباعة الكروت"

    /**
     * تنظيف رقم الهاتف وتوحيده إلى أرقام إنجليزية دولية صالحة لرابط واتساب
     * (إزالة المسافات والرموز وتحويل الأرقام العربية وإزالة البادئة 00).
     */
    fun sanitizePhoneNumber(rawPhone: String): String {
        if (rawPhone.isBlank()) return ""
        val digits = buildString(rawPhone.length) {
            for (ch in rawPhone) {
                when (ch) {
                    in '0'..'9' -> append(ch)
                    in '٠'..'٩' -> append(('0'.code + (ch.code - '٠'.code)).toChar())
                    in '۰'..'۹' -> append(('0'.code + (ch.code - '۰'.code)).toChar())
                }
            }
        }
        return if (digits.startsWith("00") && digits.length > 2) {
            digits.substring(2)
        } else {
            digits
        }
    }

    /**
     * بناء نص عربي مرتب لرسالة طلب التفعيل عبر واتساب يتضمن اسم التطبيق ومعرّف الجهاز ونوع الباقة.
     */
    fun buildActivationMessage(
        deviceId: String,
        plan: RequestedPlanOption,
        deviceModel: String = buildReadableDeviceModel()
    ): String {
        val normalizedId = DeviceIdGenerator.normalizeDeviceId(deviceId)
        return buildString {
            appendLine("السلام عليكم ورحمة الله وبركاته،")
            appendLine()
            appendLine("أرغب في تفعيل تطبيق «$APP_DISPLAY_NAME» على جهازي، وفيما يلي بيانات طلب التفعيل:")
            appendLine()
            appendLine("• التطبيق: $APP_DISPLAY_NAME")
            appendLine("• معرّف الجهاز (Device ID): $normalizedId")
            appendLine("• نوع الباقة المطلوبة: ${plan.planLabel}")
            appendLine("• معرّف الحزمة: ${DeviceIdGenerator.APP_PACKAGE_ID}")
            if (deviceModel.isNotBlank()) {
                appendLine("• طراز الجهاز: $deviceModel")
            }
            appendLine()
            appendLine("يرجى تزويدي بكود التفعيل المرتبط بمعرّف الجهاز أعلاه، وشكراً لكم.")
        }.trimEnd()
    }

    /**
     * بناء رابط واتساب الكامل المشفّر (آمن للعمل على أندرويد API 24+ واختبارات JVM).
     */
    fun buildWhatsAppUrl(
        deviceId: String,
        plan: RequestedPlanOption,
        sellerPhone: String = SELLER_WHATSAPP_NUMBER,
        deviceModel: String = buildReadableDeviceModel()
    ): String {
        val cleanPhone = sanitizePhoneNumber(sellerPhone)
        val message = buildActivationMessage(deviceId, plan, deviceModel)
        val encodedText = URLEncoder.encode(message, "UTF-8").replace("+", "%20")
        return if (cleanPhone.isNotEmpty()) {
            "https://api.whatsapp.com/send?phone=$cleanPhone&text=$encodedText"
        } else {
            "https://api.whatsapp.com/send?text=$encodedText"
        }
    }

    fun buildWhatsAppUri(
        deviceId: String,
        plan: RequestedPlanOption,
        sellerPhone: String = SELLER_WHATSAPP_NUMBER,
        deviceModel: String = buildReadableDeviceModel()
    ): Uri {
        return Uri.parse(buildWhatsAppUrl(deviceId, plan, sellerPhone, deviceModel))
    }

    /**
     * يفتح محادثة واتساب (أو واتساب للأعمال) موجّهة إلى رقم البائع برسالة جاهزة،
     * وفي حال عدم تثبيت واتساب ينتقل بسلاسة إلى نافذة المشاركة دون تعطل التطبيق.
     */
    fun launchWhatsAppActivationRequest(
        context: Context,
        deviceId: String,
        plan: RequestedPlanOption,
        sellerPhone: String = SELLER_WHATSAPP_NUMBER
    ): WhatsAppLaunchResult {
        val cleanPhone = sanitizePhoneNumber(sellerPhone)
        val message = buildActivationMessage(deviceId, plan)
        val whatsAppUri = buildWhatsAppUri(deviceId, plan, cleanPhone)

        // المحاولة الأولى: فتح تطبيق واتساب الرسمي مباشرة
        if (tryStartWhatsAppPackage(context, whatsAppUri, WHATSAPP_PACKAGE_NAME)) {
            return WhatsAppLaunchResult.OPENED_WHATSAPP
        }

        // المحاولة الثانية: فتح تطبيق واتساب للأعمال (WhatsApp Business)
        if (tryStartWhatsAppPackage(context, whatsAppUri, WHATSAPP_BUSINESS_PACKAGE_NAME)) {
            return WhatsAppLaunchResult.OPENED_WHATSAPP_BUSINESS
        }

        // المحاولة الثالثة: الانتقال بسلاسة إلى نافذة المشاركة إذا لم يكن واتساب مثبتاً
        val shareBody = if (cleanPhone.isNotEmpty()) {
            "$message\n\nرقم واتساب البائع: +$cleanPhone"
        } else {
            message
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "طلب تفعيل $APP_DISPLAY_NAME")
            putExtra(Intent.EXTRA_TEXT, shareBody)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        val openedShareSheet = runCatching {
            val chooser = Intent.createChooser(shareIntent, "إرسال طلب التفعيل عبر واتساب أو تطبيق آخر").apply {
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)

        return if (openedShareSheet) {
            WhatsAppLaunchResult.OPENED_SHARE_SHEET
        } else {
            WhatsAppLaunchResult.FAILED
        }
    }

    private fun tryStartWhatsAppPackage(
        context: Context,
        uri: Uri,
        packageName: String
    ): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(packageName)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun buildReadableDeviceModel(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        return when {
            manufacturer.isBlank() -> model
            model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "$manufacturer $model"
        }.trim()
    }
}
