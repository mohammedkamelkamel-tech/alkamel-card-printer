package com.alkamel.cardprinter.data.network

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume

sealed class CoordinateParseResult {
    data object Empty : CoordinateParseResult()
    data class Valid(val latitude: Double, val longitude: Double) : CoordinateParseResult()
    data class Invalid(val errorMessage: String) : CoordinateParseResult()
}

sealed class GpsCaptureResult {
    data class Success(
        val latitude: Double,
        val longitude: Double,
        val accuracyMeters: Float? = null
    ) : GpsCaptureResult()

    data object PermissionRequired : GpsCaptureResult()
    data object GpsDisabled : GpsCaptureResult()
    data class Error(val message: String) : GpsCaptureResult()
}

/**
 * Pure-Android offline GPS capture, coordinate validation/formatting, and Maps intent helper.
 * Compatible with Android API 24–35 without requiring Google Play Services.
 */
object DeviceGpsHelper {

    private const val DEFAULT_GPS_TIMEOUT_MS = 12_000L

    fun normalizeNumericInput(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw.trim()) {
            when (ch) {
                in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - '\u0660'.code)).toChar())
                in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
                '\u066B', ',' -> sb.append('.')
                '\u2212', '\u2013', '\u2014' -> sb.append('-')
                else -> sb.append(ch)
            }
        }
        return sb.toString().trim()
    }

    fun validateCoordinatePair(latitude: Double?, longitude: Double?): Pair<Double, Double>? {
        if (latitude == null || longitude == null) return null
        if (latitude.isNaN() || latitude.isInfinite() || longitude.isNaN() || longitude.isInfinite()) {
            return null
        }
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        return latitude to longitude
    }

    fun parseCoordinatePair(latText: String, lonText: String): CoordinateParseResult {
        val cleanLat = normalizeNumericInput(latText)
        val cleanLon = normalizeNumericInput(lonText)

        if (cleanLat.isEmpty() && cleanLon.isEmpty()) {
            return CoordinateParseResult.Empty
        }
        if (cleanLat.isEmpty() || cleanLon.isEmpty()) {
            return CoordinateParseResult.Invalid("يرجى إدخال كل من خط العرض وخط الطول معاً أو تركهما فارغين")
        }

        val lat = cleanLat.toDoubleOrNull()
            ?: return CoordinateParseResult.Invalid("قيمة خط العرض (Latitude) غير صالحة")
        val lon = cleanLon.toDoubleOrNull()
            ?: return CoordinateParseResult.Invalid("قيمة خط الطول (Longitude) غير صالحة")

        if (lat !in -90.0..90.0) {
            return CoordinateParseResult.Invalid("خط العرض يجب أن يكون بين -90 و 90")
        }
        if (lon !in -180.0..180.0) {
            return CoordinateParseResult.Invalid("خط الطول يجب أن يكون بين -180 و 180")
        }
        return CoordinateParseResult.Valid(latitude = lat, longitude = lon)
    }

    fun formatCoordinate(value: Double): String {
        return String.format(Locale.US, "%.6f", value)
    }

    fun formatCoordinateSummary(latitude: Double, longitude: Double): String {
        return "${formatCoordinate(latitude)}, ${formatCoordinate(longitude)}"
    }

    fun buildGeoMapUriString(latitude: Double, longitude: Double, label: String): String {
        val latStr = formatCoordinate(latitude)
        val lonStr = formatCoordinate(longitude)
        val safeLabel = label.trim().ifEmpty { "Network Device" }
        val encodedLabel = runCatching {
            URLEncoder.encode(safeLabel, "UTF-8")
        }.getOrDefault(safeLabel)
        return "geo:$latStr,$lonStr?q=$latStr,$lonStr($encodedLabel)"
    }

    fun buildWebMapUrl(latitude: Double, longitude: Double): String {
        val latStr = formatCoordinate(latitude)
        val lonStr = formatCoordinate(longitude)
        return "https://maps.google.com/?q=$latStr,$lonStr"
    }

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun openLocationSettings(context: Context): Boolean {
        return runCatching {
            val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openCoordinatesInMaps(
        context: Context,
        latitude: Double,
        longitude: Double,
        label: String
    ): Boolean {
        val valid = validateCoordinatePair(latitude, longitude) ?: return false
        val geoUri = buildGeoMapUriString(valid.first, valid.second, label)
        val openedGeo = runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(geoUri)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (openedGeo) return true

        val webUrl = buildWebMapUrl(valid.first, valid.second)
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    suspend fun fetchCurrentGpsLocation(
        context: Context,
        timeoutMs: Long = DEFAULT_GPS_TIMEOUT_MS
    ): GpsCaptureResult = withContext(Dispatchers.Main) {
        if (!hasLocationPermission(context)) {
            return@withContext GpsCaptureResult.PermissionRequired
        }

        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext GpsCaptureResult.Error("خدمة الموقع غير متوفرة على هذا الجهاز")

        val gpsEnabled = runCatching {
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        }.getOrDefault(false)
        val networkEnabled = runCatching {
            locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)

        if (!gpsEnabled && !networkEnabled) {
            return@withContext GpsCaptureResult.GpsDisabled
        }

        val enabledProviders = buildList {
            if (gpsEnabled) add(LocationManager.GPS_PROVIDER)
            if (networkEnabled) add(LocationManager.NETWORK_PROVIDER)
        }

        val freshLocation = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Location?> { cont ->
                var settled = false
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        if (!settled && cont.isActive) {
                            settled = true
                            runCatching { locationManager.removeUpdates(this) }
                            cont.resume(location)
                        }
                    }

                    @Deprecated("Deprecated in Android API 29")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                    override fun onProviderEnabled(provider: String) = Unit
                    override fun onProviderDisabled(provider: String) = Unit
                }

                cont.invokeOnCancellation {
                    runCatching { locationManager.removeUpdates(listener) }
                }

                var registeredAny = false
                for (provider in enabledProviders) {
                    val ok = runCatching {
                        locationManager.requestLocationUpdates(
                            provider,
                            0L,
                            0f,
                            listener,
                            Looper.getMainLooper()
                        )
                        true
                    }.getOrDefault(false)
                    if (ok) registeredAny = true
                }

                if (!registeredAny && cont.isActive) {
                    settled = true
                    cont.resume(null)
                }
            }
        }

        val resolved = freshLocation ?: findBestLastKnownLocation(locationManager)
        if (resolved != null) {
            GpsCaptureResult.Success(
                latitude = resolved.latitude,
                longitude = resolved.longitude,
                accuracyMeters = if (resolved.hasAccuracy()) resolved.accuracy else null
            )
        } else {
            GpsCaptureResult.Error(
                "تعذر التقاط إشارة GPS حالياً. تأكد من تفعيل الموقع والتواجد في مكان مفتوح أو أدخل الإحداثيات يدوياً."
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun findBestLastKnownLocation(locationManager: LocationManager): Location? {
        val candidates = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).mapNotNull { provider ->
            runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull()
        }
        return candidates.maxByOrNull { it.time }
    }
}
