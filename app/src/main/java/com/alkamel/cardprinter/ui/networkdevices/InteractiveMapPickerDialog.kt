package com.alkamel.cardprinter.ui.networkdevices

import android.Manifest
import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.alkamel.cardprinter.data.network.DeviceGpsHelper
import com.alkamel.cardprinter.data.network.DeviceMapPickerHtmlBuilder
import com.alkamel.cardprinter.data.network.GpsCaptureResult
import com.alkamel.cardprinter.data.network.MapLayerStyle
import com.alkamel.cardprinter.ui.theme.HeaderNavy
import com.alkamel.cardprinter.ui.theme.SkyFabBlue
import kotlinx.coroutines.launch
import java.util.Locale

private val MapAccentSky = Color(0xFF38BDF8)
private val MapSuccessGreen = Color(0xFF22C55E)
private val MapWarningOrange = Color(0xFFF59E0B)
private val MapPinRed = Color(0xFFEF4444)

private class MapPickerJsBridge(
    private val mainHandler: Handler,
    private val onCenterChanged: (Double, Double, Int) -> Unit,
    private val onReady: () -> Unit,
    private val onError: (String) -> Unit
) {
    @JavascriptInterface
    fun onMapCenterChanged(lat: Double, lng: Double, zoom: Int) {
        val sanitized = DeviceMapPickerHtmlBuilder.sanitizePickedCoordinates(lat, lng) ?: return
        val safeZoom = zoom.coerceIn(3, 19)
        mainHandler.post {
            onCenterChanged(sanitized.first, sanitized.second, safeZoom)
        }
    }

    @JavascriptInterface
    fun onMapReady() {
        mainHandler.post { onReady() }
    }

    @JavascriptInterface
    fun onMapError(reason: String) {
        mainHandler.post { onError(reason) }
    }
}

