package com.alkamel.cardprinter.ui.sales

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alkamel.cardprinter.data.local.entity.PrintSalesLogEntity
import com.alkamel.cardprinter.data.local.entity.effectiveOperationsCount
import com.alkamel.cardprinter.data.local.util.DateTimeUtils
import com.alkamel.cardprinter.data.mikrotik.MikrotikSyncManager
import com.alkamel.cardprinter.data.repository.CardPrinterRepository
import com.alkamel.cardprinter.data.session.LocalSessionHolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SalesFilterKind {
    ALL,
    VLAN,
    PACKAGE
}

data class SalesFilterOption(
    val kind: SalesFilterKind = SalesFilterKind.ALL,
    val value: String = "",
    val label: String = "الكل"
) {
    companion object {
        val ALL = SalesFilterOption(SalesFilterKind.ALL, "", "الكل")
    }
}

data class SalesUiState(
    val fromDate: String = DateTimeUtils.todayDateKey(),
    val toDate: String = DateTimeUtils.todayDateKey(),
    val isShowAllMode: Boolean = false,
    val selectedFilter: SalesFilterOption = SalesFilterOption.ALL,
    val availableFilters: List<SalesFilterOption> = listOf(SalesFilterOption.ALL),
    val allLogs: List<PrintSalesLogEntity> = emptyList(),
    val visibleLogs: List<PrintSalesLogEntity> = emptyList(),
    val totalAmount: Double = 0.0,
    val totalCardsCount: Int = 0,
    val totalOperationsCount: Int = 0,
    val isConnectedToMikrotik: Boolean = false,
    val isSyncing: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

internal fun normalizeSalesDateKey(rawDateKey: String, createdAtMillis: Long): String {
    val clean = rawDateKey.trim().replace('/', '-')
    if (clean.length >= 10 && clean[4] == '-' && clean[7] == '-') {
        return clean.substring(0, 10)
    }
    return DateTimeUtils.formatDateKey(createdAtMillis)
}

internal fun recalculateSalesState(state: SalesUiState): SalesUiState {
    val normalizedFrom = state.fromDate.trim().replace('/', '-')
    val normalizedTo = state.toDate.trim().replace('/', '-')

    val dateFiltered = if (state.isShowAllMode) {
        state.allLogs
    } else {
        state.allLogs.filter { log ->
            val logDate = normalizeSalesDateKey(log.dateKey, log.createdAt)
            val afterFrom = normalizedFrom.isBlank() || logDate >= normalizedFrom
            val beforeTo = normalizedTo.isBlank() || logDate <= normalizedTo
            afterFrom && beforeTo
        }
    }

    // Build dropdown options from the active date-scoped records (fallback to allLogs if current date has no rows yet)
    val filterSource = if (dateFiltered.isNotEmpty()) dateFiltered else state.allLogs

    val distinctVlans = filterSource
        .map { it.connectionVlan.trim() }
        .filter { it.isNotBlank() && it != "-" }
        .distinct()
        .sorted()
        .map { SalesFilterOption(SalesFilterKind.VLAN, it, it) }

    val distinctPackages = filterSource
        .map { it.packageName.trim() }
        .filter { it.isNotBlank() && it != "-" }
        .distinct()
        .sorted()
        .map { SalesFilterOption(SalesFilterKind.PACKAGE, it, it) }

    val options = buildList {
        add(SalesFilterOption.ALL)
        addAll(distinctVlans)
        addAll(distinctPackages)
    }

    val activeFilter = if (
        state.selectedFilter.kind == SalesFilterKind.ALL ||
        options.any { it.kind == state.selectedFilter.kind && it.value == state.selectedFilter.value }
    ) {
        state.selectedFilter
    } else {
        SalesFilterOption.ALL
    }

    val filtered = when (activeFilter.kind) {
        SalesFilterKind.ALL -> dateFiltered
        SalesFilterKind.VLAN -> dateFiltered.filter {
            it.connectionVlan.trim().equals(activeFilter.value, ignoreCase = true)
        }
        SalesFilterKind.PACKAGE -> dateFiltered.filter {
            it.packageName.trim().equals(activeFilter.value, ignoreCase = true)
        }
    }

    return state.copy(
        fromDate = normalizedFrom,
        toDate = normalizedTo,
        availableFilters = options,
        selectedFilter = activeFilter,
        visibleLogs = filtered,
        totalAmount = filtered.sumOf { it.totalAmount },
        totalCardsCount = filtered.sumOf { it.cardsCount },
        totalOperationsCount = filtered.sumOf { it.effectiveOperationsCount() }
    )
}

class SalesViewModel(
    private val repository: CardPrinterRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SalesUiState())
    val uiState: StateFlow<SalesUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                LocalSessionHolder.activeSession,
                repository.observeAllSalesLogs()
            ) { session, logs ->
                (session?.isConnectedToMikrotik == true) to logs
            }.collect { (connected, logs) ->
                _uiState.update { current ->
                    // Strictly preserve the active date range (defaults to today on open).
                    // Never auto-switch to all-dates mode unless the user explicitly selects "عرض جميع التواريخ".
                    recalculateSalesState(
                        current.copy(
                            isConnectedToMikrotik = connected,
                            allLogs = logs
                        )
                    )
                }
            }
        }
    }

    fun onFromDateChange(value: String) {
        _uiState.update { current ->
            val clean = value.trim().replace('/', '-')
            val adjustedTo = if (clean.isNotBlank() && current.toDate.isNotBlank() && clean > current.toDate) {
                clean
            } else {
                current.toDate
            }
            recalculateSalesState(
                current.copy(
                    fromDate = clean,
                    toDate = adjustedTo,
                    isShowAllMode = false
                )
            )
        }
    }

    fun onToDateChange(value: String) {
        _uiState.update { current ->
            val clean = value.trim().replace('/', '-')
            val adjustedFrom = if (clean.isNotBlank() && current.fromDate.isNotBlank() && clean < current.fromDate) {
                clean
            } else {
                current.fromDate
            }
            recalculateSalesState(
                current.copy(
                    fromDate = adjustedFrom,
                    toDate = clean,
                    isShowAllMode = false
                )
            )
        }
    }

    fun onFilterSelected(option: SalesFilterOption) {
        _uiState.update { current ->
            recalculateSalesState(current.copy(selectedFilter = option))
        }
    }

    fun clearMessages() = _uiState.update { it.copy(statusMessage = null, errorMessage = null) }

    fun applyDateRangeSearch() {
        _uiState.update { current ->
            recalculateSalesState(
                current.copy(isShowAllMode = false)
            )
        }
    }

    fun showTodaySales() {
        val today = DateTimeUtils.todayDateKey()
        _uiState.update { current ->
            recalculateSalesState(
                current.copy(
                    fromDate = today,
                    toDate = today,
                    isShowAllMode = false
                )
            )
        }
    }

    fun showAllSales() {
        _uiState.update { current ->
            recalculateSalesState(
                current.copy(
                    isShowAllMode = true,
                    selectedFilter = SalesFilterOption.ALL
                )
            )
        }
    }

    fun syncSalesFromMikrotik() {
        val session = LocalSessionHolder.activeSession.value
        if (session == null || !session.hasConfiguredRouter) {
            _uiState.update { it.copy(errorMessage = "لا يوجد اتصال فعلي بسيرفر يوزر منجر.") }
            return
        }
        if (_uiState.value.isSyncing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true, errorMessage = null) }
            val cards = repository.getAllCardsOnce()
            val packages = repository.getAllPackagesOnce()
            MikrotikSyncManager.fetchLiveReportsMetrics(
                credentials = session.toCredentials(),
                loadType = session.loadType,
                cards = cards,
                packages = packages,
                repository = repository
            ).onSuccess { metrics ->
                LocalSessionHolder.updateConnectionStatus(isConnected = true, errorMessage = null)
                LocalSessionHolder.updateLiveReportsMetrics(metrics)
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        statusMessage = "تم تحديث مبيعات يوزر منجر (${metrics.todaySales.totalCards} اليوم • ${metrics.allTimeSales.totalCards} إجمالي)."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        errorMessage = err.localizedMessage ?: "تعذر تحديث مبيعات يوزر منجر من المايكروتيك."
                    )
                }
            }
        }
    }

    fun deleteSaleLog(logId: Long) {
        viewModelScope.launch {
            repository.deleteSalesLog(logId)
        }
    }
}
