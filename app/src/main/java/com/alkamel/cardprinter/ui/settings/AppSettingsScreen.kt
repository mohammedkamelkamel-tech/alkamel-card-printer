package com.alkamel.cardprinter.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.alkamel.cardprinter.data.license.LicenseType
import com.alkamel.cardprinter.data.license.LocalLicenseStatus
import com.alkamel.cardprinter.ui.components.AlkamelTextField
import com.alkamel.cardprinter.ui.components.AlkamelTopHeader
import com.alkamel.cardprinter.ui.theme.AlkamelTheme

@Composable
fun AppSettingsScreen(
    viewModel: AppSettingsViewModel,
    onNavigateBack: () -> Unit,
    onOpenActivationScreen: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsState()
    val ext = AlkamelTheme.extendedColors
    val clipboardManager = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.refreshLicenseInfo()
    }

    LaunchedEffect(state.statusMessage, state.errorMessage) {
        val msg = state.errorMessage ?: state.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AlkamelTopHeader(
                title = "إعدادات الطباعة A4 والأمان",
                onNavigateBack = onNavigateBack
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // بطاقة معلومات وحالة الاشتراك والترخيص
            SubscriptionStatusCard(
                deviceId = state.deviceId,
                licenseStatus = state.licenseStatus,
                onShowDetails = viewModel::openSubscriptionDialog,
                onOpenActivationScreen = onOpenActivationScreen
            )

            // A4 Paper Printing Settings Card
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Print, contentDescription = null, tint = ext.royalActionBlue)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "إعدادات الطباعة الورقية (مقاس A4)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Text(
                        text = "يعتمد التطبيق الطباعة الورقية بمقاس ISO A4 عبر توليد ملفات PDF عالية الدقة والطباعة المباشرة عبر خدمة طباعة أندرويد.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("إظهار خطوط القص حول الكروت", fontWeight = FontWeight.SemiBold)
                            Text("تسهيل قص ورقة A4 بدقة بعد الطباعة", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = state.settings.showCutGuidesOnA4,
                            onCheckedChange = viewModel::onToggleCutGuides
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("إظهار ترويسة الصفحة العلوية", fontWeight = FontWeight.SemiBold)
                            Text("عرض اسم التطبيق ورقم الصفحة والتاريخ أعلى ورقة A4", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = state.settings.showHeaderOnA4,
                            onCheckedChange = viewModel::onToggleA4Header
                        )
                    }
                }
            }

            // Optional App Lock Card (Password + Biometric)
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = ext.reportPurple)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "حماية وقفل التطبيق (اختياري)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Text(
                        text = if (state.settings.appLockEnabled) "حالة القفل: مفعّل" else "حالة القفل: غير مفعّل",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (state.settings.appLockEnabled) ext.voucherGreen else MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    AlkamelTextField(
                        value = state.newPasswordInput,
                        onValueChange = viewModel::onNewPasswordChange,
                        label = if (state.settings.appLockEnabled) "كلمة مرور جديدة لتغيير القفل" else "كلمة مرور قفل التطبيق",
                        leadingIcon = Icons.Rounded.Lock,
                        isPassword = true
                    )
                    AlkamelTextField(
                        value = state.confirmPasswordInput,
                        onValueChange = viewModel::onConfirmPasswordChange,
                        label = "تأكيد كلمة المرور",
                        leadingIcon = Icons.Rounded.Lock,
                        isPassword = true
                    )

                    Button(
                        onClick = viewModel::enableAppLock,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ext.royalActionBlue, contentColor = Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text(
                            text = if (state.settings.appLockEnabled) "تحديث كلمة مرور القفل" else "تفعيل قفل التطبيق",
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (state.settings.appLockEnabled) {
                        HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Fingerprint, contentDescription = null, tint = ext.royalActionBlue)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("السماح بالفتح عبر البصمة", fontWeight = FontWeight.SemiBold)
                            }
                            Switch(
                                checked = state.settings.biometricEnabled,
                                onCheckedChange = viewModel::toggleBiometric
                            )
                        }

                        OutlinedButton(
                            onClick = viewModel::disableAppLock,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("إلغاء قفل التطبيق", color = ext.destructivePink, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    if (state.showSubscriptionDialog) {
        SubscriptionDetailsDialog(
            deviceId = state.deviceId,
            licenseStatus = state.licenseStatus,
            onCopyDeviceId = {
                clipboardManager.setText(AnnotatedString(state.deviceId))
                viewModel.onDeviceIdCopied()
            },
            onOpenActivationScreen = {
                viewModel.dismissSubscriptionDialog()
                onOpenActivationScreen()
            },
            onDismiss = viewModel::dismissSubscriptionDialog
        )
    }
}

@Composable
private fun SubscriptionStatusCard(
    deviceId: String,
    licenseStatus: LocalLicenseStatus,
    onShowDetails: () -> Unit,
    onOpenActivationScreen: () -> Unit
) {
    val ext = AlkamelTheme.extendedColors

    val (statusLabel, licenseSummary, accentColor) = when (licenseStatus) {
        is LocalLicenseStatus.Active -> {
            val typeText = when (licenseStatus.record.licenseType) {
                LicenseType.LIFETIME -> "ترخيص مدى الحياة (دائم بدون تاريخ انتهاء)"
                LicenseType.EXPIRING -> {
                    val expiry = licenseStatus.record.expiryDateIso.orEmpty()
                    val remaining = licenseStatus.daysRemaining
                    if (remaining != null) {
                        "اشتراك محدد المدة • ينتهي في $expiry (متبقي $remaining يوم)"
                    } else {
                        "اشتراك محدد المدة • ينتهي في $expiry"
                    }
                }
            }
            Triple("الترخيص مفعّل وساري", typeText, ext.voucherGreen)
        }

        is LocalLicenseStatus.Expired -> Triple(
            licenseStatus.message,
            licenseStatus.expiryDateIso?.let { "تاريخ الانتهاء: $it" } ?: "يرجى تجديد الاشتراك",
            ext.destructivePink
        )

        is LocalLicenseStatus.InvalidOrTampered -> Triple(
            "يلزم إعادة التفعيل",
            licenseStatus.message,
            ext.destructivePink
        )

        is LocalLicenseStatus.NotActivated -> Triple(
            "التطبيق غير مفعّل",
            "يرجى تفعيل التطبيق عبر كود التفعيل المرتبط بجهازك",
            ext.reportAmberGold
        )
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = accentColor
                )
                Text(
                    text = "معلومات وحالة الاشتراك",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = accentColor.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = accentColor
                    )
                    Text(
                        text = licenseSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = "Device ID: $deviceId",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onShowDetails,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ext.royalActionBlue,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("حالة الاشتراك", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onOpenActivationScreen,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VpnKey,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تجديد / كود", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SubscriptionDetailsDialog(
    deviceId: String,
    licenseStatus: LocalLicenseStatus,
    onCopyDeviceId: () -> Unit,
    onOpenActivationScreen: () -> Unit,
    onDismiss: () -> Unit
) {
    val ext = AlkamelTheme.extendedColors

    val statusText: String
    val typeText: String
    val expiryText: String
    val statusColor: Color

    when (licenseStatus) {
        is LocalLicenseStatus.Active -> {
            statusText = "مفعّل وساري المفعول (يعمل بدون إنترنت)"
            statusColor = ext.voucherGreen
            when (licenseStatus.record.licenseType) {
                LicenseType.LIFETIME -> {
                    typeText = "مدى الحياة (LIFETIME)"
                    expiryText = "دائم — لا يوجد تاريخ انتهاء"
                }

                LicenseType.EXPIRING -> {
                    typeText = "اشتراك بمدة محددة (EXPIRING)"
                    val days = licenseStatus.daysRemaining
                    expiryText = if (days != null) {
                        "${licenseStatus.record.expiryDateIso} (المتبقي: $days يوم)"
                    } else {
                        licenseStatus.record.expiryDateIso.orEmpty()
                    }
                }
            }
        }

        is LocalLicenseStatus.Expired -> {
            statusText = licenseStatus.message
            statusColor = ext.destructivePink
            typeText = "اشتراك بمدة محددة (EXPIRING)"
            expiryText = licenseStatus.expiryDateIso ?: "منتهي الصلاحية"
        }

        is LocalLicenseStatus.InvalidOrTampered -> {
            statusText = "تعذر التحقق من الترخيص"
            statusColor = ext.destructivePink
            typeText = "غير صالح"
            expiryText = "يلزم إعادة التفعيل"
        }

        is LocalLicenseStatus.NotActivated -> {
            statusText = "غير مفعّل"
            statusColor = ext.reportAmberGold
            typeText = "لا يوجد ترخيص نشط"
            expiryText = "—"
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = statusColor
                )
                Text("تفاصيل الاشتراك والترخيص", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SubscriptionDetailRow(label = "حالة الاشتراك:", value = statusText, valueColor = statusColor)
                SubscriptionDetailRow(label = "نوع الترخيص:", value = typeText)
                SubscriptionDetailRow(label = "تاريخ الانتهاء:", value = expiryText)
                HorizontalDivider()
                Text(
                    text = "معرّف الجهاز (Device ID):",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = deviceId,
                        style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.Bold,
                        color = ext.royalActionBlue
                    )
                }
                OutlinedButton(
                    onClick = onCopyDeviceId,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("نسخ المعرّف", fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onOpenActivationScreen,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ext.royalActionBlue,
                    contentColor = Color.White
                )
            ) {
                Text("إدخال كود تفعيل", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إغلاق")
            }
        }
    )
}

@Composable
private fun SubscriptionDetailRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = valueColor
        )
    }
}
