package com.alkamel.cardprinter.ui.networkdevices

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.alkamel.cardprinter.data.local.entity.NetworkDeviceEntity
import com.alkamel.cardprinter.data.local.entity.NetworkDevicePingLogEntity
import com.alkamel.cardprinter.data.local.model.DefaultDeviceLocationGroups
import com.alkamel.cardprinter.data.local.model.DeviceCheckMethod
import com.alkamel.cardprinter.data.local.model.DeviceConnectionStatus
import com.alkamel.cardprinter.data.local.model.NetworkDeviceCountsSummary
import com.alkamel.cardprinter.data.local.model.NetworkDeviceType
import com.alkamel.cardprinter.data.network.CoordinateParseResult
import com.alkamel.cardprinter.data.network.DeviceGpsHelper
import com.alkamel.cardprinter.data.network.GpsCaptureResult
import com.alkamel.cardprinter.data.network.IpRangeParseResult
import com.alkamel.cardprinter.data.network.NetworkDevicePingEngine
import com.alkamel.cardprinter.ui.theme.HeaderNavy
import com.alkamel.cardprinter.ui.theme.SkyFabBlue
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val AccentSky = Color(0xFF38BDF8)
private val StatusOnlineGreen = Color(0xFF22C55E)
private val StatusOfflineRed = Color(0xFFEF4444)
private val StatusSlowOrange = Color(0xFFF59E0B)
private val StatusUncheckedGray = Color(0xFF94A3B8)

