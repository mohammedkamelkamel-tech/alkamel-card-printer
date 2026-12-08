package com.alkamel.cardprinter.ui.networkdevices

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alkamel.cardprinter.data.local.entity.NetworkDeviceEntity
import com.alkamel.cardprinter.data.local.entity.NetworkDevicePingLogEntity
import com.alkamel.cardprinter.data.local.model.DefaultDeviceLocationGroups
import com.alkamel.cardprinter.data.local.model.DeviceCheckMethod
import com.alkamel.cardprinter.data.local.model.DeviceConnectionStatus
import com.alkamel.cardprinter.data.local.model.NetworkDeviceCountsSummary
import com.alkamel.cardprinter.data.local.model.NetworkDeviceType
import com.alkamel.cardprinter.data.network.NetworkDeviceCheckResult
import com.alkamel.cardprinter.data.network.NetworkDeviceCredentialCipher
import com.alkamel.cardprinter.data.network.NetworkDevicePingEngine
import com.alkamel.cardprinter.data.repository.CardPrinterRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NetworkDeviceFormInput(
    val id: Long = 0L,
    val name: String,
    val ipAddress: String,
    val macAddress: String,
    val deviceType: NetworkDeviceType,
    val manufacturer: String,
    val locationGroup: String,
    val deviceNumber: String,
    val checkMethod: DeviceCheckMethod,
    val portText: String,
    val username: String,
    val password: String,
    val notes: String
)

