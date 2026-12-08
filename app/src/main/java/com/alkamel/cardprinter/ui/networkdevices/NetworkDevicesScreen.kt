package com.alkamel.cardprinter.ui.networkdevices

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
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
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
import com.alkamel.cardprinter.data.network.NetworkDevicePingEngine
import com.alkamel.cardprinter.ui.theme.HeaderNavy
import com.alkamel.cardprinter.ui.theme.SkyFabBlue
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
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current

    var showEditorDialog by remember { mutableStateOf(false) }
    var editingDevice by remember { mutableStateOf<NetworkDeviceEntity?>(null) }
    var deviceToDelete by remember { mutableStateOf<NetworkDeviceEntity?>(null) }
    var detailsDeviceId by remember { mutableStateOf<Long?>(null) }

    val detailsDevice = remember(detailsDeviceId, state.allDevices) {
        detailsDeviceId?.let { id -> state.allDevices.find { it.id == id } }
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
                            onDetailsClick = {
                                detailsDeviceId = device.id
                                viewModel.selectDeviceForHistory(device.id)
                            },
                            onEditClick = {
                                editingDevice = device
                                showEditorDialog = true
                            },
                            onDeleteClick = { deviceToDelete = device },
                            onCopyIp = {
                                clipboard.setText(AnnotatedString(device.ipAddress))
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
            onDismiss = { showEditorDialog = false },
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
            onPingNow = { viewModel.pingSingleDevice(detailsDevice) },
            onEdit = {
                detailsDeviceId = null
                viewModel.selectDeviceForHistory(null)
                editingDevice = detailsDevice
                showEditorDialog = true
            },
            onCopyText = { text ->
                clipboard.setText(AnnotatedString(text))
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
    onSelectStatus: (DeviceConnectionStatus?) -> Unit
) {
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
                            text = "فحص محلي حقيقي (Ping / TCP) • يعمل أوفلاين",
                            color = AccentSky.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Button(
                    onClick = onPingAllClick,
                    enabled = hasDevices || isBatchChecking,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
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
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isBatchChecking) "إيقاف ($batchCompleted/$batchTotal)" else "فحص الكل",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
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
    onDetailsClick: () -> Unit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onCopyIp: () -> Unit
) {
    val accent = statusColor(device.lastStatus)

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

            // Action Buttons Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPingClick,
                    enabled = !isChecking,
                    modifier = Modifier.weight(1.2f),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SkyFabBlue,
                        contentColor = Color.White
                    )
                ) {
                    if (isChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isChecking) "جارٍ الفحص..." else "فحص Ping",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }

                OutlinedButton(
                    onClick = onDetailsClick,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("السجل", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }

                IconButton(
                    onClick = onEditClick,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(SkyFabBlue.copy(alpha = 0.12f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "تعديل",
                        tint = SkyFabBlue,
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(StatusOfflineRed.copy(alpha = 0.12f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "حذف",
                        tint = StatusOfflineRed,
                        modifier = Modifier.size(18.dp)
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
    onDismiss: () -> Unit,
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

    var showPassword by remember { mutableStateOf(false) }
    var typeMenuExpanded by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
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
                        text = if (existingDevice != null) "تعديل جهاز شبكة" else "إضافة جهاز شبكة جديد",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(onClick = onDismiss) {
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
                    if (!localError.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = StatusOfflineRed.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = localError!!,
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
                        label = { Text("اسم الجهاز *") },
                        placeholder = { Text("مثال: مايكروتك البرج الرئيسي أو نانو قطاع 1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = ipAddress,
                            onValueChange = { ipAddress = it; localError = null },
                            label = { Text("IP Address / Hostname *") },
                            placeholder = { Text("192.168.88.1") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        )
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

                    // Optional Device Login Credentials (encrypted locally)
                    Text(
                        text = "بيانات الدخول للجهاز (اختياري • تُحفظ مشفرة محلياً)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("اسم المستخدم (اختياري)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("كلمة المرور (اختياري)") },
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
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("إلغاء")
                    }
                    Button(
                        onClick = {
                            val form = NetworkDeviceFormInput(
                                id = existingDevice?.id ?: 0L,
                                name = name,
                                ipAddress = ipAddress,
                                macAddress = macAddress,
                                deviceType = deviceType,
                                manufacturer = manufacturer,
                                locationGroup = locationGroup,
                                deviceNumber = deviceNumber,
                                checkMethod = checkMethod,
                                portText = portText,
                                username = username,
                                password = password,
                                notes = notes
                            )
                            val cleanPortText = form.portText.trim()
                            val parsedPort = cleanPortText.toIntOrNull()
                            if (form.name.trim().isEmpty()) {
                                localError = "يرجى إدخال اسم الجهاز"
                            } else if (!NetworkDevicePingEngine.isValidHostOrIp(form.ipAddress.trim())) {
                                localError = "عنوان IP أو اسم المضيف غير صالح (مثال: 192.168.88.1)"
                            } else if (!NetworkDevicePingEngine.isValidMacAddress(form.macAddress.trim())) {
                                localError = "صيغة MAC غير صالحة (مثال: AA:BB:CC:DD:EE:FF)"
                            } else if (cleanPortText.isNotEmpty() && (parsedPort == null || parsedPort !in 1..65535)) {
                                localError = "رقم المنفذ يجب أن يكون بين 1 و 65535"
                            } else if (cleanPortText.isEmpty() && form.checkMethod == DeviceCheckMethod.TCP_PORT) {
                                localError = "يرجى تحديد رقم المنفذ عند اختيار فحص TCP Port"
                            } else {
                                onSave(form)
                            }
                        },
                        modifier = Modifier.weight(1.4f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SkyFabBlue)
                    ) {
                        Text(
                            text = if (existingDevice != null) "حفظ التعديلات" else "حفظ الجهاز",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NetworkDeviceDetailsDialog(
    device: NetworkDeviceEntity,
    decryptedPassword: String,
    pingLogs: List<NetworkDevicePingLogEntity>,
    isChecking: Boolean,
    onDismiss: () -> Unit,
    onPingNow: () -> Unit,
    onEdit: () -> Unit,
    onCopyText: (String) -> Unit
) {
    var showPassword by remember { mutableStateOf(false) }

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
