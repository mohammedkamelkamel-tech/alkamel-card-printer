package com.alkamel.cardprinter.ui.maintenance

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alkamel.cardprinter.data.mikrotik.MikrotikMaintenanceManager
import com.alkamel.cardprinter.data.mikrotik.RouterMaintenancePresence
import com.alkamel.cardprinter.ui.theme.HeaderNavy
import com.alkamel.cardprinter.ui.theme.SkyFabBlue

private val MaintenanceAccentSky = Color(0xFF38BDF8)
private val MaintenanceSuccessGreen = Color(0xFF22C55E)
private val MaintenanceWarningAmber = Color(0xFFF59E0B)
private val MaintenanceDangerRed = Color(0xFFEF4444)

@Composable
fun MaintenanceScreen(
    viewModel: MaintenanceViewModel,
    onNavigateBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showConfirmRunDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            MaintenanceHeader(
                networkName = state.networkName,
                hostPortLabel = state.hostPortLabel,
                hasConfiguredRouter = state.hasConfiguredRouter,
                selectedTab = state.selectedTab,
                onSelectTab = { viewModel.selectTab(it) },
                onNavigateBack = onNavigateBack
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!state.hasConfiguredRouter) {
                    StatusNoticeCard(
                        title = "لا يوجد راوتر مايكروتيك متصل",
                        message = "يرجى تسجيل الدخول إلى راوتر المايكروتيك أولاً ليتمكن التطبيق من تنفيذ الصيانة أو إضافة الأوامر عبر RouterOS API.",
                        tone = MaintenanceFeedbackTone.WARNING
                    )
                }

                if (state.isBusy && state.activeStepMessage.isNotBlank()) {
                    ActiveOperationCard(stepMessage = state.activeStepMessage)
                }

                if (!state.statusMessage.isNullOrBlank()) {
                    val title = when (state.statusTone) {
                        MaintenanceFeedbackTone.SUCCESS -> "تم التنفيذ بنجاح"
                        MaintenanceFeedbackTone.INFO -> "حالة الأوامر في الراوتر"
                        MaintenanceFeedbackTone.WARNING -> "تنبيه"
                        MaintenanceFeedbackTone.ERROR -> "تعذر إكمال العملية"
                    }
                    StatusNoticeCard(
                        title = title,
                        message = state.statusMessage.orEmpty(),
                        tone = state.statusTone
                    )
                }

                when (state.selectedTab) {
                    MaintenanceTab.RUN_NOW -> {
                        RunMaintenanceNowTabContent(
                            isBusy = state.isBusy,
                            onRunMaintenanceClick = {
                                if (viewModel.verifyRouterReadyForMaintenance()) {
                                    showConfirmRunDialog = true
                                }
                            }
                        )
                    }
                    MaintenanceTab.INSTALL_COMMANDS -> {
                        InstallCommandsTabContent(
                            isBusy = state.isBusy,
                            presence = state.presence,
                            onInstallCommandsClick = { viewModel.installCommandsToRouter() }
                        )
                    }
                }
            }
        }
    }

    if (showConfirmRunDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmRunDialog = false },
            icon = {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(MaintenanceWarningAmber.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = MaintenanceWarningAmber,
                        modifier = Modifier.size(30.dp)
                    )
                }
            },
            title = {
                Text(
                    text = "تنبيه قبل بدء الصيانة الفورية",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "سيتم تنفيذ صيانة شاملة للراوتر المتصل الآن، وتشمل الإجراءات التالية:",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = "• تعطيل خدمة الهوتسبوت مؤقتاً أثناء التنظيف.\n" +
                            "• حذف الكروت المنتهية وإغلاق وحذف الجلسات والسجلات في User Manager.\n" +
                            "• إعادة بناء قاعدة بيانات وسجلات User Manager بالكامل.\n" +
                            "• إعادة تشغيل الراوتر (Reboot) مما سيؤدي إلى فصل مؤقت للإنترنت، ثم إعادة تفعيل الهوتسبوت تلقائياً بعد 60 ثانية من التشغيل.",
                        fontSize = 12.sp,
                        lineHeight = 20.sp
                    )
                    Text(
                        text = "هل توافق على تنفيذ الصيانة الآن؟",
                        fontWeight = FontWeight.Bold,
                        color = MaintenanceWarningAmber,
                        fontSize = 13.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmRunDialog = false
                        viewModel.executeMaintenanceNow()
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaintenanceDangerRed,
                        contentColor = Color.White
                    )
                ) {
                    Text("موافقة", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showConfirmRunDialog = false },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("إلغاء", fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun MaintenanceHeader(
    networkName: String,
    hostPortLabel: String,
    hasConfiguredRouter: Boolean,
    selectedTab: MaintenanceTab,
    onSelectTab: (MaintenanceTab) -> Unit,
    onNavigateBack: () -> Unit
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
                horizontalArrangement = Arrangement.spacedBy(10.dp)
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

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "الصيانة",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 19.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (hasConfiguredRouter) {
                            "الراوتر: $networkName${if (hostPortLabel.isNotBlank()) " ($hostPortLabel)" else ""}"
                        } else {
                            "صيانة راوتر المايكروتيك وقاعدة بيانات يوزر منجر"
                        },
                        color = MaintenanceAccentSky.copy(alpha = 0.92f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = (if (hasConfiguredRouter) MaintenanceSuccessGreen else MaintenanceWarningAmber)
                        .copy(alpha = 0.16f),
                    border = BorderStroke(
                        1.dp,
                        (if (hasConfiguredRouter) MaintenanceSuccessGreen else MaintenanceWarningAmber)
                            .copy(alpha = 0.5f)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Router,
                            contentDescription = null,
                            tint = if (hasConfiguredRouter) MaintenanceSuccessGreen else MaintenanceWarningAmber,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (hasConfiguredRouter) "API جاهز" else "غير متصل",
                            color = if (hasConfiguredRouter) MaintenanceSuccessGreen else MaintenanceWarningAmber,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Two clear segmented tabs: «الصيانة الآن» and «إضافة أوامر الصيانة لروتر»
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MaintenanceTab.entries.forEach { tab ->
                    val selected = selectedTab == tab
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(11.dp))
                            .clickable { onSelectTab(tab) },
                        shape = RoundedCornerShape(11.dp),
                        color = if (selected) SkyFabBlue else Color.Transparent
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (tab == MaintenanceTab.RUN_NOW) {
                                    Icons.Rounded.Build
                                } else {
                                    Icons.Rounded.SystemUpdateAlt
                                },
                                contentDescription = null,
                                tint = if (selected) Color.White else Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = tab.title,
                                color = if (selected) Color.White else Color.White.copy(alpha = 0.78f),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RunMaintenanceNowTabContent(
    isBusy: Boolean,
    onRunMaintenanceClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaintenanceWarningAmber.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(MaintenanceWarningAmber.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Build,
                        contentDescription = null,
                        tint = MaintenanceWarningAmber,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "تنفيذ صيانة الراوتر الآن",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "تشغيل سكربت الصيانة الشامل مباشرة عبر MikroTik RouterOS API",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MaintenanceStepBullet(
                    number = "1",
                    title = "تنظيف الكروت المنتهية والجلسات والسجلات",
                    subtitle = "حذف الكروت المنتهية بدون باقة نشطة، وإغلاق وحذف الجلسات والسجلات المتراكمة في User Manager."
                )
                MaintenanceStepBullet(
                    number = "2",
                    title = "إعادة بناء قاعدة بيانات User Manager",
                    subtitle = "تنفيذ rebuild و rebuild-log لضغط القاعدة وتحسين سرعة استجابة الراوتر وتقليل استهلاك المعالج."
                )
                MaintenanceStepBullet(
                    number = "3",
                    title = "إعادة تشغيل الراوتر وتفعيل الهوتسبوت تلقائياً",
                    subtitle = "إعادة تشغيل الراوتر مع فصل مؤقت للخدمة ثم إعادة تشغيل الهوتسبوت تلقائياً بعد 60 ثانية."
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaintenanceDangerRed.copy(alpha = 0.09f),
                border = BorderStroke(1.dp, MaintenanceDangerRed.copy(alpha = 0.3f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = MaintenanceDangerRed,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "تنبيه: ستتوقف خدمة الإنترنت عن المتصلين مؤقتاً أثناء الصيانة وإعادة التشغيل.",
                        color = MaintenanceDangerRed,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Button(
                onClick = onRunMaintenanceClick,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaintenanceDangerRed,
                    contentColor = Color.White
                )
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("جارٍ تنفيذ الصيانة...", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("الصيانة الآن", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                }
            }
        }
    }
}

@Composable
private fun InstallCommandsTabContent(
    isBusy: Boolean,
    presence: RouterMaintenancePresence?,
    onInstallCommandsClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, SkyFabBlue.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(SkyFabBlue.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SystemUpdateAlt,
                        contentDescription = null,
                        tint = SkyFabBlue,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "إضافة أوامر الصيانة لروتر",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "فحص الراوتر وإضافة السكربت والمجدول مرة واحدة فقط دون تكرار",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Presence status summary for both RouterOS items
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CommandPresenceBadge(
                    modifier = Modifier.weight(1f),
                    title = "Scheduler",
                    name = MikrotikMaintenanceManager.SCHEDULER_NAME,
                    exists = presence?.schedulerExists
                )
                CommandPresenceBadge(
                    modifier = Modifier.weight(1f),
                    title = "Script",
                    name = MikrotikMaintenanceManager.SCRIPT_NAME,
                    exists = presence?.scriptExists
                )
            }

            Button(
                onClick = onInstallCommandsClick,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SkyFabBlue,
                    contentColor = Color.White
                )
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("جارٍ الفحص والإضافة...", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.SystemUpdateAlt,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("إضافة أوامر الصيانة لروتر", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                }
            }
        }
    }

    ScriptPreviewCard(
        icon = Icons.Rounded.Schedule,
        sectionTitle = "أ) أمر المجدول (System → Scheduler)",
        metaLine = "Name: ${MikrotikMaintenanceManager.SCHEDULER_NAME}  •  Start Time: ${MikrotikMaintenanceManager.SCHEDULER_START_TIME}",
        codeText = MikrotikMaintenanceManager.SCHEDULER_ON_EVENT
    )

    ScriptPreviewCard(
        icon = Icons.Rounded.Code,
        sectionTitle = "ب) سكربت الصيانة (System → Scripts)",
        metaLine = "Name: ${MikrotikMaintenanceManager.SCRIPT_NAME}",
        codeText = MikrotikMaintenanceManager.SCRIPT_SOURCE
    )
}

@Composable
private fun CommandPresenceBadge(
    modifier: Modifier = Modifier,
    title: String,
    name: String,
    exists: Boolean?
) {
    val badgeColor = when (exists) {
        true -> MaintenanceSuccessGreen
        false -> MaintenanceWarningAmber
        null -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusLabel = when (exists) {
        true -> "موجود في الراوتر"
        false -> "غير مضاف"
        null -> "لم يُفحص بعد"
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = badgeColor.copy(alpha = 0.09f),
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.3f))
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = title,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = name,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = statusLabel,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = badgeColor
            )
        }
    }
}

@Composable
private fun ScriptPreviewCard(
    icon: ImageVector,
    sectionTitle: String,
    metaLine: String,
    codeText: String
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = SkyFabBlue,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = sectionTitle,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = metaLine,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SkyFabBlue
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF0E1729),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                ) {
                    Text(
                        text = codeText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 17.sp,
                        color = Color(0xFFE2E8F0)
                    )
                }
            }
        }
    }
}

