package com.alkamel.cardprinter.data.session

import com.alkamel.cardprinter.data.local.model.NetworkLoadType
import com.alkamel.cardprinter.data.mikrotik.MikrotikCredentials
import com.alkamel.cardprinter.data.mikrotik.MikrotikLiveReportsMetrics
import com.alkamel.cardprinter.data.mikrotik.MikrotikSyncManager
import com.alkamel.cardprinter.data.mikrotik.MikrotikSystemStatus
import com.alkamel.cardprinter.data.mikrotik.MikrotikVlanInterfaceTraffic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ActiveSession(
    val networkName: String = "",
    val hostAddress: String = "",
    val port: Int = 8728,
    val username: String = "",
    val password: String = "",
    val loadType: NetworkLoadType = NetworkLoadType.LOAD_USER_MANAGER,
    val isConnectedToMikrotik: Boolean = false,
    val isOfflineMode: Boolean = false,
    val connectionError: String? = null,
    val systemStatus: MikrotikSystemStatus? = null,
    val shouldPromptFastSessionLoad: Boolean = false
) {
    fun toCredentials(): MikrotikCredentials = MikrotikCredentials(
        host = hostAddress,
        port = port,
        username = username,
        password = password
    )

    val hasConfiguredRouter: Boolean
        get() = hostAddress.isNotBlank() && !isOfflineMode
}

object LocalSessionHolder {
    private val _activeSession = MutableStateFlow<ActiveSession?>(null)
    val activeSession: StateFlow<ActiveSession?> = _activeSession.asStateFlow()

    private val _liveReportsMetrics = MutableStateFlow<MikrotikLiveReportsMetrics?>(null)
    val liveReportsMetrics: StateFlow<MikrotikLiveReportsMetrics?> = _liveReportsMetrics.asStateFlow()

    private val _liveVlanTraffics = MutableStateFlow<List<MikrotikVlanInterfaceTraffic>>(emptyList())
    val liveVlanTraffics: StateFlow<List<MikrotikVlanInterfaceTraffic>> = _liveVlanTraffics.asStateFlow()

    fun setSession(session: ActiveSession) {
        MikrotikSyncManager.closeTelemetryConnection()
        _activeSession.value = session
        _liveVlanTraffics.value = emptyList()
    }

    fun updateConnectionStatus(
        isConnected: Boolean,
        systemStatus: MikrotikSystemStatus? = null,
        errorMessage: String? = null,
        clearSystemStatus: Boolean = false
    ) {
        _activeSession.value = _activeSession.value?.copy(
            isConnectedToMikrotik = isConnected,
            systemStatus = when {
                systemStatus != null -> systemStatus
                clearSystemStatus -> null
                else -> _activeSession.value?.systemStatus
            },
            connectionError = errorMessage
        )
    }

    fun updateLiveReportsMetrics(metrics: MikrotikLiveReportsMetrics?) {
        _liveReportsMetrics.value = metrics
        if (metrics != null && metrics.vlanInterfaceTraffics.isNotEmpty()) {
            _liveVlanTraffics.value = metrics.vlanInterfaceTraffics
        }
    }

    fun updateLiveVlanTraffics(traffics: List<MikrotikVlanInterfaceTraffic>) {
        _liveVlanTraffics.value = traffics
    }

    fun markFastSessionPromptHandled() {
        _activeSession.value = _activeSession.value?.copy(shouldPromptFastSessionLoad = false)
    }

    fun clearSession() {
        MikrotikSyncManager.closeTelemetryConnection()
        _activeSession.value = null
        _liveReportsMetrics.value = null
        _liveVlanTraffics.value = emptyList()
    }
}
