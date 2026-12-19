package com.alkamel.cardprinter.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.alkamel.cardprinter.data.local.entity.NetworkDeviceEntity
import com.alkamel.cardprinter.data.local.model.DeviceCheckMethod
import com.alkamel.cardprinter.data.local.model.DeviceConnectionStatus
import com.alkamel.cardprinter.data.local.model.NetworkDeviceCountsSummary
import com.alkamel.cardprinter.data.local.model.NetworkDeviceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import kotlin.math.roundToInt

data class NetworkDeviceCheckResult(
    val deviceId: Long,
    val status: DeviceConnectionStatus,
    val latencyMs: Int?,
    val packetLossPercent: Int,
    val packetsSent: Int,
    val packetsReceived: Int,
    val effectiveMethod: DeviceCheckMethod,
    val errorMessage: String = "",
    val checkedAtMillis: Long = System.currentTimeMillis()
)

data class ParsedPingSummary(
    val packetsSent: Int,
    val packetsReceived: Int,
    val packetLossPercent: Int,
    val averageLatencyMs: Int?
)

sealed class IpRangeParseResult {
    data class Valid(
        val ips: List<String>,
        val startIp: String,
        val endIp: String
    ) : IpRangeParseResult()

    data class Invalid(val errorMessage: String) : IpRangeParseResult()
}

data class IpRangeProbeResult(
    val ipAddress: String,
    val checkResult: NetworkDeviceCheckResult
)

data class RangeImportPlan(
    val entitiesToInsert: List<NetworkDeviceEntity>,
    val skippedExistingCount: Int,
    val totalInRange: Int
)

/**
 * Pure-Kotlin parser for real Android/Linux `ping` command output (iputils & BusyBox formats).
 */
object PingOutputParser {

    private val packetsRegex = Regex(
        pattern = """(\d+)\s+packets?\s+transmitted,\s+(\d+)\s+(?:packets?\s+)?received(?:,.*?(\d+(?:\.\d+)?)%\s+packet\s+loss)?""",
        option = RegexOption.IGNORE_CASE
    )
    private val rttRegex = Regex(
        pattern = """(?:rtt|round-trip)\s+min/avg/max(?:/(?:mdev|stddev))?\s*=\s*[\d.]+/([\d.]+)/[\d.]+""",
        option = RegexOption.IGNORE_CASE
    )
    private val singleTimeRegex = Regex(
        pattern = """time[=<]\s*([\d.]+)\s*ms""",
        option = RegexOption.IGNORE_CASE
    )

    fun parse(output: String, expectedCount: Int): ParsedPingSummary {
        val sampleTimes = singleTimeRegex.findAll(output)
            .mapNotNull { it.groupValues[1].toDoubleOrNull() }
            .toList()

        val packetMatch = packetsRegex.find(output)
        val sent = packetMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: expectedCount.coerceAtLeast(1)
        val received = packetMatch?.groupValues?.getOrNull(2)?.toIntOrNull()
            ?: sampleTimes.size.coerceAtMost(sent)

        val computedLoss = if (sent > 0) {
            (((sent - received).coerceIn(0, sent) * 100.0) / sent.toDouble()).roundToInt()
        } else {
            100
        }
        val loss = packetMatch?.groupValues?.getOrNull(3)?.toDoubleOrNull()?.roundToInt()
            ?.coerceIn(0, 100)
            ?: computedLoss

        val avgFromSummary = rttRegex.find(output)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        val avgLatency = when {
            received <= 0 -> null
            avgFromSummary != null -> avgFromSummary.roundToInt().coerceAtLeast(1)
            sampleTimes.isNotEmpty() -> sampleTimes.average().roundToInt().coerceAtLeast(1)
            else -> null
        }

        return ParsedPingSummary(
            packetsSent = sent,
            packetsReceived = received,
            packetLossPercent = loss,
            averageLatencyMs = avgLatency
        )
    }
}

/**
 * Performs genuine local network connectivity checks (ICMP Ping + TCP Port probing) on Dispatchers.IO.
 * Zero simulated or fake responses.
 */
object NetworkDevicePingEngine {

    const val SLOW_LATENCY_THRESHOLD_MS = 120
    private const val DEFAULT_PING_PACKETS = 3
    private const val RANGE_SCAN_PING_PACKETS = 2
    private const val DEFAULT_PING_TIMEOUT_SEC = 2
    private const val DEFAULT_TCP_TIMEOUT_MS = 2500
    private const val ICMP_RETRY_DELAY_MS = 250L
    private const val TCP_INTER_ATTEMPT_DELAY_MS = 250L
    private const val SEQUENTIAL_SCAN_PACING_DELAY_MS = 60L
    private const val RANGE_SCAN_PACING_DELAY_MS = 100L