@Composable
fun NetworkDevicesScreen(
    viewModel: NetworkDevicesViewModel,
    onNavigateBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val pingLogs by viewModel.selectedDevicePingLogs.collectAsState()
    val rangeScanState by viewModel.rangeScanState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    var showEditorDialog by remember { mutableStateOf(false) }
    var editingDevice by remember { mutableStateOf<NetworkDeviceEntity?>(null) }
    var deviceToDelete by remember { mutableStateOf<NetworkDeviceEntity?>(null) }
    var detailsDeviceId by remember { mutableStateOf<Long?>(null) }

    val detailsDevice = remember(detailsDeviceId, state.allDevices) {
        detailsDeviceId?.let { id -> state.allDevices.find { it.id == id } }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val saved = runCatching {
            val json = viewModel.exportDevicesBackupJson()
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(json.toByteArray(Charsets.UTF_8))
                stream.flush()
            } ?: error("تعذر فتح ملف التصدير")
            true
        }.getOrDefault(false)
        if (saved) {
            viewModel.notifyFeedback("تم حفظ النسخة الاحتياطية للأجهزة مع إحداثيات GPS بنجاح", isError = false)
        } else {
            viewModel.notifyFeedback("تعذر حفظ ملف النسخة الاحتياطية", isError = true)
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val jsonText = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }.getOrNull()
        if (jsonText.isNullOrBlank()) {
            viewModel.notifyFeedback("تعذر قراءة ملف النسخة الاحتياطية", isError = true)
        } else {
            viewModel.restoreDevicesFromBackupJson(jsonText)
        }
    }

    LaunchedEffect(state.feedbackMessage) {
        val message = state.feedbackMessage
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearFeedback()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingDevice = null
                    viewModel.resetRangeScan()
                    showEditorDialog = true
                },
                containerColor = SkyFabBlue,
                contentColor = Color.White,
                shape = CircleShape
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "إضافة جهاز شبكة")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            NetworkDevicesHeader(
                summary = state.summary,
                selectedStatus = state.selectedStatusFilter,
                isBatchChecking = state.isBatchChecking,
                batchCompleted = state.batchCompletedCount,
                batchTotal = state.batchTotalCount,
                hasDevices = state.allDevices.isNotEmpty(),
                onNavigateBack = onNavigateBack,
                onPingAllClick = { viewModel.pingAllDevices() },
                onExportBackupClick = {
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                    exportBackupLauncher.launch("alkamel_network_devices_$stamp.json")
                },
                onImportBackupClick = {
                    importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                onSelectStatus = { viewModel.selectStatusFilter(it) }
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    top = 12.dp,
                    bottom = 92.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "search_and_filters") {
                    SearchAndFilterSection(
                        searchQuery = state.searchQuery,
                        onSearchChange = { viewModel.updateSearchQuery(it) },
                        availableGroups = state.availableGroups,
                        selectedGroup = state.selectedGroupFilter,
                        onSelectGroup = { viewModel.selectGroupFilter(it) },
                        selectedStatus = state.selectedStatusFilter,
                        onSelectStatus = { viewModel.selectStatusFilter(it) }
                    )
                }

                if (state.allDevices.isEmpty()) {
                    item(key = "empty_devices") {
                        EmptyDevicesState(
                            onAddFirstDevice = {
                                editingDevice = null
                                viewModel.resetRangeScan()
                                showEditorDialog = true
                            }
                        )
                    }
                } else if (state.filteredDevices.isEmpty()) {
                    item(key = "empty_filtered") {
                        FilteredEmptyState(
                            onClearFilters = {
                                viewModel.updateSearchQuery("")
                                viewModel.selectGroupFilter(null)
                                viewModel.selectStatusFilter(null)
                            }
                        )
                    }
                } else {
                    items(
                        items = state.filteredDevices,
                        key = { it.id }
                    ) { device ->
                        NetworkDeviceCard(
                            device = device,
                            isChecking = device.id in state.checkingDeviceIds,
                            onPingClick = { viewModel.pingSingleDevice(device) },
                            onOpenAdminClick = {
                                val decryptedPass = viewModel.decryptDevicePassword(device)
                                openDeviceWebManagement(
                                    context = context,
                                    clipboard = clipboard,
                                    device = device,
                                    decryptedPassword = decryptedPass,
                                    onFeedback = { msg, err -> viewModel.notifyFeedback(msg, err) }
                                )
                            },
                            onOpenMapClick = {
                                val lat = device.latitude
                                val lon = device.longitude
                                if (lat != null && lon != null) {
                                    val opened = DeviceGpsHelper.openCoordinatesInMaps(
                                        context = context,
                                        latitude = lat,
                                        longitude = lon,
                                        label = device.name
                                    )
                                    if (!opened) {
                                        viewModel.notifyFeedback("تعذر العثور على تطبيق خرائط لفتح الموقع", isError = true)
                                    }
                                }
                            },
                            onDetailsClick = {
                                detailsDeviceId = device.id
                                viewModel.selectDeviceForHistory(device.id)
                            },
                            onEditClick = {
                                editingDevice = device
                                viewModel.resetRangeScan()
                                showEditorDialog = true
                            },
                            onDeleteClick = { deviceToDelete = device },
                            onCopyIp = {
                                clipboard.setText(AnnotatedString(device.ipAddress))
                                viewModel.notifyFeedback("تم نسخ العنوان ${device.ipAddress}", isError = false)
                            }
                        )
                    }
                }
            }
        }
    }

    if (showEditorDialog) {
        val currentEdit = editingDevice
        val initialPassword = remember(currentEdit?.id) {
            currentEdit?.let { viewModel.decryptDevicePassword(it) }.orEmpty()
        }
        NetworkDeviceEditorDialog(
            existingDevice = currentEdit,
            initialPlainPassword = initialPassword,
            availableGroups = state.availableGroups,
            rangeScanState = rangeScanState,
            onDismiss = {
                viewModel.resetRangeScan()
                showEditorDialog = false
            },
            onScanRange = { formInput ->
                viewModel.scanIpRange(formInput)
            },
            onStopRangeScan = { viewModel.stopRangeScan() },
            onResetRangeScan = { viewModel.resetRangeScan() },
            onSaveRange = { formInput, onlyResponsive ->
                viewModel.saveRangeDevices(formInput, onlyResponsive) {
                    showEditorDialog = false
                }
            },
            onSave = { formInput ->
                viewModel.saveDevice(formInput, currentEdit) {
                    showEditorDialog = false
                }
            }
        )
    }

    if (detailsDevice != null) {
        val decryptedPass = remember(detailsDevice.id, detailsDevice.encryptedPassword) {
            viewModel.decryptDevicePassword(detailsDevice)
        }
        NetworkDeviceDetailsDialog(
            device = detailsDevice,
            decryptedPassword = decryptedPass,
            pingLogs = pingLogs,
            isChecking = detailsDevice.id in state.checkingDeviceIds,
            onDismiss = {
                detailsDeviceId = null
                viewModel.selectDeviceForHistory(null)
            },
            onOpenAdmin = {
                openDeviceWebManagement(
                    context = context,
                    clipboard = clipboard,
                    device = detailsDevice,
                    decryptedPassword = decryptedPass,
                    onFeedback = { msg, err -> viewModel.notifyFeedback(msg, err) }
                )
            },
            onOpenMap = {
                val lat = detailsDevice.latitude
                val lon = detailsDevice.longitude
                if (lat != null && lon != null) {
                    val opened = DeviceGpsHelper.openCoordinatesInMaps(
                        context = context,
                        latitude = lat,
                        longitude = lon,
                        label = detailsDevice.name
                    )
                    if (!opened) {
                        viewModel.notifyFeedback("تعذر العثور على تطبيق خرائط لفتح الموقع", isError = true)
                    }
                }
            },
            onPingNow = { viewModel.pingSingleDevice(detailsDevice) },
            onEdit = {
                detailsDeviceId = null
                viewModel.selectDeviceForHistory(null)
                editingDevice = detailsDevice
                viewModel.resetRangeScan()
                showEditorDialog = true
            },
            onCopyText = { text ->
                clipboard.setText(AnnotatedString(text))
                viewModel.notifyFeedback("تم النسخ إلى الحافظة", isError = false)
            }
        )
    }

    if (deviceToDelete != null) {
        val target = deviceToDelete!!
        AlertDialog(
            onDismissRequest = { deviceToDelete = null },
            title = {
                Text(
                    text = "حذف جهاز الشبكة",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "هل أنت متأكد من حذف الجهاز «${target.name}» (${target.ipAddress}) مع كامل سجل الفحوصات المرتبط به؟"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteDevice(target)
                        deviceToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusOfflineRed)
                ) {
                    Text("حذف الجهاز")
                }
            },
            dismissButton = {
                TextButton(onClick = { deviceToDelete = null }) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@Composable
private fun NetworkDevicesHeader(
    summary: NetworkDeviceCountsSummary,
    selectedStatus: DeviceConnectionStatus?,
    isBatchChecking: Boolean,
    batchCompleted: Int,
    batchTotal: Int,
    hasDevices: Boolean,
    onNavigateBack: () -> Unit,
    onPingAllClick: () -> Unit,
    onExportBackupClick: () -> Unit,
    onImportBackupClick: () -> Unit,
    onSelectStatus: (DeviceConnectionStatus?) -> Unit
) {
    var backupMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = HeaderNavy,
        shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp),
        shadowElevation = 6.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF0E1729), HeaderNavy)
                    )
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "رجوع",
                            tint = Color.White
                        )
                    }
                    Column {
                        Text(
                            text = "إدارة أجهزة الشبكة",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "فحص محلي حقيقي (Ping / TCP) • GPS أوفلاين",
                            color = AccentSky.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = onPingAllClick,
                        enabled = hasDevices || isBatchChecking,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isBatchChecking) StatusOfflineRed else SkyFabBlue,
                            contentColor = Color.White,
                            disabledContainerColor = Color.White.copy(alpha = 0.12f),
                            disabledContentColor = Color.White.copy(alpha = 0.45f)
                        )
                    ) {
                        Icon(
                            imageVector = if (isBatchChecking) Icons.Rounded.StopCircle else Icons.Rounded.NetworkCheck,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isBatchChecking) "إيقاف ($batchCompleted/$batchTotal)" else "فحص الكل",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { backupMenuExpanded = true },
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "النسخ الاحتياطي والاستعادة",
                                tint = Color.White
                            )
                        }
                        DropdownMenu(
                            expanded = backupMenuExpanded,
                            onDismissRequest = { backupMenuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("نسخ احتياطي للأجهزة (JSON)") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.FileDownload,
                                        contentDescription = null,
                                        tint = SkyFabBlue
                                    )
                                },
                                enabled = hasDevices,
                                onClick = {
                                    backupMenuExpanded = false
                                    onExportBackupClick()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("استعادة نسخة احتياطية") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.FileUpload,
                                        contentDescription = null,
                                        tint = StatusOnlineGreen
                                    )
                                },
                                onClick = {
                                    backupMenuExpanded = false
                                    onImportBackupClick()
                                }
                            )
                        }
                    }
                }
            }

            if (isBatchChecking && batchTotal > 0) {
                LinearProgressIndicator(
                    progress = { (batchCompleted.toFloat() / batchTotal.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = AccentSky,
                    trackColor = Color.White.copy(alpha = 0.15f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HeaderMetricCard(
                    modifier = Modifier.weight(1f),
                    label = "الإجمالي",
                    count = summary.totalCount,
                    accent = AccentSky,
                    selected = selectedStatus == null,
                    onClick = { onSelectStatus(null) }
                )
                HeaderMetricCard(
                    modifier = Modifier.weight(1f),
                    label = "يعمل",
                    count = summary.onlineCount,
                    accent = StatusOnlineGreen,
                    selected = selectedStatus == DeviceConnectionStatus.ONLINE,
                    onClick = { onSelectStatus(DeviceConnectionStatus.ONLINE) }
                )
                HeaderMetricCard(
                    modifier = Modifier.weight(1f),
                    label = "متوقف",
                    count = summary.offlineCount,
                    accent = StatusOfflineRed,
                    selected = selectedStatus == DeviceConnectionStatus.OFFLINE,
                    onClick = { onSelectStatus(DeviceConnectionStatus.OFFLINE) }
                )
                HeaderMetricCard(
                    modifier = Modifier.weight(1f),
                    label = "بطيء",
                    count = summary.slowCount,
                    accent = StatusSlowOrange,
                    selected = selectedStatus == DeviceConnectionStatus.SLOW,
                    onClick = { onSelectStatus(DeviceConnectionStatus.SLOW) }
                )
            }
        }
    }
}

@Composable
private fun HeaderMetricCard(
    modifier: Modifier = Modifier,
    label: String,
    count: Int,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) accent else Color.White.copy(alpha = 0.12f)
        )
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = count.toString(),
                color = accent,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp
            )
            Text(
                text = label,
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SearchAndFilterSection(
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    availableGroups: List<String>,
    selectedGroup: String?,
    onSelectGroup: (String?) -> Unit,
    selectedStatus: DeviceConnectionStatus?,
    onSelectStatus: (DeviceConnectionStatus?) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            placeholder = {
                Text(
                    text = "ابحث بالاسم أو IP أو MAC أو الموقع أو النوع...",
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = SkyFabBlue
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "مسح البحث")
                    }
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = SkyFabBlue,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface
            )
        )

        // Status filter row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompactFilterChip(
                label = "جميع الحالات",
                selected = selectedStatus == null,
                accent = SkyFabBlue,
                onClick = { onSelectStatus(null) }
            )
            DeviceConnectionStatus.entries.forEach { status ->
                CompactFilterChip(
                    label = status.arabicLabel,
                    selected = selectedStatus == status,
                    accent = statusColor(status),
                    onClick = { onSelectStatus(status) }
                )
            }
        }

        // Location / Group filter row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompactFilterChip(
                label = "كل المواقع",
                selected = selectedGroup == null,
                accent = SkyFabBlue,
                onClick = { onSelectGroup(null) }
            )
            availableGroups.forEach { group ->
                CompactFilterChip(
                    label = group,
                    selected = selectedGroup.equals(group, ignoreCase = true),
                    accent = AccentSky,
                    onClick = { onSelectGroup(group) }
                )
            }
        }
    }
}

