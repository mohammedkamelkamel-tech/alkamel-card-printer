package com.alkamel.cardprinter.data.network

import java.util.Locale
import kotlin.math.round

enum class MapLayerStyle(
    val jsKey: String,
    val arabicLabel: String
) {
    SATELLITE("satellite", "قمر صناعي"),
    OPEN_STREET_MAP("osm", "خريطة الشوارع")
}

data class MapPickerInitialViewport(
    val latitude: Double,
    val longitude: Double,
    val zoom: Int,
    val hasPresetLocation: Boolean
)

/**
 * Pure-Kotlin builder for the in-app WebView Leaflet interactive map picker.
 * Uses free HTTPS OpenStreetMap and Esri World Imagery Satellite tiles (no paid API keys required).
 */
object DeviceMapPickerHtmlBuilder {

    const val DEFAULT_LATITUDE: Double = 15.369445
    const val DEFAULT_LONGITUDE: Double = 44.191006
    const val DEFAULT_ZOOM_UNSET: Int = 13
    const val DEFAULT_ZOOM_PRESET: Int = 17
    const val GPS_FOCUS_ZOOM: Int = 18

    const val BRIDGE_NAME: String = "AndroidMapBridge"
    const val MAP_BASE_URL: String = "https://alkamel-map.local/"

    private const val LEAFLET_CSS_PRIMARY = "https://unpkg.com/leaflet@1.9.4/dist/leaflet.css"
    private const val LEAFLET_CSS_FALLBACK = "https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.css"
    private const val LEAFLET_JS_PRIMARY = "https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"
    private const val LEAFLET_JS_FALLBACK = "https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.js"

    private const val OSM_TILE_URL = "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
    private const val SATELLITE_TILE_URL =
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
    private const val SATELLITE_LABELS_TILE_URL =
        "https://services.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/{z}/{y}/{x}"

    fun resolveInitialViewport(
        latitude: Double?,
        longitude: Double?
    ): MapPickerInitialViewport {
        val valid = DeviceGpsHelper.validateCoordinatePair(latitude, longitude)
        return if (valid != null) {
            MapPickerInitialViewport(
                latitude = roundToSixDecimals(valid.first),
                longitude = roundToSixDecimals(valid.second),
                zoom = DEFAULT_ZOOM_PRESET,
                hasPresetLocation = true
            )
        } else {
            MapPickerInitialViewport(
                latitude = DEFAULT_LATITUDE,
                longitude = DEFAULT_LONGITUDE,
                zoom = DEFAULT_ZOOM_UNSET,
                hasPresetLocation = false
            )
        }
    }

    fun sanitizePickedCoordinates(
        latitude: Double,
        longitude: Double
    ): Pair<Double, Double>? {
        val valid = DeviceGpsHelper.validateCoordinatePair(latitude, longitude) ?: return null
        return roundToSixDecimals(valid.first) to roundToSixDecimals(valid.second)
    }

    private fun roundToSixDecimals(value: Double): Double {
        return round(value * 1_000_000.0) / 1_000_000.0
    }

