package com.alkamel.cardprinter.data.mikrotik

import com.alkamel.cardprinter.data.local.model.PeriodSalesSummary

data class MikrotikCredentials(
    val host: String,
    val port: Int,
    val username: String,
    val password: String
)

data class MikrotikSystemStatus(
    val cpuLoadPercent: Int = 0,
    val activeConnectionsCount: Int = 0,
    val uptimeDisplay: String = "0m",
    val totalDownloadBytes: Long = 0L,
    val totalDownloadDisplay: String = "0 MB",
    val routerOsVersion: String = "",
    val boardName: String = "",
    val fetchedAtMillis: Long = System.currentTimeMillis()
)

data class MikrotikConnectionTestResult(
    val isConnected: Boolean,
    val systemStatus: MikrotikSystemStatus? = null,
    val errorMessage: String? = null
)

data class MikrotikSyncSummary(
    val systemStatus: MikrotikSystemStatus,
    val packagesSynced: Int,
    val cardsSynced: Int,
    val activeSessionsCount: Int,
    val salesSynced: Int = 0,
    val liveReportsMetrics: MikrotikLiveReportsMetrics? = null
)

data class MikrotikPushCardProgress(
    val processedCount: Int,
    val addedToRouterCount: Int,
    val failedCount: Int,
    val totalCount: Int,
    val percent: Int,
    val currentChunk: Int = 1,
    val totalChunks: Int = 1,
    val reconnectedCount: Int = 0
)

/**
 * Real-time traffic counters read directly from a MikroTik RouterOS VLAN interface
 * (/interface/vlan/print + /interface/print tx-byte & rx-byte).
 */
data class MikrotikVlanInterfaceTraffic(
    val interfaceName: String,
    val vlanId: String = "",
    val displayLabel: String = interfaceName,
    val parentInterface: String = "",
    val txBytes: Long = 0L,
    val rxBytes: Long = 0L,
    val isRunning: Boolean = true,
    val isDisabled: Boolean = false
) {
    val totalBytes: Long
        get() = txBytes.coerceAtLeast(0L) + rxBytes.coerceAtLeast(0L)
}

/**
 * Live metrics aggregated directly from MikroTik User Manager sessions,
 * active connections, VLAN interface counters, and payments (RouterOS v6 & v7) for Dashboard, Sales & Reports.
 */
data class MikrotikLiveReportsMetrics(
    val todayDownloadBytes: Long = 0L,
    val activeLiveDownloadBytes: Long = 0L,
    val todaySales: PeriodSalesSummary = PeriodSalesSummary(),
    val yesterdaySales: PeriodSalesSummary = PeriodSalesSummary(),
    val weeklySales: PeriodSalesSummary = PeriodSalesSummary(),
    val monthlySales: PeriodSalesSummary = PeriodSalesSummary(),
    val allTimeSales: PeriodSalesSummary = PeriodSalesSummary(),
    val vlanInterfaceTraffics: List<MikrotikVlanInterfaceTraffic> = emptyList(),
    val sessionsScannedCount: Int = 0,
    val paymentsScannedCount: Int = 0,
    val sourceNote: String = "",
    val fetchedAtMillis: Long = System.currentTimeMillis()
)
