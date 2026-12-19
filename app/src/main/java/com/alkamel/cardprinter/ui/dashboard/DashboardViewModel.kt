package com.alkamel.cardprinter.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alkamel.cardprinter.data.local.model.CardCountsSummary
import com.alkamel.cardprinter.data.local.model.ComprehensiveSalesReport
import com.alkamel.cardprinter.data.local.model.NetworkDeviceCountsSummary
import com.alkamel.cardprinter.data.local.util.DateTimeUtils
import com.alkamel.cardprinter.data.mikrotik.MikrotikAuthenticationException
import com.alkamel.cardprinter.data.mikrotik.MikrotikSyncManager
import com.alkamel.cardprinter.data.repository.CardPrinterRepository
import com.alkamel.cardprinter.data.session.ActiveSession
import com.alkamel.cardprinter.data.session.LocalSessionHolder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DashboardUiState(
    val networkName: String = "",
    val hostPortLabel: String = "",
    val activeUser: String = "",
    val routerOsVersion: String = "",
    val isConnectedToMikrotik: Boolean = false,
    val connectionError: String? = null,
    val cpuPercent: Int? = null,
    val activeConnectionsCount: Int? = null,
    val uptimeDisplay: String? = null,
    val todayDownloadDisplay: String? = null,
    val lastLiveUpdateLabel: String = "",
    val isLiveRefreshing: Boolean = false,
    val totalCardsCount: Int = 0,
    val unusedCardsCount: Int = 0,
    val usedCardsCount: Int = 0,
    val expiredCardsCount: Int = 0,
    val packagesCount: Int = 0,
    val todaySalesAmount: Double = 0.0,
    val todaySalesCardsCount: Int = 0,
    val topSellingPackageName: String = "",
    val showFastSessionPrompt: Boolean = false,
    val isLoadingSessions: Boolean = false,
    val isSyncBarVisible: Boolean = false,
    val sessionLoadProgress: Int = 0,
    val sessionLoadLabel: String = "",
    val syncCompletionMessage: String? = null,
    val networkDevicesSummary: NetworkDeviceCountsSummary = NetworkDeviceCountsSummary()
)

