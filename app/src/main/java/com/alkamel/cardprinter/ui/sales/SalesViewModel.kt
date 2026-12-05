package com.alkamel.cardprinter.ui.sales

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alkamel.cardprinter.data.local.entity.PrintSalesLogEntity
import com.alkamel.cardprinter.data.local.entity.effectiveOperationsCount
import com.alkamel.cardprinter.data.local.entity.normalizedDateKey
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

internal fun recalculateSalesState(state: SalesUiState): SalesUiState {
    val normalizedFrom = state.fromDate.trim().replace('/', '-')
    val normalizedTo = state.toDate.trim().replace('/', '-')

    val dateFiltered = if (state.isShowAllMode) {
        state.allLogs
    } else {
        state.allLogs.filter { log ->
            val logDate = log.normalizedDateKey()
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

    private var hasAutoSyncedToday = false

    init {
        viewModelScope.launch {
            combine(
                LocalSessionHolder.activeSession,
                repository.observeAllSalesLogs()
            ) { session, logs ->
                session to logs
            }.collect { (session, logs) ->
                val connected = session?.isConnectedToMikrotik == true
                var updatedState: SalesUiState? = null
                _uiState.update { current ->
                    // Strictly preserve the active date range (defaults to today on open).
                    // Never auto-switch to all-dates mode unless the user explicitly selects "عرض جميع التواريخ".
                    val next = recalculateSalesState(
                        current.copy(
                            isConnectedToMikrotik = connected,
                            allLogs = logs
                        )
                    )
                    updatedState = next
                    next
                }
                val snap = updatedState
                if (
                    snap != null &&
                    !hasAutoSyncedToday &&
                    !snap.isShowAllMode &&
                    snap.visibleLogs.isEmpty() &&
                    session?.hasConfiguredRouter == true &&
                    !snap.isSyncing
                ) {
                    hasAutoSyncedToday = true
                    syncSalesFromMikrotikInternal(silentError = false)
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
        var nextState: SalesUiState? = null
        _uiState.update { current ->
            val next = recalculateSalesState(
                current.copy(isShowAllMode = false)
            )
            nextState = next
            next
        }
        val snap = nextState
        val session = LocalSessionHolder.activeSession.value
        if (
            snap != null &&
            !snap.isShowAllMode &&
            snap.visibleLogs.isEmpty() &&
            session?.hasConfiguredRouter == true &&
            !snap.isSyncing
        ) {
            syncSalesFromMikrotik()
        }
    }

    fun showTodaySales() {
        val today = DateTimeUtils.todayDateKey()
        var nextState: SalesUiState? = null
        _uiState.update { current ->
            val next = recalculateSalesState(
                current.copy(
                    fromDate = today,
                    toDate = today,
                    isShowAllMode = false
                )
            )
            nextState = next
            next
        }
        val snap = nextState
        val session = LocalSessionHolder.activeSession.value
        if (
            snap != null &&
            snap.visibleLogs.isEmpty() &&
            session?.hasConfiguredRouter == true &&
            !snap.isSyncing
        ) {
            syncSalesFromMikrotik()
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
        syncSalesFromMikrotikInternal(silentError = false)
    }

    private fun syncSalesFromMikrotikInternal(silentError: Boolean) {
        val session = LocalSessionHolder.activeSession.value
        if (session == null || !session.hasConfiguredRouter) {
            if (!silentError) {
                _uiState.update { it.copy(errorMessage = "لا يوجد اتصال فعلي بسيرفر يوزر منجر.") }
            }
            return
        }
        if (_uiState.value.isSyncing) return
        val snapshot = _uiState.value
        val targetFrom = if (snapshot.isShowAllMode) null else snapshot.fromDate.takeIf { it.isNotBlank() }
        val targetTo = if (snapshot.isShowAllMode) null else snapshot.toDate.takeIf { it.isNotBlank() }
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true, errorMessage = null) }
            // Pass cards = emptyList() so MikrotikSyncManager loads lightweight CardSalesMeta instead of 47k full entities
            MikrotikSyncManager.fetchLiveReportsMetrics(
                credentials = session.toCredentials(),
                loadType = session.loadType,
                cards = emptyList(),
                packages = emptyList(),
                repository = repository,
                targetFromDateKey = targetFrom,
                targetToDateKey = targetTo
            ).onSuccess { metrics ->
                LocalSessionHolder.updateConnectionStatus(isConnected = true, errorMessage = null)
                LocalSessionHolder.updateLiveReportsMetrics(metrics)
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        statusMessage = "تم تحديث مبيعات يوزر منجر (${metrics.todaySales.totalCards} كرت اليوم • ${metrics.allTimeSales.totalCards} إجمالي)."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        errorMessage = if (silentError) it.errorMessage else {
                            err.localizedMessage ?: "تعذر تحديث مبيعات يوزر منجر من المايكروتيك."
                        }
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
