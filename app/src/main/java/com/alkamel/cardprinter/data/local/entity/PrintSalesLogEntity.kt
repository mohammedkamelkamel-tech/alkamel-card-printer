package com.alkamel.cardprinter.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.alkamel.cardprinter.data.local.model.PrintMethod
import com.alkamel.cardprinter.data.local.model.SaleOperationType
import com.alkamel.cardprinter.data.local.util.DateTimeUtils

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
 * Returns the canonical yyyy-MM-dd date key for this sales log entry, normalizing
 * slash-formatted dates (e.g. 2026/12/05) and falling back to [createdAt] when blank.
 */
fun PrintSalesLogEntity.normalizedDateKey(): String {
    val clean = dateKey.trim().replace('/', '-')
    if (clean.length >= 10 && clean[4] == '-' && clean[7] == '-') {
        return clean.substring(0, 10)
    }
    return DateTimeUtils.formatDateKey(createdAt)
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
