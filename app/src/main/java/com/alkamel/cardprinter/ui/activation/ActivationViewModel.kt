package com.alkamel.cardprinter.ui.activation

import androidx.lifecycle.ViewModel
import com.alkamel.cardprinter.data.license.LicenseManager
import com.alkamel.cardprinter.data.license.LicenseMessages
import com.alkamel.cardprinter.data.license.LicenseVerificationResult
import com.alkamel.cardprinter.data.license.LocalLicenseStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ActivationUiState(
    val deviceId: String = "",
    val selectedPlan: RequestedPlanOption = RequestedPlanOption.LIFETIME,
    val activationCodeInput: String = "",
    val licenseStatus: LocalLicenseStatus = LocalLicenseStatus.NotActivated,
    val expiredBannerMessage: String? = null,
    val expiredDateIso: String? = null,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
    val isVerifying: Boolean = false
)

class ActivationViewModel(
    private val licenseManager: LicenseManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ActivationUiState(deviceId = licenseManager.getDeviceId())
    )
    val uiState: StateFlow<ActivationUiState> = _uiState.asStateFlow()

    init {
        refreshLicenseStatus()
    }

    fun refreshLicenseStatus() {
        val deviceId = licenseManager.getDeviceId()
        val status = licenseManager.checkLicenseStatus()
        _uiState.update { current ->
            when (status) {
                is LocalLicenseStatus.Expired -> current.copy(
                    deviceId = deviceId,
                    licenseStatus = status,
                    expiredBannerMessage = status.message,
                    expiredDateIso = status.expiryDateIso
                )

                is LocalLicenseStatus.InvalidOrTampered -> current.copy(
                    deviceId = deviceId,
                    licenseStatus = status,
                    expiredBannerMessage = null,
                    expiredDateIso = null,
                    errorMessage = status.message
                )

                is LocalLicenseStatus.Active -> current.copy(
                    deviceId = deviceId,
                    licenseStatus = status,
                    expiredBannerMessage = null,
                    expiredDateIso = status.record.expiryDateIso,
                    errorMessage = null
                )

                is LocalLicenseStatus.NotActivated -> current.copy(
                    deviceId = deviceId,
                    licenseStatus = status,
                    expiredBannerMessage = null,
                    expiredDateIso = null
                )
            }
        }
    }

    fun onSelectPlan(plan: RequestedPlanOption) {
        _uiState.update { it.copy(selectedPlan = plan) }
    }

    fun onActivationCodeChange(value: String) {
        _uiState.update { it.copy(activationCodeInput = value, errorMessage = null) }
    }

    fun onPasteActivationCode(pastedText: String) {
        val cleaned = pastedText.trim()
        if (cleaned.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    activationCodeInput = cleaned,
                    errorMessage = null,
                    snackbarMessage = "تم لصق كود التفعيل."
                )
            }
        }
    }

    fun onDeviceIdCopied() {
        _uiState.update { it.copy(snackbarMessage = "تم نسخ معرّف الجهاز بنجاح.") }
    }

    fun onWhatsAppLaunchFinished(result: WhatsAppLaunchResult) {
        when (result) {
            WhatsAppLaunchResult.OPENED_WHATSAPP,
            WhatsAppLaunchResult.OPENED_WHATSAPP_BUSINESS -> {
                _uiState.update { it.copy(errorMessage = null) }
            }

            WhatsAppLaunchResult.OPENED_SHARE_SHEET -> {
                _uiState.update {
                    it.copy(
                        errorMessage = null,
                        snackbarMessage = "تطبيق واتساب غير مثبت على هذا الجهاز؛ تم فتح نافذة المشاركة لإرسال طلب التفعيل."
                    )
                }
            }

            WhatsAppLaunchResult.FAILED -> {
                val cleanPhone = ActivationWhatsAppHelper.sanitizePhoneNumber(
                    ActivationWhatsAppHelper.SELLER_WHATSAPP_NUMBER
                )
                val phoneHint = if (cleanPhone.isNotEmpty()) {
                    " وإرساله يدوياً عبر واتساب إلى الرقم: +$cleanPhone"
                } else {
                    " وإرساله يدوياً إلى البائع عبر واتساب."
                }
                _uiState.update {
                    it.copy(
                        errorMessage = "تطبيق واتساب غير مثبت على هذا الجهاز ولم يتم العثور على تطبيق مشاركة متاح. يمكنك نسخ معرّف الجهاز$phoneHint"
                    )
                }
            }
        }
    }

    fun clearSnackbarMessage() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun activateApplication(onActivated: () -> Unit) {
        val code = _uiState.value.activationCodeInput
        _uiState.update { it.copy(isVerifying = true, errorMessage = null) }

        val result = licenseManager.activate(code)
        when (result) {
            is LicenseVerificationResult.Valid -> {
                val updatedStatus = licenseManager.checkLicenseStatus()
                _uiState.update {
                    it.copy(
                        isVerifying = false,
                        licenseStatus = updatedStatus,
                        expiredBannerMessage = null,
                        expiredDateIso = result.expiryDateIso,
                        errorMessage = null,
                        snackbarMessage = "تم تفعيل التطبيق بنجاح."
                    )
                }
                onActivated()
            }

            is LicenseVerificationResult.Expired -> {
                _uiState.update {
                    it.copy(
                        isVerifying = false,
                        expiredBannerMessage = LicenseMessages.SUBSCRIPTION_EXPIRED,
                        expiredDateIso = result.expiryDateIso,
                        errorMessage = "${LicenseMessages.SUBSCRIPTION_EXPIRED} (تاريخ الانتهاء: ${result.expiryDateIso}). يرجى طلب كود تجديد."
                    )
                }
            }

            is LicenseVerificationResult.Invalid -> {
                _uiState.update {
                    it.copy(
                        isVerifying = false,
                        errorMessage = result.message
                    )
                }
            }
        }
    }
}
