package com.alkamel.cardprinter.ui.designer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.alkamel.cardprinter.data.printing.CardLayoutMetrics
import com.alkamel.cardprinter.data.printing.PdfPrintEngine
import com.alkamel.cardprinter.ui.components.AlkamelTopHeader
import com.alkamel.cardprinter.ui.components.CardDesignPreviewBox
import com.alkamel.cardprinter.ui.components.DesignerElement
import com.alkamel.cardprinter.ui.components.ZoomableA4PreviewPane
import com.alkamel.cardprinter.ui.components.parseHexColorSafe
import com.alkamel.cardprinter.ui.theme.AlkamelTheme
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardDesignerScreen(
    viewModel: CardDesignerViewModel,
    onNavigateBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val ext = AlkamelTheme.extendedColors
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var pkgMenuExpanded by remember { mutableStateOf(false) }
    var cardPreviewZoom by remember(state.activeTemplate.id) { mutableFloatStateOf(1f) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.copyPickedBackgroundImage(context, uri)
        }
    }

    LaunchedEffect(state.statusMessage, state.errorMessage) {
        val msg = state.errorMessage ?: state.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }

    val colorSwatches = listOf("#000000", "#0F172A", "#FFFFFF", "#D32F2F", "#1565C0", "#FFEB3B", "#2E7D32")
    // Exclusively User Manager packages synced from MikroTik User Manager
    val userManagerPackageChoices = remember(state.packages) {
        (listOf("الكل") + state.packages.map { it.name.trim() }.filter { it.isNotBlank() }).distinct()
    }
    val hasBackgroundImage = !state.activeTemplate.backgroundImagePath.isNullOrBlank()

    val (activeX, activeY) = when (state.selectedElement) {
        DesignerElement.USERNAME -> state.activeTemplate.usernameX to state.activeTemplate.usernameY
        DesignerElement.PASSWORD -> state.activeTemplate.passwordX to state.activeTemplate.passwordY
        DesignerElement.QR_CODE -> state.activeTemplate.qrX to state.activeTemplate.qrY
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AlkamelTopHeader(
                title = "تصميم الكرت (A4)",
                onNavigateBack = onNavigateBack,
                trailingAction = {
                    IconButton(onClick = viewModel::createNewBlankTemplate) {
                        Icon(Icons.Rounded.Add, contentDescription = "قالب جديد", tint = Color.White)
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Top 2-Tab Navigation: Editor vs Saved Templates Library
            val selectedTabIndex = if (state.activeTab == DesignerTab.EDITOR) 0 else 1
            TabRow(
                selectedTabIndex = selectedTabIndex,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = ext.royalActionBlue
            ) {
                Tab(
                    selected = state.activeTab == DesignerTab.EDITOR,
                    onClick = { viewModel.selectTab(DesignerTab.EDITOR) },
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("تصميم وتعديل", fontWeight = FontWeight.Bold)
                        }
                    }
                )
                Tab(
                    selected = state.activeTab == DesignerTab.SAVED_TEMPLATES,
                    onClick = { viewModel.selectTab(DesignerTab.SAVED_TEMPLATES) },
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("القوالب المحفوظة (${state.templates.size})", fontWeight = FontWeight.Bold)
                        }
                    }
                )
            }

            if (state.activeTab == DesignerTab.SAVED_TEMPLATES) {
                // Saved Templates Tab: Lists every saved template independently with its package, A4 count & image
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = viewModel::createNewBlankTemplate,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ext.royalActionBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("إضافة قالب جديد مستقل", fontWeight = FontWeight.ExtraBold)
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ext.voucherGreen.copy(alpha = 0.10f),
                        border = BorderStroke(1.dp, ext.voucherGreen.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "كل قالب محفوظ هنا مستقل تماماً بباقته وصورته ومقاساته، وإضافة قالب جديد لباقة أخرى لا تلغي ولا تستبدل القوالب السابقة.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    if (state.templates.isEmpty()) {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Layers,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = "لا توجد قوالب محفوظة بعد.",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    } else {
                        state.templates.forEach { tpl ->
                            val isActive = tpl.id == state.activeTemplate.id
                            val perPage = tpl.columnsPerPage.coerceIn(1, 6) * tpl.rowsPerPage.coerceIn(1, 30)
                            val thumbFile = remember(tpl.backgroundImagePath) {
                                tpl.backgroundImagePath
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { File(it) }
                                    ?.takeIf { it.exists() && it.length() > 0L }
                            }
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isActive) ext.royalActionBlue.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surface
                                ),
                                border = BorderStroke(
                                    width = if (isActive) 2.dp else 1.dp,
                                    color = if (isActive) ext.royalActionBlue else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(width = 82.dp, height = 52.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(
                                                    Brush.linearGradient(listOf(Color(0xFF0F2342), Color(0xFF1D4E89)))
                                                )
                                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (thumbFile != null) {
                                                AsyncImage(
                                                    model = ImageRequest.Builder(context).data(thumbFile).crossfade(false).build(),
                                                    contentDescription = tpl.name,
                                                    contentScale = ContentScale.FillBounds,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Rounded.Image,
                                                    contentDescription = null,
                                                    tint = Color.White.copy(alpha = 0.85f),
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                        }
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = tpl.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (isActive) {
                                                    Surface(
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = ext.royalActionBlue
                                                    ) {
                                                        Text(
                                                            text = "نشط",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = Color.White,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            Text(
                                                text = "باقة يوزر منجر: ${tpl.packageName}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = ext.royalActionBlue,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "$perPage كرت في A4 (${tpl.columnsPerPage}×${tpl.rowsPerPage}) • مقاس ${tpl.cardWidth.toInt()}×${tpl.cardHeight.toInt()}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Button(
                                            onClick = { viewModel.editTemplateInDesigner(tpl) },
                                            shape = RoundedCornerShape(9.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = ext.royalActionBlue,
                                                contentColor = Color.White
                                            ),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("تعديل", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        }
                                        OutlinedButton(
                                            onClick = { viewModel.duplicateTemplateAsNew(tpl) },
                                            shape = RoundedCornerShape(9.dp),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("نسخ كجديد", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                        }
                                        OutlinedButton(
                                            onClick = { viewModel.openFullA4PreviewFor(tpl) },
                                            shape = RoundedCornerShape(9.dp),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("معاينة A4", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                        }
                                        IconButton(
                                            onClick = { viewModel.deleteTemplateByEntity(tpl) },
                                            modifier = Modifier.size(38.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Delete,
                                                contentDescription = "حذف القالب",
                                                tint = ext.destructivePink
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Editor Tab
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Quick Horizontal Strip: "+ New Template" card alongside all saved templates
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val creatingNew = state.activeTemplate.id == 0L
                        Card(
                            onClick = viewModel::createNewBlankTemplate,
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (creatingNew) ext.voucherGreen.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface
                            ),
                            border = BorderStroke(
                                width = if (creatingNew) 2.dp else 1.dp,
                                color = ext.voucherGreen
                            ),
                            modifier = Modifier.width(124.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "قالب جديد",
                                    tint = ext.voucherGreen,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = "قالب جديد",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = ext.voucherGreen,
                                    maxLines = 1
                                )
                                Text(
                                    text = "دون مسح السابق",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }

                        state.templates.forEach { tpl ->
                            val isSelected = tpl.id == state.activeTemplate.id
                            val thumbFile = remember(tpl.backgroundImagePath) {
                                tpl.backgroundImagePath
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { File(it) }
                                    ?.takeIf { it.exists() && it.length() > 0L }
                            }
                            Card(
                                onClick = { viewModel.selectTemplate(tpl) },
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSelected) ext.royalActionBlue.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface
                                ),
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) ext.royalActionBlue else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier.width(176.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(width = 48.dp, height = 34.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                Brush.linearGradient(listOf(Color(0xFF0F2342), Color(0xFF1D4E89)))
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (thumbFile != null) {
                                            AsyncImage(
                                                model = ImageRequest.Builder(context).data(thumbFile).crossfade(false).build(),
                                                contentDescription = tpl.name,
                                                contentScale = ContentScale.FillBounds,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.Image,
                                                contentDescription = null,
                                                tint = Color.White.copy(alpha = 0.8f),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = tpl.name,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "باقة: ${tpl.packageName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ext.royalActionBlue,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${tpl.columnsPerPage}×${tpl.rowsPerPage} (${tpl.columnsPerPage * tpl.rowsPerPage} كرت)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (state.activeTemplate.id == 0L) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ext.voucherGreen.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, ext.voucherGreen.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "قالب جديد مستقل — عند الضغط على حفظ سيُضاف بجانب القوالب المحفوظة دون إلغاء أو تعديل أي قالب سابق.",
                                style = MaterialTheme.typography.labelMedium,
                                color = ext.voucherGreen,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    // 1. Interactive Single Card Preview + Zoom Bar + Fine-Tune Controls + Background Image + A4 Full Preview
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "معاينة تفاعلية — اسحب رقم الكرت لتحديد موقعه",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = ext.royalActionBlue,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "باقة: ${state.activeTemplate.packageName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ext.voucherGreen,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Single-Card Zoom Controls for ultra-accurate number positioning
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    FilledTonalIconButton(
                                        onClick = { cardPreviewZoom = (cardPreviewZoom - 0.35f).coerceIn(1f, 3f) },
                                        enabled = cardPreviewZoom > 1.01f,
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Rounded.ZoomOut, contentDescription = "تصغير الكرت", modifier = Modifier.size(16.dp))
                                    }
                                    Text(
                                        text = "تكبير الكرت: ${(cardPreviewZoom * 100f).roundToInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = ext.royalActionBlue,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                    FilledTonalIconButton(
                                        onClick = { cardPreviewZoom = (cardPreviewZoom + 0.35f).coerceIn(1f, 3f) },
                                        enabled = cardPreviewZoom < 2.99f,
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Rounded.ZoomIn, contentDescription = "تكبير الكرت", modifier = Modifier.size(16.dp))
                                    }
                                }
                                if (cardPreviewZoom > 1.01f) {
                                    TextButton(
                                        onClick = { cardPreviewZoom = 1f },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Text("100%", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            val ratio = CardLayoutMetrics.computeCardAspectRatio(state.activeTemplate)
                            CardDesignPreviewBox(
                                template = state.activeTemplate,
                                sampleUsername = "15650109767",
                                samplePassword = "4821",
                                selectedElement = state.selectedElement,
                                isInteractive = true,
                                onElementDragged = viewModel::onElementDragged,
                                onElementSelected = viewModel::onSelectedElementChange,
                                zoomScale = cardPreviewZoom,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(ratio)
                            )

                            // Precision 1% Position Nudge Bar + Live Percentage Readout
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "موقع ${state.selectedElement.arabicLabel}: X ${(activeX * 100f).roundToInt()}% • Y ${(activeY * 100f).roundToInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.Bold
                                    )
                                    TextButton(
                                        onClick = viewModel::resetElementPositions,
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("ضبط بالمنتصف", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                    }
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FilledTonalIconButton(
                                        onClick = { viewModel.nudgeSelectedElement(0.01f, 0f) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.KeyboardArrowRight, contentDescription = "تحريك يمين", modifier = Modifier.size(18.dp))
                                    }
                                    FilledTonalIconButton(
                                        onClick = { viewModel.nudgeSelectedElement(-0.01f, 0f) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.KeyboardArrowLeft, contentDescription = "تحريك يسار", modifier = Modifier.size(18.dp))
                                    }
                                    FilledTonalIconButton(
                                        onClick = { viewModel.nudgeSelectedElement(0f, -0.01f) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "تحريك أعلى", modifier = Modifier.size(18.dp))
                                    }
                                    FilledTonalIconButton(
                                        onClick = { viewModel.nudgeSelectedElement(0f, 0.01f) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "تحريك أسفل", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }

                            OutlinedButton(
                                onClick = { imagePicker.launch("image/*") },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("اختيار صورة خلفية لهذا القالب", fontWeight = FontWeight.SemiBold)
                            }

                            // «معاينة» button right next to «إزالة الصورة»
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = viewModel::openFullA4Preview,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ext.royalActionBlue,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("معاينة A4", fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = viewModel::clearBackgroundImage,
                                    enabled = hasBackgroundImage,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = "إزالة الصورة",
                                        color = if (hasBackgroundImage) ext.destructivePink else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    // 2. Text Color & Font Size + Visible Elements
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "لون النص وحجم الخط والعناصر الظاهرة",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )

                            Text("لون النص:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                colorSwatches.forEach { hex ->
                                    val selected = state.activeTemplate.textColorHex.equals(hex, ignoreCase = true)
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(parseHexColorSafe(hex, Color.Black))
                                            .border(
                                                width = if (selected) 3.dp else 1.dp,
                                                color = if (selected) ext.royalActionBlue else Color.Gray,
                                                shape = CircleShape
                                            )
                                            .clickable { viewModel.onTextColorSelected(hex) }
                                    )
                                }
                            }

                            Text(
                                text = "حجم الخط: ${state.activeTemplate.fontSizeSp.toInt()} sp",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Slider(
                                value = state.activeTemplate.fontSizeSp,
                                onValueChange = viewModel::onFontSizeChange,
                                valueRange = 10f..28f
                            )

                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Checkbox(checked = state.activeTemplate.showUsername, onCheckedChange = viewModel::onToggleShowUsername)
                                    Text("اسم المستخدم")
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Checkbox(checked = state.activeTemplate.showPassword, onCheckedChange = viewModel::onToggleShowPassword)
                                    Text("كلمة السر")
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = state.activeTemplate.showQrCode, onCheckedChange = viewModel::onToggleShowQrCode)
                                Text("إظهار رمز QR")
                            }
                        }
                    }

                    // 3. Template Settings & A4 Sheet Dimensions
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "إعدادات القالب ومقاسات ورقة A4",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedTextField(
                                value = state.activeTemplate.name,
                                onValueChange = viewModel::onTemplateNameChange,
                                label = { Text("اسم القالب") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            ExposedDropdownMenuBox(
                                expanded = pkgMenuExpanded,
                                onExpandedChange = { pkgMenuExpanded = !pkgMenuExpanded }
                            ) {
                                OutlinedTextField(
                                    value = if (state.activeTemplate.packageName == "الكل") {
                                        "الكل (جميع باقات يوزر منجر)"
                                    } else {
                                        state.activeTemplate.packageName
                                    },
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("ربط القالب بباقة يوزر منجر") },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = pkgMenuExpanded) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                )
                                ExposedDropdownMenu(
                                    expanded = pkgMenuExpanded,
                                    onDismissRequest = { pkgMenuExpanded = false }
                                ) {
                                    userManagerPackageChoices.forEach { pkgName ->
                                        val display = if (pkgName == "الكل") "الكل (جميع باقات يوزر منجر)" else pkgName
                                        DropdownMenuItem(
                                            text = { Text(display) },
                                            onClick = {
                                                viewModel.onPackageNameChange(pkgName)
                                                pkgMenuExpanded = false
                                            }
                                        )
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = state.widthInput,
                                    onValueChange = viewModel::onWidthChange,
                                    label = { Text("عرض الكرت") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = state.heightInput,
                                    onValueChange = viewModel::onHeightChange,
                                    label = { Text("ارتفاع الكرت") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = state.columnsInput,
                                    onValueChange = viewModel::onColumnsChange,
                                    label = { Text("الأعمدة (1-6)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = state.rowsInput,
                                    onValueChange = viewModel::onRowsChange,
                                    label = { Text("الصفوف (1-30)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            // Instant dynamic A4 sheet card count indicator
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = ext.voucherGreen.copy(alpha = 0.12f)),
                                border = BorderStroke(1.dp, ext.voucherGreen.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.GridView,
                                        contentDescription = null,
                                        tint = ext.voucherGreen,
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "سيتم إضافة وطباعة ${state.cardsPerA4Page} كرت في صفحة A4 الواحدة",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = ext.voucherGreen,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                        Text(
                                            text = "التوزيع على A4: ${state.activeTemplate.columnsPerPage} أعمدة × ${state.activeTemplate.rowsPerPage} صفوف • مقاس الكرت: ${state.activeTemplate.cardWidth.toInt()}×${state.activeTemplate.cardHeight.toInt()}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 4. Non-Destructive Save, Save-As-New & Delete Buttons
                    if (state.activeTemplate.id > 0L) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = viewModel::saveActiveTemplate,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ext.royalActionBlue, contentColor = Color.White),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("حفظ القالب", fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = viewModel::saveAsNewTemplate,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.5.dp, ext.voucherGreen),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, tint = ext.voucherGreen, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("حفظ كقالب جديد", color = ext.voucherGreen, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                        OutlinedButton(
                            onClick = viewModel::deleteActiveTemplate,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, ext.destructivePink.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, tint = ext.destructivePink, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("حذف القالب الحالي", color = ext.destructivePink, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = viewModel::saveActiveTemplate,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ext.royalActionBlue, contentColor = Color.White),
                                modifier = Modifier
                                    .weight(1.3f)
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Rounded.Save, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("حفظ كقالب جديد", fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = viewModel::deleteActiveTemplate,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ext.destructivePink, contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier
                                    .weight(0.7f)
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("إلغاء", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }

    // Full A4 Page Preview Dialog with Pinch-to-Zoom (100%..500%), 2D Panning & Save/Open PDF
    if (state.showA4PreviewDialog) {
        val previewTpl = state.previewTemplate ?: state.activeTemplate
        val previewPerPage = previewTpl.columnsPerPage.coerceIn(1, 6) * previewTpl.rowsPerPage.coerceIn(1, 30)
        Dialog(
            onDismissRequest = viewModel::closeFullA4Preview,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth(0.96f)
                    .fillMaxHeight(0.92f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "معاينة صفحة A4 الكاملة (مطابقة لـ PDF)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${previewTpl.name} • $previewPerPage كرت (${previewTpl.columnsPerPage}×${previewTpl.rowsPerPage}) • باقة: ${previewTpl.packageName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = ext.voucherGreen,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = viewModel::closeFullA4Preview) {
                            Icon(Icons.Rounded.Close, contentDescription = "إغلاق")
                        }
                    }

                    // Non-scrolling weighted Zoomable A4 Canvas so pinch/pan gestures work smoothly in all directions
                    ZoomableA4PreviewPane(
                        bitmap = state.a4PreviewBitmap,
                        isLoading = state.isRenderingA4Preview,
                        contentDescription = "معاينة ورقة A4 قابلة للتكبير والتحريك",
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )

                    if (!state.lastSavedPreviewPdfLabel.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ext.voucherGreen.copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "تم حفظ PDF في: ${state.lastSavedPreviewPdfLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.voucherGreen,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                viewModel.exportAndSavePreviewPdf(
                                    context = context,
                                    openImmediately = true,
                                    onOpenPdfUri = { uri ->
                                        context.startActivity(PdfPrintEngine.createOpenPdfUriIntent(uri))
                                    }
                                )
                            },
                            enabled = !state.isExportingPreviewPdf && !state.isRenderingA4Preview,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ext.voucherGreen,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.weight(1.25f)
                        ) {
                            if (state.isExportingPreviewPdf) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("حفظ PDF وفتحه", fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.exportAndSavePreviewPdf(
                                    context = context,
                                    openImmediately = false,
                                    onSharePdfFile = { file ->
                                        context.startActivity(PdfPrintEngine.createSharePdfIntent(context, file))
                                    }
                                )
                            },
                            enabled = !state.isExportingPreviewPdf && !state.isRenderingA4Preview,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(0.95f)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("مشاركة PDF", fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }

                    Button(
                        onClick = viewModel::closeFullA4Preview,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ext.royalActionBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("إغلاق المعاينة", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
