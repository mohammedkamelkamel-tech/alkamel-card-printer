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
import com.alkamel.cardprinter.data.network.CoordinateParseResult
import com.alkamel.cardprinter.data.network.DeviceGpsHelper
import com.alkamel.cardprinter.data.network.IpRangeParseResult
import com.alkamel.cardprinter.data.network.NetworkDeviceBackupCodec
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
import kotlinx.coroutines.flow.asStateFlow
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
    val notes: String,
    val latitudeText: String = "",
    val longitudeText: String = ""
)

data class RangeScanItem(
    val ipAddress: String,
    val status: DeviceConnectionStatus,
    val latencyMs: Int?,
    val packetLossPercent: Int,
    val alreadyExists: Boolean,
    val checkResult: NetworkDeviceCheckResult
)

data class RangeScanUiState(
    val rangeKey: String = "",
    val isScanning: Boolean = false,
    val isSaving: Boolean = false,
    val scannedCount: Int = 0,
    val totalCount: Int = 0,
    val items: List<RangeScanItem> = emptyList(),
    val errorMessage: String? = null,
    val isComplete: Boolean = false
) {
    val responsiveCount: Int
        get() = items.count {
            it.status == DeviceConnectionStatus.ONLINE || it.status == DeviceConnectionStatus.SLOW
        }

    val newResponsiveCount: Int
        get() = items.count {
            !it.alreadyExists &&
                (it.status == DeviceConnectionStatus.ONLINE || it.status == DeviceConnectionStatus.SLOW)
        }
}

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
    private val _rangeScanState = MutableStateFlow(RangeScanUiState())
    val rangeScanState: StateFlow<RangeScanUiState> = _rangeScanState.asStateFlow()

    private var batchScanJob: Job? = null
    private var rangeScanJob: Job? = null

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

    fun notifyFeedback(message: String, isError: Boolean = false) {
        setFeedback(message, isError)
    }

    fun decryptDevicePassword(device: NetworkDeviceEntity): String {
        return NetworkDeviceCredentialCipher.decrypt(appContext, device.encryptedPassword)
    }

    fun resetRangeScan() {
        rangeScanJob?.cancel()
        rangeScanJob = null
        _rangeScanState.value = RangeScanUiState()
    }

    fun stopRangeScan() {
        rangeScanJob?.cancel()
        rangeScanJob = null
        _rangeScanState.update { it.copy(isScanning = false, isSaving = false) }
    }

    fun validateForm(input: NetworkDeviceFormInput, allowRange: Boolean = false): String? {
        val cleanIp = input.ipAddress.trim()
        val isRange = allowRange && NetworkDevicePingEngine.isIpRangeInput(cleanIp)

        if (isRange) {
            val rangeParsed = NetworkDevicePingEngine.parseIpRange(cleanIp)
            if (rangeParsed is IpRangeParseResult.Invalid) {
                return rangeParsed.errorMessage
            }
        } else {
            if (input.name.trim().isEmpty()) {
                return "يرجى إدخال اسم الجهاز"
            }
            if (!NetworkDevicePingEngine.isValidHostOrIp(cleanIp)) {
                return "عنوان IP أو نطاق IP غير صالح (مثال: 10.0.0.4 أو 10.0.0.4-10.0.0.9)"
            }
            if (!NetworkDevicePingEngine.isValidMacAddress(input.macAddress.trim())) {
                return "صيغة عنوان MAC غير صالحة (مثال: AA:BB:CC:DD:EE:FF)"
            }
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

        val coordsResult = DeviceGpsHelper.parseCoordinatePair(input.latitudeText, input.longitudeText)
        if (coordsResult is CoordinateParseResult.Invalid) {
            return coordsResult.errorMessage
        }
        return null
    }

    fun scanIpRange(input: NetworkDeviceFormInput) {
        if (_rangeScanState.value.isScanning) {
            stopRangeScan()
            return
        }

        val parsed = NetworkDevicePingEngine.parseIpRange(input.ipAddress)
        if (parsed is IpRangeParseResult.Invalid) {
            _rangeScanState.value = RangeScanUiState(errorMessage = parsed.errorMessage)
            return
        }
        val validRange = parsed as IpRangeParseResult.Valid

        if (!NetworkDevicePingEngine.isNetworkConnected(appContext)) {
            _rangeScanState.value = RangeScanUiState(
                errorMessage = "الهاتف غير متصل بالشبكة المحلية أو الواي فاي. يرجى الاتصال بالشبكة أولاً."
            )
            return
        }

        val resolvedPort = input.portText.trim().toIntOrNull() ?: input.deviceType.defaultPort
        val rangeKey = "${validRange.startIp}-${validRange.endIp}|${input.checkMethod.name}|$resolvedPort"

        rangeScanJob?.cancel()
        rangeScanJob = viewModelScope.launch {
            val existingIps = repository.getAllNetworkDevicesOnce()
                .map { it.ipAddress.trim().lowercase() }
                .toSet()

            _rangeScanState.value = RangeScanUiState(
                rangeKey = rangeKey,
                isScanning = true,
                scannedCount = 0,
                totalCount = validRange.ips.size,
                items = emptyList(),
                errorMessage = null,
                isComplete = false
            )

            val ipOrder = validRange.ips.withIndex().associate { it.value to it.index }
            val collected = linkedMapOf<String, RangeScanItem>()

            try {
                NetworkDevicePingEngine.scanIpRangeInParallel(
                    context = appContext,
                    ipAddresses = validRange.ips,
                    deviceType = input.deviceType,
                    checkMethod = input.checkMethod,
                    port = resolvedPort,
                    maxConcurrency = 8
                ) { probe ->
                    val item = RangeScanItem(
                        ipAddress = probe.ipAddress,
                        status = probe.checkResult.status,
                        latencyMs = probe.checkResult.latencyMs,
                        packetLossPercent = probe.checkResult.packetLossPercent,
                        alreadyExists = probe.ipAddress.lowercase() in existingIps,
                        checkResult = probe.checkResult
                    )
                    synchronized(collected) {
                        collected[probe.ipAddress] = item
                    }
                    val sortedList = synchronized(collected) {
                        collected.values.sortedBy { ipOrder[it.ipAddress] ?: Int.MAX_VALUE }
                    }
                    _rangeScanState.update { state ->
                        state.copy(
                            scannedCount = sortedList.size,
                            items = sortedList
                        )
                    }
                }

                _rangeScanState.update { it.copy(isScanning = false, isComplete = true) }
            } catch (e: CancellationException) {
                _rangeScanState.update { it.copy(isScanning = false) }
                throw e
            } catch (_: Exception) {
                _rangeScanState.update {
                    it.copy(
                        isScanning = false,
                        errorMessage = "حدث خطأ أثناء فحص نطاق العناوين"
                    )
                }
            }
        }
    }

    fun saveRangeDevices(
        input: NetworkDeviceFormInput,
        onlyResponsive: Boolean,
        onSaved: () -> Unit
    ) {
        val validationError = validateForm(input, allowRange = true)
        if (validationError != null) {
            _rangeScanState.update { it.copy(errorMessage = validationError) }
            return
        }

        val parsed = NetworkDevicePingEngine.parseIpRange(input.ipAddress) as? IpRangeParseResult.Valid
            ?: return

        if (onlyResponsive && !NetworkDevicePingEngine.isNetworkConnected(appContext) && !_rangeScanState.value.isComplete) {
            _rangeScanState.update {
                it.copy(errorMessage = "الهاتف غير متصل بالشبكة المحلية أو الواي فاي لفحص الأجهزة المستجيبة.")
            }
            return
        }

        val resolvedPort = input.portText.trim().toIntOrNull() ?: input.deviceType.defaultPort
        val rangeKey = "${parsed.startIp}-${parsed.endIp}|${input.checkMethod.name}|$resolvedPort"

        rangeScanJob?.cancel()
        rangeScanJob = viewModelScope.launch {
            val existingIps = repository.getAllNetworkDevicesOnce()
                .map { it.ipAddress.trim().lowercase() }
                .toSet()

            val currentScan = _rangeScanState.value
            val scanMap: Map<String, RangeScanItem> = if (currentScan.rangeKey == rangeKey && currentScan.isComplete) {
                currentScan.items.associateBy { it.ipAddress }
            } else if (onlyResponsive) {
                // Run real parallel scan first so only responding devices are added
                _rangeScanState.value = RangeScanUiState(
                    rangeKey = rangeKey,
                    isScanning = true,
                    isSaving = true,
                    scannedCount = 0,
                    totalCount = parsed.ips.size
                )
                val ipOrder = parsed.ips.withIndex().associate { it.value to it.index }
                val collected = linkedMapOf<String, RangeScanItem>()
                try {
                    NetworkDevicePingEngine.scanIpRangeInParallel(
                        context = appContext,
                        ipAddresses = parsed.ips,
                        deviceType = input.deviceType,
                        checkMethod = input.checkMethod,
                        port = resolvedPort,
                        maxConcurrency = 8
                    ) { probe ->
                        val item = RangeScanItem(
                            ipAddress = probe.ipAddress,
                            status = probe.checkResult.status,
                            latencyMs = probe.checkResult.latencyMs,
                            packetLossPercent = probe.checkResult.packetLossPercent,
                            alreadyExists = probe.ipAddress.lowercase() in existingIps,
                            checkResult = probe.checkResult
                        )
                        synchronized(collected) {
                            collected[probe.ipAddress] = item
                        }
                        val sortedList = synchronized(collected) {
                            collected.values.sortedBy { ipOrder[it.ipAddress] ?: Int.MAX_VALUE }
                        }
                        _rangeScanState.update { state ->
                            state.copy(
                                scannedCount = sortedList.size,
                                items = sortedList
                            )
                        }
                    }
                    _rangeScanState.update { it.copy(isScanning = false, isComplete = true) }
                    collected.toMap()
                } catch (e: CancellationException) {
                    _rangeScanState.update { it.copy(isScanning = false, isSaving = false) }
                    throw e
                }
            } else {
                if (currentScan.rangeKey == rangeKey) {
                    currentScan.items.associateBy { it.ipAddress }
                } else {
                    emptyMap()
                }
            }

            _rangeScanState.update { it.copy(isSaving = true, errorMessage = null) }

            val now = System.currentTimeMillis()
            val resolvedGroup = input.locationGroup.trim().ifEmpty { DefaultDeviceLocationGroups.MAIN_SITE }
            val encryptedPass = NetworkDeviceCredentialCipher.encrypt(appContext, input.password)
            val parsedCoords = DeviceGpsHelper.parseCoordinatePair(input.latitudeText, input.longitudeText) as? CoordinateParseResult.Valid

            val candidateIps = if (onlyResponsive) {
                parsed.ips.filter { ip ->
                    val status = scanMap[ip]?.status
                    status == DeviceConnectionStatus.ONLINE || status == DeviceConnectionStatus.SLOW
                }
            } else {
                parsed.ips
            }

            var addedCount = 0
            var skippedExistingCount = 0

            for (ip in candidateIps) {
                if (ip.lowercase() in existingIps) {
                    skippedExistingCount++
                    continue
                }
                val probed = scanMap[ip]?.checkResult
                val autoName = NetworkDevicePingEngine.buildAutoDeviceName(
                    prefix = input.name,
                    deviceType = input.deviceType,
                    ipAddress = ip
                )
                val entity = NetworkDeviceEntity(
                    name = autoName,
                    ipAddress = ip,
                    macAddress = "",
                    deviceType = input.deviceType,
                    manufacturer = input.manufacturer.trim(),
                    locationGroup = resolvedGroup,
                    deviceNumber = input.deviceNumber.trim(),
                    checkMethod = input.checkMethod,
                    port = resolvedPort,
                    username = input.username.trim(),
                    encryptedPassword = encryptedPass,
                    notes = input.notes.trim(),
                    lastStatus = probed?.status ?: DeviceConnectionStatus.UNCHECKED,
                    lastLatencyMs = probed?.latencyMs,
                    lastPacketLossPercent = probed?.packetLossPercent,
                    lastErrorMessage = probed?.errorMessage.orEmpty(),
                    lastCheckedAtMillis = probed?.checkedAtMillis ?: 0L,
                    latitude = parsedCoords?.latitude,
                    longitude = parsedCoords?.longitude,
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
                val saveRes = repository.saveNetworkDevice(entity)
                val savedId = saveRes.getOrNull()
                if (savedId != null && savedId > 0L) {
                    addedCount++
                    if (probed != null) {
                        repository.recordNetworkDevicePingResult(
                            deviceId = savedId,
                            status = probed.status,
                            latencyMs = probed.latencyMs,
                            packetLossPercent = probed.packetLossPercent,
                            packetsSent = probed.packetsSent,
                            packetsReceived = probed.packetsReceived,
                            checkMethod = probed.effectiveMethod,
                            errorMessage = probed.errorMessage,
                            checkedAtMillis = probed.checkedAtMillis
                        )
                    }
                }
            }

            _rangeScanState.update { it.copy(isSaving = false) }

            when {
                addedCount > 0 && skippedExistingCount > 0 -> {
                    setFeedback(
                        "تمت إضافة $addedCount جهاز من النطاق (وتم تخطي $skippedExistingCount موجودة مسبقاً دون تكرار)",
                        isError = false
                    )
                    resetRangeScan()
                    onSaved()
                }
                addedCount > 0 -> {
                    setFeedback(
                        if (onlyResponsive) "تمت إضافة $addedCount جهاز مستجيب من النطاق بنجاح"
                        else "تمت إضافة $addedCount جهاز من النطاق بنجاح",
                        isError = false
                    )
                    resetRangeScan()
                    onSaved()
                }
                skippedExistingCount > 0 -> {
                    _rangeScanState.update {
                        it.copy(errorMessage = "جميع الأجهزة المؤهلة في هذا النطاق ($skippedExistingCount) مضافة مسبقاً")
                    }
                }
                else -> {
                    _rangeScanState.update {
                        it.copy(errorMessage = "لم يستجب أي جهاز ضمن النطاق ${parsed.startIp}-${parsed.endIp}. يمكنك اختيار «إضافة جميع عناوين الرنج» لإضافتها يدوياً.")
                    }
                }
            }
        }
    }

    fun saveDevice(input: NetworkDeviceFormInput, existingDevice: NetworkDeviceEntity?, onSaved: () -> Unit) {
        val validationError = validateForm(input, allowRange = false)
        if (validationError != null) {
            setFeedback(validationError, isError = true)
            return
        }

        viewModelScope.launch {
            val cleanIp = input.ipAddress.trim()
            if (existingDevice == null) {
                val duplicate = repository.getAllNetworkDevicesOnce()
                    .any { it.ipAddress.equals(cleanIp, ignoreCase = true) }
                if (duplicate) {
                    setFeedback("الجهاز بعنوان $cleanIp موجود مسبقاً في القائمة", isError = true)
                    return@launch
                }
            }

            val now = System.currentTimeMillis()
            val resolvedPort = input.portText.trim().toIntOrNull() ?: input.deviceType.defaultPort
            val resolvedGroup = input.locationGroup.trim().ifEmpty { DefaultDeviceLocationGroups.MAIN_SITE }
            val encryptedPass = NetworkDeviceCredentialCipher.encrypt(appContext, input.password)
            val parsedCoords = DeviceGpsHelper.parseCoordinatePair(input.latitudeText, input.longitudeText) as? CoordinateParseResult.Valid

            val entity = if (existingDevice != null) {
                existingDevice.copy(
                    name = input.name.trim(),
                    ipAddress = cleanIp,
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
                    latitude = parsedCoords?.latitude,
                    longitude = parsedCoords?.longitude,
                    updatedAtMillis = now
                )
            } else {
                NetworkDeviceEntity(
                    name = input.name.trim(),
                    ipAddress = cleanIp,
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
                    latitude = parsedCoords?.latitude,
                    longitude = parsedCoords?.longitude,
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

    fun exportDevicesBackupJson(): String {
        return NetworkDeviceBackupCodec.exportToJson(uiState.value.allDevices)
    }

    fun restoreDevicesFromBackupJson(jsonText: String) {
        viewModelScope.launch {
            val parsed = NetworkDeviceBackupCodec.parseFromJson(jsonText)
            parsed.onFailure {
                setFeedback("ملف النسخة الاحتياطية غير صالح أو تالف", isError = true)
                return@launch
            }
            val records = parsed.getOrDefault(emptyList())
            if (records.isEmpty()) {
                setFeedback("لم يتم العثور على أجهزة صالحة داخل النسخة الاحتياطية", isError = true)
                return@launch
            }

            val existingByIp = repository.getAllNetworkDevicesOnce()
                .associateBy { it.ipAddress.trim().lowercase() }
            val now = System.currentTimeMillis()
            var added = 0
            var updated = 0

            for (record in records) {
                val existing = existingByIp[record.ipAddress.trim().lowercase()]
                if (existing == null) {
                    val entity = NetworkDeviceEntity(
                        name = record.name,
                        ipAddress = record.ipAddress,
                        macAddress = record.macAddress,
                        deviceType = record.deviceType,
                        manufacturer = record.manufacturer,
                        locationGroup = record.locationGroup,
                        deviceNumber = record.deviceNumber,
                        checkMethod = record.checkMethod,
                        port = record.port,
                        username = record.username,
                        notes = record.notes,
                        latitude = record.latitude,
                        longitude = record.longitude,
                        createdAtMillis = now,
                        updatedAtMillis = now
                    )
                    if (repository.saveNetworkDevice(entity).isSuccess) {
                        added++
                    }
                } else {
                    val shouldUpdateGps = (existing.latitude == null || existing.longitude == null) &&
                        record.latitude != null && record.longitude != null
                    val shouldUpdateNotes = existing.notes.isBlank() && record.notes.isNotBlank()
                    if (shouldUpdateGps || shouldUpdateNotes) {
                        val merged = existing.copy(
                            latitude = existing.latitude ?: record.latitude,
                            longitude = existing.longitude ?: record.longitude,
                            notes = existing.notes.ifBlank { record.notes },
                            updatedAtMillis = now
                        )
                        if (repository.saveNetworkDevice(merged).isSuccess) {
                            updated++
                        }
                    }
                }
            }

            val message = when {
                added > 0 && updated > 0 ->
                    "تمت استعادة $added جهاز جديد وتحديث إحداثيات/بيانات $updated جهاز موجود"
                added > 0 ->
                    "تمت استعادة $added جهاز شبكة مع الإحداثيات بنجاح"
                updated > 0 ->
                    "تم تحديث إحداثيات وبيانات $updated جهاز من النسخة الاحتياطية"
                else ->
                    "جميع الأجهزة الموجودة في النسخة الاحتياطية محفوظة مسبقاً"
            }
            setFeedback(message, isError = false)
        }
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
        rangeScanJob?.cancel()
        super.onCleared()
    }
}