/**
 * Full-screen interactive Map Picker dialog using WebView + Leaflet (OpenStreetMap & Satellite).
 * Allows dragging/zooming the map with a fixed precision center pin, centering on GPS on demand,
 * and returning confirmed Latitude/Longitude coordinates to Add/Edit Network Device dialogs.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InteractiveMapPickerDialog(
    initialLatitude: Double?,
    initialLongitude: Double?,
    deviceTitle: String,
    onDismiss: () -> Unit,
    onConfirmLocation: (Double, Double) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val initialViewport = remember(initialLatitude, initialLongitude) {
        DeviceMapPickerHtmlBuilder.resolveInitialViewport(initialLatitude, initialLongitude)
    }

    var selectedLat by remember(initialViewport) { mutableStateOf(initialViewport.latitude) }
    var selectedLng by remember(initialViewport) { mutableStateOf(initialViewport.longitude) }
    var currentZoom by remember(initialViewport) { mutableIntStateOf(initialViewport.zoom) }
    var activeLayer by remember { mutableStateOf(MapLayerStyle.SATELLITE) }
    var isMapLoading by remember { mutableStateOf(true) }
    var mapLoadError by remember { mutableStateOf(false) }

    var isLocatingGps by remember { mutableStateOf(false) }
    var statusBannerText by remember {
        mutableStateOf(
            if (initialViewport.hasPresetLocation) {
                "تم التمركز على الإحداثيات المحفوظة — حرّك الخريطة للتعديل اليدوي الدقيق"
            } else {
                "حرّك الخريطة أو اضغط «موقعي الحالي (GPS)» ثم اضبط الدبوس بدقة"
            }
        )
    }
    var statusBannerIsWarning by remember { mutableStateOf(false) }
    var showEnableGpsAction by remember { mutableStateOf(false) }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun moveMapTo(lat: Double, lng: Double, zoom: Int, showGpsDot: Boolean, accuracyMeters: Float?) {
        val latStr = String.format(Locale.US, "%.6f", lat)
        val lngStr = String.format(Locale.US, "%.6f", lng)
        val accStr = String.format(Locale.US, "%.1f", accuracyMeters ?: 25f)
        webViewRef?.evaluateJavascript(
            "window.moveToLocation && window.moveToLocation($latStr, $lngStr, $zoom, $showGpsDot, $accStr);",
            null
        )
    }

    fun switchLayer(layer: MapLayerStyle) {
        activeLayer = layer
        webViewRef?.evaluateJavascript(
            "window.setMapLayer && window.setMapLayer('${layer.jsKey}');",
            null
        )
    }

    fun triggerMoveToCurrentGps() {
        if (isLocatingGps) return
        scope.launch {
            isLocatingGps = true
            statusBannerIsWarning = false
            showEnableGpsAction = false
            statusBannerText = "جارٍ تحديد موقعك الحالي عبر GPS..."

            when (val result = DeviceGpsHelper.fetchCurrentGpsLocation(context)) {
                is GpsCaptureResult.Success -> {
                    val sanitized = DeviceMapPickerHtmlBuilder.sanitizePickedCoordinates(
                        result.latitude,
                        result.longitude
                    )
                    if (sanitized != null) {
                        selectedLat = sanitized.first
                        selectedLng = sanitized.second
                        currentZoom = DeviceMapPickerHtmlBuilder.GPS_FOCUS_ZOOM
                        moveMapTo(
                            lat = sanitized.first,
                            lng = sanitized.second,
                            zoom = DeviceMapPickerHtmlBuilder.GPS_FOCUS_ZOOM,
                            showGpsDot = true,
                            accuracyMeters = result.accuracyMeters
                        )
                        statusBannerIsWarning = false
                        showEnableGpsAction = false
                        statusBannerText = result.accuracyMeters?.let { acc ->
                            "تم الانتقال لموقعك الحالي (دقة ±${acc.toInt()} متر) — يمكنك الضبط اليدوي الآن"
                        } ?: "تم الانتقال لموقعك الحالي — يمكنك تحريك الخريطة للضبط اليدوي الدقيق"
                    }
                }
                GpsCaptureResult.GpsDisabled -> {
                    statusBannerIsWarning = true
                    showEnableGpsAction = true
                    statusBannerText = "خدمة GPS مغلقة حالياً. فعّل الموقع أو حرّك الخريطة يدوياً لتحديد الجهاز."
                }
                GpsCaptureResult.PermissionRequired -> {
                    statusBannerIsWarning = true
                    showEnableGpsAction = false
                    statusBannerText = "يلزم منح صلاحية الموقع لاستخدام «موقعي الحالي (GPS)»."
                }
                is GpsCaptureResult.Error -> {
                    statusBannerIsWarning = true
                    showEnableGpsAction = false
                    statusBannerText = result.message
                }
            }
            isLocatingGps = false
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            triggerMoveToCurrentGps()
        } else {
            statusBannerIsWarning = true
            showEnableGpsAction = false
            statusBannerText = "تم رفض صلاحية الموقع. يمكنك تحريك الخريطة يدوياً وتأكيد الموقع بدقة."
        }
    }

    val initialHtml = remember(initialViewport) {
        DeviceMapPickerHtmlBuilder.buildLeafletMapHtml(
            initialLatitude = initialViewport.latitude,
            initialLongitude = initialViewport.longitude,
            initialZoom = initialViewport.zoom,
            initialLayer = MapLayerStyle.SATELLITE
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { view ->
                runCatching {
                    view.stopLoading()
                    view.removeJavascriptInterface(DeviceMapPickerHtmlBuilder.BRIDGE_NAME)
                    view.destroy()
                }
            }
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = HeaderNavy
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Header Bar
                Surface(
                    color = HeaderNavy,
                    shadowElevation = 6.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF0A1120), HeaderNavy)
                                )
                            )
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
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(SkyFabBlue.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.LocationOn,
                                        contentDescription = null,
                                        tint = MapAccentSky,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "تحديد موقع الجهاز على الخريطة",
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (deviceTitle.isNotBlank()) {
                                            "الجهاز: $deviceTitle • حرّك الخريطة لوضع الدبوس بدقة"
                                        } else {
                                            "حرّك الخريطة أو انقر عليها لوضع الدبوس على موقع الجهاز بدقة"
                                        },
                                        color = MapAccentSky.copy(alpha = 0.9f),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "إغلاق الخريطة",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        // Layer Switcher Row (Satellite vs OpenStreetMap) + Zoom Level Indicator
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Layers,
                                    contentDescription = null,
                                    tint = MapAccentSky,
                                    modifier = Modifier.size(16.dp)
                                )
                                MapLayerStyle.entries.forEach { style ->
                                    val selected = activeLayer == style
                                    Surface(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { switchLayer(style) },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) SkyFabBlue else Color.White.copy(alpha = 0.08f),
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) MapAccentSky else Color.White.copy(alpha = 0.16f)
                                        )
                                    ) {
                                        Text(
                                            text = style.arabicLabel,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                                        )
                                    }
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.White.copy(alpha = 0.08f)
                            ) {
                                Text(
                                    text = "التكبير: $currentZoom×",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                // Interactive Leaflet WebView + Precision Center Pin + Floating Zoom/GPS Controls
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color(0xFF0E1729))
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                setBackgroundColor(android.graphics.Color.parseColor("#0E1729"))
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    cacheMode = WebSettings.LOAD_DEFAULT
                                    useWideViewPort = true
                                    loadWithOverviewMode = true
                                    setSupportZoom(true)
                                    builtInZoomControls = false
                                    displayZoomControls = false
                                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    userAgentString = "${userAgentString.orEmpty()} AlkamelCardPrinter/1.0"
                                }

                                val bridge = MapPickerJsBridge(
                                    mainHandler = mainHandler,
                                    onCenterChanged = { lat, lng, zoom ->
                                        selectedLat = lat
                                        selectedLng = lng
                                        currentZoom = zoom
                                    },
                                    onReady = {
                                        isMapLoading = false
                                        mapLoadError = false
                                    },
                                    onError = {
                                        isMapLoading = false
                                        mapLoadError = true
                                        statusBannerIsWarning = true
                                        statusBannerText = "تعذر تحميل الخريطة — تأكد من الاتصال بالإنترنت أو استخدم زر «موقعي الحالي (GPS)»."
                                    }
                                )
                                addJavascriptInterface(bridge, DeviceMapPickerHtmlBuilder.BRIDGE_NAME)

                                webChromeClient = WebChromeClient()
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        // Keep user inside the embedded map view
                                        return true
                                    }
                                }

                                loadDataWithBaseURL(
                                    DeviceMapPickerHtmlBuilder.MAP_BASE_URL,
                                    initialHtml,
                                    "text/html",
                                    "UTF-8",
                                    null
                                )
                                webViewRef = this
                            }
                        }
                    )

                    // Fixed Center Precision Crosshair + Pin Overlay (does not consume touches)
                    if (!mapLoadError) {
                        Box(
                            modifier = Modifier.align(Alignment.Center),
                            contentAlignment = Alignment.Center
                        ) {
                            // Subtle precision crosshair target ring directly at center coordinate
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(MapPinRed.copy(alpha = 0.14f))
                            )
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                            )
                            Box(
                                modifier = Modifier
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(MapPinRed)
                            )
                            // Pin icon positioned so its bottom tip sits precisely on the center dot
                            Icon(
                                imageVector = Icons.Rounded.LocationOn,
                                contentDescription = "مؤشر الموقع المختار",
                                tint = MapPinRed,
                                modifier = Modifier
                                    .offset(y = (-20).dp)
                                    .size(42.dp)
                            )
                        }
                    }

                    // Initial Map Loading Indicator
                    if (isMapLoading) {
                        Surface(
                            modifier = Modifier.align(Alignment.Center),
                            shape = RoundedCornerShape(14.dp),
                            color = HeaderNavy.copy(alpha = 0.9f),
                            border = BorderStroke(1.dp, MapAccentSky.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MapAccentSky
                                )
                                Text(
                                    text = "جارٍ تحميل الخريطة...",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // Floating Zoom Controls (+ / -)
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = HeaderNavy.copy(alpha = 0.92f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                            shadowElevation = 4.dp
                        ) {
                            Column {
                                IconButton(
                                    onClick = {
                                        webViewRef?.evaluateJavascript(
                                            "window.zoomInMap && window.zoomInMap();",
                                            null
                                        )
                                    },
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = "تكبير الخريطة",
                                        tint = Color.White
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .width(42.dp)
                                        .height(1.dp)
                                        .background(Color.White.copy(alpha = 0.12f))
                                )
                                IconButton(
                                    onClick = {
                                        webViewRef?.evaluateJavascript(
                                            "window.zoomOutMap && window.zoomOutMap();",
                                            null
                                        )
                                    },
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Remove,
                                        contentDescription = "تصغير الخريطة",
                                        tint = Color.White
                                    )
                                }
                            }
                        }
                    }

                    // Floating "موقعي الحالي (GPS)" Button
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 12.dp, bottom = 12.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = HeaderNavy.copy(alpha = 0.94f),
                        border = BorderStroke(1.dp, MapAccentSky.copy(alpha = 0.55f)),
                        shadowElevation = 6.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .clickable(enabled = !isLocatingGps) {
                                    if (DeviceGpsHelper.hasLocationPermission(context)) {
                                        triggerMoveToCurrentGps()
                                    } else {
                                        permissionLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (isLocatingGps) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MapAccentSky
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.MyLocation,
                                    contentDescription = "موقعي الحالي (GPS)",
                                    tint = MapAccentSky,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = if (isLocatingGps) "جارٍ التحديد..." else "موقعي الحالي (GPS)",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Bottom Coordinates & Confirmation Panel
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    shadowElevation = 10.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Status / Hint Banner
                        val bannerColor = if (statusBannerIsWarning) MapWarningOrange else MapAccentSky
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = bannerColor.copy(alpha = 0.12f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = statusBannerText,
                                    color = if (statusBannerIsWarning) MapWarningOrange else MaterialTheme.colorScheme.onSurface,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                if (showEnableGpsAction) {
                                    TextButton(
                                        onClick = { DeviceGpsHelper.openLocationSettings(context) },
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

                        // Live Latitude & Longitude Readout Cards
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CoordinateReadoutCard(
                                modifier = Modifier.weight(1f),
                                label = "خط العرض (Lat)",
                                value = DeviceGpsHelper.formatCoordinate(selectedLat)
                            )
                            CoordinateReadoutCard(
                                modifier = Modifier.weight(1f),
                                label = "خط الطول (Lng)",
                                value = DeviceGpsHelper.formatCoordinate(selectedLng)
                            )
                        }

                        // Action Buttons Row: Cancel + Confirm Location
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = onDismiss,
                                modifier = Modifier.weight(0.4f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = "إلغاء",
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Button(
                                onClick = {
                                    val confirmed = DeviceMapPickerHtmlBuilder.sanitizePickedCoordinates(
                                        selectedLat,
                                        selectedLng
                                    ) ?: (selectedLat to selectedLng)
                                    onConfirmLocation(confirmed.first, confirmed.second)
                                },
                                modifier = Modifier.weight(0.6f),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MapSuccessGreen,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "تأكيد الموقع",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoordinateReadoutCard(
    modifier: Modifier = Modifier,
    label: String,
    value: String
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = value,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    color = SkyFabBlue,
                    maxLines = 1
                )
            }
        }
    }
}
