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
 * Pure-Kotlin builder for the in-app WebView interactive map picker.
 *
 * Uses Leaflet 1.9.4 (multi-CDN with fast timeout) AND a built-in zero-dependency Web Mercator
 * slippy-tile fallback engine so real Satellite (Esri World Imagery) and Street (OpenStreetMap +
 * Carto/Esri fallback) tiles ALWAYS render reliably without any paid API keys.
 * Supports smooth map panning, pinch-to-zoom, tap-to-select, and direct pin dragging.
 */
object DeviceMapPickerHtmlBuilder {

    const val DEFAULT_LATITUDE: Double = 15.369445
    const val DEFAULT_LONGITUDE: Double = 44.191006
    const val DEFAULT_ZOOM_UNSET: Int = 13
    const val DEFAULT_ZOOM_PRESET: Int = 17
    const val GPS_FOCUS_ZOOM: Int = 18

    const val BRIDGE_NAME: String = "AndroidMapBridge"
    const val MAP_BASE_URL: String = "https://alkamel.app/"

    private const val LEAFLET_CSS_PRIMARY = "https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.css"
    private const val LEAFLET_CSS_SECONDARY = "https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.css"
    private const val LEAFLET_CSS_TERTIARY = "https://unpkg.com/leaflet@1.9.4/dist/leaflet.css"

    private const val LEAFLET_JS_PRIMARY = "https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.js"
    private const val LEAFLET_JS_SECONDARY = "https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.js"
    private const val LEAFLET_JS_TERTIARY = "https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"

    private const val OSM_TILE_URL = "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
    private const val CARTO_STREETS_TILE_URL = "https://basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}.png"
    private const val ESRI_STREETS_TILE_URL =
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}"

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
<meta name="referrer" content="origin" />
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
<link rel="stylesheet" href="$LEAFLET_CSS_PRIMARY" onerror="this.onerror=null;this.href='$LEAFLET_CSS_SECONDARY';" />
<link rel="stylesheet" href="$LEAFLET_CSS_TERTIARY" media="print" onload="this.media='all'" />
<style>
  * { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
  html, body, #map, #fallback-map {
    margin: 0;
    padding: 0;
    width: 100%;
    height: 100%;
    overflow: hidden;
    touch-action: none;
    user-select: none;
    -webkit-user-select: none;
    font-family: sans-serif;
  }
  body {
    background: #1B263B;
  }
  #map {
    position: absolute;
    inset: 0;
    background: #CBD5E1;
  }
  #map.satellite-bg, #fallback-map.satellite-bg {
    background: #1B263B;
  }
  #map.osm-bg, #fallback-map.osm-bg {
    background: #E2E8F0;
  }
  .leaflet-container {
    width: 100%;
    height: 100%;
    background: transparent;
    touch-action: none;
  }
  .leaflet-control-attribution {
    background: rgba(14, 23, 41, 0.72) !important;
    color: #CBD5E1 !important;
    font-size: 9px !important;
    direction: ltr;
    border-top-left-radius: 6px;
  }
  .leaflet-control-attribution a {
    color: #38BDF8 !important;
    text-decoration: none;
  }
  .alk-pin-wrapper {
    position: relative;
    width: 44px;
    height: 52px;
    display: flex;
    align-items: flex-end;
    justify-content: center;
    cursor: grab;
    touch-action: none;
  }
  .alk-pin-dot {
    position: absolute;
    bottom: 0;
    left: 50%;
    width: 12px;
    height: 12px;
    margin-left: -6px;
    margin-bottom: -6px;
    border-radius: 50%;
    background: rgba(239, 68, 68, 0.35);
    border: 2px solid #FFFFFF;
    box-shadow: 0 0 6px rgba(0, 0, 0, 0.5);
  }
  .alk-pin-svg {
    width: 40px;
    height: 46px;
    filter: drop-shadow(0 3px 5px rgba(0, 0, 0, 0.55));
    transition: transform 0.12s ease;
  }
  .alk-pin-wrapper.lifted .alk-pin-svg {
    transform: translateY(-6px) scale(1.08);
  }
  #fallback-map {
    display: none;
    position: absolute;
    inset: 0;
    overflow: hidden;
    background-image:
      linear-gradient(rgba(148, 163, 184, 0.14) 1px, transparent 1px),
      linear-gradient(90deg, rgba(148, 163, 184, 0.14) 1px, transparent 1px);
    background-size: 48px 48px;
  }
  #fb-tiles, #fb-labels {
    position: absolute;
    inset: 0;
    pointer-events: none;
  }
  .fb-tile {
    position: absolute;
    width: 256px;
    height: 256px;
    border: 0;
    margin: 0;
    padding: 0;
    pointer-events: none;
    image-rendering: auto;
  }
  #fb-gps-dot {
    display: none;
    position: absolute;
    width: 16px;
    height: 16px;
    margin-left: -8px;
    margin-top: -8px;
    border-radius: 50%;
    background: #0284C7;
    border: 3px solid #FFFFFF;
    box-shadow: 0 0 0 8px rgba(56, 189, 248, 0.25);
    pointer-events: none;
    z-index: 15;
  }
  #fb-pin {
    position: absolute;
    width: 44px;
    height: 52px;
    margin-left: -22px;
    margin-top: -52px;
    z-index: 25;
    touch-action: none;
  }
  #fb-attribution {
    position: absolute;
    right: 6px;
    bottom: 4px;
    z-index: 30;
    background: rgba(14, 23, 41, 0.72);
    color: #CBD5E1;
    font-size: 9px;
    padding: 2px 6px;
    border-radius: 5px;
    direction: ltr;
    pointer-events: none;
  }