@Composable
private fun MaintenanceStepBullet(
    number: String,
    title: String,
    subtitle: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(SkyFabBlue.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = number,
                color = SkyFabBlue,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 12.sp
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ActiveOperationCard(stepMessage: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SkyFabBlue.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, SkyFabBlue.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.4.dp,
                color = SkyFabBlue
            )
            Text(
                text = stepMessage,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun StatusNoticeCard(
    title: String,
    message: String,
    tone: MaintenanceFeedbackTone
) {
    val accent = when (tone) {
        MaintenanceFeedbackTone.SUCCESS -> MaintenanceSuccessGreen
        MaintenanceFeedbackTone.INFO -> MaintenanceAccentSky
        MaintenanceFeedbackTone.WARNING -> MaintenanceWarningAmber
        MaintenanceFeedbackTone.ERROR -> MaintenanceDangerRed
    }
    val icon = when (tone) {
        MaintenanceFeedbackTone.SUCCESS -> Icons.Rounded.CheckCircle
        MaintenanceFeedbackTone.INFO -> Icons.Rounded.Info
        MaintenanceFeedbackTone.WARNING -> Icons.Rounded.WarningAmber
        MaintenanceFeedbackTone.ERROR -> Icons.Rounded.ErrorOutline
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    color = accent,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp
                )
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 12.sp,
                    lineHeight = 19.sp
                )
            }
        }
    }
}