@Composable
private fun CompactFilterChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) accent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        )
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun NetworkDeviceCard(
    device: NetworkDeviceEntity,
    isChecking: Boolean,
    onPingClick: () -> Unit,
    onOpenAdminClick: () -> Unit,
    onOpenMapClick: () -> Unit,
    onDetailsClick: () -> Unit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onCopyIp: () -> Unit
) {
    val accent = statusColor(device.lastStatus)
    val hasSavedCredentials = device.username.isNotBlank() || device.encryptedPassword.isNotBlank()
    val hasGpsLocation = DeviceGpsHelper.validateCoordinatePair(device.latitude, device.longitude) != null

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.32f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Row: Icon + Name + Type + Status Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = deviceTypeIcon(device.deviceType),
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = device.name,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (device.deviceNumber.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = SkyFabBlue.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = "#${device.deviceNumber}",
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        color = SkyFabBlue,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        Text(
                            text = buildString {
                                append(device.deviceType.arabicLabel)
                                if (device.manufacturer.isNotBlank()) {
                                    append(" • ")
                                    append(device.manufacturer)
                                }
                            },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                StatusBadge(
                    status = device.lastStatus,
                    isChecking = isChecking
                )
            }

            // IP + Location + Check Method Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.background,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                    modifier = Modifier.clickable(onClick = onCopyIp)
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (device.checkMethod == DeviceCheckMethod.TCP_PORT) {
                                    "${device.ipAddress}:${device.port}"
                                } else {
                                    device.ipAddress
                                },
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = SkyFabBlue
                            )
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "نسخ IP",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocationOn,
                        contentDescription = null,
                        tint = AccentSky,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = device.locationGroup.ifBlank { DefaultDeviceLocationGroups.MAIN_SITE },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Real Ping Metrics Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MetricMiniColumn(
                    label = "الاستجابة",
                    value = device.lastLatencyMs?.let { "$it ms" } ?: "--",
                    valueColor = when {
                        device.lastLatencyMs == null -> MaterialTheme.colorScheme.onSurfaceVariant
                        device.lastLatencyMs >= 120 -> StatusSlowOrange
                        else -> StatusOnlineGreen
                    }
                )
                MetricMiniColumn(
                    label = "فقدان الحزم",
                    value = device.lastPacketLossPercent?.let { "$it%" } ?: "--",
                    valueColor = when (val loss = device.lastPacketLossPercent) {
                        null -> MaterialTheme.colorScheme.onSurfaceVariant
                        0 -> StatusOnlineGreen
                        in 1..99 -> StatusSlowOrange
                        else -> StatusOfflineRed
                    }
                )
                MetricMiniColumn(
                    label = "طريقة الفحص",
                    value = device.checkMethod.shortLabel,
                    valueColor = SkyFabBlue
                )
                MetricMiniColumn(
                    label = "آخر فحص",
                    value = formatShortTimestamp(device.lastCheckedAtMillis),
                    valueColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (device.lastErrorMessage.isNotBlank() && device.lastStatus != DeviceConnectionStatus.ONLINE) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = accent.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = device.lastErrorMessage,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            if (hasGpsLocation && device.latitude != null && device.longitude != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StatusOnlineGreen.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, StatusOnlineGreen.copy(alpha = 0.3f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenMapClick)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MyLocation,
                                contentDescription = null,
                                tint = StatusOnlineGreen,
                                modifier = Modifier.size(15.dp)
                            )
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = DeviceGpsHelper.formatCoordinateSummary(
                                        device.latitude,
                                        device.longitude
                                    ),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = StatusOnlineGreen.copy(alpha = 0.18f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Map,
                                    contentDescription = "فتح في الخرائط",
                                    tint = StatusOnlineGreen,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "فتح في الخرائط",
                                    color = StatusOnlineGreen,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Action Buttons Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = onPingClick,
                    enabled = !isChecking,
                    modifier = Modifier.weight(1.05f),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SkyFabBlue,
                        contentColor = Color.White
                    )
                ) {
                    if (isChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isChecking) "فحص..." else "Ping",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onOpenAdminClick,
                    modifier = Modifier.weight(1.25f),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    border = BorderStroke(
                        1.dp,
                        if (hasSavedCredentials) StatusOnlineGreen.copy(alpha = 0.65f)
                        else SkyFabBlue.copy(alpha = 0.55f)
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInBrowser,
                        contentDescription = null,
                        tint = if (hasSavedCredentials) StatusOnlineGreen else SkyFabBlue,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (hasSavedCredentials) "إدارة (دخول)" else "فتح الإدارة",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (hasSavedCredentials) StatusOnlineGreen else SkyFabBlue,
                        maxLines = 1
                    )
                }

                IconButton(
                    onClick = onDetailsClick,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = "السجل والتفاصيل",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(
                    onClick = onEditClick,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(SkyFabBlue.copy(alpha = 0.12f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "تعديل",
                        tint = SkyFabBlue,
                        modifier = Modifier.size(17.dp)
                    )
                }

                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(StatusOfflineRed.copy(alpha = 0.12f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "حذف",
                        tint = StatusOfflineRed,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(
    status: DeviceConnectionStatus,
    isChecking: Boolean
) {
    val color = if (isChecking) AccentSky else statusColor(status)
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = color.copy(alpha = 0.15f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (isChecking) {
                CircularProgressIndicator(
                    modifier = Modifier.size(10.dp),
                    strokeWidth = 1.8.dp,
                    color = color
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(color)
                )
            }
            Text(
                text = if (isChecking) "جارٍ الفحص" else status.arabicLabel,
                color = color,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun MetricMiniColumn(
    label: String,
    value: String,
    valueColor: Color
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = valueColor
        )
    }
}

@Composable
private fun EmptyDevicesState(onAddFirstDevice: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, SkyFabBlue.copy(alpha = 0.28f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(SkyFabBlue.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Router,
                    contentDescription = null,
                    tint = SkyFabBlue,
                    modifier = Modifier.size(34.dp)
                )
            }
            Text(
                text = "لا توجد أجهزة شبكة مسجلة بعد",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "أضف أجهزة المايكروتك والنانو ستيشن والأكسس بوينت والسويتشات وكاميرات IP لمراقبة حالتها المحلية عبر Ping وفحص المنافذ بدون إنترنت.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 20.sp
            )
            Button(
                onClick = onAddFirstDevice,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = SkyFabBlue)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("إضافة أول جهاز شبكة", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun FilteredEmptyState(onClearFilters: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "لا توجد أجهزة مطابقة لمعايير البحث أو الفلترة",
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            TextButton(onClick = onClearFilters) {
                Text("إعادة ضبط الفلاتر", color = SkyFabBlue, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NetworkDeviceEditorDialog(
    existingDevice: NetworkDeviceEntity?,
    initialPlainPassword: String,
    availableGroups: List<String>,
    rangeScanState: RangeScanUiState,
    onDismiss: () -> Unit,
    onScanRange: (NetworkDeviceFormInput) -> Unit,
    onStopRangeScan: () -> Unit,
    onResetRangeScan: () -> Unit,
    onSaveRange: (NetworkDeviceFormInput, Boolean) -> Unit,
    onSave: (NetworkDeviceFormInput) -> Unit
) {
    var name by remember(existingDevice?.id) { mutableStateOf(existingDevice?.name.orEmpty()) }
    var ipAddress by remember(existingDevice?.id) { mutableStateOf(existingDevice?.ipAddress.orEmpty()) }
    var macAddress by remember(existingDevice?.id) { mutableStateOf(existingDevice?.macAddress.orEmpty()) }
    var deviceType by remember(existingDevice?.id) {
        mutableStateOf(existingDevice?.deviceType ?: NetworkDeviceType.MIKROTIK)
    }
    var manufacturer by remember(existingDevice?.id) {
        mutableStateOf(existingDevice?.manufacturer ?: NetworkDeviceType.MIKROTIK.defaultManufacturer)
    }
    var locationGroup by remember(existingDevice?.id) {
        mutableStateOf(existingDevice?.locationGroup ?: DefaultDeviceLocationGroups.MAIN_SITE)
    }
    var deviceNumber by remember(existingDevice?.id) { mutableStateOf(existingDevice?.deviceNumber.orEmpty()) }
    var checkMethod by remember(existingDevice?.id) {
        mutableStateOf(existingDevice?.checkMethod ?: DeviceCheckMethod.AUTO)
    }
    var portText by remember(existingDevice?.id) {
        mutableStateOf((existingDevice?.port ?: NetworkDeviceType.MIKROTIK.defaultPort).toString())
    }
    var username by remember(existingDevice?.id) { mutableStateOf(existingDevice?.username.orEmpty()) }
    var password by remember(existingDevice?.id) { mutableStateOf(initialPlainPassword) }
    var notes by remember(existingDevice?.id) { mutableStateOf(existingDevice?.notes.orEmpty()) }
    var latitudeText by remember(existingDevice?.id) {
        mutableStateOf(existingDevice?.latitude?.let { DeviceGpsHelper.formatCoordinate(it) }.orEmpty())
    }
    var longitudeText by remember(existingDevice?.id) {
        mutableStateOf(existingDevice?.longitude?.let { DeviceGpsHelper.formatCoordinate(it) }.orEmpty())
    }

    var enableLoginCredentials by remember(existingDevice?.id) {
        mutableStateOf(
            !existingDevice?.username.isNullOrBlank() || initialPlainPassword.isNotBlank()
        )
    }
    var rangeOnlyResponsive by remember { mutableStateOf(true) }
    var showPassword by remember { mutableStateOf(false) }
    var typeMenuExpanded by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    var isFetchingGps by remember { mutableStateOf(false) }
    var gpsStatusMessage by remember { mutableStateOf<String?>(null) }
    var gpsStatusIsError by remember { mutableStateOf(false) }
    var showOpenGpsSettingsAction by remember { mutableStateOf(false) }
    var showMapPickerDialog by remember { mutableStateOf(false) }

    val editorContext = LocalContext.current
    val editorScope = rememberCoroutineScope()

    fun triggerGpsCapture() {
        if (isFetchingGps) return
        editorScope.launch {
            isFetchingGps = true
            gpsStatusMessage = "جارٍ التقاط موقع GPS الحالي..."
            gpsStatusIsError = false
            showOpenGpsSettingsAction = false
            localError = null

            when (val result = DeviceGpsHelper.fetchCurrentGpsLocation(editorContext)) {
                is GpsCaptureResult.Success -> {
                    latitudeText = DeviceGpsHelper.formatCoordinate(result.latitude)
                    longitudeText = DeviceGpsHelper.formatCoordinate(result.longitude)
                    gpsStatusIsError = false
                    showOpenGpsSettingsAction = false
                    gpsStatusMessage = result.accuracyMeters?.let { acc ->
                        "تم تحديد الموقع بنجاح (دقة التقاط ±${acc.toInt()} متر)"
                    } ?: "تم تحديد موقع GPS بنجاح"
                }
                GpsCaptureResult.GpsDisabled -> {
                    gpsStatusIsError = true
                    showOpenGpsSettingsAction = true
                    gpsStatusMessage = "خدمة الموقع (GPS) مغلقة حالياً. فعّل GPS ثم أعد المحاولة أو أدخل الإحداثيات يدوياً."
                }
                GpsCaptureResult.PermissionRequired -> {
                    gpsStatusIsError = true
                    showOpenGpsSettingsAction = false
                    gpsStatusMessage = "يلزم منح صلاحية الموقع لالتقاط الإحداثيات تلقائياً، أو يمكنك إدخالها يدوياً."
                }
                is GpsCaptureResult.Error -> {
                    gpsStatusIsError = true
                    showOpenGpsSettingsAction = false
                    gpsStatusMessage = result.message
                }
            }
            isFetchingGps = false
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            triggerGpsCapture()
        } else {
            gpsStatusIsError = true
            showOpenGpsSettingsAction = false
            gpsStatusMessage = "تم رفض صلاحية الموقع. يمكنك إدخال خط العرض وخط الطول يدوياً في أي وقت."
        }
    }

    val parsedCoordinates = remember(latitudeText, longitudeText) {
        DeviceGpsHelper.parseCoordinatePair(latitudeText, longitudeText)
    }

    val isRangeMode = existingDevice == null && NetworkDevicePingEngine.isIpRangeInput(ipAddress)
    val parsedRange = remember(ipAddress, isRangeMode) {
        if (isRangeMode) NetworkDevicePingEngine.parseIpRange(ipAddress) else null
    }

    fun buildCurrentForm(): NetworkDeviceFormInput = NetworkDeviceFormInput(
        id = existingDevice?.id ?: 0L,
        name = name,
        ipAddress = ipAddress,
        macAddress = if (isRangeMode) "" else macAddress,
        deviceType = deviceType,
        manufacturer = manufacturer,
        locationGroup = locationGroup,
        deviceNumber = deviceNumber,
        checkMethod = checkMethod,
        portText = portText,
        username = if (enableLoginCredentials) username else "",
        password = if (enableLoginCredentials) password else "",
        notes = notes,
        latitudeText = if (isRangeMode) "" else latitudeText,
        longitudeText = if (isRangeMode) "" else longitudeText
    )

    Dialog(
        onDismissRequest = {
            if (!rangeScanState.isSaving) onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 20.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (existingDevice != null) "تعديل جهاز شبكة"
                        else if (isRangeMode) "إضافة وفحص نطاق IP"
                        else "إضافة جهاز شبكة جديد",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(
                        onClick = { if (!rangeScanState.isSaving) onDismiss() }
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "إغلاق")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val activeError = localError ?: rangeScanState.errorMessage
                    if (!activeError.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = StatusOfflineRed.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = activeError,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                color = StatusOfflineRed,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it; localError = null },
                        label = {
                            Text(
                                if (isRangeMode) "بادئة اسم الجهاز (اختياري للنطاق)"
                                else "اسم الجهاز *"
                            )
                        },
                        placeholder = {
                            Text(
                                if (isRangeMode) {
                                    val sampleIp = (parsedRange as? IpRangeParseResult.Valid)?.startIp ?: "10.0.0.4"
                                    "تلقائي: ${NetworkDevicePingEngine.buildAutoDeviceName("", deviceType, sampleIp)}"
                                } else {
                                    "مثال: مايكروتك البرج الرئيسي أو نانو قطاع 1"
                                }
                            )
                        },
                        supportingText = if (isRangeMode) {
                            {
                                val sampleIp = (parsedRange as? IpRangeParseResult.Valid)?.startIp ?: "10.0.0.4"
                                Text(
                                    text = "التسمية التلقائية للأجهزة: ${NetworkDevicePingEngine.buildAutoDeviceName(name, deviceType, sampleIp)}",
                                    fontSize = 11.sp,
                                    color = SkyFabBlue
                                )
                            }
                        } else null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = ipAddress,
                            onValueChange = {
                                ipAddress = it
                                localError = null
                                if (rangeScanState.items.isNotEmpty() || rangeScanState.errorMessage != null) {
                                    onResetRangeScan()
                                }
                            },
                            label = {
                                Text(
                                    if (existingDevice == null) "IP Address أو نطاق (10.0.0.4-10.0.0.9) *"
                                    else "IP Address / Hostname *"
                                )
                            },
                            placeholder = {
                                Text(
                                    if (existingDevice == null) "10.0.0.4 أو 10.0.0.4-10.0.0.9"
                                    else "192.168.88.1"
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }

                    // IP Range Detection, Scanning & Batch Add Panel
                    if (isRangeMode) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = SkyFabBlue.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, SkyFabBlue.copy(alpha = 0.35f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                when (parsedRange) {
                                    is IpRangeParseResult.Invalid -> {
                                        Text(
                                            text = parsedRange.errorMessage,
                                            color = StatusOfflineRed,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    is IpRangeParseResult.Valid -> {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "وضع إضافة نطاق IP (${parsedRange.ips.size} عنوان)",
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 13.sp,
                                                    color = SkyFabBlue
                                                )
                                                Text(
                                                    text = "من ${parsedRange.startIp} إلى ${parsedRange.endIp} • دون تكرار الأجهزة الموجودة",
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }

                                        // Mode selection: Responsive only vs All IPs in range
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            CompactFilterChip(
                                                label = "فحص وإضافة المستجيبة فقط",
                                                selected = rangeOnlyResponsive,
                                                accent = StatusOnlineGreen,
                                                onClick = { rangeOnlyResponsive = true }
                                            )
                                            CompactFilterChip(
                                                label = "إضافة كل عناوين الرنج",
                                                selected = !rangeOnlyResponsive,
                                                accent = SkyFabBlue,
                                                onClick = { rangeOnlyResponsive = false }
                                            )
                                        }

                                        OutlinedButton(
                                            onClick = {
                                                if (rangeScanState.isScanning) {
                                                    onStopRangeScan()
                                                } else {
                                                    localError = null
                                                    onScanRange(buildCurrentForm())
                                                }
                                            },
                                            enabled = !rangeScanState.isSaving,
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(
                                                1.dp,
                                                if (rangeScanState.isScanning) StatusOfflineRed else SkyFabBlue
                                            )
                                        ) {
                                            Icon(
                                                imageVector = if (rangeScanState.isScanning) Icons.Rounded.StopCircle else Icons.Rounded.NetworkCheck,
                                                contentDescription = null,
                                                tint = if (rangeScanState.isScanning) StatusOfflineRed else SkyFabBlue,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = if (rangeScanState.isScanning) {
                                                    "إيقاف الفحص (${rangeScanState.scannedCount}/${rangeScanState.totalCount})"
                                                } else {
                                                    "فحص عناوين النطاق الآن (${parsedRange.ips.size})"
                                                },
                                                color = if (rangeScanState.isScanning) StatusOfflineRed else SkyFabBlue,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp
                                            )
                                        }

                                        if (rangeScanState.isScanning && rangeScanState.totalCount > 0) {
                                            LinearProgressIndicator(
                                                progress = {
                                                    (rangeScanState.scannedCount.toFloat() / rangeScanState.totalCount.toFloat())
                                                        .coerceIn(0f, 1f)
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(5.dp)
                                                    .clip(RoundedCornerShape(4.dp)),
                                                color = AccentSky
                                            )
                                        }

                                        if (rangeScanState.items.isNotEmpty()) {
                                            Text(
                                                text = "نتائج الفحص: مستجيب (${rangeScanState.responsiveCount}) • جديد للإضافة (${rangeScanState.newResponsiveCount})",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                rangeScanState.items.take(12).forEach { item ->
                                                    val itemColor = statusColor(item.status)
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .background(MaterialTheme.colorScheme.surface)
                                                            .padding(horizontal = 8.dp, vertical = 5.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween
                                                    ) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                        ) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(8.dp)
                                                                    .clip(CircleShape)
                                                                    .background(itemColor)
                                                            )
                                                            Text(
                                                                text = item.ipAddress,
                                                                fontFamily = FontFamily.Monospace,
                                                                fontSize = 12.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = MaterialTheme.colorScheme.onSurface
                                                            )
                                                        }
                                                        Text(
                                                            text = buildString {
                                                                if (item.alreadyExists) append("موجود مسبقاً • ")
                                                                append(item.status.arabicLabel)
                                                                item.latencyMs?.let { append(" ($it ms)") }
                                                            },
                                                            fontSize = 11.sp,
                                                            color = itemColor,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                    }
                                                }
                                                if (rangeScanState.items.size > 12) {
                                                    Text(
                                                        text = "... و ${rangeScanState.items.size - 12} عنوان آخر",
                                                        fontSize = 11.sp,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    null -> Unit
                                }
                            }
                        }
                    }

                    // Device Type Dropdown
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = deviceType.arabicLabel,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("نوع الجهاز") },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = false,
                            colors = OutlinedTextFieldDefaults.colors(
                                disabledTextColor = MaterialTheme.colorScheme.onSurface,
                                disabledBorderColor = MaterialTheme.colorScheme.outline,
                                disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            shape = RoundedCornerShape(12.dp)
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { typeMenuExpanded = true }
                        )
                        DropdownMenu(
                            expanded = typeMenuExpanded,
                            onDismissRequest = { typeMenuExpanded = false }
                        ) {
                            NetworkDeviceType.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.arabicLabel) },
                                    onClick = {
                                        deviceType = option
                                        if (existingDevice == null) {
                                            portText = option.defaultPort.toString()
                                            if (option.defaultManufacturer.isNotBlank()) {
                                                manufacturer = option.defaultManufacturer
                                            }
                                        }
                                        typeMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = manufacturer,
                            onValueChange = { manufacturer = it },
                            label = { Text("الشركة المصنعة") },
                            placeholder = { Text("MikroTik / Ubiquiti") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        OutlinedTextField(
                            value = deviceNumber,
                            onValueChange = { deviceNumber = it },
                            label = { Text("رقم الجهاز") },
                            placeholder = { Text("AP-01") },
                            singleLine = true,
                            modifier = Modifier.weight(0.8f),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }

                    // Location / Group field + quick select chips
                    Text(
                        text = "الموقع / المجموعة (اختر أو اكتب مجموعة مخصصة)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableGroups.forEach { group ->
                            CompactFilterChip(
                                label = group,
                                selected = locationGroup.trim().equals(group, ignoreCase = true),
                                accent = SkyFabBlue,
                                onClick = { locationGroup = group }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = locationGroup,
                        onValueChange = { locationGroup = it },
                        label = { Text("اسم الموقع أو المجموعة") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )

                    // Optional GPS Coordinates Capture (strictly on button click, never auto-captured on open or range add)
                    if (isRangeMode) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.background,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MyLocation,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "لا يتم التقاط GPS تلقائياً عند إضافة نطاق أجهزة؛ يمكنك تعديل كل جهاز لاحقاً وتحديد موقعه عبر GPS.",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.background,
                            border = BorderStroke(
                                1.dp,
                                if (parsedCoordinates is CoordinateParseResult.Valid) StatusOnlineGreen.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MyLocation,
                                            contentDescription = null,
                                            tint = if (parsedCoordinates is CoordinateParseResult.Valid) StatusOnlineGreen else SkyFabBlue,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column {
                                            Text(
                                                text = "موقع الجهاز عبر GPS (اختياري)",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "اختر موقع الجهاز بدقة من الخريطة، أو التقط GPS، أو أدخل الإحداثيات يدوياً",
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                if (latitudeText.isNotBlank() || longitudeText.isNotBlank()) {
                                    IconButton(
                                        onClick = {
                                            latitudeText = ""
                                            longitudeText = ""
                                            gpsStatusMessage = null
                                            showOpenGpsSettingsAction = false
                                            localError = null
                                        },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "مسح الإحداثيات",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    OutlinedTextField(
                                        value = latitudeText,
                                        onValueChange = {
                                            latitudeText = it
                                            localError = null
                                        },
                                        label = { Text("خط العرض (Lat)") },
                                        placeholder = { Text("15.369445") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    OutlinedTextField(
                                        value = longitudeText,
                                        onValueChange = {
                                            longitudeText = it
                                            localError = null
                                        },
                                        label = { Text("خط الطول (Lng)") },
                                        placeholder = { Text("44.191006") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    localError = null
                                    showMapPickerDialog = true
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SkyFabBlue,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Map,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "فتح الخريطة لتحديد الموقع",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp,
                                    maxLines = 1
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        if (DeviceGpsHelper.hasLocationPermission(editorContext)) {
                                            triggerGpsCapture()
                                        } else {
                                            locationPermissionLauncher.launch(
                                                arrayOf(
                                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                                )
                                            )
                                        }
                                    },
                                    enabled = !isFetchingGps,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, SkyFabBlue.copy(alpha = 0.65f))
                                ) {
                                    if (isFetchingGps) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(15.dp),
                                            strokeWidth = 2.dp,
                                            color = SkyFabBlue
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.MyLocation,
                                            contentDescription = null,
                                            tint = SkyFabBlue,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isFetchingGps) "جارٍ التقاط GPS..." else "تحديد موقع GPS",
                                        color = SkyFabBlue,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        maxLines = 1
                                    )
                                }

                                if (parsedCoordinates is CoordinateParseResult.Valid) {
                                    Button(
                                        onClick = {
                                            val opened = DeviceGpsHelper.openCoordinatesInMaps(
                                                context = editorContext,
                                                latitude = parsedCoordinates.latitude,
                                                longitude = parsedCoordinates.longitude,
                                                label = name.ifBlank { ipAddress.ifBlank { "جهاز شبكة" } }
                                            )
                                            if (!opened) {
                                                gpsStatusIsError = true
                                                gpsStatusMessage = "تعذر العثور على تطبيق خرائط على هذا الجهاز"
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = StatusOnlineGreen,
                                            contentColor = Color.White
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Map,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = "فتح في الخرائط",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }

                            if (!gpsStatusMessage.isNullOrBlank()) {
                                val msgColor = if (gpsStatusIsError) StatusSlowOrange else StatusOnlineGreen
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = msgColor.copy(alpha = 0.12f)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = gpsStatusMessage.orEmpty(),
                                            color = msgColor,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (showOpenGpsSettingsAction) {
                                            TextButton(
                                                onClick = { DeviceGpsHelper.openLocationSettings(editorContext) },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = "تفعيل GPS",
                                                    color = SkyFabBlue,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 11.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    }

                    // Check Method selector
                    Text(
                        text = "طريقة الفحص المحلي",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DeviceCheckMethod.entries.forEach { method ->
                            val isSelected = checkMethod == method
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { checkMethod = method },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) SkyFabBlue.copy(alpha = 0.18f)
                                else MaterialTheme.colorScheme.background,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) SkyFabBlue else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                )
                            ) {
                                Text(
                                    text = method.shortLabel,
                                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp),
                                    color = if (isSelected) SkyFabBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            OutlinedTextField(
                                value = portText,
                                onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
                                label = { Text("Port") },
                                placeholder = { Text("8291") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(0.7f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            OutlinedTextField(
                                value = macAddress,
                                onValueChange = { macAddress = it; localError = null },
                                label = { Text("MAC (اختياري)") },
                                placeholder = { Text("AA:BB:CC:DD:EE:FF") },
                                singleLine = true,
                                modifier = Modifier.weight(1.3f),
                                shape = RoundedCornerShape(12.dp)
                            )
                        }
                    }

                    // Optional Device Management Login Credentials (linked to "فتح الإدارة")
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.background,
                        border = BorderStroke(
                            1.dp,
                            if (enableLoginCredentials) StatusOnlineGreen.copy(alpha = 0.45f)
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.VpnKey,
                                        contentDescription = null,
                                        tint = if (enableLoginCredentials) StatusOnlineGreen else SkyFabBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "بيانات الدخول لفتح إدارة الجهاز",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "تُنسخ تلقائياً عند فتح صفحة الويب http://IP للدخول السريع",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Switch(
                                    checked = enableLoginCredentials,
                                    onCheckedChange = { enableLoginCredentials = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = StatusOnlineGreen
                                    )
                                )
                            }

                            if (enableLoginCredentials) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    OutlinedTextField(
                                        value = username,
                                        onValueChange = { username = it },
                                        label = { Text("اسم المستخدم (مثل admin / ubnt)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    OutlinedTextField(
                                        value = password,
                                        onValueChange = { password = it },
                                        label = { Text("كلمة المرور (تُحفظ مشفرة محلياً)") },
                                        singleLine = true,
                                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                        trailingIcon = {
                                            IconButton(onClick = { showPassword = !showPassword }) {
                                                Icon(
                                                    imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                    contentDescription = "إظهار/إخفاء كلمة المرور"
                                                )
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("ملاحظات إضافية") },
                        placeholder = { Text("ارتفاع البرج، اتجاه الأنتينا، رقم السلك، إلخ...") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { if (!rangeScanState.isSaving) onDismiss() },
                        enabled = !rangeScanState.isSaving,
                        modifier = Modifier.weight(0.9f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("إلغاء")
                    }
                    Button(
                        onClick = {
                            val form = buildCurrentForm()
                            val cleanPortText = form.portText.trim()
                            val parsedPort = cleanPortText.toIntOrNull()

                            if (cleanPortText.isNotEmpty() && (parsedPort == null || parsedPort !in 1..65535)) {
                                localError = "رقم المنفذ يجب أن يكون بين 1 و 65535"
                                return@Button
                            }
                            if (cleanPortText.isEmpty() && form.checkMethod == DeviceCheckMethod.TCP_PORT) {
                                localError = "يرجى تحديد رقم المنفذ عند اختيار فحص TCP Port"
                                return@Button
                            }

                            if (!isRangeMode) {
                                val coordsCheck = DeviceGpsHelper.parseCoordinatePair(form.latitudeText, form.longitudeText)
                                if (coordsCheck is CoordinateParseResult.Invalid) {
                                    localError = coordsCheck.errorMessage
                                    return@Button
                                }
                            }

                            if (isRangeMode) {
                                when (val rangeRes = parsedRange) {
                                    is IpRangeParseResult.Invalid -> {
                                        localError = rangeRes.errorMessage
                                    }
                                    is IpRangeParseResult.Valid -> {
                                        localError = null
                                        onSaveRange(form, rangeOnlyResponsive)
                                    }
                                    null -> {
                                        localError = "صيغة نطاق IP غير صالحة"
                                    }
                                }
                            } else {
                                if (form.name.trim().isEmpty()) {
                                    localError = "يرجى إدخال اسم الجهاز (أو أدخل نطاق IP مثل 10.0.0.4-10.0.0.9)"
                                } else if (!NetworkDevicePingEngine.isValidHostOrIp(form.ipAddress.trim())) {
                                    localError = "عنوان IP أو نطاق IP غير صالح (مثال: 10.0.0.4 أو 10.0.0.4-10.0.0.9)"
                                } else if (!NetworkDevicePingEngine.isValidMacAddress(form.macAddress.trim())) {
                                    localError = "صيغة MAC غير صالحة (مثال: AA:BB:CC:DD:EE:FF)"
                                } else {
                                    onSave(form)
                                }
                            }
                        },
                        enabled = !rangeScanState.isSaving && !rangeScanState.isScanning,
                        modifier = Modifier.weight(1.6f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SkyFabBlue)
                    ) {
                        if (rangeScanState.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        val buttonText = when {
                            rangeScanState.isSaving -> "جارٍ الحفظ..."
                            existingDevice != null -> "حفظ التعديلات"
                            isRangeMode && rangeOnlyResponsive -> {
                                if (rangeScanState.isComplete) {
                                    "إضافة المستجيبة (${rangeScanState.newResponsiveCount})"
                                } else {
                                    "فحص وإضافة المستجيبة"
                                }
                            }
                            isRangeMode -> {
                                val total = (parsedRange as? IpRangeParseResult.Valid)?.ips?.size ?: 0
                                "إضافة كل الرنج ($total)"
                            }
                            else -> "حفظ الجهاز"
                        }
                        Text(
                            text = buttonText,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }

    if (showMapPickerDialog) {
        val currentValid = parsedCoordinates as? CoordinateParseResult.Valid
        InteractiveMapPickerDialog(
            initialLatitude = currentValid?.latitude ?: existingDevice?.latitude,
            initialLongitude = currentValid?.longitude ?: existingDevice?.longitude,
            deviceTitle = name.trim().ifBlank { ipAddress.trim() },
            onDismiss = { showMapPickerDialog = false },
            onConfirmLocation = { lat, lng ->
                latitudeText = DeviceGpsHelper.formatCoordinate(lat)
                longitudeText = DeviceGpsHelper.formatCoordinate(lng)
                gpsStatusIsError = false
                showOpenGpsSettingsAction = false
                localError = null
                gpsStatusMessage =
                    "تم تحديد الموقع من الخريطة بنجاح (${DeviceGpsHelper.formatCoordinateSummary(lat, lng)})"
                showMapPickerDialog = false
            }
        )
    }
}

@Composable
private fun NetworkDeviceDetailsDialog(
    device: NetworkDeviceEntity,
    decryptedPassword: String,
    pingLogs: List<NetworkDevicePingLogEntity>,
    isChecking: Boolean,
    onDismiss: () -> Unit,
    onOpenAdmin: () -> Unit,
    onOpenMap: () -> Unit,
    onPingNow: () -> Unit,
    onEdit: () -> Unit,
    onCopyText: (String) -> Unit
) {
    var showPassword by remember { mutableStateOf(false) }
    val adminUrl = remember(device.ipAddress, device.port, device.deviceType) {
        NetworkDevicePingEngine.buildDeviceManagementUrl(device.ipAddress, device.port, device.deviceType)
    }
    val validCoords = remember(device.latitude, device.longitude) {
        DeviceGpsHelper.validateCoordinatePair(device.latitude, device.longitude)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 22.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = device.name,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${device.deviceType.arabicLabel} • ${device.locationGroup}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusBadge(status = device.lastStatus, isChecking = isChecking)
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!adminUrl.isNullOrBlank()) {
                        Button(
                            onClick = onOpenAdmin,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = StatusOnlineGreen,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInBrowser,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (decryptedPassword.isNotBlank() || device.username.isNotBlank()) {
                                    "فتح صفحة الإدارة ($adminUrl) + نسخ الدخول"
                                } else {
                                    "فتح صفحة إدارة الجهاز ($adminUrl)"
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                    }

                    if (validCoords != null) {
                        val coordsSummary = DeviceGpsHelper.formatCoordinateSummary(validCoords.first, validCoords.second)
                        OutlinedButton(
                            onClick = onOpenMap,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SkyFabBlue)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Map,
                                contentDescription = null,
                                tint = SkyFabBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "فتح الموقع في الخرائط ($coordsSummary)",
                                color = SkyFabBlue,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                        DetailRowItem(
                            label = "إحداثيات GPS (خط العرض، خط الطول)",
                            value = coordsSummary,
                            copyable = true,
                            onCopy = { onCopyText(coordsSummary) }
                        )
                    }

                    DetailRowItem("عنوان IP", device.ipAddress, copyable = true, onCopy = { onCopyText(device.ipAddress) })
                    if (device.macAddress.isNotBlank()) {
                        DetailRowItem("عنوان MAC", device.macAddress, copyable = true, onCopy = { onCopyText(device.macAddress) })
                    }
                    DetailRowItem("طريقة الفحص / المنفذ", "${device.checkMethod.arabicLabel} (Port: ${device.port})")
                    if (device.manufacturer.isNotBlank()) {
                        DetailRowItem("الشركة المصنعة", device.manufacturer)
                    }
                    if (device.deviceNumber.isNotBlank()) {
                        DetailRowItem("رقم الجهاز", device.deviceNumber)
                    }
                    if (device.username.isNotBlank()) {
                        DetailRowItem("اسم المستخدم", device.username, copyable = true, onCopy = { onCopyText(device.username) })
                    }
                    if (decryptedPassword.isNotBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.background)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("كلمة المرور (مشفرة محلياً)", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = if (showPassword) decryptedPassword else "••••••••",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Row {
                                IconButton(onClick = { showPassword = !showPassword }) {
                                    Icon(
                                        imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "إظهار/إخفاء",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(onClick = { onCopyText(decryptedPassword) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "نسخ",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                    if (device.notes.isNotBlank()) {
                        DetailRowItem("الملاحظات", device.notes)
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "سجل الفحوصات الأخيرة (${pingLogs.size})",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        color = SkyFabBlue
                    )

                    if (pingLogs.isEmpty()) {
                        Text(
                            text = "لم يتم تسجيل أي عملية فحص لهذا الجهاز بعد. اضغط «فحص الآن» لإجراء فحص حقيقي.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        pingLogs.forEach { log ->
                            val logColor = statusColor(log.status)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.background,
                                border = BorderStroke(1.dp, logColor.copy(alpha = 0.3f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(logColor)
                                            )
                                            Text(
                                                text = log.status.arabicLabel,
                                                color = logColor,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp
                                            )
                                            Text(
                                                text = "• ${log.checkMethod.shortLabel}",
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontSize = 11.sp
                                            )
                                        }
                                        if (log.errorMessage.isNotBlank()) {
                                            Text(
                                                text = log.errorMessage,
                                                fontSize = 11.sp,
                                                color = logColor.copy(alpha = 0.9f)
                                            )
                                        }
                                        Text(
                                            text = formatFullTimestamp(log.checkedAtMillis),
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = log.latencyMs?.let { "$it ms" } ?: "--",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            color = logColor
                                        )
                                        Text(
                                            text = "فقدان ${log.packetLossPercent}% (${log.packetsReceived}/${log.packetsSent})",
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onPingNow,
                        enabled = !isChecking,
                        modifier = Modifier.weight(1.2f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SkyFabBlue)
                    ) {
                        Text(if (isChecking) "جارٍ الفحص..." else "فحص الآن", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onEdit,
                        modifier = Modifier.weight(0.9f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("تعديل")
                    }
                    TextButton(onClick = onDismiss) {
                        Text("إغلاق")
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRowItem(
    label: String,
    value: String,
    copyable: Boolean = false,
    onCopy: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        if (copyable && onCopy != null) {
            IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "نسخ",
                    tint = SkyFabBlue,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

private fun statusColor(status: DeviceConnectionStatus): Color = when (status) {
    DeviceConnectionStatus.ONLINE -> StatusOnlineGreen
    DeviceConnectionStatus.SLOW -> StatusSlowOrange
    DeviceConnectionStatus.OFFLINE -> StatusOfflineRed
    DeviceConnectionStatus.UNCHECKED -> StatusUncheckedGray
}

private fun deviceTypeIcon(type: NetworkDeviceType): ImageVector = when (type) {
    NetworkDeviceType.MIKROTIK, NetworkDeviceType.ROUTER -> Icons.Rounded.Router
    NetworkDeviceType.UBIQUITI, NetworkDeviceType.NANOSTATION -> Icons.Rounded.SettingsInputAntenna
    NetworkDeviceType.ACCESS_POINT -> Icons.Rounded.Wifi
    NetworkDeviceType.SWITCH -> Icons.Rounded.Hub
    NetworkDeviceType.SERVER -> Icons.Rounded.Dns
    NetworkDeviceType.IP_CAMERA -> Icons.Rounded.Videocam
    NetworkDeviceType.OTHER -> Icons.Rounded.Memory
}

private fun formatShortTimestamp(millis: Long): String {
    if (millis <= 0L) return "لم يُفحص"
    return runCatching {
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(millis))
    }.getOrDefault("--")
}

private fun formatFullTimestamp(millis: Long): String {
    if (millis <= 0L) return "لم يُفحص"
    return runCatching {
        SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.US).format(Date(millis))
    }.getOrDefault("--")
}

private fun openDeviceWebManagement(
    context: Context,
    clipboard: ClipboardManager,
    device: NetworkDeviceEntity,
    decryptedPassword: String,
    onFeedback: (String, Boolean) -> Unit
) {
    val url = NetworkDevicePingEngine.buildDeviceManagementUrl(
        ipAddress = device.ipAddress,
        port = device.port,
        deviceType = device.deviceType
    )
    if (url.isNullOrBlank()) {
        onFeedback("عنوان الجهاز غير صالح لفتح صفحة الإدارة", true)
        return
    }

    val hasUser = device.username.isNotBlank()
    val hasPass = decryptedPassword.isNotBlank()
    if (hasPass) {
        clipboard.setText(AnnotatedString(decryptedPassword))
    } else if (hasUser) {
        clipboard.setText(AnnotatedString(device.username))
    }

    val opened = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    if (!opened) {
        onFeedback("تعذر العثور على متصفح ويب لفتح $url", true)
        return
    }

    val message = when {
        hasUser && hasPass ->
            "تم فتح $url • المستخدم: ${device.username} (تم نسخ كلمة المرور للحافظة)"
        hasPass ->
            "تم فتح $url • تم نسخ كلمة المرور للحافظة للّصق المباشر"
        hasUser ->
            "تم فتح $url • تم نسخ اسم المستخدم (${device.username}) للحافظة"
        else ->
            "تم فتح صفحة إدارة الجهاز: $url"
    }
    onFeedback(message, false)
}
