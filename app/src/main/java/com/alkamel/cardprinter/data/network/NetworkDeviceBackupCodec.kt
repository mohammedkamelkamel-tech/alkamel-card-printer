package com.alkamel.cardprinter.data.network

import com.alkamel.cardprinter.data.local.entity.NetworkDeviceEntity
import com.alkamel.cardprinter.data.local.model.DefaultDeviceLocationGroups
import com.alkamel.cardprinter.data.local.model.DeviceCheckMethod
import com.alkamel.cardprinter.data.local.model.NetworkDeviceType
import java.util.Locale

data class NetworkDeviceBackupRecord(
    val name: String,
    val ipAddress: String,
    val macAddress: String = "",
    val deviceType: NetworkDeviceType = NetworkDeviceType.OTHER,
    val manufacturer: String = "",
    val locationGroup: String = DefaultDeviceLocationGroups.MAIN_SITE,
    val deviceNumber: String = "",
    val checkMethod: DeviceCheckMethod = DeviceCheckMethod.AUTO,
    val port: Int = 80,
    val username: String = "",
    val notes: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null
)

/**
 * Pure-Kotlin offline JSON serializer & parser for backing up and restoring local network devices
 * including GPS coordinates (`latitude`, `longitude`).
 * Zero external JSON library dependencies so it runs identically on Android API 24+ and JVM tests.
 */
object NetworkDeviceBackupCodec {

    private const val SCHEMA_VERSION = 2