data class NetworkDevicesUiState(
    val allDevices: List<NetworkDeviceEntity> = emptyList(),
    val filteredDevices: List<NetworkDeviceEntity> = emptyList(),
    val summary: NetworkDeviceCountsSummary = NetworkDeviceCountsSummary(),
    val availableGroups: List<String> = DefaultDeviceLocationGroups.ALL,
    val searchQuery: String = "",
    val selectedStatusFilter: DeviceConnectionStatus? = null,
    val selectedGroupFilter: String? = null,
    val checkingDeviceIds: Set<Long> = emptySet(),
    val isBatchChecking: Boolean = false,
    val batchCompletedCount: Int = 0,
    val batchTotalCount: Int = 0,
    val feedbackMessage: String? = null,
    val isErrorFeedback: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class NetworkDevicesViewModel(
    private val appContext: Context,
    private val repository: CardPrinterRepository
) : ViewModel() {

    private data class FilterState(
        val searchQuery: String = "",
        val selectedStatus: DeviceConnectionStatus? = null,
        val selectedGroup: String? = null
    )

    private data class CheckProgressState(
        val checkingDeviceIds: Set<Long> = emptySet(),
        val isBatchChecking: Boolean = false,
        val batchCompletedCount: Int = 0,
        val batchTotalCount: Int = 0,
        val feedbackMessage: String? = null,
        val isErrorFeedback: Boolean = false
    )

    private val filterState = MutableStateFlow(FilterState())
    private val progressState = MutableStateFlow(CheckProgressState())
    private val selectedHistoryDeviceId = MutableStateFlow<Long?>(null)

    private var batchScanJob: Job? = null

    val selectedDevicePingLogs: StateFlow<List<NetworkDevicePingLogEntity>> =
        selectedHistoryDeviceId
            .flatMapLatest { deviceId ->
                if (deviceId == null) flowOf(emptyList())
                else repository.observePingLogsForDevice(deviceId, limit = 30)
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyList()
            )

    val uiState: StateFlow<NetworkDevicesUiState> = combine(
        repository.observeAllNetworkDevices(),
        repository.observeNetworkDeviceCounts(),
        repository.observeNetworkDeviceLocationGroups(),
        filterState,
        progressState
    ) { devices, summary, dbGroups, filters, progress ->
        val mergedGroups = (DefaultDeviceLocationGroups.ALL + dbGroups)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        val query = filters.searchQuery.trim().lowercase()
        val filtered = devices.filter { device ->
            val matchesStatus = filters.selectedStatus == null || device.lastStatus == filters.selectedStatus
            val matchesGroup = filters.selectedGroup == null ||
                device.locationGroup.equals(filters.selectedGroup, ignoreCase = true)
            val matchesQuery = query.isEmpty() ||
                device.name.lowercase().contains(query) ||
                device.ipAddress.lowercase().contains(query) ||
                device.macAddress.lowercase().contains(query) ||
                device.deviceType.arabicLabel.lowercase().contains(query) ||
                device.manufacturer.lowercase().contains(query) ||
                device.locationGroup.lowercase().contains(query) ||
                device.deviceNumber.lowercase().contains(query) ||
                device.notes.lowercase().contains(query)
            matchesStatus && matchesGroup && matchesQuery
        }

        NetworkDevicesUiState(
            allDevices = devices,
            filteredDevices = filtered,
            summary = summary,
            availableGroups = mergedGroups,
            searchQuery = filters.searchQuery,
            selectedStatusFilter = filters.selectedStatus,
            selectedGroupFilter = filters.selectedGroup,
            checkingDeviceIds = progress.checkingDeviceIds,
            isBatchChecking = progress.isBatchChecking,
            batchCompletedCount = progress.batchCompletedCount,
            batchTotalCount = progress.batchTotalCount,
            feedbackMessage = progress.feedbackMessage,
            isErrorFeedback = progress.isErrorFeedback
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = NetworkDevicesUiState()
    )

    fun updateSearchQuery(query: String) {
        filterState.update { it.copy(searchQuery = query) }
    }

    fun selectStatusFilter(status: DeviceConnectionStatus?) {
        filterState.update { current ->
            val next = if (current.selectedStatus == status) null else status
            current.copy(selectedStatus = next)
        }
    }

    fun selectGroupFilter(group: String?) {
        filterState.update { current ->
            val next = if (current.selectedGroup == group) null else group
            current.copy(selectedGroup = next)
        }
    }

    fun selectDeviceForHistory(deviceId: Long?) {
        selectedHistoryDeviceId.value = deviceId
    }

    fun clearFeedback() {
        progressState.update { it.copy(feedbackMessage = null, isErrorFeedback = false) }
    }

    fun decryptDevicePassword(device: NetworkDeviceEntity): String {
        return NetworkDeviceCredentialCipher.decrypt(appContext, device.encryptedPassword)
    }

    fun validateForm(input: NetworkDeviceFormInput): String? {
        if (input.name.trim().isEmpty()) {
            return "يرجى إدخال اسم الجهاز"
        }
        val cleanIp = input.ipAddress.trim()
        if (!NetworkDevicePingEngine.isValidHostOrIp(cleanIp)) {
            return "عنوان IP أو اسم المضيف غير صالح (مثال: 192.168.88.1)"
        }
        if (!NetworkDevicePingEngine.isValidMacAddress(input.macAddress.trim())) {
            return "صيغة عنوان MAC غير صالحة (مثال: AA:BB:CC:DD:EE:FF)"
        }
        val cleanPortText = input.portText.trim()
        if (cleanPortText.isNotEmpty()) {
            val port = cleanPortText.toIntOrNull()
            if (port == null || port !in 1..65535) {
                return "رقم المنفذ يجب أن يكون بين 1 و 65535"
            }
        } else if (input.checkMethod == DeviceCheckMethod.TCP_PORT) {
            return "يرجى تحديد رقم المنفذ عند اختيار فحص TCP Port"
        }
        return null
    }

    fun saveDevice(input: NetworkDeviceFormInput, existingDevice: NetworkDeviceEntity?, onSaved: () -> Unit) {
        val validationError = validateForm(input)
        if (validationError != null) {
            setFeedback(validationError, isError = true)
            return
        }

        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val resolvedPort = input.portText.trim().toIntOrNull() ?: input.deviceType.defaultPort
            val resolvedGroup = input.locationGroup.trim().ifEmpty { DefaultDeviceLocationGroups.MAIN_SITE }
            val encryptedPass = NetworkDeviceCredentialCipher.encrypt(appContext, input.password)

            val entity = if (existingDevice != null) {
                existingDevice.copy(
                    name = input.name.trim(),
                    ipAddress = input.ipAddress.trim(),
                    macAddress = input.macAddress.trim().uppercase(),
                    deviceType = input.deviceType,
                    manufacturer = input.manufacturer.trim(),
                    locationGroup = resolvedGroup,
                    deviceNumber = input.deviceNumber.trim(),
                    checkMethod = input.checkMethod,
                    port = resolvedPort,
                    username = input.username.trim(),
                    encryptedPassword = encryptedPass,
                    notes = input.notes.trim(),
                    updatedAtMillis = now
                )
            } else {
                NetworkDeviceEntity(
                    name = input.name.trim(),
                    ipAddress = input.ipAddress.trim(),
                    macAddress = input.macAddress.trim().uppercase(),
                    deviceType = input.deviceType,
                    manufacturer = input.manufacturer.trim(),
                    locationGroup = resolvedGroup,
                    deviceNumber = input.deviceNumber.trim(),
                    checkMethod = input.checkMethod,
                    port = resolvedPort,
                    username = input.username.trim(),
                    encryptedPassword = encryptedPass,
                    notes = input.notes.trim(),
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
            }

            repository.saveNetworkDevice(entity)
                .onSuccess {
                    val msg = if (existingDevice != null) {
                        "تم تحديث بيانات الجهاز «${entity.name}» بنجاح"
                    } else {
                        "تم حفظ الجهاز «${entity.name}» في قاعدة البيانات المحلية"
                    }
                    setFeedback(msg, isError = false)
                    onSaved()
                }
                .onFailure {
                    setFeedback("تعذر حفظ بيانات الجهاز، يرجى المحاولة مرة أخرى", isError = true)
                }
        }
    }

    fun deleteDevice(device: NetworkDeviceEntity) {
        viewModelScope.launch {
            if (selectedHistoryDeviceId.value == device.id) {
                selectedHistoryDeviceId.value = null
            }
            repository.deleteNetworkDevice(device)
                .onSuccess {
                    setFeedback("تم حذف الجهاز «${device.name}» وسجل فحوصاته", isError = false)
                }
                .onFailure {
                    setFeedback("تعذر حذف الجهاز حالياً", isError = true)
                }
        }
    }

    fun pingSingleDevice(device: NetworkDeviceEntity) {
        if (device.id in progressState.value.checkingDeviceIds) return

        if (!NetworkDevicePingEngine.isNetworkConnected(appContext)) {
            setFeedback("الهاتف غير متصل بالشبكة المحلية أو الواي فاي. يرجى الاتصال بالشبكة أولاً.", isError = true)
            return
        }

        viewModelScope.launch {
            progressState.update { it.copy(checkingDeviceIds = it.checkingDeviceIds + device.id) }
            try {
                val result = NetworkDevicePingEngine.checkDevice(appContext, device)
                persistCheckResult(result)
                val statusMsg = when (result.status) {
                    DeviceConnectionStatus.ONLINE ->
                        "الجهاز «${device.name}» متصل (${result.latencyMs ?: 1} مللي ثانية)"
                    DeviceConnectionStatus.SLOW ->
                        "الجهاز «${device.name}» بطيء الاستجابة (${result.latencyMs ?: 0} مللي ثانية، فقدان ${result.packetLossPercent}%)"
                    else ->
                        "الجهاز «${device.name}» متوقف: ${result.errorMessage.ifBlank { "لا توجد استجابة" }}"
                }
                setFeedback(statusMsg, isError = result.status == DeviceConnectionStatus.OFFLINE)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                setFeedback("حدث خطأ أثناء فحص الجهاز «${device.name}»", isError = true)
            } finally {
                progressState.update { it.copy(checkingDeviceIds = it.checkingDeviceIds - device.id) }
            }
        }
    }

    fun pingAllDevices() {
        if (progressState.value.isBatchChecking) {
            stopBatchCheck()
            return
        }

        val targets = uiState.value.filteredDevices.ifEmpty { uiState.value.allDevices }
        if (targets.isEmpty()) {
            setFeedback("لا توجد أجهزة شبكة مضافة للفحص بعد", isError = true)
            return
        }

        if (!NetworkDevicePingEngine.isNetworkConnected(appContext)) {
            setFeedback("لا يوجد اتصال بالشبكة المحلية أو الواي فاي. اتصل بالشبكة ثم أعد المحاولة.", isError = true)
            return
        }

        batchScanJob?.cancel()
        batchScanJob = viewModelScope.launch {
            val targetIds = targets.map { it.id }.toSet()
            progressState.update {
                it.copy(
                    checkingDeviceIds = it.checkingDeviceIds + targetIds,
                    isBatchChecking = true,
                    batchCompletedCount = 0,
                    batchTotalCount = targets.size,
                    feedbackMessage = null,
                    isErrorFeedback = false
                )
            }

            var online = 0
            var slow = 0
            var offline = 0

            try {
                NetworkDevicePingEngine.checkDevicesInParallel(
                    context = appContext,
                    devices = targets,
                    maxConcurrency = 6
                ) { result ->
                    persistCheckResult(result)
                    when (result.status) {
                        DeviceConnectionStatus.ONLINE -> online++
                        DeviceConnectionStatus.SLOW -> slow++
                        else -> offline++
                    }
                    progressState.update { state ->
                        state.copy(
                            checkingDeviceIds = state.checkingDeviceIds - result.deviceId,
                            batchCompletedCount = (state.batchCompletedCount + 1).coerceAtMost(targets.size)
                        )
                    }
                }

                setFeedback(
                    "اكتمل فحص ${targets.size} جهاز: متصل ($online) • بطيء ($slow) • متوقف ($offline)",
                    isError = offline > 0 && online == 0
                )
            } catch (e: CancellationException) {
                setFeedback("تم إيقاف الفحص الجماعي", isError = false)
                throw e
            } catch (_: Exception) {
                setFeedback("تعذر إكمال الفحص الجماعي لبعض الأجهزة", isError = true)
            } finally {
                progressState.update {
                    it.copy(
                        checkingDeviceIds = it.checkingDeviceIds - targetIds,
                        isBatchChecking = false
                    )
                }
            }
        }
    }

    fun stopBatchCheck() {
        batchScanJob?.cancel()
        batchScanJob = null
    }

    private suspend fun persistCheckResult(result: NetworkDeviceCheckResult) {
        repository.recordNetworkDevicePingResult(
            deviceId = result.deviceId,
            status = result.status,
            latencyMs = result.latencyMs,
            packetLossPercent = result.packetLossPercent,
            packetsSent = result.packetsSent,
            packetsReceived = result.packetsReceived,
            checkMethod = result.effectiveMethod,
            errorMessage = result.errorMessage,
            checkedAtMillis = result.checkedAtMillis
        )
    }

    private fun setFeedback(message: String, isError: Boolean) {
        progressState.update {
            it.copy(feedbackMessage = message, isErrorFeedback = isError)
        }
    }

    override fun onCleared() {
        batchScanJob?.cancel()
        super.onCleared()
    }
}
