package com.alkamel.cardprinter

import com.alkamel.cardprinter.data.local.converter.AlkamelTypeConverters
import com.alkamel.cardprinter.data.local.entity.NetworkDeviceEntity
import com.alkamel.cardprinter.data.local.model.DefaultDeviceLocationGroups
import com.alkamel.cardprinter.data.local.model.DeviceCheckMethod
import com.alkamel.cardprinter.data.local.model.DeviceConnectionStatus
import com.alkamel.cardprinter.data.local.model.NetworkDeviceType
import com.alkamel.cardprinter.data.network.CoordinateParseResult
import com.alkamel.cardprinter.data.network.DeviceGpsHelper
import com.alkamel.cardprinter.data.network.DeviceMapPickerHtmlBuilder
import com.alkamel.cardprinter.data.network.IpRangeParseResult
import com.alkamel.cardprinter.data.network.MapLayerStyle
import com.alkamel.cardprinter.data.network.NetworkDeviceBackupCodec
import com.alkamel.cardprinter.data.network.NetworkDeviceCheckResult
import com.alkamel.cardprinter.data.network.NetworkDeviceCredentialCipher
import com.alkamel.cardprinter.data.network.NetworkDevicePingEngine
import com.alkamel.cardprinter.data.network.PingOutputParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class NetworkDeviceMonitorTest {

    @Test
    fun hostValidator_acceptsValidIpv4AndLocalHostnames_rejectsInjectionAndInvalidIps() {
        assertTrue(NetworkDevicePingEngine.isValidHostOrIp("192.168.88.1"))
        assertTrue(NetworkDevicePingEngine.isValidHostOrIp("10.0.0.254"))
        assertTrue(NetworkDevicePingEngine.isValidHostOrIp("172.16.10.5"))
        assertTrue(NetworkDevicePingEngine.isValidHostOrIp("mikrotik-core.local"))
        assertTrue(NetworkDevicePingEngine.isValidHostOrIp("ap01"))

        assertFalse(NetworkDevicePingEngine.isValidHostOrIp(""))
        assertFalse(NetworkDevicePingEngine.isValidHostOrIp("   "))
        assertFalse(NetworkDevicePingEngine.isValidHostOrIp("192.168.1"))
        assertFalse(NetworkDevicePingEngine.isValidHostOrIp("192.168.1.999"))
        assertFalse(NetworkDevicePingEngine.isValidHostOrIp("256.0.0.1"))
        assertFalse(NetworkDevicePingEngine.isValidHostOrIp("192.168.1.1; rm -rf /"))
        assertFalse(NetworkDevicePingEngine.isValidHostOrIp("192.168.1.1 && whoami"))
        assertFalse(NetworkDevicePingEngine.isValidHostOrIp("192.168.1.1 | cat /etc/passwd"))
        assertFalse(NetworkDevicePingEngine.isValidHostOrIp("-c 1 127.0.0.1"))
        assertFalse(NetworkDevicePingEngine.isValidHostOrIp("192.168.1.1\n10.0.0.1"))
    }

    @Test
    fun macValidator_acceptsBlankAndStandardFormats_rejectsInvalid() {
        assertTrue(NetworkDevicePingEngine.isValidMacAddress(""))
        assertTrue(NetworkDevicePingEngine.isValidMacAddress("AA:BB:CC:DD:EE:FF"))
        assertTrue(NetworkDevicePingEngine.isValidMacAddress("00-11-22-33-44-55"))
        assertTrue(NetworkDevicePingEngine.isValidMacAddress("d4:ca:6d:12:34:56"))

        assertFalse(NetworkDevicePingEngine.isValidMacAddress("AA:BB:CC:DD:EE"))
        assertFalse(NetworkDevicePingEngine.isValidMacAddress("GG:HH:II:JJ:KK:LL"))
        assertFalse(NetworkDevicePingEngine.isValidMacAddress("not-a-mac"))
    }

    @Test
    fun pingOutputParser_parsesHealthyIputilsPingAsOnline() {
        val sample = """
            PING 192.168.88.1 (192.168.88.1) 56(84) bytes of data.
            64 bytes from 192.168.88.1: icmp_seq=1 ttl=64 time=2.14 ms
            64 bytes from 192.168.88.1: icmp_seq=2 ttl=64 time=3.02 ms
            64 bytes from 192.168.88.1: icmp_seq=3 ttl=64 time=2.55 ms

            --- 192.168.88.1 ping statistics ---
            3 packets transmitted, 3 received, 0% packet loss, time 2003ms
            rtt min/avg/max/mdev = 2.140/2.570/3.020/0.360 ms
        """.trimIndent()

        val parsed = PingOutputParser.parse(sample, expectedCount = 3)
        assertEquals(3, parsed.packetsSent)
        assertEquals(3, parsed.packetsReceived)
        assertEquals(0, parsed.packetLossPercent)
        assertEquals(3, parsed.averageLatencyMs)
        assertEquals(
            DeviceConnectionStatus.ONLINE,
            NetworkDevicePingEngine.classifyStatus(parsed.packetsSent, parsed.packetsReceived, parsed.averageLatencyMs)
        )
    }

    @Test
    fun pingOutputParser_marksHighLatencyOrPartialLossAsSlow() {
        val highLatencySample = """
            3 packets transmitted, 3 received, 0% packet loss, time 2010ms
            rtt min/avg/max/mdev = 135.0/168.4/210.2/12.1 ms
        """.trimIndent()
        val parsedHigh = PingOutputParser.parse(highLatencySample, expectedCount = 3)
        assertEquals(168, parsedHigh.averageLatencyMs)
        assertEquals(
            DeviceConnectionStatus.SLOW,
            NetworkDevicePingEngine.classifyStatus(parsedHigh.packetsSent, parsedHigh.packetsReceived, parsedHigh.averageLatencyMs)
        )

        val partialLossSample = """
            64 bytes from 10.0.0.5: icmp_seq=1 ttl=64 time=14.2 ms
            64 bytes from 10.0.0.5: icmp_seq=3 ttl=64 time=18.6 ms
            3 packets transmitted, 2 received, 33% packet loss, time 2045ms
            round-trip min/avg/max = 14.2/16.4/18.6 ms
        """.trimIndent()
        val parsedPartial = PingOutputParser.parse(partialLossSample, expectedCount = 3)
        assertEquals(3, parsedPartial.packetsSent)
        assertEquals(2, parsedPartial.packetsReceived)
        assertEquals(33, parsedPartial.packetLossPercent)
        assertEquals(16, parsedPartial.averageLatencyMs)
        assertEquals(
            DeviceConnectionStatus.SLOW,
            NetworkDevicePingEngine.classifyStatus(parsedPartial.packetsSent, parsedPartial.packetsReceived, parsedPartial.averageLatencyMs)
        )
    }

    @Test
    fun pingOutputParser_marks100PercentLossAsOffline() {
        val offlineSample = """
            PING 192.168.88.250 (192.168.88.250) 56(84) bytes of data.

            --- 192.168.88.250 ping statistics ---
            3 packets transmitted, 0 received, 100% packet loss, time 2055ms
        """.trimIndent()

        val parsed = PingOutputParser.parse(offlineSample, expectedCount = 3)
        assertEquals(3, parsed.packetsSent)
        assertEquals(0, parsed.packetsReceived)
        assertEquals(100, parsed.packetLossPercent)
        assertNull(parsed.averageLatencyMs)
        assertEquals(
            DeviceConnectionStatus.OFFLINE,
            NetworkDevicePingEngine.classifyStatus(parsed.packetsSent, parsed.packetsReceived, parsed.averageLatencyMs)
        )
    }

    @Test
    fun pingOutputParser_fallsBackToPerPacketSamplesWhenSummaryMissing() {
        val minimalOutput = """
            64 bytes from 192.168.1.1: icmp_seq=1 ttl=64 time=10.0 ms
            64 bytes from 192.168.1.1: icmp_seq=2 ttl=64 time=20.0 ms
            64 bytes from 192.168.1.1: icmp_seq=3 ttl=64 time=30.0 ms
        """.trimIndent()

        val parsed = PingOutputParser.parse(minimalOutput, expectedCount = 3)
        assertEquals(3, parsed.packetsSent)
        assertEquals(3, parsed.packetsReceived)
        assertEquals(0, parsed.packetLossPercent)
        assertEquals(20, parsed.averageLatencyMs)
    }

    @Test
    fun credentialCipher_encryptsAndDecryptsRoundTripWithUniqueIvs() {
        val key = MessageDigest.getInstance("SHA-256")
            .digest("alkamel-test-device-key".toByteArray(Charsets.UTF_8))

        val secret = "MikroTik@2026#مرور!"
        val cipher1 = NetworkDeviceCredentialCipher.encryptWithKey(secret, key)
        val cipher2 = NetworkDeviceCredentialCipher.encryptWithKey(secret, key)

        assertTrue(cipher1.startsWith("DV1:"))
        assertNotEquals(cipher1, cipher2)
        assertEquals(secret, NetworkDeviceCredentialCipher.decryptWithKey(cipher1, key))
        assertEquals(secret, NetworkDeviceCredentialCipher.decryptWithKey(cipher2, key))
        assertEquals("", NetworkDeviceCredentialCipher.encryptWithKey("", key))
        assertEquals("", NetworkDeviceCredentialCipher.decryptWithKey("invalid", key))
    }

    @Test
    fun typeConverters_andDefaultCatalog_coverAllRequiredNetworkHardware() {
        val converters = AlkamelTypeConverters()
        NetworkDeviceType.entries.forEach { type ->
            assertEquals(type, converters.toNetworkDeviceType(converters.fromNetworkDeviceType(type)))
        }
        DeviceCheckMethod.entries.forEach { method ->
            assertEquals(method, converters.toDeviceCheckMethod(converters.fromDeviceCheckMethod(method)))
        }
        DeviceConnectionStatus.entries.forEach { status ->
            assertEquals(status, converters.toDeviceConnectionStatus(converters.fromDeviceConnectionStatus(status)))
        }

        assertEquals(NetworkDeviceType.OTHER, converters.toNetworkDeviceType("UNKNOWN_VALUE"))
        assertEquals(DeviceCheckMethod.AUTO, converters.toDeviceCheckMethod("UNKNOWN_METHOD"))
        assertEquals(DeviceConnectionStatus.UNCHECKED, converters.toDeviceConnectionStatus("UNKNOWN_STATUS"))

        assertTrue(DefaultDeviceLocationGroups.ALL.contains(DefaultDeviceLocationGroups.MAIN_SITE))
        assertTrue(DefaultDeviceLocationGroups.ALL.contains(DefaultDeviceLocationGroups.DISTRIBUTION_POINTS))
        assertTrue(DefaultDeviceLocationGroups.ALL.contains(DefaultDeviceLocationGroups.MAIN_SERVER))
    }

    @Test
    fun ipRangeParser_parsesFullAndShorthandRanges_andRejectsInvalidOrOversized() {
        assertTrue(NetworkDevicePingEngine.isIpRangeInput("10.0.0.4-10.0.0.9"))
        assertTrue(NetworkDevicePingEngine.isIpRangeInput("10.0.0.4 - 10.0.0.9"))
        assertTrue(NetworkDevicePingEngine.isIpRangeInput("10.0.0.4-9"))
        assertFalse(NetworkDevicePingEngine.isIpRangeInput("10.0.0.4"))
        assertFalse(NetworkDevicePingEngine.isIpRangeInput("mikrotik-core.local"))

        val fullRange = NetworkDevicePingEngine.parseIpRange("10.0.0.4-10.0.0.9")
        assertTrue(fullRange is IpRangeParseResult.Valid)
        fullRange as IpRangeParseResult.Valid
        assertEquals(6, fullRange.ips.size)
        assertEquals("10.0.0.4", fullRange.ips.first())
        assertEquals("10.0.0.9", fullRange.ips.last())

        val shorthandRange = NetworkDevicePingEngine.parseIpRange("10.0.0.4-9")
        assertTrue(shorthandRange is IpRangeParseResult.Valid)
        assertEquals(fullRange.ips, (shorthandRange as IpRangeParseResult.Valid).ips)

        val reversedRange = NetworkDevicePingEngine.parseIpRange("10.0.0.9-10.0.0.4")
        assertTrue(reversedRange is IpRangeParseResult.Invalid)

        val tooLargeRange = NetworkDevicePingEngine.parseIpRange("10.0.0.1-10.0.2.10")
        assertTrue(tooLargeRange is IpRangeParseResult.Invalid)

        val injectionRange = NetworkDevicePingEngine.parseIpRange("10.0.0.1-10.0.0.5; rm -rf /")
        assertTrue(injectionRange is IpRangeParseResult.Invalid)
    }

    @Test
    fun autoDeviceName_andManagementUrlBuilder_workForAllDeviceTypes() {
        assertEquals(
            "AP-10.0.0.4",
            NetworkDevicePingEngine.buildAutoDeviceName("", NetworkDeviceType.ACCESS_POINT, "10.0.0.4")
        )
        assertEquals(
            "MT-10.0.0.1",
            NetworkDevicePingEngine.buildAutoDeviceName("  ", NetworkDeviceType.MIKROTIK, "10.0.0.1")
        )
        assertEquals(
            "Sector1-10.0.0.8",
            NetworkDevicePingEngine.buildAutoDeviceName("Sector1", NetworkDeviceType.NANOSTATION, "10.0.0.8")
        )

        assertEquals(
            "http://10.0.0.4",
            NetworkDevicePingEngine.buildDeviceManagementUrl("10.0.0.4", 80, NetworkDeviceType.ACCESS_POINT)
        )
        assertEquals(
            "http://10.0.0.1",
            NetworkDevicePingEngine.buildDeviceManagementUrl("10.0.0.1", 8291, NetworkDeviceType.MIKROTIK)
        )
        assertEquals(
            "https://10.0.0.5",
            NetworkDevicePingEngine.buildDeviceManagementUrl("10.0.0.5", 443, NetworkDeviceType.UBIQUITI)
        )
        assertEquals(
            "http://10.0.0.6:8080",
            NetworkDevicePingEngine.buildDeviceManagementUrl("10.0.0.6", 8080, NetworkDeviceType.ROUTER)
        )
        assertEquals(
            "https://10.0.0.7:8443",
            NetworkDevicePingEngine.buildDeviceManagementUrl("10.0.0.7", 8443, NetworkDeviceType.SERVER)
        )
        assertNull(
            NetworkDevicePingEngine.buildDeviceManagementUrl("bad;ip", 80, NetworkDeviceType.OTHER)
        )
    }

    @Test
    fun gpsHelper_parsesValidAndArabicDigits_rejectsInvalid_andBuildsMapsUris() {
        assertTrue(DeviceGpsHelper.parseCoordinatePair("", "") is CoordinateParseResult.Empty)
        assertTrue(DeviceGpsHelper.parseCoordinatePair("   ", "  ") is CoordinateParseResult.Empty)

        val valid = DeviceGpsHelper.parseCoordinatePair("15.369445", "44.191006")
        assertTrue(valid is CoordinateParseResult.Valid)
        valid as CoordinateParseResult.Valid
        assertEquals(15.369445, valid.latitude, 0.000001)
        assertEquals(44.191006, valid.longitude, 0.000001)

        // Arabic-Indic digits + decimal comma normalization
        val arabicValid = DeviceGpsHelper.parseCoordinatePair("١٥٫٣٦٩٤٤٥", "٤٤,١٩١٠٠٦")
        assertTrue(arabicValid is CoordinateParseResult.Valid)
        arabicValid as CoordinateParseResult.Valid
        assertEquals(15.369445, arabicValid.latitude, 0.000001)
        assertEquals(44.191006, arabicValid.longitude, 0.000001)

        // Single coordinate without its pair must be rejected
        assertTrue(DeviceGpsHelper.parseCoordinatePair("15.369445", "") is CoordinateParseResult.Invalid)
        assertTrue(DeviceGpsHelper.parseCoordinatePair("", "44.191006") is CoordinateParseResult.Invalid)

        // Out-of-bounds and non-numeric must be rejected
        assertTrue(DeviceGpsHelper.parseCoordinatePair("95.0", "44.1") is CoordinateParseResult.Invalid)
        assertTrue(DeviceGpsHelper.parseCoordinatePair("15.0", "181.5") is CoordinateParseResult.Invalid)
        assertTrue(DeviceGpsHelper.parseCoordinatePair("abc", "44.1") is CoordinateParseResult.Invalid)

        assertEquals(
            "15.369445, 44.191006",
            DeviceGpsHelper.formatCoordinateSummary(15.369445, 44.191006)
        )
        assertEquals(
            "https://maps.google.com/?q=15.369445,44.191006",
            DeviceGpsHelper.buildWebMapUrl(15.369445, 44.191006)
        )
        val geoUri = DeviceGpsHelper.buildGeoMapUriString(15.369445, 44.191006, "Tower AP")
        assertTrue(geoUri.startsWith("geo:15.369445,44.191006?q=15.369445,44.191006("))
    }

    @Test
    fun backupCodec_exportsAndRestoresDevicesWithAndWithoutGpsCoordinates() {
        val deviceWithGps = NetworkDeviceEntity(
            id = 1L,
            name = "نانو قطاع \"أ\"",
            ipAddress = "10.0.0.4",
            macAddress = "AA:BB:CC:DD:EE:01",
            deviceType = NetworkDeviceType.NANOSTATION,
            manufacturer = "Ubiquiti",
            locationGroup = DefaultDeviceLocationGroups.DISTRIBUTION_POINTS,
            deviceNumber = "NS-04",
            checkMethod = DeviceCheckMethod.AUTO,
            port = 80,
            username = "ubnt",
            encryptedPassword = "should-not-be-exported",
            notes = "برج الشمال\nارتفاع 25 متر",
            latitude = 15.369445,
            longitude = 44.191006
        )
        val deviceWithoutGps = NetworkDeviceEntity(
            id = 2L,
            name = "مايكروتك رئيسي",
            ipAddress = "192.168.88.1",
            deviceType = NetworkDeviceType.MIKROTIK,
            manufacturer = "MikroTik",
            locationGroup = DefaultDeviceLocationGroups.MAIN_SERVER,
            checkMethod = DeviceCheckMethod.TCP_PORT,
            port = 8291,
            latitude = null,
            longitude = null
        )

        val json = NetworkDeviceBackupCodec.exportToJson(
            devices = listOf(deviceWithGps, deviceWithoutGps),
            exportedAtMillis = 1770000000000L
        )

        // Encrypted password must never be exported in plaintext backup JSON
        assertFalse(json.contains("should-not-be-exported"))
        assertTrue(json.contains("15.369445"))
        assertTrue(json.contains("44.191006"))

        val parsedResult = NetworkDeviceBackupCodec.parseFromJson(json)
        assertTrue(parsedResult.isSuccess)
        val records = parsedResult.getOrThrow()
        assertEquals(2, records.size)

        val first = records[0]
        assertEquals("نانو قطاع \"أ\"", first.name)
        assertEquals("10.0.0.4", first.ipAddress)
        assertEquals("AA:BB:CC:DD:EE:01", first.macAddress)
        assertEquals(NetworkDeviceType.NANOSTATION, first.deviceType)
        assertEquals("برج الشمال\nارتفاع 25 متر", first.notes)
        assertEquals(15.369445, first.latitude!!, 0.000001)
        assertEquals(44.191006, first.longitude!!, 0.000001)

        val second = records[1]
        assertEquals("مايكروتك رئيسي", second.name)
        assertEquals("192.168.88.1", second.ipAddress)
        assertEquals(DeviceCheckMethod.TCP_PORT, second.checkMethod)
        assertEquals(8291, second.port)
        assertNull(second.latitude)
        assertNull(second.longitude)
    }

    @Test
    fun mapPickerHtmlBuilder_centersOnExistingCoordinates_sanitizesBounds_andUsesHttpsOsmAndSatelliteTiles() {
        // 1. Existing saved coordinates -> centers directly on them with high zoom
        val presetViewport = DeviceMapPickerHtmlBuilder.resolveInitialViewport(15.3547894, 44.2066128)
        assertTrue(presetViewport.hasPresetLocation)
        assertEquals(15.354789, presetViewport.latitude, 0.000001)
        assertEquals(44.206613, presetViewport.longitude, 0.000001)
        assertEquals(DeviceMapPickerHtmlBuilder.DEFAULT_ZOOM_PRESET, presetViewport.zoom)

        // 2. Empty or invalid coordinates -> falls back cleanly to default viewport
        val defaultViewport = DeviceMapPickerHtmlBuilder.resolveInitialViewport(null, null)
        assertFalse(defaultViewport.hasPresetLocation)
        assertEquals(DeviceMapPickerHtmlBuilder.DEFAULT_LATITUDE, defaultViewport.latitude, 0.000001)
        assertEquals(DeviceMapPickerHtmlBuilder.DEFAULT_LONGITUDE, defaultViewport.longitude, 0.000001)
        assertEquals(DeviceMapPickerHtmlBuilder.DEFAULT_ZOOM_UNSET, defaultViewport.zoom)

        val invalidViewport = DeviceMapPickerHtmlBuilder.resolveInitialViewport(120.0, Double.NaN)
        assertFalse(invalidViewport.hasPresetLocation)

        // 3. Coordinate sanitization rejects invalid values and rounds valid ones to 6 decimals
        assertNull(DeviceMapPickerHtmlBuilder.sanitizePickedCoordinates(91.0, 44.0))
        assertNull(DeviceMapPickerHtmlBuilder.sanitizePickedCoordinates(15.0, -181.0))
        assertNull(DeviceMapPickerHtmlBuilder.sanitizePickedCoordinates(Double.NaN, 44.0))
        val sanitized = DeviceMapPickerHtmlBuilder.sanitizePickedCoordinates(15.3694456, 44.1910064)
        assertEquals(15.369446, sanitized!!.first, 0.000001)
        assertEquals(44.191006, sanitized.second, 0.000001)

        // 4. Generated Leaflet HTML uses strictly HTTPS URLs (OSM + Carto/Esri fallback + Esri Satellite + multi-CDN Leaflet + built-in fallback)
        val html = DeviceMapPickerHtmlBuilder.buildLeafletMapHtml(
            initialLatitude = presetViewport.latitude,
            initialLongitude = presetViewport.longitude,
            initialZoom = presetViewport.zoom,
            initialLayer = MapLayerStyle.SATELLITE
        )
        assertFalse("Map HTML must not contain cleartext http:// URLs", html.contains("http://"))
        assertFalse("Map tile layers must not set crossOrigin: true (prevents CORS blank tiles in WebView)", html.contains("crossOrigin: true"))
        assertTrue(html.contains("https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.js"))
        assertTrue(html.contains("https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.js"))
        assertTrue(html.contains("https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"))
        assertTrue(html.contains("https://tile.openstreetmap.org/{z}/{x}/{y}.png"))
        assertTrue(html.contains("https://basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}.png"))
        assertTrue(html.contains("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"))
        assertTrue(html.contains("draggable: true"))
        assertTrue(html.contains("initFallbackTileEngine"))
        assertTrue(html.contains("AndroidMapBridge"))
        assertTrue(html.contains("onMapCenterChanged"))
        assertTrue(html.contains("window.moveToLocation"))
        assertTrue(html.contains("window.setMapLayer"))
        assertTrue(html.contains("var INITIAL_LAT = 15.354789;"))
        assertTrue(html.contains("var INITIAL_LNG = 44.206613;"))
        assertTrue(html.contains("var INITIAL_ZOOM = 17;"))
    }

    @Test
    fun tcpProbeAttempts_areCappedForRouterManagementPortsAndRangeScansToAvoidFirewallBlacklisting() {
        // Management ports guarded by MikroTik anti-brute-force / PSD Address List rules must use 1 single probe
        for (mgmtPort in listOf(22, 23, 8291, 8728, 8729)) {
            assertEquals(1, NetworkDevicePingEngine.resolveSafeTcpProbeAttempts(mgmtPort, isRangeScan = false))
            assertEquals(1, NetworkDevicePingEngine.resolveSafeTcpProbeAttempts(mgmtPort, isRangeScan = true))
        }
        // Any IP range scan uses 1 single TCP probe per host regardless of port
        assertEquals(1, NetworkDevicePingEngine.resolveSafeTcpProbeAttempts(80, isRangeScan = true))
        assertEquals(1, NetworkDevicePingEngine.resolveSafeTcpProbeAttempts(443, isRangeScan = true))
        // Non-management single-device TCP check uses at most 2 paced probes
        assertEquals(2, NetworkDevicePingEngine.resolveSafeTcpProbeAttempts(80, isRangeScan = false))
    }

    @Test
    fun fullIpRangeImport_addsAll148AddressesOnlineOfflineAndUncheckedWithoutDuplicates() {
        val parsed = NetworkDevicePingEngine.parseIpRange("200.0.0.3-200.0.0.150")
        assertTrue(parsed is IpRangeParseResult.Valid)
        parsed as IpRangeParseResult.Valid
        assertEquals(148, parsed.ips.size)
        assertEquals("200.0.0.3", parsed.ips.first())
        assertEquals("200.0.0.150", parsed.ips.last())

        // 1. Fresh import with default behavior (onlyResponsive = false) adds ALL 148 addresses
        val fullPlan = NetworkDevicePingEngine.buildRangeImportPlan(
            parsedIps = parsed.ips,
            existingIps = emptySet(),
            namePrefix = "Sector",
            deviceType = NetworkDeviceType.ACCESS_POINT,
            manufacturer = "Ubiquiti",
            locationGroup = DefaultDeviceLocationGroups.MAIN_SITE,
            deviceNumber = "",
            checkMethod = DeviceCheckMethod.AUTO,
            port = 80,
            username = "",
            encryptedPassword = "",
            notes = ""
        )
        assertEquals(148, fullPlan.totalInRange)
        assertEquals(148, fullPlan.entitiesToInsert.size)
        assertEquals(0, fullPlan.skippedExistingCount)
        assertEquals("200.0.0.3", fullPlan.entitiesToInsert.first().ipAddress)
        assertEquals("200.0.0.150", fullPlan.entitiesToInsert.last().ipAddress)
        assertTrue(fullPlan.entitiesToInsert.all { it.lastStatus == DeviceConnectionStatus.UNCHECKED })

        // 2. Mixed online/offline/slow/unchecked scan results + 2 existing IPs:
        //    keeps ALL offline & unchecked hosts, skips ONLY the 2 already-existing IPs
        val scannedMap = mapOf(
            "200.0.0.3" to NetworkDeviceCheckResult(
                deviceId = 0L,
                status = DeviceConnectionStatus.ONLINE,
                latencyMs = 4,
                packetLossPercent = 0,
                packetsSent = 2,
                packetsReceived = 2,
                effectiveMethod = DeviceCheckMethod.ICMP_PING
            ),
            "200.0.0.4" to NetworkDeviceCheckResult(
                deviceId = 0L,
                status = DeviceConnectionStatus.OFFLINE,
                latencyMs = null,
                packetLossPercent = 100,
                packetsSent = 2,
                packetsReceived = 0,
                effectiveMethod = DeviceCheckMethod.ICMP_PING,
                errorMessage = "لا توجد استجابة"
            ),
            "200.0.0.20" to NetworkDeviceCheckResult(
                deviceId = 0L,
                status = DeviceConnectionStatus.SLOW,
                latencyMs = 155,
                packetLossPercent = 0,
                packetsSent = 2,
                packetsReceived = 2,
                effectiveMethod = DeviceCheckMethod.ICMP_PING
            ),
            "200.0.0.102" to NetworkDeviceCheckResult(
                deviceId = 0L,
                status = DeviceConnectionStatus.OFFLINE,
                latencyMs = null,
                packetLossPercent = 100,
                packetsSent = 2,
                packetsReceived = 0,
                effectiveMethod = DeviceCheckMethod.ICMP_PING
            )
        )

        val dedupPlan = NetworkDevicePingEngine.buildRangeImportPlan(
            parsedIps = parsed.ips,
            existingIps = setOf("200.0.0.10", "200.0.0.100"),
            namePrefix = "",
            deviceType = NetworkDeviceType.NANOSTATION,
            manufacturer = "",
            locationGroup = DefaultDeviceLocationGroups.DISTRIBUTION_POINTS,
            deviceNumber = "",
            checkMethod = DeviceCheckMethod.ICMP_PING,
            port = 80,
            username = "",
            encryptedPassword = "",
            notes = "",
            scannedResultsByIp = scannedMap
        )
        assertEquals(146, dedupPlan.entitiesToInsert.size)
        assertEquals(2, dedupPlan.skippedExistingCount)
        assertFalse(dedupPlan.entitiesToInsert.any { it.ipAddress == "200.0.0.10" || it.ipAddress == "200.0.0.100" })
        assertEquals(DeviceConnectionStatus.ONLINE, dedupPlan.entitiesToInsert.first { it.ipAddress == "200.0.0.3" }.lastStatus)
        assertEquals(DeviceConnectionStatus.OFFLINE, dedupPlan.entitiesToInsert.first { it.ipAddress == "200.0.0.4" }.lastStatus)
        assertEquals(DeviceConnectionStatus.SLOW, dedupPlan.entitiesToInsert.first { it.ipAddress == "200.0.0.20" }.lastStatus)
        assertEquals(DeviceConnectionStatus.OFFLINE, dedupPlan.entitiesToInsert.first { it.ipAddress == "200.0.0.102" }.lastStatus)
        assertEquals(DeviceConnectionStatus.UNCHECKED, dedupPlan.entitiesToInsert.first { it.ipAddress == "200.0.0.150" }.lastStatus)
    }

    @Test
    fun ipv4NumericConversionAndDisplaySort_ordersStrictlyByLongValueFromLowestToHighest() {
        // Unsigned 32-bit Long conversion for first octet >= 128 (200.0.0.x must stay positive and ascending)
        val ip3 = NetworkDevicePingEngine.ipv4ToLongOrNull("200.0.0.3")
        val ip20 = NetworkDevicePingEngine.ipv4ToLongOrNull("200.0.0.20")
        val ip102 = NetworkDevicePingEngine.ipv4ToLongOrNull("200.0.0.102")
        val ip150 = NetworkDevicePingEngine.ipv4ToLongOrNull("200.0.0.150")
        assertEquals(3355443203L, ip3)
        assertEquals(3355443220L, ip20)
        assertEquals(3355443302L, ip102)
        assertEquals(3355443350L, ip150)
        assertNull(NetworkDevicePingEngine.ipv4ToLongOrNull("mikrotik-core.local"))

        val scrambledDevices = listOf(
            NetworkDeviceEntity(id = 1L, name = "AP-200.0.0.103", ipAddress = "200.0.0.103", lastStatus = DeviceConnectionStatus.OFFLINE),
            NetworkDeviceEntity(id = 2L, name = "AP-200.0.0.102", ipAddress = "200.0.0.102", lastStatus = DeviceConnectionStatus.ONLINE),
            NetworkDeviceEntity(id = 3L, name = "Core", ipAddress = "mikrotik-core.local", lastStatus = DeviceConnectionStatus.ONLINE),
            NetworkDeviceEntity(id = 4L, name = "AP-200.0.0.20", ipAddress = "200.0.0.20", lastStatus = DeviceConnectionStatus.SLOW),
            NetworkDeviceEntity(id = 5L, name = "AP-200.0.0.150", ipAddress = "200.0.0.150", lastStatus = DeviceConnectionStatus.UNCHECKED),
            NetworkDeviceEntity(id = 6L, name = "AP-200.0.0.4", ipAddress = "200.0.0.4", lastStatus = DeviceConnectionStatus.ONLINE),
            NetworkDeviceEntity(id = 7L, name = "AP-200.0.0.3", ipAddress = "200.0.0.3", lastStatus = DeviceConnectionStatus.ONLINE),
            NetworkDeviceEntity(id = 8L, name = "AP-200.0.0.10", ipAddress = "200.0.0.10", lastStatus = DeviceConnectionStatus.OFFLINE),
            NetworkDeviceEntity(id = 9L, name = "AP-200.0.0.9", ipAddress = "200.0.0.9", lastStatus = DeviceConnectionStatus.ONLINE)
        )

        val sortedIps = NetworkDevicePingEngine.sortDevicesByNumericIp(scrambledDevices).map { it.ipAddress }
        assertEquals(
            listOf(
                "200.0.0.3",
                "200.0.0.4",
                "200.0.0.9",
                "200.0.0.10",
                "200.0.0.20",
                "200.0.0.102",
                "200.0.0.103",
                "200.0.0.150",
                "mikrotik-core.local"
            ),
            sortedIps
        )
    }

    @Test
    fun sequentialDeviceScan_executesStrictlyOneByOneFromLowestToHighestIpv4() = runBlocking {
        val scrambledDevices = listOf(
            NetworkDeviceEntity(id = 6L, name = "AP-150", ipAddress = "200.0.0.150"),
            NetworkDeviceEntity(id = 4L, name = "AP-102", ipAddress = "200.0.0.102"),
            NetworkDeviceEntity(id = 2L, name = "AP-4", ipAddress = "200.0.0.4"),
            NetworkDeviceEntity(id = 3L, name = "AP-20", ipAddress = "200.0.0.20"),
            NetworkDeviceEntity(id = 1L, name = "AP-3", ipAddress = "200.0.0.3"),
            NetworkDeviceEntity(id = 5L, name = "AP-103", ipAddress = "200.0.0.103")
        )

        val startedOrder = mutableListOf<String>()
        val completedOrder = mutableListOf<String>()

        NetworkDevicePingEngine.runDevicesInNumericOrder(
            devices = scrambledDevices,
            onDeviceStart = { device -> startedOrder.add(device.ipAddress) },
            checker = { device -> device.ipAddress },
            onDeviceChecked = { ip -> completedOrder.add(ip) }
        )

        val expectedOrder = listOf(
            "200.0.0.3",
            "200.0.0.4",
            "200.0.0.20",
            "200.0.0.102",
            "200.0.0.103",
            "200.0.0.150"
        )
        assertEquals(expectedOrder, startedOrder)
        assertEquals(expectedOrder, completedOrder)
    }

    @Test
    fun ipRangeParser_supportsArabicDigitsAndUnicodeDashes_andGeneratesExact148Addresses() {
        val arabicRangeInput = "٢٠٠.٠.٠.٣ – ٢٠٠.٠.٠.١٥٠"
        assertTrue(NetworkDevicePingEngine.isIpRangeInput(arabicRangeInput))
        val parsed = NetworkDevicePingEngine.parseIpRange(arabicRangeInput)
        assertTrue(parsed is IpRangeParseResult.Valid)
        parsed as IpRangeParseResult.Valid
        assertEquals(148, parsed.ips.size)
        assertEquals("200.0.0.3", parsed.ips.first())
        assertEquals("200.0.0.20", parsed.ips[17])
        assertEquals("200.0.0.102", parsed.ips[99])
        assertEquals("200.0.0.150", parsed.ips.last())
    }

    @Test
    fun countsSummary_matchesExactStoredDevicesIncludingOfflineAndUncheckedForActiveFilters() {
        val parsed = NetworkDevicePingEngine.parseIpRange("200.0.0.3-200.0.0.150") as IpRangeParseResult.Valid
        val entities = parsed.ips.mapIndexed { idx, ip ->
            val status = when {
                idx < 40 -> DeviceConnectionStatus.ONLINE
                idx < 50 -> DeviceConnectionStatus.SLOW
                idx < 110 -> DeviceConnectionStatus.OFFLINE
                else -> DeviceConnectionStatus.UNCHECKED
            }
            NetworkDeviceEntity(
                id = (idx + 1).toLong(),
                name = "AP-$ip",
                ipAddress = ip,
                locationGroup = DefaultDeviceLocationGroups.MAIN_SITE,
                lastStatus = status
            )
        }

        // Total must equal all 148 stored devices (including 60 offline + 38 unchecked)
        val summary = NetworkDevicePingEngine.computeCountsSummary(entities)
        assertEquals(148, summary.totalCount)
        assertEquals(40, summary.onlineCount)
        assertEquals(10, summary.slowCount)
        assertEquals(60, summary.offlineCount)
        assertEquals(38, summary.uncheckedCount)

        // Even when shuffled (e.g., lexicographic DB order starting with 200.0.0.102, 200.0.0.103),
        // numeric sort restores strict 200.0.0.3 .. 200.0.0.150 order
        val lexicographicallySorted = entities.sortedBy { it.ipAddress }
        assertEquals("200.0.0.10", lexicographicallySorted.first().ipAddress)
        val numericallySorted = NetworkDevicePingEngine.sortDevicesByNumericIp(lexicographicallySorted)
        assertEquals(148, numericallySorted.size)
        assertEquals("200.0.0.3", numericallySorted[0].ipAddress)
        assertEquals("200.0.0.4", numericallySorted[1].ipAddress)
        assertEquals("200.0.0.20", numericallySorted[17].ipAddress)
        assertEquals("200.0.0.102", numericallySorted[99].ipAddress)
        assertEquals("200.0.0.103", numericallySorted[100].ipAddress)
        assertEquals("200.0.0.150", numericallySorted[147].ipAddress)

        // Same IP in a different locationGroup must NOT be treated as a duplicate
        val existingInOtherGroup = entities.filter {
            it.locationGroup.equals(DefaultDeviceLocationGroups.DISTRIBUTION_POINTS, ignoreCase = true)
        }.map { it.ipAddress.lowercase() }.toSet()
        val otherGroupPlan = NetworkDevicePingEngine.buildRangeImportPlan(
            parsedIps = parsed.ips,
            existingIps = existingInOtherGroup,
            namePrefix = "Branch",
            deviceType = NetworkDeviceType.ACCESS_POINT,
            manufacturer = "Ubiquiti",
            locationGroup = DefaultDeviceLocationGroups.DISTRIBUTION_POINTS,
            deviceNumber = "",
            checkMethod = DeviceCheckMethod.AUTO,
            port = 80,
            username = "",
            encryptedPassword = "",
            notes = ""
        )
        assertEquals(148, otherGroupPlan.entitiesToInsert.size)
        assertEquals(0, otherGroupPlan.skippedExistingCount)
    }
}
