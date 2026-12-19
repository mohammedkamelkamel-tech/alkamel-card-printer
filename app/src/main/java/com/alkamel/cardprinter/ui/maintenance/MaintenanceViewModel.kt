package com.alkamel.cardprinter.ui.maintenance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alkamel.cardprinter.data.mikrotik.MaintenanceInstallResult
import com.alkamel.cardprinter.data.mikrotik.MaintenanceRunResult
import com.alkamel.cardprinter.data.mikrotik.MikrotikCredentials
import com.alkamel.cardprinter.data.mikrotik.MikrotikMaintenanceManager
import com.alkamel.cardprinter.data.mikrotik.RouterMaintenancePresence
import com.alkamel.cardprinter.data.session.ActiveSession
import com.alkamel.cardprinter.data.session.LocalSessionHolder
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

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
    val isCheckingPresence: Boolean = false,
    val activeStepMessage: String = "",
    val presence: RouterMaintenancePresence? = null,
    val statusMessage: String? = null,
    val statusTone: MaintenanceFeedbackTone = MaintenanceFeedbackTone.INFO,
    val snackbarMessage: String? = null
)

class MaintenanceViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(MaintenanceUiState())
    val uiState: StateFlow<MaintenanceUiState> = _uiState.asStateFlow()

    private var activeRouterKey: String? = null
    private var lastCheckedRouterKey: String? = null
    private var presenceCheckJob: Job? = null

    init {
        viewModelScope.launch {
            LocalSessionHolder.activeSession.collect { session ->
                val hostLabel = if (session != null && session.hostAddress.isNotBlank()) {
                    "${session.hostAddress}:${session.port}"
                } else {
                    ""
                }
                val newRouterKey = buildRouterKey(session)
                val routerChanged = newRouterKey != activeRouterKey
                if (routerChanged) {
                    activeRouterKey = newRouterKey
                    lastCheckedRouterKey = null
                    presenceCheckJob?.cancel()
                    presenceCheckJob = null
                }
                _uiState.update { current ->
                    current.copy(
                        networkName = session?.networkName?.ifBlank { hostLabel } ?: "غير متصل",
                        hostPortLabel = hostLabel,
                        activeUser = session?.username.orEmpty(),
                        hasConfiguredRouter = session?.hasConfiguredRouter == true,
                        isConnectedToMikrotik = session?.isConnectedToMikrotik == true,
                        presence = if (routerChanged) null else current.presence,
                        isCheckingPresence = if (routerChanged) false else current.isCheckingPresence,
                        statusMessage = if (routerChanged && !current.isBusy) null else current.statusMessage
                    )
                }
                if (routerChanged && _uiState.value.selectedTab == MaintenanceTab.INSTALL_COMMANDS) {
                    refreshPresenceIfNeeded()
                }
            }
        }
    }

    fun selectTab(tab: MaintenanceTab) {
        _uiState.update { current ->
            if (current.selectedTab == tab) {
                current
            } else {
                current.copy(
                    selectedTab = tab,
                    statusMessage = if (current.isBusy) current.statusMessage else null
                )
            }
        }
        if (tab == MaintenanceTab.INSTALL_COMMANDS) {
            refreshPresenceIfNeeded()
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    /**
     * Performs a single strictly read-only presence check (`/system/scheduler/print` & `/system/script/print`)
     * when opening the «إضافة أوامر الصيانة لروتر» tab so the user immediately sees accurate live status.
     * Never mutates the router and never runs in Offline View Mode.
     */
    fun refreshPresenceIfNeeded() {
        if (_uiState.value.isBusy || _uiState.value.isCheckingPresence) return
        val session = LocalSessionHolder.activeSession.value ?: return
        if (session.isOfflineMode || !session.hasConfiguredRouter) return
        val routerKey = buildRouterKey(session) ?: return
        if (lastCheckedRouterKey == routerKey && _uiState.value.presence != null) return

        val credentials = session.toCredentials()
        if (MikrotikMaintenanceManager.validateCredentials(credentials) != null) return

        presenceCheckJob?.cancel()
        presenceCheckJob = viewModelScope.launch {
            _uiState.update { it.copy(isCheckingPresence = true) }
            val result = MikrotikMaintenanceManager.checkCommandsPresence(credentials)
            result.onSuccess { presence ->
                if (activeRouterKey == routerKey) {
                    lastCheckedRouterKey = routerKey
                    _uiState.update { current ->
                        current.copy(
                            isCheckingPresence = false,
                            presence = presence
                        )
                    }
                }
            }.onFailure {
                if (activeRouterKey == routerKey) {
                    _uiState.update { it.copy(isCheckingPresence = false) }
                }
            }
        }
    }

    /**
     * Synchronous local validation before opening the «الصيانة الآن» confirmation dialog.
     * Sends ZERO commands to the router.
     */
    fun verifyRouterReadyForMaintenance(): Boolean {
        if (_uiState.value.isBusy) return false
        val (_, validationError) = resolveValidatedCredentials(LocalSessionHolder.activeSession.value)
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
        val session = LocalSessionHolder.activeSession.value
        val (credentials, validationError) = resolveValidatedCredentials(session)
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

        if (!tryAcquireBusy("جارٍ الاتصال بالراوتر والتحقق من الأوامر...")) return
        presenceCheckJob?.cancel()
        presenceCheckJob = null
        val routerKey = buildRouterKey(session)

        viewModelScope.launch {
            when (
                val result = MikrotikMaintenanceManager.installMaintenanceCommandsOnce(
                    credentials = credentials,
                    onStatusStep = { step ->
                        _uiState.update { it.copy(activeStepMessage = step) }
                    }
                )
            ) {
                is MaintenanceInstallResult.AlreadyExists -> {
                    lastCheckedRouterKey = routerKey
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            isCheckingPresence = false,
                            activeStepMessage = "",
                            presence = result.presence,
                            statusMessage = result.message,
                            statusTone = MaintenanceFeedbackTone.INFO,
                            snackbarMessage = result.message
                        )
                    }
                }
                is MaintenanceInstallResult.Installed -> {
                    lastCheckedRouterKey = routerKey
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            isCheckingPresence = false,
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
                            isCheckingPresence = false,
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
        val session = LocalSessionHolder.activeSession.value
        val (credentials, validationError) = resolveValidatedCredentials(session)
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

        if (!tryAcquireBusy("جارٍ الاتصال بالراوتر لبدء الصيانة...")) return
        presenceCheckJob?.cancel()
        presenceCheckJob = null
        val routerKey = buildRouterKey(session)

        viewModelScope.launch {
            when (
                val result = MikrotikMaintenanceManager.runMaintenanceNow(
                    credentials = credentials,
                    onStatusStep = { step ->
                        _uiState.update { it.copy(activeStepMessage = step) }
                    }
                )
            ) {
                is MaintenanceRunResult.Success -> {
                    lastCheckedRouterKey = routerKey
                    val verifiedPresence = result.presence ?: RouterMaintenancePresence(
                        schedulerExists = true,
                        scriptExists = true
                    )
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            isCheckingPresence = false,
                            activeStepMessage = "",
                            presence = verifiedPresence,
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
                            isCheckingPresence = false,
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

    private fun tryAcquireBusy(stepMessage: String): Boolean {
        while (true) {
            val current = _uiState.value
            if (current.isBusy) return false
            val next = current.copy(
                isBusy = true,
                isCheckingPresence = false,
                activeStepMessage = stepMessage,
                statusMessage = null
            )
            if (_uiState.compareAndSet(current, next)) return true
        }
    }

    private fun resolveValidatedCredentials(
        session: ActiveSession?
    ): Pair<MikrotikCredentials?, String?> {
        if (session == null) {
            return null to "لا يوجد راوتر مايكروتيك متصل حالياً. يرجى تسجيل الدخول إلى الراوتر أولاً."
        }
        if (session.isOfflineMode) {
            return null to "التطبيق يعمل حالياً في وضع العرض بدون اتصال. يرجى تسجيل الدخول المباشر إلى راوتر المايكروتيك أولاً."
        }
        val credentials = session.toCredentials()
        val error = MikrotikMaintenanceManager.validateCredentials(credentials)
        return if (error != null) null to error else credentials to null
    }

    private fun buildRouterKey(session: ActiveSession?): String? {
        if (session == null || session.isOfflineMode || session.hostAddress.isBlank()) return null
        return "${session.hostAddress.trim().lowercase(Locale.US)}:${session.port}:${session.username.trim()}"
    }

    override fun onCleared() {
        presenceCheckJob?.cancel()
        presenceCheckJob = null
        super.onCleared()
    }
}