</style>
</head>
<body>
<div id="map" class="${if (initialLayer == MapLayerStyle.SATELLITE) "satellite-bg" else "osm-bg"}"></div>

<div id="fallback-map" class="${if (initialLayer == MapLayerStyle.SATELLITE) "satellite-bg" else "osm-bg"}">
  <div id="fb-tiles"></div>
  <div id="fb-labels"></div>
  <div id="fb-gps-dot"></div>
  <div id="fb-pin" class="alk-pin-wrapper">
    <svg class="alk-pin-svg" viewBox="0 0 38 46">
      <path d="M19 1C9.06 1 1 9.06 1 19c0 12.6 15.7 25.1 17.1 26.2a1.45 1.45 0 0 0 1.8 0C21.3 44.1 37 31.6 37 19 37 9.06 28.94 1 19 1z" fill="#EF4444" stroke="#FFFFFF" stroke-width="2.2"/>
      <circle cx="19" cy="18.5" r="6.5" fill="#FFFFFF"/>
      <circle cx="19" cy="18.5" r="3" fill="#0F172A"/>
    </svg>
    <div class="alk-pin-dot"></div>
  </div>
  <div id="fb-attribution">&copy; Esri / OpenStreetMap</div>
</div>

<script>
(function() {
  var INITIAL_LAT = $latJs;
  var INITIAL_LNG = $lngJs;
  var INITIAL_ZOOM = $safeZoom;
  var currentLayerKey = '$layerJs';

  var engineMode = 'pending'; // 'leaflet' or 'fallback'
  var leafletMap = null;
  var leafletMarker = null;
  var osmLayer = null;
  var satelliteGroup = null;
  var gpsMarker = null;
  var gpsCircle = null;
  var isDraggingLeafletPin = false;
  var pendingMove = null;
  var readyNotified = false;

  var fbState = {
    lat: INITIAL_LAT,
    lng: INITIAL_LNG,
    zoom: INITIAL_ZOOM,
    gpsLat: null,
    gpsLng: null,
    pinOffsetX: 0,
    pinOffsetY: 0,
    isDraggingPin: false
  };

  function clampLat(lat) {
    return Math.max(-85.05112878, Math.min(85.05112878, Number(lat)));
  }

  function wrapLng(lng) {
    var v = Number(lng);
    while (v > 180) v -= 360;
    while (v < -180) v += 360;
    return v;
  }

  function notifyBridge(lat, lng, zoom) {
    try {
      if (window.$BRIDGE_NAME && typeof window.$BRIDGE_NAME.onMapCenterChanged === 'function') {
        window.$BRIDGE_NAME.onMapCenterChanged(Number(lat), Number(lng), Math.round(Number(zoom)));
      }
    } catch (e) {}
  }

  function notifyReady() {
    if (readyNotified) return;
    readyNotified = true;
    try {
      if (window.$BRIDGE_NAME && typeof window.$BRIDGE_NAME.onMapReady === 'function') {
        window.$BRIDGE_NAME.onMapReady();
      }
    } catch (e) {}
  }

  function buildPinHtml(lifted) {
    return '<div class="alk-pin-wrapper' + (lifted ? ' lifted' : '') + '">' +
      '<svg class="alk-pin-svg" viewBox="0 0 38 46">' +
        '<path d="M19 1C9.06 1 1 9.06 1 19c0 12.6 15.7 25.1 17.1 26.2a1.45 1.45 0 0 0 1.8 0C21.3 44.1 37 31.6 37 19 37 9.06 28.94 1 19 1z" fill="#EF4444" stroke="#FFFFFF" stroke-width="2.2"/>' +
        '<circle cx="19" cy="18.5" r="6.5" fill="#FFFFFF"/>' +
        '<circle cx="19" cy="18.5" r="3" fill="#0F172A"/>' +
      '</svg>' +
      '<div class="alk-pin-dot"></div>' +
    '</div>';
  }

  function updateContainerBg(layerKey) {
    var cls = (layerKey === 'osm') ? 'osm-bg' : 'satellite-bg';
    var mapEl = document.getElementById('map');
    var fbEl = document.getElementById('fallback-map');
    if (mapEl) mapEl.className = cls;
    if (fbEl) fbEl.className = cls;
  }

  // =========================================================================
  // ENGINE 1: Real Leaflet 1.9.4 with draggable center pin + tile fallback
  // =========================================================================
  function applyLeafletLayer(layerKey) {
    currentLayerKey = (layerKey === 'osm') ? 'osm' : 'satellite';
    updateContainerBg(currentLayerKey);
    if (!leafletMap || !osmLayer || !satelliteGroup) return;
    if (currentLayerKey === 'osm') {
      if (leafletMap.hasLayer(satelliteGroup)) leafletMap.removeLayer(satelliteGroup);
      if (!leafletMap.hasLayer(osmLayer)) osmLayer.addTo(leafletMap);
    } else {
      if (leafletMap.hasLayer(osmLayer)) leafletMap.removeLayer(osmLayer);
      if (!leafletMap.hasLayer(satelliteGroup)) satelliteGroup.addTo(leafletMap);
    }
  }

  function initLeafletEngine() {
    if (engineMode !== 'pending') return;
    if (typeof L === 'undefined') {
      initFallbackTileEngine();
      return;
    }
    engineMode = 'leaflet';

    leafletMap = L.map('map', {
      center: [INITIAL_LAT, INITIAL_LNG],
      zoom: INITIAL_ZOOM,
      minZoom: 3,
      maxZoom: 19,
      zoomControl: false,
      attributionControl: true,
      tap: true,
      bounceAtZoomLimits: false
    });

    var osmFailedCount = 0;
    osmLayer = L.tileLayer('$OSM_TILE_URL', {
      maxZoom: 19,
      maxNativeZoom: 19,
      crossOrigin: true,
      attribution: '&copy; OpenStreetMap'
    });
    osmLayer.on('tileerror', function(err) {
      osmFailedCount++;
      if (err && err.tile && !err.tile.dataset.fb) {
        err.tile.dataset.fb = '1';
        err.tile.src = '$CARTO_STREETS_TILE_URL'
          .replace('{z}', err.coords.z)
          .replace('{x}', err.coords.x)
          .replace('{y}', err.coords.y);
      } else if (err && err.tile && err.tile.dataset.fb === '1') {
        err.tile.dataset.fb = '2';
        err.tile.src = '$ESRI_STREETS_TILE_URL'
          .replace('{z}', err.coords.z)
          .replace('{x}', err.coords.x)
          .replace('{y}', err.coords.y);
      }
    });

    var esriImagery = L.tileLayer('$SATELLITE_TILE_URL', {
      maxZoom: 19,
      maxNativeZoom: 18,
      crossOrigin: true,
      attribution: '&copy; Esri World Imagery'
    });

    var esriLabels = L.tileLayer('$SATELLITE_LABELS_TILE_URL', {
      maxZoom: 19,
      maxNativeZoom: 18,
      opacity: 0.85,
      crossOrigin: true,
      attribution: ''
    });

    satelliteGroup = L.layerGroup([esriImagery, esriLabels]);
    applyLeafletLayer(currentLayerKey);

    var pinIcon = L.divIcon({
      className: '',
      html: buildPinHtml(false),
      iconSize: [44, 52],
      iconAnchor: [22, 52]
    });

    leafletMarker = L.marker([INITIAL_LAT, INITIAL_LNG], {
      draggable: true,
      icon: pinIcon,
      zIndexOffset: 1000
    }).addTo(leafletMap);

    function emitCurrentPosition() {
      if (!leafletMap || !leafletMarker) return;
      var pos = isDraggingLeafletPin ? leafletMarker.getLatLng() : leafletMap.getCenter();
      notifyBridge(pos.lat, pos.lng, leafletMap.getZoom());
    }

    leafletMap.on('move', function() {
      if (!isDraggingLeafletPin && leafletMarker) {
        leafletMarker.setLatLng(leafletMap.getCenter());
      }
      emitCurrentPosition();
    });

    leafletMap.on('moveend zoomend', function() {
      if (!isDraggingLeafletPin && leafletMarker) {
        leafletMarker.setLatLng(leafletMap.getCenter());
      }
      emitCurrentPosition();
    });

    leafletMap.on('click', function(ev) {
      if (!ev || !ev.latlng) return;
      if (leafletMarker) leafletMarker.setLatLng(ev.latlng);
      leafletMap.panTo(ev.latlng, { animate: true, duration: 0.25 });
      notifyBridge(ev.latlng.lat, ev.latlng.lng, leafletMap.getZoom());
    });

    leafletMarker.on('dragstart', function() {
      isDraggingLeafletPin = true;
      var el = leafletMarker.getElement();
      if (el) {
        var wrap = el.querySelector('.alk-pin-wrapper');
        if (wrap) wrap.classList.add('lifted');
      }
    });

    leafletMarker.on('drag', function() {
      var pos = leafletMarker.getLatLng();
      notifyBridge(pos.lat, pos.lng, leafletMap.getZoom());
    });

    leafletMarker.on('dragend', function() {
      var pos = leafletMarker.getLatLng();
      var el = leafletMarker.getElement();
      if (el) {
        var wrap = el.querySelector('.alk-pin-wrapper');
        if (wrap) wrap.classList.remove('lifted');
      }
      isDraggingLeafletPin = false;
      leafletMap.panTo(pos, { animate: true, duration: 0.22 });
      notifyBridge(pos.lat, pos.lng, leafletMap.getZoom());
    });

    setTimeout(function() {
      if (leafletMap) leafletMap.invalidateSize(true);
    }, 150);

    emitCurrentPosition();
    notifyReady();

    if (pendingMove) {
      var pm = pendingMove;
      pendingMove = null;
      window.moveToLocation(pm.lat, pm.lng, pm.zoom, pm.showGpsDot, pm.accuracyMeters);
    }
  }

  // =========================================================================
  // ENGINE 2: Built-in Zero-CDN Web Mercator Slippy Tile Map Engine (Fallback)
  // Renders real Esri Satellite & OpenStreetMap tiles even if CDNs are blocked
  // =========================================================================
  function latLngToWorldPx(lat, lng, zoom) {
    var scale = 256 * Math.pow(2, zoom);
    var x = ((lng + 180) / 360) * scale;
    var sinLat = Math.sin(clampLat(lat) * Math.PI / 180);
    var y = (0.5 - Math.log((1 + sinLat) / (1 - sinLat)) / (4 * Math.PI)) * scale;
    return { x: x, y: y };
  }

  function worldPxToLatLng(x, y, zoom) {
    var scale = 256 * Math.pow(2, zoom);
    var lng = wrapLng((x / scale) * 360 - 180);
    var n = Math.PI - (2 * Math.PI * y) / scale;
    var lat = clampLat((180 / Math.PI) * Math.atan(0.5 * (Math.exp(n) - Math.exp(-n))));
    return { lat: lat, lng: lng };
  }

  function buildTileUrl(layerKey, z, x, y, retryLevel) {
    if (layerKey === 'osm') {
      if (retryLevel === 1) {
        return '$CARTO_STREETS_TILE_URL'.replace('{z}', z).replace('{x}', x).replace('{y}', y);
      }
      if (retryLevel === 2) {
        return '$ESRI_STREETS_TILE_URL'.replace('{z}', z).replace('{x}', x).replace('{y}', y);
      }
      return '$OSM_TILE_URL'.replace('{z}', z).replace('{x}', x).replace('{y}', y);
    }
    if (layerKey === 'sat-labels') {
      return '$SATELLITE_LABELS_TILE_URL'.replace('{z}', z).replace('{x}', x).replace('{y}', y);
    }
    return '$SATELLITE_TILE_URL'.replace('{z}', z).replace('{x}', x).replace('{y}', y);
  }

  var fbTileCache = {};
  var fbLabelCache = {};

  function renderFallbackTiles() {
    var container = document.getElementById('fallback-map');
    var tilesEl = document.getElementById('fb-tiles');
    var labelsEl = document.getElementById('fb-labels');
    var pinEl = document.getElementById('fb-pin');
    var gpsDotEl = document.getElementById('fb-gps-dot');
    if (!container || !tilesEl || !labelsEl) return;

    var w = container.clientWidth || window.innerWidth || 360;
    var h = container.clientHeight || window.innerHeight || 640;
    var maxNative = (currentLayerKey === 'osm') ? 19 : 18;
    var tileZ = Math.min(maxNative, Math.max(3, Math.round(fbState.zoom)));
    var zoomScale = Math.pow(2, fbState.zoom - tileZ);
    var tileDrawSize = 256 * zoomScale;

    var centerWorld = latLngToWorldPx(fbState.lat, fbState.lng, tileZ);
    var halfW = (w / 2) / zoomScale;
    var halfH = (h / 2) / zoomScale;
    var minX = Math.floor((centerWorld.x - halfW) / 256) - 1;
    var maxX = Math.floor((centerWorld.x + halfW) / 256) + 1;
    var minY = Math.floor((centerWorld.y - halfH) / 256) - 1;
    var maxY = Math.floor((centerWorld.y + halfH) / 256) + 1;
    var maxTileIdx = Math.pow(2, tileZ);

    var activeKeys = {};
    var activeLabelKeys = {};

    for (var tx = minX; tx <= maxX; tx++) {
      for (var ty = minY; ty <= maxY; ty++) {
        if (ty < 0 || ty >= maxTileIdx) continue;
        var wrappedX = ((tx % maxTileIdx) + maxTileIdx) % maxTileIdx;
        var leftPx = (w / 2) + (tx * 256 - centerWorld.x) * zoomScale;
        var topPx = (h / 2) + (ty * 256 - centerWorld.y) * zoomScale;
        var key = currentLayerKey + ':' + tileZ + ':' + wrappedX + ':' + ty + ':' + tx;
        activeKeys[key] = true;

        var img = fbTileCache[key];
        if (!img) {
          img = document.createElement('img');
          img.className = 'fb-tile';
          img.alt = '';
          img.dataset.retry = '0';
          (function(el, lk, zVal, xVal, yVal) {
            el.onerror = function() {
              var r = Number(el.dataset.retry || '0') + 1;
              if (lk === 'osm' && r <= 2) {
                el.dataset.retry = String(r);
                el.src = buildTileUrl('osm', zVal, xVal, yVal, r);
              }
            };
          })(img, currentLayerKey, tileZ, wrappedX, ty);
          img.src = buildTileUrl(currentLayerKey, tileZ, wrappedX, ty, 0);
          fbTileCache[key] = img;
          tilesEl.appendChild(img);
        }
        img.style.left = Math.round(leftPx) + 'px';
        img.style.top = Math.round(topPx) + 'px';
        img.style.width = Math.ceil(tileDrawSize + 0.5) + 'px';
        img.style.height = Math.ceil(tileDrawSize + 0.5) + 'px';

        if (currentLayerKey === 'satellite') {
          var lKey = 'lbl:' + tileZ + ':' + wrappedX + ':' + ty + ':' + tx;
          activeLabelKeys[lKey] = true;
          var lImg = fbLabelCache[lKey];
          if (!lImg) {
            lImg = document.createElement('img');
            lImg.className = 'fb-tile';
            lImg.alt = '';
            lImg.style.opacity = '0.85';
            lImg.src = buildTileUrl('sat-labels', tileZ, wrappedX, ty, 0);
            fbLabelCache[lKey] = lImg;
            labelsEl.appendChild(lImg);
          }
          lImg.style.left = Math.round(leftPx) + 'px';
          lImg.style.top = Math.round(topPx) + 'px';
          lImg.style.width = Math.ceil(tileDrawSize + 0.5) + 'px';
          lImg.style.height = Math.ceil(tileDrawSize + 0.5) + 'px';
        }
      }
    }

    Object.keys(fbTileCache).forEach(function(k) {
      if (!activeKeys[k]) {
        if (fbTileCache[k].parentNode) fbTileCache[k].parentNode.removeChild(fbTileCache[k]);
        delete fbTileCache[k];
      }
    });
    Object.keys(fbLabelCache).forEach(function(k) {
      if (!activeLabelKeys[k]) {
        if (fbLabelCache[k].parentNode) fbLabelCache[k].parentNode.removeChild(fbLabelCache[k]);
        delete fbLabelCache[k];
      }
    });

    if (pinEl) {
      pinEl.style.left = Math.round(w / 2 + fbState.pinOffsetX) + 'px';
      pinEl.style.top = Math.round(h / 2 + fbState.pinOffsetY) + 'px';
    }

    if (gpsDotEl && fbState.gpsLat !== null && fbState.gpsLng !== null) {
      var gpsWorld = latLngToWorldPx(fbState.gpsLat, fbState.gpsLng, tileZ);
      var gx = (w / 2) + (gpsWorld.x - centerWorld.x) * zoomScale;
      var gy = (h / 2) + (gpsWorld.y - centerWorld.y) * zoomScale;
      gpsDotEl.style.display = 'block';
      gpsDotEl.style.left = Math.round(gx) + 'px';
      gpsDotEl.style.top = Math.round(gy) + 'px';
    }
  }

  function initFallbackTileEngine() {
    if (engineMode !== 'pending') return;
    engineMode = 'fallback';
    var leafletEl = document.getElementById('map');
    var fbEl = document.getElementById('fallback-map');
    var pinEl = document.getElementById('fb-pin');
    if (leafletEl) leafletEl.style.display = 'none';
    if (fbEl) fbEl.style.display = 'block';
    updateContainerBg(currentLayerKey);

    var dragActive = false;
    var pinchActive = false;
    var moved = false;
    var startX = 0;
    var startY = 0;
    var lastX = 0;
    var lastY = 0;
    var pinchStartDist = 0;
    var pinchStartZoom = fbState.zoom;

    function touchDist(t0, t1) {
      var dx = t0.clientX - t1.clientX;
      var dy = t0.clientY - t1.clientY;
      return Math.sqrt(dx * dx + dy * dy);
    }

    function screenOffsetToLatLng(dxFromCenter, dyFromCenter) {
      var c = latLngToWorldPx(fbState.lat, fbState.lng, fbState.zoom);
      return worldPxToLatLng(c.x + dxFromCenter, c.y + dyFromCenter, fbState.zoom);
    }

    // Direct pin dragging
    if (pinEl) {
      pinEl.addEventListener('touchstart', function(ev) {
        if (!ev.touches || ev.touches.length !== 1) return;
        ev.stopPropagation();
        ev.preventDefault();
        fbState.isDraggingPin = true;
        pinEl.classList.add('lifted');
        startX = ev.touches[0].clientX;
        startY = ev.touches[0].clientY;
      }, { passive: false });

      pinEl.addEventListener('touchmove', function(ev) {
        if (!fbState.isDraggingPin || !ev.touches || ev.touches.length !== 1) return;
        ev.stopPropagation();
        ev.preventDefault();
        fbState.pinOffsetX = ev.touches[0].clientX - startX;
        fbState.pinOffsetY = ev.touches[0].clientY - startY;
        renderFallbackTiles();
        var pos = screenOffsetToLatLng(fbState.pinOffsetX, fbState.pinOffsetY);
        notifyBridge(pos.lat, pos.lng, fbState.zoom);
      }, { passive: false });

      pinEl.addEventListener('touchend', function(ev) {
        if (!fbState.isDraggingPin) return;
        ev.stopPropagation();
        var pos = screenOffsetToLatLng(fbState.pinOffsetX, fbState.pinOffsetY);
        fbState.lat = pos.lat;
        fbState.lng = pos.lng;
        fbState.pinOffsetX = 0;
        fbState.pinOffsetY = 0;
        fbState.isDraggingPin = false;
        pinEl.classList.remove('lifted');
        renderFallbackTiles();
        notifyBridge(fbState.lat, fbState.lng, fbState.zoom);
      }, { passive: false });
    }

    // Map pan, pinch-zoom & tap-to-center
    fbEl.addEventListener('touchstart', function(ev) {
      if (fbState.isDraggingPin) return;
      ev.preventDefault();
      if (ev.touches.length === 2) {
        pinchActive = true;
        dragActive = false;
        moved = true;
        pinchStartDist = touchDist(ev.touches[0], ev.touches[1]) || 1;
        pinchStartZoom = fbState.zoom;
      } else if (ev.touches.length === 1) {
        dragActive = true;
        pinchActive = false;
        moved = false;
        startX = lastX = ev.touches[0].clientX;
        startY = lastY = ev.touches[0].clientY;
      }
    }, { passive: false });

    fbEl.addEventListener('touchmove', function(ev) {
      if (fbState.isDraggingPin) return;
      ev.preventDefault();
      if (pinchActive && ev.touches.length === 2) {
        var dist = touchDist(ev.touches[0], ev.touches[1]);
        if (dist > 0) {
          var deltaZ = Math.log(dist / pinchStartDist) / Math.LN2;
          fbState.zoom = Math.max(3, Math.min(19, pinchStartZoom + deltaZ));
          renderFallbackTiles();
          notifyBridge(fbState.lat, fbState.lng, fbState.zoom);
        }
      } else if (dragActive && ev.touches.length === 1) {
        var cx = ev.touches[0].clientX;
        var cy = ev.touches[0].clientY;
        var dx = cx - lastX;
        var dy = cy - lastY;
        if (Math.abs(cx - startX) > 6 || Math.abs(cy - startY) > 6) {
          moved = true;
        }
        lastX = cx;
        lastY = cy;
        var cur = latLngToWorldPx(fbState.lat, fbState.lng, fbState.zoom);
        var next = worldPxToLatLng(cur.x - dx, cur.y - dy, fbState.zoom);
        fbState.lat = next.lat;
        fbState.lng = next.lng;
        renderFallbackTiles();
        notifyBridge(fbState.lat, fbState.lng, fbState.zoom);
      }
    }, { passive: false });

    fbEl.addEventListener('touchend', function(ev) {
      if (fbState.isDraggingPin) return;
      if (dragActive && !moved && ev.changedTouches && ev.changedTouches.length === 1) {
        var rect = fbEl.getBoundingClientRect();
        var tapDx = (ev.changedTouches[0].clientX - rect.left) - rect.width / 2;
        var tapDy = (ev.changedTouches[0].clientY - rect.top) - rect.height / 2;
        var tapped = screenOffsetToLatLng(tapDx, tapDy);
        fbState.lat = tapped.lat;
        fbState.lng = tapped.lng;
        renderFallbackTiles();
        notifyBridge(fbState.lat, fbState.lng, fbState.zoom);
      }
      if (!ev.touches || ev.touches.length === 0) {
        dragActive = false;
        pinchActive = false;
      }
    }, { passive: false });

    // Mouse drag support for emulators / desktops
    fbEl.addEventListener('mousedown', function(ev) {
      dragActive = true;
      moved = false;
      startX = lastX = ev.clientX;
      startY = lastY = ev.clientY;
    });
    window.addEventListener('mousemove', function(ev) {
      if (!dragActive || engineMode !== 'fallback') return;
      var dx = ev.clientX - lastX;
      var dy = ev.clientY - lastY;
      if (Math.abs(ev.clientX - startX) > 4 || Math.abs(ev.clientY - startY) > 4) moved = true;
      lastX = ev.clientX;
      lastY = ev.clientY;
      var cur = latLngToWorldPx(fbState.lat, fbState.lng, fbState.zoom);
      var next = worldPxToLatLng(cur.x - dx, cur.y - dy, fbState.zoom);
      fbState.lat = next.lat;
      fbState.lng = next.lng;
      renderFallbackTiles();
      notifyBridge(fbState.lat, fbState.lng, fbState.zoom);
    });
    window.addEventListener('mouseup', function() {
      dragActive = false;
    });

    window.addEventListener('resize', function() {
      if (engineMode === 'fallback') renderFallbackTiles();
    });

    renderFallbackTiles();
    notifyBridge(fbState.lat, fbState.lng, fbState.zoom);
    notifyReady();

    if (pendingMove) {
      var pm = pendingMove;
      pendingMove = null;
      window.moveToLocation(pm.lat, pm.lng, pm.zoom, pm.showGpsDot, pm.accuracyMeters);
    }
  }

  // =========================================================================
  // UNIFIED BRIDGE CONTROLS (Works identically for Leaflet & Fallback Engine)
  // =========================================================================
  window.setMapLayer = function(layerKey) {
    currentLayerKey = (layerKey === 'osm') ? 'osm' : 'satellite';
    if (engineMode === 'leaflet') {
      applyLeafletLayer(currentLayerKey);
    } else if (engineMode === 'fallback') {
      updateContainerBg(currentLayerKey);
      renderFallbackTiles();
    }
  };

  window.zoomInMap = function() {
    if (engineMode === 'leaflet' && leafletMap) {
      leafletMap.zoomIn();
    } else if (engineMode === 'fallback') {
      fbState.zoom = Math.min(19, Math.round(fbState.zoom) + 1);
      renderFallbackTiles();
      notifyBridge(fbState.lat, fbState.lng, fbState.zoom);
    }
  };

  window.zoomOutMap = function() {
    if (engineMode === 'leaflet' && leafletMap) {
      leafletMap.zoomOut();
    } else if (engineMode === 'fallback') {
      fbState.zoom = Math.max(3, Math.round(fbState.zoom) - 1);
      renderFallbackTiles();
      notifyBridge(fbState.lat, fbState.lng, fbState.zoom);
    }
  };

  window.moveToLocation = function(lat, lng, zoom, showGpsDot, accuracyMeters) {
    var safeLat = Number(lat);
    var safeLng = Number(lng);
    var safeZoom = Math.min(19, Math.max(3, Number(zoom) || $GPS_FOCUS_ZOOM));
    if (!isFinite(safeLat) || !isFinite(safeLng)) return;

    if (engineMode === 'pending') {
      pendingMove = {
        lat: safeLat,
        lng: safeLng,
        zoom: safeZoom,
        showGpsDot: Boolean(showGpsDot),
        accuracyMeters: Number(accuracyMeters) || 0
      };
      return;
    }

    if (engineMode === 'leaflet' && leafletMap) {
      leafletMap.setView([safeLat, safeLng], safeZoom, { animate: true });
      if (leafletMarker) leafletMarker.setLatLng([safeLat, safeLng]);
      if (showGpsDot && typeof L !== 'undefined') {
        if (gpsMarker) leafletMap.removeLayer(gpsMarker);
        if (gpsCircle) leafletMap.removeLayer(gpsCircle);
        var radius = Math.min(Math.max(Number(accuracyMeters) || 25, 8), 250);
        gpsCircle = L.circle([safeLat, safeLng], {
          radius: radius,
          color: '#38BDF8',
          fillColor: '#38BDF8',
          fillOpacity: 0.16,
          weight: 1.5
        }).addTo(leafletMap);
        gpsMarker = L.circleMarker([safeLat, safeLng], {
          radius: 6,
          color: '#FFFFFF',
          fillColor: '#0284C7',
          fillOpacity: 1,
          weight: 2.5
        }).addTo(leafletMap);
      }
      notifyBridge(safeLat, safeLng, leafletMap.getZoom());
    } else if (engineMode === 'fallback') {
      fbState.lat = clampLat(safeLat);
      fbState.lng = wrapLng(safeLng);
      fbState.zoom = safeZoom;
      if (showGpsDot) {
        fbState.gpsLat = fbState.lat;
        fbState.gpsLng = fbState.lng;
      }
      renderFallbackTiles();
      notifyBridge(fbState.lat, fbState.lng, fbState.zoom);
    }
  };

  // Load Leaflet 1.9.4 with multi-CDN + strict 2.5s timeout fallback to built-in tile engine
  var fallbackTimer = setTimeout(function() {
    if (engineMode === 'pending') {
      initFallbackTileEngine();
    }
  }, 2500);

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
    function() { clearTimeout(fallbackTimer); initLeafletEngine(); },
    function() {
      loadScript(
        '$LEAFLET_JS_SECONDARY',
        function() { clearTimeout(fallbackTimer); initLeafletEngine(); },
        function() {
          loadScript(
            '$LEAFLET_JS_TERTIARY',
            function() { clearTimeout(fallbackTimer); initLeafletEngine(); },
            function() { clearTimeout(fallbackTimer); initFallbackTileEngine(); }
          );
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