    /**
     * Router management ports commonly guarded by MikroTik Firewall anti-brute-force / PSD
     * `add-src-to-address-list` rules (SSH, Telnet, WinBox, RouterOS API/API-SSL).
     * Probing these ports uses a single clean TCP connect check (never rapid multi-SYN bursts).
     */
    val PROTECTED_ROUTER_MANAGEMENT_PORTS: Set<Int> = setOf(22, 23, 8291, 8728, 8729)

    internal fun resolveSafeTcpProbeAttempts(port: Int, isRangeScan: Boolean): Int {
        return when {
            isRangeScan -> 1
            port in PROTECTED_ROUTER_MANAGEMENT_PORTS -> 1
            else -> 2
        }
    }

    private val safeHostCharsRegex = Regex("""^[A-Za-z0-9.-]+$""")
    private val ipv4NumericLookalikeRegex = Regex("""^[0-9.]+$""")
    private val macAddressRegex = Regex("""^([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}$""")

    /**
     * Strictly validates an IPv4 address or RFC-1123 local hostname to prevent command injection
     * and catch malformed addresses before invoking OS tools or sockets.
     */
    fun isValidHostOrIp(rawHost: String): Boolean {
        val host = rawHost.trim()
        if (host.isEmpty() || host.length > 253) return false
        if (host.startsWith('-') || host.startsWith('.') || host.endsWith('.')) return false
        if (!safeHostCharsRegex.matches(host)) return false

        if (ipv4NumericLookalikeRegex.matches(host)) {
            val parts = host.split('.')
            if (parts.size != 4) return false
            return parts.all { part ->
                part.isNotEmpty() && part.length <= 3 &&
                    part.toIntOrNull()?.let { it in 0..255 } == true
            }
        }

        val labels = host.split('.')
        if (labels.any { it.isEmpty() || it.length > 63 || it.startsWith('-') || it.endsWith('-') }) {
            return false
        }
        return host.any { it.isLetter() }
    }

    fun isValidMacAddress(rawMac: String): Boolean {
        val mac = rawMac.trim()
        if (mac.isEmpty()) return true
        return macAddressRegex.matches(mac)
    }

