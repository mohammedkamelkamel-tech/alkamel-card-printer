package com.alkamel.cardprinter.data.local.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object DateTimeUtils {

    private const val SQL_DATE_PATTERN = "yyyy-MM-dd"
    private const val DISPLAY_DATE_TIME_PATTERN = "yyyy-MM-dd HH:mm"

    fun formatDateKey(
        timeMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val formatter = SimpleDateFormat(SQL_DATE_PATTERN, Locale.US).apply {
            this.timeZone = timeZone
        }
        return formatter.format(Date(timeMillis))
    }

    fun formatDisplayDateTime(
        timeMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val formatter = SimpleDateFormat(DISPLAY_DATE_TIME_PATTERN, Locale.US).apply {
            this.timeZone = timeZone
        }
        return formatter.format(Date(timeMillis))
    }

    fun todayDateKey(timeZone: TimeZone = TimeZone.getDefault()): String =
        formatDateKey(System.currentTimeMillis(), timeZone)

    fun yesterdayDateKey(timeZone: TimeZone = TimeZone.getDefault()): String =
        daysAgoDateKey(1, timeZone)

    fun daysAgoDateKey(days: Int, timeZone: TimeZone = TimeZone.getDefault()): String {
        val cal = Calendar.getInstance(timeZone)
        cal.add(Calendar.DAY_OF_YEAR, -days)
        return formatDateKey(cal.timeInMillis, timeZone)
    }

    fun monthStartDateKey(timeZone: TimeZone = TimeZone.getDefault()): String {
        val cal = Calendar.getInstance(timeZone)
        cal.set(Calendar.DAY_OF_MONTH, 1)
        return formatDateKey(cal.timeInMillis, timeZone)
    }

    /**
     * Converts Arabic-Indic / Extended Arabic-Indic numerals to ASCII digits.
     */
    fun normalizeAsciiDigits(raw: String): String {
        if (raw.isEmpty()) return raw
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when (ch) {
                in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - 0x0660)).toChar())
                in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - 0x06F0)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Strictly parses a date or date-time string into a canonical `yyyy-MM-dd` key,
     * validating real calendar year/month/day bounds (rejecting blank, sentinel, or impossible dates).
     * Accepts `yyyy-MM-dd`, `yyyy/MM/dd`, unpadded `yyyy/M/d`, and trailing time parts.
     */
    fun canonicalDateKey(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val ascii = normalizeAsciiDigits(raw.trim())
        if (ascii.equals("never", ignoreCase = true) || ascii.equals("none", ignoreCase = true) || ascii == "-") {
            return null
        }
        val dateToken = ascii.substringBefore(' ').substringBefore('T').trim()
        val parts = dateToken.split('-', '/')
        if (parts.size != 3) return null
        if (parts[0].length != 4 || !parts[0].all { it.isDigit() }) return null
        if (parts[1].isEmpty() || parts[1].length > 2 || !parts[1].all { it.isDigit() }) return null
        if (parts[2].isEmpty() || parts[2].length > 2 || !parts[2].all { it.isDigit() }) return null

        val year = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        val day = parts[2].toIntOrNull() ?: return null
        if (year !in 1970..2200 || month !in 1..12 || day !in 1..31) return null

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            isLenient = false
            clear()
            set(year, month - 1, day, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return runCatching {
            cal.timeInMillis
            String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
        }.getOrNull()
    }

    /**
     * Parses an optional trailing time component (`HH:mm:ss` or `HH:mm`) from a date-time string
     * into exact local-timezone epoch milliseconds, or returns null if no time component is present.
     */
    fun parseDateTimeMillis(
        raw: String?,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long? {
        val trimmed = raw?.trim() ?: return null
        val dateKey = canonicalDateKey(trimmed) ?: return null
        val ascii = normalizeAsciiDigits(trimmed)
        val timePart = ascii.substringAfter(' ', missingDelimiterValue = "")
            .ifBlank { ascii.substringAfter('T', missingDelimiterValue = "") }
            .trim()
        if (timePart.isBlank()) return null
        val timeCore = timePart.substringBefore('.').substringBefore('Z').substringBefore('+').trim()
        val timeParts = timeCore.split(':')
        if (timeParts.size !in 2..3) return null
        val hour = timeParts[0].toIntOrNull() ?: return null
        val minute = timeParts[1].toIntOrNull() ?: return null
        val second = if (timeParts.size == 3) timeParts[2].toIntOrNull() ?: return null else 0
        if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null

        val y = dateKey.substring(0, 4).toInt()
        val m = dateKey.substring(5, 7).toInt()
        val d = dateKey.substring(8, 10).toInt()
        val cal = Calendar.getInstance(timeZone).apply {
            isLenient = false
            clear()
            set(y, m - 1, d, hour, minute, second)
            set(Calendar.MILLISECOND, 0)
        }
        return runCatching { cal.timeInMillis }.getOrNull()
    }

    /**
     * Returns the exact local-timezone start-of-day timestamp (`00:00:00.000`) for [dateKey].
     */
    fun startOfDayMillis(
        dateKey: String?,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long? {
        val canonical = canonicalDateKey(dateKey) ?: return null
        val y = canonical.substring(0, 4).toInt()
        val m = canonical.substring(5, 7).toInt()
        val d = canonical.substring(8, 10).toInt()
        val cal = Calendar.getInstance(timeZone).apply {
            isLenient = false
            clear()
            set(y, m - 1, d, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return runCatching { cal.timeInMillis }.getOrNull()
    }

    /**
     * Returns the exact local-timezone end-of-day timestamp (`23:59:59.999`) for [dateKey].
     */
    fun endOfDayMillis(
        dateKey: String?,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long? {
        val canonical = canonicalDateKey(dateKey) ?: return null
        val y = canonical.substring(0, 4).toInt()
        val m = canonical.substring(5, 7).toInt()
        val d = canonical.substring(8, 10).toInt()
        val cal = Calendar.getInstance(timeZone).apply {
            isLenient = false
            clear()
            set(y, m - 1, d, 23, 59, 59)
            set(Calendar.MILLISECOND, 999)
        }
        return runCatching { cal.timeInMillis }.getOrNull()
    }
}