    fun buildLeafletMapHtml(
        initialLatitude: Double,
        initialLongitude: Double,
        initialZoom: Int,
        initialLayer: MapLayerStyle = MapLayerStyle.SATELLITE
    ): String {
        val safeCoords = sanitizePickedCoordinates(initialLatitude, initialLongitude)
            ?: (DEFAULT_LATITUDE to DEFAULT_LONGITUDE)
        val safeZoom = initialZoom.coerceIn(3, 19)
        val latJs = String.format(Locale.US, "%.6f", safeCoords.first)
        val lngJs = String.format(Locale.US, "%.6f", safeCoords.second)
        val layerJs = initialLayer.jsKey

        return """
<!DOCTYPE html>
<html lang="ar" dir="rtl">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
<link rel="stylesheet" href="$LEAFLET_CSS_PRIMARY" onerror="this.onerror=null;this.href='$LEAFLET_CSS_FALLBACK';" />
<style>
  html, body, #map {
    margin: 0;
    padding: 0;
    width: 100%;
    height: 100%;
    background: #0E1729;
    overflow: hidden;
    touch-action: none;
    font-family: sans-serif;
  }
  .leaflet-container {
    background: #0E1729;
    font-family: sans-serif;
  }
  .leaflet-control-attribution {
    background: rgba(14, 23, 41, 0.72) !important;
    color: #94A3B8 !important;
    font-size: 9px !important;
    direction: ltr;
    border-top-left-radius: 6px;
  }
  .leaflet-control-attribution a {
    color: #38BDF8 !important;
    text-decoration: none;
  }
  #map-fallback-banner {
    display: none;
    position: fixed;
    inset: 0;
    background: #0E1729;
    color: #E2E8F0;
    align-items: center;
    justify-content: center;
    text-align: center;
    padding: 24px;
    z-index: 9999;
    flex-direction: column;
    gap: 10px;
  }
  #map-fallback-banner.visible {
    display: flex;
  }
  .fallback-title {
    font-size: 16px;
    font-weight: 700;
    color: #38BDF8;
  }
  .fallback-desc {
    font-size: 13px;
    color: #CBD5E1;
    line-height: 1.6;
    max-width: 300px;
  }
</style>
</head>
<body>
<div id="map"></div>
<div id="map-fallback-banner">
  <div class="fallback-title">تعذر تحميل الخريطة التفاعلية</div>
  <div class="fallback-desc">تأكد من توفر اتصال بالإنترنت لتحميل بلاطات الخريطة، أو استخدم زر «موقعي الحالي (GPS)» أو الإدخال اليدوي للإحداثيات.</div>
</div>

<script>
(function() {
  var map = null;
  var osmLayer = null;
  var satelliteGroup = null;
  var currentLayerKey = '$layerJs';
  var gpsMarker = null;
  var gpsCircle = null;
  var pendingMove = null;

  function notifyBridge(lat, lng, zoom) {
    try {
      if (window.$BRIDGE_NAME && typeof window.$BRIDGE_NAME.onMapCenterChanged === 'function') {
        window.$BRIDGE_NAME.onMapCenterChanged(Number(lat), Number(lng), Number(zoom));
      }
    } catch (e) {}
  }

  function notifyReady() {
    try {
      if (window.$BRIDGE_NAME && typeof window.$BRIDGE_NAME.onMapReady === 'function') {
        window.$BRIDGE_NAME.onMapReady();
      }
    } catch (e) {}
  }

  function notifyError(msg) {
    try {
      if (window.$BRIDGE_NAME && typeof window.$BRIDGE_NAME.onMapError === 'function') {
        window.$BRIDGE_NAME.onMapError(String(msg || 'map_load_error'));
      }
    } catch (e) {}
  }

  function applyLayer(layerKey) {
    currentLayerKey = (layerKey === 'osm') ? 'osm' : 'satellite';
    if (!map || !osmLayer || !satelliteGroup) return;
    if (currentLayerKey === 'osm') {
      if (map.hasLayer(satelliteGroup)) map.removeLayer(satelliteGroup);
      if (!map.hasLayer(osmLayer)) osmLayer.addTo(map);
    } else {
      if (map.hasLayer(osmLayer)) map.removeLayer(osmLayer);
      if (!map.hasLayer(satelliteGroup)) satelliteGroup.addTo(map);
    }
  }

  function initLeafletMap() {
    if (typeof L === 'undefined') {
      document.getElementById('map-fallback-banner').classList.add('visible');
      notifyError('leaflet_unavailable');
      return;
    }

    map = L.map('map', {
      center: [$latJs, $lngJs],
      zoom: $safeZoom,
      minZoom: 3,
      maxZoom: 19,
      zoomControl: false,
      attributionControl: true
    });

    osmLayer = L.tileLayer('$OSM_TILE_URL', {
      maxZoom: 19,
      maxNativeZoom: 19,
      attribution: '&copy; OpenStreetMap'
    });

    var esriImagery = L.tileLayer('$SATELLITE_TILE_URL', {
      maxZoom: 19,
      maxNativeZoom: 18,
      attribution: '&copy; Esri World Imagery'
    });

    var esriLabels = L.tileLayer('$SATELLITE_LABELS_TILE_URL', {
      maxZoom: 19,
      maxNativeZoom: 18,
      opacity: 0.85,
      attribution: ''
    });

    satelliteGroup = L.layerGroup([esriImagery, esriLabels]);
    applyLayer(currentLayerKey);

    function emitCenter() {
      if (!map) return;
      var c = map.getCenter();
      notifyBridge(c.lat, c.lng, map.getZoom());
    }

    map.on('move', emitCenter);
    map.on('moveend', emitCenter);
    map.on('zoomend', emitCenter);
    map.on('click', function(ev) {
      if (ev && ev.latlng) {
        map.panTo(ev.latlng, { animate: true, duration: 0.25 });
      }
    });

    emitCenter();
    notifyReady();

    if (pendingMove) {
      var pm = pendingMove;
      pendingMove = null;
      window.moveToLocation(pm.lat, pm.lng, pm.zoom, pm.showGpsDot, pm.accuracyMeters);
    }
  }

  window.setMapLayer = function(layerKey) {
    applyLayer(layerKey);
  };

  window.zoomInMap = function() {
    if (map) map.zoomIn();
  };

  window.zoomOutMap = function() {
    if (map) map.zoomOut();
  };

  window.moveToLocation = function(lat, lng, zoom, showGpsDot, accuracyMeters) {
    var safeLat = Number(lat);
    var safeLng = Number(lng);
    var safeZoom = Number(zoom) || $GPS_FOCUS_ZOOM;
    if (!isFinite(safeLat) || !isFinite(safeLng)) return;

    if (!map) {
      pendingMove = {
        lat: safeLat,
        lng: safeLng,
        zoom: safeZoom,
        showGpsDot: Boolean(showGpsDot),
        accuracyMeters: Number(accuracyMeters) || 0
      };
      return;
    }

    map.setView([safeLat, safeLng], Math.min(19, Math.max(3, safeZoom)), { animate: true });

    if (showGpsDot && typeof L !== 'undefined') {
      if (gpsMarker) map.removeLayer(gpsMarker);
      if (gpsCircle) map.removeLayer(gpsCircle);

      var radius = Math.min(Math.max(Number(accuracyMeters) || 25, 8), 250);
      gpsCircle = L.circle([safeLat, safeLng], {
        radius: radius,
        color: '#38BDF8',
        fillColor: '#38BDF8',
        fillOpacity: 0.16,
        weight: 1.5
      }).addTo(map);

      gpsMarker = L.circleMarker([safeLat, safeLng], {
        radius: 6,
        color: '#FFFFFF',
        fillColor: '#0284C7',
        fillOpacity: 1,
        weight: 2.5
      }).addTo(map);
    }
    notifyBridge(safeLat, safeLng, map.getZoom());
  };

  function loadScript(src, onOk, onFail) {
    var s = document.createElement('script');
    s.src = src;
    s.async = true;
    s.onload = onOk;
    s.onerror = onFail;
    document.head.appendChild(s);
  }

  loadScript(
    '$LEAFLET_JS_PRIMARY',
    initLeafletMap,
    function() {
      loadScript(
        '$LEAFLET_JS_FALLBACK',
        initLeafletMap,
        function() {
          document.getElementById('map-fallback-banner').classList.add('visible');
          notifyError('leaflet_cdn_unreachable');
        }
      );
    }
  );
})();
</script>
</body>
</html>
        """.trimIndent()
    }
}