    fun exportToJson(
        devices: List<NetworkDeviceEntity>,
        exportedAtMillis: Long = System.currentTimeMillis()
    ): String {
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"app\": \"com.alkamel.cardprinter\",\n")
        sb.append("  \"schemaVersion\": ").append(SCHEMA_VERSION).append(",\n")
        sb.append("  \"exportedAtMillis\": ").append(exportedAtMillis).append(",\n")
        sb.append("  \"devices\": [")
        if (devices.isNotEmpty()) {
            sb.append('\n')
            devices.forEachIndexed { index, device ->
                sb.append("    {\n")
                sb.append("      \"name\": ").append(jsonString(device.name)).append(",\n")
                sb.append("      \"ipAddress\": ").append(jsonString(device.ipAddress)).append(",\n")
                sb.append("      \"macAddress\": ").append(jsonString(device.macAddress)).append(",\n")
                sb.append("      \"deviceType\": ").append(jsonString(device.deviceType.name)).append(",\n")
                sb.append("      \"manufacturer\": ").append(jsonString(device.manufacturer)).append(",\n")
                sb.append("      \"locationGroup\": ").append(jsonString(device.locationGroup)).append(",\n")
                sb.append("      \"deviceNumber\": ").append(jsonString(device.deviceNumber)).append(",\n")
                sb.append("      \"checkMethod\": ").append(jsonString(device.checkMethod.name)).append(",\n")
                sb.append("      \"port\": ").append(device.port).append(",\n")
                sb.append("      \"username\": ").append(jsonString(device.username)).append(",\n")
                sb.append("      \"notes\": ").append(jsonString(device.notes)).append(",\n")
                sb.append("      \"latitude\": ").append(jsonNullableDouble(device.latitude)).append(",\n")
                sb.append("      \"longitude\": ").append(jsonNullableDouble(device.longitude)).append("\n")
                sb.append("    }")
                if (index < devices.lastIndex) sb.append(',')
                sb.append('\n')
            }
            sb.append("  ")
        }
        sb.append("]\n")
        sb.append("}\n")
        return sb.toString()
    }

    fun parseFromJson(jsonText: String): Result<List<NetworkDeviceBackupRecord>> {
        return runCatching {
            val parser = SimpleJsonParser(jsonText)
            val root = parser.parseValue()
            val arrayValue: List<Any?> = when (root) {
                is Map<*, *> -> {
                    @Suppress("UNCHECKED_CAST")
                    (root["devices"] as? List<Any?>)
                        ?: throw IllegalArgumentException("ملف النسخة الاحتياطية لا يحتوي على قائمة أجهزة")
                }
                is List<*> -> root
                else -> throw IllegalArgumentException("صيغة ملف النسخة الاحتياطية غير صالحة")
            }

            val records = mutableListOf<NetworkDeviceBackupRecord>()
            for (item in arrayValue) {
                val obj = item as? Map<*, *> ?: continue
                val ip = (obj["ipAddress"] as? String)?.trim().orEmpty()
                if (!NetworkDevicePingEngine.isValidHostOrIp(ip)) continue

                val deviceType = runCatching {
                    NetworkDeviceType.valueOf((obj["deviceType"] as? String).orEmpty())
                }.getOrDefault(NetworkDeviceType.OTHER)

                val checkMethod = runCatching {
                    DeviceCheckMethod.valueOf((obj["checkMethod"] as? String).orEmpty())
                }.getOrDefault(DeviceCheckMethod.AUTO)

                val rawName = (obj["name"] as? String)?.trim().orEmpty()
                val resolvedName = rawName.ifEmpty {
                    NetworkDevicePingEngine.buildAutoDeviceName("", deviceType, ip)
                }

                val portNum = (obj["port"] as? Number)?.toInt()?.takeIf { it in 1..65535 }
                    ?: deviceType.defaultPort

                val rawLat = (obj["latitude"] as? Number)?.toDouble()
                val rawLon = (obj["longitude"] as? Number)?.toDouble()
                val validCoords = DeviceGpsHelper.validateCoordinatePair(rawLat, rawLon)

                records.add(
                    NetworkDeviceBackupRecord(
                        name = resolvedName,
                        ipAddress = ip,
                        macAddress = (obj["macAddress"] as? String)?.trim().orEmpty().uppercase(Locale.US),
                        deviceType = deviceType,
                        manufacturer = (obj["manufacturer"] as? String)?.trim().orEmpty(),
                        locationGroup = (obj["locationGroup"] as? String)?.trim()
                            ?.ifEmpty { DefaultDeviceLocationGroups.MAIN_SITE }
                            ?: DefaultDeviceLocationGroups.MAIN_SITE,
                        deviceNumber = (obj["deviceNumber"] as? String)?.trim().orEmpty(),
                        checkMethod = checkMethod,
                        port = portNum,
                        username = (obj["username"] as? String)?.trim().orEmpty(),
                        notes = (obj["notes"] as? String)?.trim().orEmpty(),
                        latitude = validCoords?.first,
                        longitude = validCoords?.second
                    )
                )
            }
            records
        }
    }

    private fun jsonNullableDouble(value: Double?): String {
        if (value == null || value.isNaN() || value.isInfinite()) return "null"
        return String.format(Locale.US, "%.6f", value)
    }

    private fun jsonString(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append(String.format(Locale.US, "\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private class SimpleJsonParser(private val src: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) throw IllegalArgumentException("Unexpected end of JSON")
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected JSON char at $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalArgumentException("Bad unicode escape")
                                val hex = src.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (peek() == '-') pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            val token = src.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLong()
        }

        private fun parseBoolean(): Boolean {
            return if (src.startsWith("true", pos)) {
                pos += 4
                true
            } else if (src.startsWith("false", pos)) {
                pos += 5
                false
            } else {
                throw IllegalArgumentException("Invalid boolean at $pos")
            }
        }

        private fun parseNull(): Any? {
            if (src.startsWith("null", pos)) {
                pos += 4
                return null
            }
            throw IllegalArgumentException("Invalid null at $pos")
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun peek(): Char = if (pos < src.length) src[pos] else '\u0000'

        private fun expect(expected: Char) {
            if (pos >= src.length || src[pos] != expected) {
                throw IllegalArgumentException("Expected '$expected' at $pos")
            }
            pos++
        }
    }
}
