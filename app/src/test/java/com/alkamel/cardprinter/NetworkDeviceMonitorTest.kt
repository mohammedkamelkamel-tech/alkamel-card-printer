package com.alkamel.cardprinter

import com.alkamel.cardprinter.data.local.converter.AlkamelTypeConverters
import com.alkamel.cardprinter.data.local.model.DefaultDeviceLocationGroups
import com.alkamel.cardprinter.data.local.model.DeviceCheckMethod
import com.alkamel.cardprinter.data.local.model.DeviceConnectionStatus
import com.alkamel.cardprinter.data.local.model.NetworkDeviceType
import com.alkamel.cardprinter.data.network.NetworkDeviceCredentialCipher
import com.alkamel.cardprinter.data.network.NetworkDevicePingEngine
import com.alkamel.cardprinter.data.network.PingOutputParser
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
}