class DashboardViewModel(
    private val repository: CardPrinterRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    private var livePollingJob: Job? = null
    private var todaySalesAutoSyncJob: Job? = null
    private var hasAutoSyncedTodaySales = false
    private var consecutiveTelemetryFailures = 0
    private var authFailureHalted = false
    private var lastAuthHaltedKey: String? = null

    init {
        viewModelScope.launch {
            combine(
                LocalSessionHolder.activeSession,
                repository.observeCardCounts(),
                repository.observePackageCount(),
                repository.observeComprehensiveSalesReport(),
                repository.observeNetworkDeviceCounts()
            ) { session, cardCounts, pkgCount, salesReport, networkDeviceCounts ->
                DashboardBundle(session, cardCounts, pkgCount, salesReport, networkDeviceCounts)
            }.collect { bundle ->
                val session = bundle.session
                val status = session?.systemStatus
                val connected = session?.isConnectedToMikrotik == true && status != null
                val hostLabel = if (session != null && session.hostAddress.isNotBlank()) {
                    "${session.hostAddress}:${session.port}"
                } else {
                    "غير محدد"
                }

                _uiState.update { current ->
                    current.copy(
                        networkName = session?.networkName?.ifBlank { hostLabel } ?: "غير متصل",
                        hostPortLabel = hostLabel,
                        activeUser = session?.username.orEmpty(),
                        routerOsVersion = status?.routerOsVersion.orEmpty(),
                        isConnectedToMikrotik = connected,
                        connectionError = session?.connectionError,
                        cpuPercent = status?.cpuLoadPercent,
                        activeConnectionsCount = status?.activeConnectionsCount,
                        uptimeDisplay = status?.uptimeDisplay,
                        todayDownloadDisplay = status?.totalDownloadDisplay,
                        lastLiveUpdateLabel = if (status != null) {
                            formatTimeShort(status.fetchedAtMillis)
                        } else {
                            ""
                        },
                        totalCardsCount = bundle.cardCounts.totalCount,
                        unusedCardsCount = bundle.cardCounts.unusedCount,
                        usedCardsCount = bundle.cardCounts.usedCount,
                        expiredCardsCount = bundle.cardCounts.expiredCount,
                        packagesCount = bundle.packagesCount,
                        todaySalesAmount = bundle.salesReport.today.totalAmount,
                        todaySalesCardsCount = bundle.salesReport.today.totalCards,
                        topSellingPackageName = bundle.salesReport.topSellingPackage?.packageName.orEmpty(),
                        showFastSessionPrompt = current.showFastSessionPrompt ||
                            (connected && session?.shouldPromptFastSessionLoad == true),
                        networkDevicesSummary = bundle.networkDevicesSummary
                    )
                }

                if (
                    connected &&
                    session != null &&
                    !session.isOfflineMode &&
                    session.hasConfiguredRouter &&
                    !hasAutoSyncedTodaySales &&
                    !_uiState.value.isLoadingSessions &&
                    todaySalesAutoSyncJob?.isActive != true &&
                    bundle.salesReport.today.totalCards == 0 &&
                    (bundle.cardCounts.totalCount > 0 || (status?.activeConnectionsCount ?: 0) > 0)
                ) {
                    hasAutoSyncedTodaySales = true
                    triggerBackgroundTodaySalesSync(session)
                }
            }
        }
    }

    private fun triggerBackgroundTodaySalesSync(session: ActiveSession) {
        todaySalesAutoSyncJob?.cancel()
        todaySalesAutoSyncJob = viewModelScope.launch {
            val today = DateTimeUtils.todayDateKey()
            MikrotikSyncManager.fetchLiveReportsMetrics(
                credentials = session.toCredentials(),
                loadType = session.loadType,
                cards = emptyList(),
                packages = emptyList(),
                repository = repository,
                targetFromDateKey = today,
                targetToDateKey = today
            ).onSuccess { metrics ->
                LocalSessionHolder.updateLiveReportsMetrics(metrics)
            }
        }
    }

    /**
     * Periodic read-only live polling over the persistent reusable telemetry connection while Dashboard is active.
     * - Never polls in Offline View Mode (`isOfflineMode == true`).
     * - Immediately halts automatic retries on RouterOS authentication refusal (`MikrotikAuthenticationException`)
     *   so the app NEVER triggers MikroTik Firewall anti-brute-force `add-src-to-address-list` rules.
     * - Uses clean exponential backoff (`5s -> 15s -> 30s -> 60s`) on transient transport drops.
     */
    fun startLivePolling() {
        if (livePollingJob?.isActive == true) return
        livePollingJob = viewModelScope.launch {
            while (isActive) {
                val session = LocalSessionHolder.activeSession.value
                val credKey = session?.let { "${it.hostAddress}:${it.port}:${it.username}:${it.password.hashCode()}" }
                if (credKey != lastAuthHaltedKey) {
                    authFailureHalted = false
                }
                if (session != null && session.hasConfiguredRouter && !session.isOfflineMode && !authFailureHalted) {
                    _uiState.update { it.copy(isLiveRefreshing = true) }
                    val res = MikrotikSyncManager.fetchLiveTelemetry(session.toCredentials())
                    res.onSuccess { status ->
                        consecutiveTelemetryFailures = 0
                        authFailureHalted = false
                        LocalSessionHolder.updateConnectionStatus(
                            isConnected = true,
                            systemStatus = status,
                            errorMessage = null
                        )
                    }.onFailure { err ->
                        val realErr = err.localizedMessage ?: "تعذر الاتصال بسيرفر المايكروتيك."
                        if (err is MikrotikAuthenticationException) {
                            authFailureHalted = true
                            lastAuthHaltedKey = credKey
                            consecutiveTelemetryFailures = 3
                            LocalSessionHolder.updateConnectionStatus(
                                isConnected = false,
                                systemStatus = null,
                                errorMessage = realErr,
                                clearSystemStatus = true
                            )
                        } else {
                            consecutiveTelemetryFailures++
                            if (consecutiveTelemetryFailures >= 3) {
                                LocalSessionHolder.updateConnectionStatus(
                                    isConnected = false,
                                    systemStatus = null,
                                    errorMessage = realErr,
                                    clearSystemStatus = true
                                )
                            } else {
                                _uiState.update { it.copy(connectionError = realErr) }
                            }
                        }
                    }
                    _uiState.update { it.copy(isLiveRefreshing = false) }
                }
                val nextDelay = when {
                    authFailureHalted || session?.isOfflineMode == true -> 15_000L
                    consecutiveTelemetryFailures <= 0 -> 5_000L
                    consecutiveTelemetryFailures == 1 -> 10_000L
                    consecutiveTelemetryFailures == 2 -> 20_000L
                    consecutiveTelemetryFailures == 3 -> 30_000L
                    else -> 60_000L
                }
                delay(nextDelay)
            }
        }
    }

    fun stopLivePolling() {
        livePollingJob?.cancel()
        livePollingJob = null
    }

    fun dismissFastSessionPrompt() {
        LocalSessionHolder.markFastSessionPromptHandled()
        _uiState.update { it.copy(showFastSessionPrompt = false) }
    }

    fun startFastSessionLoad() {
        LocalSessionHolder.markFastSessionPromptHandled()
        _uiState.update { it.copy(showFastSessionPrompt = false) }
        syncRealDataFromMikrotik()
    }

    fun refreshMikrotikNow() {
        authFailureHalted = false
        consecutiveTelemetryFailures = 0
        syncRealDataFromMikrotik()
    }

    fun clearSyncCompletionMessage() {
        _uiState.update { it.copy(syncCompletionMessage = null) }
    }

    private fun syncRealDataFromMikrotik() {
        val session = LocalSessionHolder.activeSession.value
        if (session == null || session.hostAddress.isBlank()) {
            _uiState.update {
                it.copy(
                    isConnectedToMikrotik = false,
                    isSyncBarVisible = false,
                    isLoadingSessions = false,
                    sessionLoadProgress = 0,
                    connectionError = "لا توجد بيانات اتصال بالمايكروتيك. يرجى تسجيل الدخول أولاً."
                )
            }
            return
        }
        if (_uiState.value.isLoadingSessions) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingSessions = true,
                    isSyncBarVisible = true,
                    sessionLoadProgress = 5,
                    sessionLoadLabel = "جاري الاتصال بسيرفر يوزر منجر...",
                    connectionError = null
                )
            }

            val result = MikrotikSyncManager.syncFromMikrotik(
                credentials = session.toCredentials(),
                loadType = session.loadType,
                repository = repository,
                onProgress = { percent, label ->
                    _uiState.update {
                        it.copy(
                            isSyncBarVisible = true,
                            sessionLoadProgress = percent,
                            sessionLoadLabel = label
                        )
                    }
                },
                onSystemStatusReady = { liveStatus ->
                    consecutiveTelemetryFailures = 0
                    LocalSessionHolder.updateConnectionStatus(
                        isConnected = true,
                        systemStatus = liveStatus,
                        errorMessage = null
                    )
                }
            )

            result.onSuccess { summary ->
                consecutiveTelemetryFailures = 0
                hasAutoSyncedTodaySales = true
                LocalSessionHolder.updateConnectionStatus(
                    isConnected = true,
                    systemStatus = summary.systemStatus,
                    errorMessage = null
                )
                LocalSessionHolder.updateLiveReportsMetrics(summary.liveReportsMetrics)
                val doneMsg = "تم تحديث يوزر منجر بالكامل (${summary.cardsSynced} كرت • ${summary.packagesSynced} باقة)"
                _uiState.update {
                    it.copy(
                        sessionLoadProgress = 100,
                        sessionLoadLabel = doneMsg
                    )
                }
                delay(350L)
                _uiState.update {
                    it.copy(
                        isLoadingSessions = false,
                        isSyncBarVisible = false,
                        sessionLoadProgress = 0,
                        sessionLoadLabel = "",
                        syncCompletionMessage = doneMsg
                    )
                }
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "تعذر إكمال مزامنة بيانات يوزر منجر من المايكروتيك."
                // Do not immediately wipe live gauges or kill polling; let telemetry verify actual connectivity
                _uiState.update {
                    it.copy(
                        isLoadingSessions = false,
                        isSyncBarVisible = false,
                        sessionLoadProgress = 0,
                        sessionLoadLabel = "",
                        connectionError = msg,
                        syncCompletionMessage = msg
                    )
                }
            }
        }
    }

    override fun onCleared() {
        stopLivePolling()
        todaySalesAutoSyncJob?.cancel()
        todaySalesAutoSyncJob = null
        super.onCleared()
    }

    private fun formatTimeShort(millis: Long): String {
        return SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(millis))
    }

    private data class DashboardBundle(
        val session: ActiveSession?,
        val cardCounts: CardCountsSummary,
        val packagesCount: Int,
        val salesReport: ComprehensiveSalesReport,
        val networkDevicesSummary: NetworkDeviceCountsSummary
    )
}
