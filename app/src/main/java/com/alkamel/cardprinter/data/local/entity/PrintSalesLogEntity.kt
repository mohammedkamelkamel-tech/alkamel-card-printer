package com.alkamel.cardprinter.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.alkamel.cardprinter.data.local.model.PrintMethod
import com.alkamel.cardprinter.data.local.model.SaleOperationType
import com.alkamel.cardprinter.data.local.util.DateTimeUtils
import java.util.TimeZone

@Entity(
    tableName = "print_sales_logs",
    indices = [Index(value = ["dateKey"]), Index(value = ["packageName"])]
)
data class PrintSalesLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val cardUsername: String,
    val packageName: String,
    val cardsCount: Int = 1,
    val unitPrice: Double = 0.0,
    val totalAmount: Double = 0.0,
    val commissionTotal: Double = 0.0,
    val serverAccount: String = "",
    val connectionVlan: String = "",
    val downloadLabel: String = "0 MB",
    val downloadMb: Double = 0.0,
    val printMethod: PrintMethod = PrintMethod.PDF_A4_GRID,
    val operationType: SaleOperationType = SaleOperationType.PRINT_SALE,
    val dateKey: String,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * Resolves the canonical local-timezone epoch timestamp for this sales log entry:
 * - If [dateKey] is a valid calendar date, preserves [createdAt] when it falls on that exact local day
 *   (or parses any explicit time in [dateKey]), otherwise anchors to `00:00:00.000` of that local day.
 * - If [dateKey] is blank and [createdAt] > 0, uses [createdAt] directly in [timeZone].
 * - If [dateKey] is non-blank and unparseable (or blank with [createdAt] <= 0), returns null so the
 *   record is strictly excluded from any date-bounded query instead of leaking into today's range.
 */
fun PrintSalesLogEntity.effectiveTimestampMillis(
    timeZone: TimeZone = TimeZone.getDefault()
): Long? {
    val rawKey = dateKey.trim()
    if (rawKey.isNotEmpty()) {
        val canonical = DateTimeUtils.canonicalDateKey(rawKey) ?: return null
        if (createdAt > 0L && DateTimeUtils.formatDateKey(createdAt, timeZone) == canonical) {
            return createdAt
        }
        return DateTimeUtils.parseDateTimeMillis(rawKey, timeZone)
            ?: DateTimeUtils.startOfDayMillis(canonical, timeZone)
    }
    return createdAt.takeIf { it > 0L }
}

/**
 * Returns the canonical `yyyy-MM-dd` local-timezone date key for this sales log entry,
 * or empty string when the entry has no valid date/timestamp (e.g. undated historical fallback).
 */
fun PrintSalesLogEntity.normalizedDateKey(
    timeZone: TimeZone = TimeZone.getDefault()
): String {
    val ts = effectiveTimestampMillis(timeZone) ?: return ""
    return DateTimeUtils.formatDateKey(ts, timeZone)
}

/**
 * Strictly checks whether this sales log entry falls inside `[fromDate 00:00:00.000, toDate 23:59:59.999]`
 * in the device's local [timeZone]. Any record with an invalid/missing date or timestamp outside the
 * exact millisecond bounds is strictly excluded.
 */
fun PrintSalesLogEntity.isWithinLocalDateRange(
    fromDate: String?,
    toDate: String?,
    timeZone: TimeZone = TimeZone.getDefault()
): Boolean {
    val logMillis = effectiveTimestampMillis(timeZone) ?: return false
    val logDateKey = DateTimeUtils.formatDateKey(logMillis, timeZone)

    val rawFrom = fromDate?.trim().orEmpty()
    val rawTo = toDate?.trim().orEmpty()
    val canonicalFrom = if (rawFrom.isNotEmpty()) {
        DateTimeUtils.canonicalDateKey(rawFrom) ?: return false
    } else {
        null
    }
    val canonicalTo = if (rawTo.isNotEmpty()) {
        DateTimeUtils.canonicalDateKey(rawTo) ?: return false
    } else {
        null
    }

    val startMillis = canonicalFrom?.let { DateTimeUtils.startOfDayMillis(it, timeZone) ?: return false }
    val endMillis = canonicalTo?.let { DateTimeUtils.endOfDayMillis(it, timeZone) ?: return false }

    val afterFrom = (startMillis == null || logMillis >= startMillis) &&
        (canonicalFrom == null || logDateKey >= canonicalFrom)
    val beforeTo = (endMillis == null || logMillis <= endMillis) &&
        (canonicalTo == null || logDateKey <= canonicalTo)
    return afterFrom && beforeTo
}

/**
 * Returns the accurate number of operations represented by this sales log entry:
 * - Grouped historical MikroTik summary rows represent [cardsCount] individual card sales.
 * - Individual card sale rows and local print/export batches represent 1 operation.
 */
fun PrintSalesLogEntity.effectiveOperationsCount(): Int {
    val isGroupedRemoteSummary = operationType == SaleOperationType.DIRECT_SALE &&
        cardsCount > 1 &&
        (
            cardUsername.startsWith("مدفوعات يوزر منجر") ||
                cardUsername.startsWith("مبيعات يوزر منجر") ||
                cardUsername.startsWith("كروت مستهلكة")
            )
    return if (isGroupedRemoteSummary) cardsCount else 1
}
