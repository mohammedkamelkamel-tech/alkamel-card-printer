package com.alkamel.cardprinter.ui.activation

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.alkamel.cardprinter.data.license.DeviceIdGenerator

/**
 * خيارات باقة الترخيص التي يختارها المشتري عند إرسال طلب التفعيل عبر Gmail.
 */
enum class RequestedPlanOption(
    val arabicTitle: String,
    val arabicSubtitle: String,
    val emailPlanLabel: String
) {
    LIFETIME(
        arabicTitle = "ترخيص مدى الحياة",
        arabicSubtitle = "تفعيل دائم للجهاز بدون تاريخ انتهاء",
        emailPlanLabel = "مدى الحياة (LIFETIME)"
    ),
    EXPIRING(
        arabicTitle = "اشتراك بمدة محددة",
        arabicSubtitle = "تفعيل لمدة زمنية محددة حسب الاتفاق",
        emailPlanLabel = "اشتراك بمدة محددة (EXPIRING)"
    )
}

/**
 * مساعد إرسال طلب التفعيل عبر تطبيق البريد الإلكتروني (Gmail) مباشرة من جهاز المستخدم
 * دون حفظ أي كلمات مرور بريدية أو بيانات SMTP داخل التطبيق.
 */
object ActivationEmailHelper {

    /**
     * البريد الإلكتروني العام للبائع لاستقبال طلبات التفعيل (بدون أي كلمة مرور داخل التطبيق).
     */
    const val SELLER_GMAIL_ADDRESS: String = "mohammedkamel.kamel@gmail.com"
    private const val GMAIL_PACKAGE_NAME: String = "com.google.android.gm"

    fun buildActivationEmailSubject(
        deviceId: String,
        plan: RequestedPlanOption
    ): String {
        val normalizedId = DeviceIdGenerator.normalizeDeviceId(deviceId)
        return "طلب تفعيل الكامل-طباعة الكروت | ${plan.arabicTitle} | $normalizedId"
    }

    fun buildActivationEmailBody(
        deviceId: String,
        plan: RequestedPlanOption,
        deviceModel: String = buildReadableDeviceModel()
    ): String {
        val normalizedId = DeviceIdGenerator.normalizeDeviceId(deviceId)
        return buildString {
            appendLine("السلام عليكم ورحمة الله وبركاته،")
            appendLine()
            appendLine("أرغب في تفعيل تطبيق «الكامل-طباعة الكروت» على جهازي، وفيما يلي بيانات التفعيل:")
            appendLine()
            appendLine("• معرّف الجهاز (Device ID): $normalizedId")
            appendLine("• نوع الباقة المطلوبة: ${plan.emailPlanLabel}")
            appendLine("• معرّف الحزمة: ${DeviceIdGenerator.APP_PACKAGE_ID}")
            if (deviceModel.isNotBlank()) {
                appendLine("• طراز الجهاز: $deviceModel")
            }
            appendLine()
            appendLine("يرجى تزويدي بكود التفعيل المرتبط بمعرّف الجهاز أعلاه، وشكراً لكم.")
        }
    }

    fun buildMailtoUri(
        deviceId: String,
        plan: RequestedPlanOption,
        sellerEmail: String = SELLER_GMAIL_ADDRESS
    ): Uri {
        val subject = buildActivationEmailSubject(deviceId, plan)
        val body = buildActivationEmailBody(deviceId, plan)
        val encodedUri = "mailto:${Uri.encode(sellerEmail.trim())}" +
            "?subject=${Uri.encode(subject)}" +
            "&body=${Uri.encode(body)}"
        return Uri.parse(encodedUri)
    }

    /**
     * يفتح تطبيق Gmail (أو تطبيق البريد الافتراضي في حال عدم تثبيت Gmail) برسالة جاهزة
     * تحتوي على معرّف الجهاز ونوع الباقة المطلوبة.
     *
     * @return `true` إذا تم فتح تطبيق البريد بنجاح، و`false` إذا لم يتوفر تطبيق بريد على الجهاز.
     */
    fun launchGmailActivationRequest(
        context: Context,
        deviceId: String,
        plan: RequestedPlanOption,
        sellerEmail: String = SELLER_GMAIL_ADDRESS
    ): Boolean {
        val subject = buildActivationEmailSubject(deviceId, plan)
        val body = buildActivationEmailBody(deviceId, plan)
        val mailtoUri = buildMailtoUri(deviceId, plan, sellerEmail)

        val baseIntent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(sellerEmail.trim()))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        // المحاولة الأولى: فتح تطبيق Gmail مباشرة
        val gmailIntent = Intent(baseIntent).apply {
            setPackage(GMAIL_PACKAGE_NAME)
        }
        val openedGmail = runCatching {
            context.startActivity(gmailIntent)
            true
        }.getOrDefault(false)
        if (openedGmail) return true

        // المحاولة الثانية: فتح أي تطبيق بريد إلكتروني متوفر عبر mailto
        val openedMailClient = runCatching {
            val chooser = Intent.createChooser(baseIntent, "إرسال طلب التفعيل عبر البريد الإلكتروني").apply {
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
        if (openedMailClient) return true

        // المحاولة الثالثة: fallback عام عبر ACTION_SEND بنوع message/rfc822
        val fallbackSendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "message/rfc822"
            putExtra(Intent.EXTRA_EMAIL, arrayOf(sellerEmail.trim()))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return runCatching {
            context.startActivity(
                Intent.createChooser(fallbackSendIntent, "إرسال طلب التفعيل عبر Gmail")
            )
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
