package com.alkamel.cardprinter.ui.maintenance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alkamel.cardprinter.data.mikrotik.MaintenanceInstallResult
import com.alkamel.cardprinter.data.mikrotik.MaintenanceRunResult
import com.alkamel.cardprinter.data.mikrotik.MikrotikMaintenanceManager
import com.alkamel.cardprinter.data.mikrotik.RouterMaintenancePresence
import com.alkamel.cardprinter.data.session.LocalSessionHolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class MaintenanceTab(val title: String) {
    RUN_NOW("الصيانة الآن"),
    INSTALL_COMMANDS("إضافة أوامر الصيانة لروتر")
}

enum class MaintenanceFeedbackTone {
    INFO,
    SUCCESS,
    WARNING,
    ERROR
}

data class MaintenanceUiState(
    val selectedTab: MaintenanceTab = MaintenanceTab.RUN_NOW,
    val networkName: String = "",
    val hostPortLabel: String = "",
    val activeUser: String = "",
    val hasConfiguredRouter: Boolean = false,
    val isConnectedToMikrotik: Boolean = false,
    val isBusy: Boolean = false,
    val activeStepMessage: String = "",
    val presence: RouterMaintenancePresence? = null,
    val statusMessage: String? = null,
    val statusTone: MaintenanceFeedbackTone = MaintenanceFeedbackTone.INFO,
    val snackbarMessage: String? = null
)

class MaintenanceViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(MaintenanceUiState())
    val uiState: StateFlow<MaintenanceUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            LocalSessionHolder.activeSession.collect { session ->
                val hostLabel = if (session != null && session.hostAddress.isNotBlank()) {
                    "${session.hostAddress}:${session.port}"
                } else {
                    ""
                }
                _uiState.update { current ->
                    current.copy(
                        networkName = session?.networkName?.ifBlank { hostLabel } ?: "غير متصل",
                        hostPortLabel = hostLabel,
                        activeUser = session?.username.orEmpty(),
                        hasConfiguredRouter = session?.hasConfiguredRouter == true,
                        isConnectedToMikrotik = session?.isConnectedToMikrotik == true
                    )
                }
            }
        }
    }

    fun selectTab(tab: MaintenanceTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun verifyRouterReadyForMaintenance(): Boolean {
        val session = LocalSessionHolder.activeSession.value
        val validationError = MikrotikMaintenanceManager.validateCredentials(session?.toCredentials())
        if (validationError != null) {
            _uiState.update {
                it.copy(
                    statusMessage = validationError,
                    statusTone = MaintenanceFeedbackTone.ERROR,
                    snackbarMessage = validationError
                )
            }
            return false
        }
        return true
    }

    fun installCommandsToRouter() {
        if (_uiState.value.isBusy) return
        val session = LocalSessionHolder.activeSession.value
        val credentials = session?.toCredentials()
        val validationError = MikrotikMaintenanceManager.validateCredentials(credentials)
        if (validationError != null || credentials == null) {
            val err = validationError ?: "لا يوجد راوتر مايكروتيك متصل حالياً. يرجى تسجيل الدخول إلى الراوتر أولاً."
            _uiState.update {
                it.copy(
                    statusMessage = err,
                    statusTone = MaintenanceFeedbackTone.ERROR,
                    snackbarMessage = err
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    activeStepMessage = "جارٍ الاتصال بالراوتر والتحقق من الأوامر...",
                    statusMessage = null
                )
            }

            when (
                val result = MikrotikMaintenanceManager.installMaintenanceCommandsOnce(
                    credentials = credentials,
                    onStatusStep = { step ->
                        _uiState.update { it.copy(activeStepMessage = step) }
                    }
                )
            ) {
                is MaintenanceInstallResult.AlreadyExists -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            activeStepMessage = "",
                            presence = result.presence,
                            statusMessage = result.message,
                            statusTone = MaintenanceFeedbackTone.INFO,
                            snackbarMessage = result.message
                        )
                    }
                }
                is MaintenanceInstallResult.Installed -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            activeStepMessage = "",
                            presence = result.presence,
                            statusMessage = result.message,
                            statusTone = MaintenanceFeedbackTone.SUCCESS,
                            snackbarMessage = result.message
                        )
                    }
                }
                is MaintenanceInstallResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            activeStepMessage = "",
                            statusMessage = result.errorMessage,
                            statusTone = MaintenanceFeedbackTone.ERROR,
                            snackbarMessage = result.errorMessage
                        )
                    }
                }
            }
        }
    }

    fun executeMaintenanceNow() {
        if (_uiState.value.isBusy) return
        val session = LocalSessionHolder.activeSession.value
        val credentials = session?.toCredentials()
        val validationError = MikrotikMaintenanceManager.validateCredentials(credentials)
        if (validationError != null || credentials == null) {
            val err = validationError ?: "لا يوجد راوتر مايكروتيك متصل حالياً. يرجى تسجيل الدخول إلى الراوتر أولاً."
            _uiState.update {
                it.copy(
                    statusMessage = err,
                    statusTone = MaintenanceFeedbackTone.ERROR,
                    snackbarMessage = err
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    activeStepMessage = "جارٍ الاتصال بالراوتر لبدء الصيانة...",
                    statusMessage = null
                )
            }

            when (
                val result = MikrotikMaintenanceManager.runMaintenanceNow(
                    credentials = credentials,
                    onStatusStep = { step ->
                        _uiState.update { it.copy(activeStepMessage = step) }
                    }
                )
            ) {
                is MaintenanceRunResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            activeStepMessage = "",
                            presence = RouterMaintenancePresence(
                                schedulerExists = true,
                                scriptExists = true
                            ),
                            statusMessage = result.message,
                            statusTone = MaintenanceFeedbackTone.SUCCESS,
                            snackbarMessage = result.message
                        )
                    }
                }
                is MaintenanceRunResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            activeStepMessage = "",
                            statusMessage = result.errorMessage,
                            statusTone = MaintenanceFeedbackTone.ERROR,
                            snackbarMessage = result.errorMessage
                        )
                    }
                }
            }
        }
    }
}