    private fun normalizeDigitsAndDashes(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when (ch) {
                in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - '\u0660'.code)).toChar())
                in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
                '\u2013', '\u2014', '\u2212' -> sb.append('-')
                else -> sb.append(ch)
            }
        }
        return sb.toString().trim()
    }

    /**
     * Checks whether the user entered an IPv4 range expression such as:
     * - `10.0.0.4-10.0.0.9`
     * - `10.0.0.4 - 10.0.0.9`
     * - `10.0.0.4-9`
     * Does NOT misclassify regular hostnames containing hyphens like `mikrotik-core.local`.
     */
    fun isIpRangeInput(rawInput: String): Boolean {
        val cleaned = normalizeDigitsAndDashes(rawInput)
        val dashIdx = cleaned.indexOf('-')
        if (dashIdx <= 0) return false
        val left = cleaned.substring(0, dashIdx).trim()
        return isStrictIpv4(left)
    }

    fun isStrictIpv4(raw: String): Boolean {
        val host = raw.trim()
        if (!ipv4NumericLookalikeRegex.matches(host)) return false
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length <= 3 &&
                part.toIntOrNull()?.let { it in 0..255 } == true
        }
    }

    /**
     * Parses an IPv4 start-end range (`10.0.0.4-10.0.0.9` or shorthand `10.0.0.4-9`)
     * into an ordered list of validated IPv4 addresses capped at [maxHosts].
     */
    fun parseIpRange(rawInput: String, maxHosts: Int = 254): IpRangeParseResult {
        val normalized = normalizeDigitsAndDashes(rawInput)
        val parts = normalized.split('-')
        if (parts.size != 2) {
            return IpRangeParseResult.Invalid("صيغة النطاق غير صالحة (مثال: 10.0.0.4-10.0.0.9)")
        }

        val startStr = parts[0].trim()
        val rawEndStr = parts[1].trim()
        if (!isStrictIpv4(startStr)) {
            return IpRangeParseResult.Invalid("عنوان البداية في النطاق غير صالح ($startStr)")
        }

        val startOctets = startStr.split('.').map { it.toInt() }
        val endStr = if (rawEndStr.all { it.isDigit() } && rawEndStr.isNotEmpty() && rawEndStr.length <= 3) {
            val endLast = rawEndStr.toIntOrNull()
            if (endLast == null || endLast !in 0..255) {
                return IpRangeParseResult.Invalid("نهاية النطاق غير صالحة ($rawEndStr)")
            }
            "${startOctets[0]}.${startOctets[1]}.${startOctets[2]}.$endLast"
        } else {
            rawEndStr
        }

        if (!isStrictIpv4(endStr)) {
            return IpRangeParseResult.Invalid("عنوان النهاية في النطاق غير صالح ($endStr)")
        }

        val startVal = ipv4ToLong(startStr)
        val endVal = ipv4ToLong(endStr)
        if (endVal < startVal) {
            return IpRangeParseResult.Invalid("يجب أن يكون عنوان النهاية أكبر من أو يساوي عنوان البداية")
        }

        val count = (endVal - startVal) + 1L
        if (count > maxHosts.toLong()) {
            return IpRangeParseResult.Invalid("الحد الأقصى للفحص والإضافة دفعة واحدة هو $maxHosts عنوان IP")
        }

        val ips = ArrayList<String>(count.toInt())
        var cur = startVal
        while (cur <= endVal) {
            ips.add(longToIpv4(cur))
            cur++
        }
        return IpRangeParseResult.Valid(ips = ips, startIp = startStr, endIp = endStr)
    }

    /**
     * Generates a clean automatic name for range-added devices when the user leaves
     * the name blank or enters a custom prefix.
     */
    fun buildAutoDeviceName(
        prefix: String,
        deviceType: NetworkDeviceType,
        ipAddress: String
    ): String {
        val cleanIp = ipAddress.trim()
        val cleanPrefix = prefix.trim()
        if (cleanPrefix.isNotEmpty()) {
            return "$cleanPrefix-$cleanIp"
        }
        val typeCode = when (deviceType) {
            NetworkDeviceType.MIKROTIK -> "MT"
            NetworkDeviceType.UBIQUITI -> "UBNT"
            NetworkDeviceType.NANOSTATION -> "Nano"
            NetworkDeviceType.ACCESS_POINT -> "AP"
            NetworkDeviceType.SWITCH -> "SW"
            NetworkDeviceType.ROUTER -> "RT"
            NetworkDeviceType.SERVER -> "SRV"
            NetworkDeviceType.IP_CAMERA -> "CAM"
            NetworkDeviceType.OTHER -> "DEV"
        }
        return "$typeCode-$cleanIp"
    }

    /**
     * Builds the real HTTP/HTTPS web management URL for opening a local network device
     * in the browser (e.g. `http://10.0.0.4` or `https://10.0.0.4:8443`).
     */
    fun buildDeviceManagementUrl(
        ipAddress: String,
        port: Int,
        deviceType: NetworkDeviceType
    ): String? {
        val host = ipAddress.trim()
        if (!isValidHostOrIp(host)) return null

        val isHttpsPort = port == 443 || port == 8443
        val isCustomHttpPort = port in 1..65535 && port !in setOf(80, 443, 8291, 22, 23, 554)

        return when {
            isHttpsPort && port == 443 -> "https://$host"
            isHttpsPort -> "https://$host:$port"
            isCustomHttpPort -> "http://$host:$port"
            deviceType == NetworkDeviceType.UBIQUITI && port == 443 -> "https://$host"
            else -> "http://$host"
        }
    }

    /**
     * Converts a strict IPv4 string (e.g. `200.0.0.3`) into an unsigned 32-bit [Long]
     * (`3355443203L`) so sorting and comparisons are strictly numeric rather than lexicographical.
     * Returns null for non-IPv4 hostnames or malformed strings.
     */
    fun ipv4ToLongOrNull(rawIp: String): Long? {
        val clean = rawIp.trim()
        if (!isStrictIpv4(clean)) return null
        val p = clean.split('.')
        val o0 = p[0].toLongOrNull() ?: return null
        val o1 = p[1].toLongOrNull() ?: return null
        val o2 = p[2].toLongOrNull() ?: return null
        val o3 = p[3].toLongOrNull() ?: return null
        if (o0 !in 0L..255L || o1 !in 0L..255L || o2 !in 0L..255L || o3 !in 0L..255L) return null
        return ((o0 and 0xFFL) shl 24) or
            ((o1 and 0xFFL) shl 16) or
            ((o2 and 0xFFL) shl 8) or
            (o3 and 0xFFL)
    }

    /**
     * Compares two IP/host strings numerically by IPv4 [Long] ascending.
     * Valid IPv4 addresses always sort before non-IPv4 hostnames; hostnames fall back to
     * case-insensitive alphabetical order.
     */
    fun compareIpAddressesNumeric(first: String, second: String): Int {
        val firstNum = ipv4ToLongOrNull(first)
        val secondNum = ipv4ToLongOrNull(second)
        return when {
            firstNum != null && secondNum != null -> firstNum.compareTo(secondNum)
            firstNum != null -> -1
            secondNum != null -> 1
            else -> first.trim().compareTo(second.trim(), ignoreCase = true)
        }
    }

    fun sortIpsNumeric(ips: List<String>): List<String> {
        return ips.sortedWith { a, b -> compareIpAddressesNumeric(a, b) }
    }

    fun sortDevicesByNumericIp(devices: List<NetworkDeviceEntity>): List<NetworkDeviceEntity> {
        return devices.sortedWith(
            Comparator { a, b ->
                val ipCmp = compareIpAddressesNumeric(a.ipAddress, b.ipAddress)
                if (ipCmp != 0) return@Comparator ipCmp
                val nameCmp = a.name.trim().compareTo(b.name.trim(), ignoreCase = true)
                if (nameCmp != 0) return@Comparator nameCmp
                a.id.compareTo(b.id)
            }
        )
    }

    /**
     * Computes live summary counts directly from the active filtered device list so the header
     * «الإجمالي / يعمل / متوقف / بطيء» counters always equal the exact stored devices matching
     * the current group/search filters.
     */
    fun computeCountsSummary(devices: List<NetworkDeviceEntity>): NetworkDeviceCountsSummary {
        var online = 0
        var offline = 0
        var slow = 0
        var unchecked = 0
        for (device in devices) {
            when (device.lastStatus) {
                DeviceConnectionStatus.ONLINE -> online++
                DeviceConnectionStatus.OFFLINE -> offline++
                DeviceConnectionStatus.SLOW -> slow++
                DeviceConnectionStatus.UNCHECKED -> unchecked++
            }
        }
        return NetworkDeviceCountsSummary(
            totalCount = devices.size,
            onlineCount = online,
            offlineCount = offline,
            slowCount = slow,
            uncheckedCount = unchecked
        )
    }

    /**
     * Builds the ordered list of [NetworkDeviceEntity] records to insert for an IP range.
     * - By default ([onlyResponsive] = false), includes ALL addresses in the range (online, slow,
     *   offline, or unchecked) in ascending numeric IPv4 order, skipping ONLY already-saved IPs.
     * - Unscanned addresses are saved as [DeviceConnectionStatus.UNCHECKED]; scanned addresses keep
     *   their actual status (including [DeviceConnectionStatus.OFFLINE]) so totals match the full range.
     */
    fun buildRangeImportPlan(
        parsedIps: List<String>,
        existingIps: Set<String>,
        namePrefix: String,
        deviceType: NetworkDeviceType,
        manufacturer: String,
        locationGroup: String,
        deviceNumber: String,
        checkMethod: DeviceCheckMethod,
        port: Int,
        username: String,
        encryptedPassword: String,
        notes: String,
        scannedResultsByIp: Map<String, NetworkDeviceCheckResult> = emptyMap(),
        onlyResponsive: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): RangeImportPlan {
        val normalizedExisting = existingIps.map { it.trim().lowercase(Locale.US) }.toSet()
        val orderedIps = sortIpsNumeric(parsedIps)
        val candidateIps = if (onlyResponsive) {
            orderedIps.filter { ip ->
                val st = scannedResultsByIp[ip]?.status
                st == DeviceConnectionStatus.ONLINE || st == DeviceConnectionStatus.SLOW
            }
        } else {
            orderedIps
        }

        val toInsert = ArrayList<NetworkDeviceEntity>(candidateIps.size)
        val seenInBatch = HashSet<String>(candidateIps.size)
        var skippedExisting = 0

        for (rawIp in candidateIps) {
            val ip = rawIp.trim()
            val normalizedIp = ip.lowercase(Locale.US)
            if (normalizedIp in normalizedExisting || !seenInBatch.add(normalizedIp)) {
                skippedExisting++
                continue
            }
            val probed = scannedResultsByIp[ip]
            val autoName = buildAutoDeviceName(
                prefix = namePrefix,
                deviceType = deviceType,
                ipAddress = ip
            )
            toInsert.add(
                NetworkDeviceEntity(
                    name = autoName,
                    ipAddress = ip,
                    macAddress = "",
                    deviceType = deviceType,
                    manufacturer = manufacturer.trim(),
                    locationGroup = locationGroup.trim(),
                    deviceNumber = deviceNumber.trim(),
                    checkMethod = checkMethod,
                    port = port,
                    username = username.trim(),
                    encryptedPassword = encryptedPassword,
                    notes = notes.trim(),
                    lastStatus = probed?.status ?: DeviceConnectionStatus.UNCHECKED,
                    lastLatencyMs = probed?.latencyMs,
                    lastPacketLossPercent = probed?.packetLossPercent,
                    lastErrorMessage = probed?.errorMessage.orEmpty(),
                    lastCheckedAtMillis = probed?.checkedAtMillis ?: 0L,
                    latitude = null,
                    longitude = null,
                    createdAtMillis = nowMillis,
                    updatedAtMillis = nowMillis
                )
            )
        }

        return RangeImportPlan(
            entitiesToInsert = toInsert,
            skippedExistingCount = skippedExisting,
            totalInRange = orderedIps.size
        )
    }

    private fun ipv4ToLong(ip: String): Long {
        val p = ip.split('.').map { it.toLong() }
        return ((p[0] and 0xFFL) shl 24) or
            ((p[1] and 0xFFL) shl 16) or
            ((p[2] and 0xFFL) shl 8) or
            (p[3] and 0xFFL)
    }

    private fun longToIpv4(value: Long): String {
        val a = (value ushr 24) and 0xFF
        val b = (value ushr 16) and 0xFF
        val c = (value ushr 8) and 0xFF
        val d = value and 0xFF
        return "$a.$b.$c.$d"
    }

    fun classifyStatus(
        packetsSent: Int,
        packetsReceived: Int,
        latencyMs: Int?
    ): DeviceConnectionStatus {
        if (packetsSent <= 0 || packetsReceived <= 0) {
            return DeviceConnectionStatus.OFFLINE
        }
        val lossPercent = (((packetsSent - packetsReceived).coerceIn(0, packetsSent) * 100.0) / packetsSent.toDouble())
            .roundToInt()
        if (lossPercent >= 100) {
            return DeviceConnectionStatus.OFFLINE
        }
        if (lossPercent > 0 || (latencyMs != null && latencyMs >= SLOW_LATENCY_THRESHOLD_MS)) {
            return DeviceConnectionStatus.SLOW
        }
        return DeviceConnectionStatus.ONLINE
    }

    fun isNetworkConnected(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val activeNetwork = cm.activeNetwork ?: return false
            val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return false
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }.getOrDefault(true)
    }

    suspend fun checkDevice(
        context: Context,
        device: NetworkDeviceEntity,
        isRangeScan: Boolean = false
    ): NetworkDeviceCheckResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val host = device.ipAddress.trim()

        if (!isValidHostOrIp(host)) {
            return@withContext NetworkDeviceCheckResult(
                deviceId = device.id,
                status = DeviceConnectionStatus.OFFLINE,
                latencyMs = null,
                packetLossPercent = 100,
                packetsSent = 0,
                packetsReceived = 0,
                effectiveMethod = device.checkMethod,
                errorMessage = "عنوان IP أو اسم المضيف غير صالح",
                checkedAtMillis = now
            )
        }

        if (!isNetworkConnected(context)) {
            return@withContext NetworkDeviceCheckResult(
                deviceId = device.id,
                status = DeviceConnectionStatus.OFFLINE,
                latencyMs = null,
                packetLossPercent = 100,
                packetsSent = 0,
                packetsReceived = 0,
                effectiveMethod = device.checkMethod,
                errorMessage = "الجهاز غير متصل بالشبكة المحلية أو الواي فاي",
                checkedAtMillis = now
            )
        }

        val effectivePort = device.port.takeIf { it in 1..65535 } ?: device.deviceType.defaultPort
        val pingPackets = if (isRangeScan) RANGE_SCAN_PING_PACKETS else DEFAULT_PING_PACKETS
        val tcpAttempts = resolveSafeTcpProbeAttempts(effectivePort, isRangeScan)

        when (device.checkMethod) {
            DeviceCheckMethod.ICMP_PING -> runIcmpWithConfirmationRetry(device.id, host, packetCount = pingPackets)
            DeviceCheckMethod.TCP_PORT -> runTcpPortCheck(device.id, host, effectivePort, attempts = tcpAttempts)
            DeviceCheckMethod.AUTO -> {
                val icmpResult = runIcmpWithConfirmationRetry(device.id, host, packetCount = pingPackets)
                if (icmpResult.status == DeviceConnectionStatus.ONLINE ||
                    icmpResult.status == DeviceConnectionStatus.SLOW
                ) {
                    icmpResult
                } else if (effectivePort in 1..65535) {
                    val tcpResult = runTcpPortCheck(device.id, host, effectivePort, attempts = tcpAttempts)
                    if (tcpResult.status != DeviceConnectionStatus.OFFLINE) {
                        tcpResult
                    } else {
                        icmpResult.copy(
                            errorMessage = icmpResult.errorMessage.ifBlank { tcpResult.errorMessage }
                        )
                    }
                } else {
                    icmpResult
                }
            }
        }
    }

    /**
     * Pure sequential execution helper that orders [devices] numerically from lowest IPv4 [Long]
     * to highest and invokes [checker] strictly one device at a time.
     */
    internal suspend fun <T> runDevicesInNumericOrder(
        devices: List<NetworkDeviceEntity>,
        onDeviceStart: suspend (NetworkDeviceEntity) -> Unit = {},
        checker: suspend (NetworkDeviceEntity) -> T,
        onDeviceChecked: suspend (T) -> Unit = {}
    ): List<T> {
        if (devices.isEmpty()) return emptyList()
        val ordered = sortDevicesByNumericIp(devices)
        val results = ArrayList<T>(ordered.size)
        for (device in ordered) {
            currentCoroutineContext().ensureActive()
            onDeviceStart(device)
            val result = checker(device)
            onDeviceChecked(result)
            results.add(result)
        }
        return results
    }

    /**
     * Checks all [devices] strictly sequentially from lowest IPv4 numeric address to highest,
     * emitting live callbacks per device so UI counters update immediately without network congestion.
     */
    suspend fun checkDevicesSequentially(
        context: Context,
        devices: List<NetworkDeviceEntity>,
        onDeviceStart: suspend (NetworkDeviceEntity) -> Unit = {},
        onDeviceChecked: suspend (NetworkDeviceCheckResult) -> Unit
    ): List<NetworkDeviceCheckResult> {
        if (devices.isEmpty()) return emptyList()
        val ordered = sortDevicesByNumericIp(devices)
        val results = ArrayList<NetworkDeviceCheckResult>(ordered.size)
        for ((index, device) in ordered.withIndex()) {
            currentCoroutineContext().ensureActive()
            onDeviceStart(device)
            val result = checkDevice(context, device, isRangeScan = false)
            onDeviceChecked(result)
            results.add(result)
            if (index < ordered.lastIndex) {
                delay(SEQUENTIAL_SCAN_PACING_DELAY_MS)
            }
        }
        return results
    }

    /**
     * Scans an IP range strictly sequentially from lowest IPv4 numeric address to highest.
     */
    suspend fun scanIpRangeSequentially(
        context: Context,
        ipAddresses: List<String>,
        deviceType: NetworkDeviceType,
        checkMethod: DeviceCheckMethod,
        port: Int,
        onIpChecked: suspend (IpRangeProbeResult) -> Unit
    ): List<IpRangeProbeResult> {
        if (ipAddresses.isEmpty()) return emptyList()
        val orderedIps = sortIpsNumeric(ipAddresses)
        val results = ArrayList<IpRangeProbeResult>(orderedIps.size)
        for ((index, ip) in orderedIps.withIndex()) {
            currentCoroutineContext().ensureActive()
            val probeDevice = NetworkDeviceEntity(
                id = 0L,
                name = ip,
                ipAddress = ip,
                deviceType = deviceType,
                checkMethod = checkMethod,
                port = port
            )
            val result = checkDevice(context, probeDevice, isRangeScan = true)
            val probeResult = IpRangeProbeResult(ipAddress = ip, checkResult = result)
            onIpChecked(probeResult)
            results.add(probeResult)
            if (index < orderedIps.lastIndex) {
                delay(RANGE_SCAN_PACING_DELAY_MS)
            }
        }
        return results
    }

    suspend fun checkDevicesInParallel(
        context: Context,
        devices: List<NetworkDeviceEntity>,
        maxConcurrency: Int = 4,
        onDeviceChecked: suspend (NetworkDeviceCheckResult) -> Unit
    ): List<NetworkDeviceCheckResult> = coroutineScope {
        if (devices.isEmpty()) return@coroutineScope emptyList()
        val ordered = sortDevicesByNumericIp(devices)
        val semaphore = Semaphore(maxConcurrency.coerceIn(1, 6))
        ordered.map { device ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val result = checkDevice(context, device, isRangeScan = false)
                    onDeviceChecked(result)
                    result
                }
            }
        }.awaitAll()
    }

    suspend fun scanIpRangeInParallel(
        context: Context,
        ipAddresses: List<String>,
        deviceType: NetworkDeviceType,
        checkMethod: DeviceCheckMethod,
        port: Int,
        maxConcurrency: Int = 4,
        onIpChecked: suspend (IpRangeProbeResult) -> Unit
    ): List<IpRangeProbeResult> = coroutineScope {
        if (ipAddresses.isEmpty()) return@coroutineScope emptyList()
        val ordered = sortIpsNumeric(ipAddresses)
        val semaphore = Semaphore(maxConcurrency.coerceIn(1, 6))
        ordered.map { ip ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val probeDevice = NetworkDeviceEntity(
                        id = 0L,
                        name = ip,
                        ipAddress = ip,
                        deviceType = deviceType,
                        checkMethod = checkMethod,
                        port = port
                    )
                    val result = checkDevice(context, probeDevice, isRangeScan = true)
                    val probeResult = IpRangeProbeResult(ipAddress = ip, checkResult = result)
                    onIpChecked(probeResult)
                    delay(RANGE_SCAN_PACING_DELAY_MS)
                    probeResult
                }
            }
        }.awaitAll()
    }

    /**
     * Runs an ICMP ping check and performs one short confirmation retry when the first attempt
     * returns OFFLINE due to transient timeout/ARP resolution delay, reducing false negatives.
     */
    private suspend fun runIcmpWithConfirmationRetry(
        deviceId: Long,
        host: String,
        packetCount: Int = DEFAULT_PING_PACKETS,
        timeoutSec: Int = DEFAULT_PING_TIMEOUT_SEC
    ): NetworkDeviceCheckResult {
        val first = runIcmpOrReachableCheck(deviceId, host, packetCount = packetCount, timeoutSec = timeoutSec)
        if (first.status != DeviceConnectionStatus.OFFLINE) {
            return first
        }
        val unrecoverable = first.errorMessage.contains("تعذر تحليل") ||
            first.errorMessage.contains("غير متاحة")
        if (unrecoverable) {
            return first
        }
        delay(ICMP_RETRY_DELAY_MS)
        val retry = runIcmpOrReachableCheck(deviceId, host, packetCount = 1, timeoutSec = timeoutSec)
        return if (retry.status != DeviceConnectionStatus.OFFLINE) {
            retry
        } else {
            first
        }
    }

    private fun runIcmpOrReachableCheck(
        deviceId: Long,
        host: String,
        packetCount: Int = DEFAULT_PING_PACKETS,
        timeoutSec: Int = DEFAULT_PING_TIMEOUT_SEC
    ): NetworkDeviceCheckResult {
        val checkedAt = System.currentTimeMillis()
        val pingBinary = if (File("/system/bin/ping").canExecute()) "/system/bin/ping" else "ping"
        var process: Process? = null
        try {
            process = ProcessBuilder(
                pingBinary,
                "-c",
                packetCount.toString(),
                "-W",
                timeoutSec.toString(),
                host
            )
                .redirectErrorStream(true)
                .start()

            val outputBuilder = StringBuilder()
            val readerThread = Thread {
                runCatching {
                    process.inputStream.bufferedReader().use { reader ->
                        val buffer = CharArray(1024)
                        while (true) {
                            val read = reader.read(buffer)
                            if (read <= 0) break
                            outputBuilder.append(buffer, 0, read)
                        }
                    }
                }
            }.apply { start() }

            val maxWaitMs = ((packetCount * timeoutSec) + 4) * 1000L
            val waiterThread = Thread {
                runCatching { process.waitFor() }
            }.apply { start() }
            waiterThread.join(maxWaitMs)
            if (waiterThread.isAlive) {
                process.destroy()
                waiterThread.join(500L)
            }
            readerThread.join(1000L)

            val output = outputBuilder.toString()
            if (output.contains("Operation not permitted", ignoreCase = true) ||
                output.contains("Permission denied", ignoreCase = true)
            ) {
                return runInetAddressReachableFallback(deviceId, host, packetCount, timeoutSec * 1000)
            }

            if (output.contains("unknown host", ignoreCase = true) ||
                output.contains("bad address", ignoreCase = true) ||
                output.contains("Name or service not known", ignoreCase = true)
            ) {
                return NetworkDeviceCheckResult(
                    deviceId = deviceId,
                    status = DeviceConnectionStatus.OFFLINE,
                    latencyMs = null,
                    packetLossPercent = 100,
                    packetsSent = packetCount,
                    packetsReceived = 0,
                    effectiveMethod = DeviceCheckMethod.ICMP_PING,
                    errorMessage = "تعذر تحليل العنوان في الشبكة المحلية",
                    checkedAtMillis = checkedAt
                )
            }

            if (output.contains("Network is unreachable", ignoreCase = true)) {
                return NetworkDeviceCheckResult(
                    deviceId = deviceId,
                    status = DeviceConnectionStatus.OFFLINE,
                    latencyMs = null,
                    packetLossPercent = 100,
                    packetsSent = packetCount,
                    packetsReceived = 0,
                    effectiveMethod = DeviceCheckMethod.ICMP_PING,
                    errorMessage = "الشبكة غير متاحة للوصول إلى هذا العنوان",
                    checkedAtMillis = checkedAt
                )
            }

            val parsed = PingOutputParser.parse(output, packetCount)
            val status = classifyStatus(
                packetsSent = parsed.packetsSent,
                packetsReceived = parsed.packetsReceived,
                latencyMs = parsed.averageLatencyMs
            )
            val errorMsg = when (status) {
                DeviceConnectionStatus.ONLINE -> ""
                DeviceConnectionStatus.SLOW -> {
                    if (parsed.packetLossPercent > 0) {
                        "فقدان حزم بنسبة ${parsed.packetLossPercent}%"
                    } else {
                        "استجابة بطيئة (${parsed.averageLatencyMs ?: 0} مللي ثانية)"
                    }
                }
                else -> "الجهاز لا يستجيب لطلبات Ping (انتهت المهلة)"
            }
            return NetworkDeviceCheckResult(
                deviceId = deviceId,
                status = status,
                latencyMs = parsed.averageLatencyMs,
                packetLossPercent = parsed.packetLossPercent,
                packetsSent = parsed.packetsSent,
                packetsReceived = parsed.packetsReceived,
                effectiveMethod = DeviceCheckMethod.ICMP_PING,
                errorMessage = errorMsg,
                checkedAtMillis = checkedAt
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            return runInetAddressReachableFallback(deviceId, host, packetCount, timeoutSec * 1000)
        } catch (_: Exception) {
            return runInetAddressReachableFallback(deviceId, host, packetCount, timeoutSec * 1000)
        } finally {
            runCatching { process?.destroy() }
        }
    }

    private fun runInetAddressReachableFallback(
        deviceId: Long,
        host: String,
        attempts: Int,
        timeoutMs: Int
    ): NetworkDeviceCheckResult {
        val checkedAt = System.currentTimeMillis()
        val address = try {
            InetAddress.getByName(host)
        } catch (_: UnknownHostException) {
            return NetworkDeviceCheckResult(
                deviceId = deviceId,
                status = DeviceConnectionStatus.OFFLINE,
                latencyMs = null,
                packetLossPercent = 100,
                packetsSent = attempts,
                packetsReceived = 0,
                effectiveMethod = DeviceCheckMethod.ICMP_PING,
                errorMessage = "تعذر العثور على عنوان الجهاز في الشبكة",
                checkedAtMillis = checkedAt
            )
        }

        val latencies = mutableListOf<Int>()
        for (i in 0 until attempts) {
            val startNs = System.nanoTime()
            val reachable = runCatching { address.isReachable(timeoutMs) }.getOrDefault(false)
            if (reachable) {
                val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
                latencies.add(rttMs)
            }
        }

        val received = latencies.size
        val loss = (((attempts - received) * 100.0) / attempts.toDouble()).roundToInt().coerceIn(0, 100)
        val avgLatency = if (latencies.isNotEmpty()) latencies.average().roundToInt().coerceAtLeast(1) else null
        val status = classifyStatus(attempts, received, avgLatency)
        val error = when (status) {
            DeviceConnectionStatus.ONLINE -> ""
            DeviceConnectionStatus.SLOW -> "استجابة بطيئة أو فقدان جزئي للحزم"
            else -> "لا توجد استجابة من الجهاز على الشبكة"
        }

        return NetworkDeviceCheckResult(
            deviceId = deviceId,
            status = status,
            latencyMs = avgLatency,
            packetLossPercent = loss,
            packetsSent = attempts,
            packetsReceived = received,
            effectiveMethod = DeviceCheckMethod.ICMP_PING,
            errorMessage = error,
            checkedAtMillis = checkedAt
        )
    }

    private fun runTcpPortCheck(
        deviceId: Long,
        host: String,
        port: Int,
        attempts: Int = DEFAULT_PING_PACKETS,
        timeoutMs: Int = DEFAULT_TCP_TIMEOUT_MS
    ): NetworkDeviceCheckResult {
        val checkedAt = System.currentTimeMillis()
        val address = try {
            InetAddress.getByName(host)
        } catch (_: UnknownHostException) {
            return NetworkDeviceCheckResult(
                deviceId = deviceId,
                status = DeviceConnectionStatus.OFFLINE,
                latencyMs = null,
                packetLossPercent = 100,
                packetsSent = attempts,
                packetsReceived = 0,
                effectiveMethod = DeviceCheckMethod.TCP_PORT,
                errorMessage = "تعذر تحليل عنوان الجهاز $host",
                checkedAtMillis = checkedAt
            )
        }

        val safeAttempts = attempts.coerceAtLeast(1)
        val latencies = mutableListOf<Int>()
        var lastReason = ""
        for (i in 0 until safeAttempts) {
            if (i > 0) {
                runCatching { Thread.sleep(TCP_INTER_ATTEMPT_DELAY_MS) }
            }
            val startNs = System.nanoTime()
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(address, port), timeoutMs)
                }
                val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
                latencies.add(rttMs)
            } catch (_: SocketTimeoutException) {
                lastReason = "انتهت مهلة الاتصال بالمنفذ $port"
            } catch (e: ConnectException) {
                lastReason = if (e.message?.contains("refused", ignoreCase = true) == true) {
                    "تم رفض الاتصال على المنفذ $port (المنفذ مغلق)"
                } else {
                    "تعذر الوصول إلى المنفذ $port"
                }
            } catch (_: IOException) {
                lastReason = "فشل الاتصال عبر المنفذ $port"
            }
        }

        val received = latencies.size
        val loss = (((safeAttempts - received) * 100.0) / safeAttempts.toDouble()).roundToInt().coerceIn(0, 100)
        val avgLatency = if (latencies.isNotEmpty()) latencies.average().roundToInt().coerceAtLeast(1) else null
        val status = classifyStatus(safeAttempts, received, avgLatency)
        val error = when (status) {
            DeviceConnectionStatus.ONLINE -> ""
            DeviceConnectionStatus.SLOW -> {
                if (loss > 0) "اتصال غير مستقر على المنفذ $port (فقدان $loss%)"
                else "استجابة بطيئة على المنفذ $port (${avgLatency ?: 0} مللي ثانية)"
            }
            else -> lastReason.ifBlank { "لا توجد استجابة على المنفذ $port" }
        }

        return NetworkDeviceCheckResult(
            deviceId = deviceId,
            status = status,
            latencyMs = avgLatency,
            packetLossPercent = loss,
            packetsSent = safeAttempts,
            packetsReceived = received,
            effectiveMethod = DeviceCheckMethod.TCP_PORT,
            errorMessage = error,
            checkedAtMillis = checkedAt
        )
    }
}
