package com.alkamel.cardprinter

import com.alkamel.cardprinter.data.local.entity.PrintSalesLogEntity
import com.alkamel.cardprinter.data.local.model.SaleOperationType
import com.alkamel.cardprinter.data.local.util.DateTimeUtils
import com.alkamel.cardprinter.data.mikrotik.MikrotikSyncManager
import com.alkamel.cardprinter.data.repository.buildComprehensiveSalesReport
import com.alkamel.cardprinter.ui.sales.SalesFilterKind
import com.alkamel.cardprinter.ui.sales.SalesFilterOption
import com.alkamel.cardprinter.ui.sales.SalesUiState
import com.alkamel.cardprinter.ui.sales.recalculateSalesState
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SalesFilteringTest {

    private fun localMillis(
        timeZone: TimeZone,
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int,
        millis: Int = 0
    ): Long {
        return Calendar.getInstance(timeZone).apply {
            isLenient = false
            clear()
            set(year, month - 1, day, hour, minute, second)
            set(Calendar.MILLISECOND, millis)
        }.timeInMillis
    }

    private val sampleLogs = listOf(
        PrintSalesLogEntity(
            id = 1L,
            cardUsername = "4199107133",
            packageName = "80",
            cardsCount = 1,
            unitPrice = 80.0,
            totalAmount = 80.0,
            connectionVlan = "AP-57 (VLAN 57)",
            downloadMb = 331.6,
            operationType = SaleOperationType.DIRECT_SALE,
            dateKey = "2026-12-02"
        ),
        PrintSalesLogEntity(
            id = 2L,
            cardUsername = "دفعة 72 كرت (67403)",
            packageName = "Plus-250",
            cardsCount = 72,
            unitPrice = 250.0,
            totalAmount = 18000.0,
            connectionVlan = "-",
            downloadMb = 0.0,
            operationType = SaleOperationType.PRINT_SALE,
            dateKey = "2026-12-03"
        ),
        PrintSalesLogEntity(
            id = 3L,
            cardUsername = "20686187763",
            packageName = "180",
            cardsCount = 1,
            unitPrice = 180.0,
            totalAmount = 180.0,
            connectionVlan = "AP-83 (VLAN 83)",
            downloadMb = 394.3,
            operationType = SaleOperationType.DIRECT_SALE,
            dateKey = "2026-12-05"
        ),
        PrintSalesLogEntity(
            id = 4L,
            cardUsername = "27052346380",
            packageName = "180",
            cardsCount = 1,
            unitPrice = 180.0,
            totalAmount = 180.0,
            connectionVlan = "AP-57 (VLAN 57)",
            downloadMb = 120.0,
            operationType = SaleOperationType.DIRECT_SALE,
            dateKey = "2026/12/05"
        )
    )

    @Test
    fun testDefaultTodayFilterNeverFallsBackToAllDatesWhenTodayHasNoSales() {
        val olderOnlyLogs = sampleLogs.filter { it.id <= 2L }
        val initial = SalesUiState(
            fromDate = "2026-12-05",
            toDate = "2026-12-05",
            isShowAllMode = false,
            allLogs = olderOnlyLogs
        )

        val result = recalculateSalesState(initial)
        assertFalse("Must stay strictly in today's range and never auto-enable all-dates mode", result.isShowAllMode)
        assertTrue(result.visibleLogs.isEmpty())
        assertEquals(0.0, result.totalAmount, 0.001)
        assertEquals(0, result.totalCardsCount)
        assertEquals(0, result.totalOperationsCount)
    }

    @Test
    fun testTodayFilterShowsOnlyTodayRecordsAndMatchesExactTotals() {
        val state = SalesUiState(
            fromDate = "2026-12-05",
            toDate = "2026-12-05",
            isShowAllMode = false,
            allLogs = sampleLogs
        )

        val result = recalculateSalesState(state)
        assertFalse(result.isShowAllMode)
        assertEquals(2, result.visibleLogs.size)
        assertTrue(result.visibleLogs.all { it.id == 3L || it.id == 4L })
        assertEquals(360.0, result.totalAmount, 0.001)
        assertEquals(2, result.totalCardsCount)
        assertEquals(2, result.totalOperationsCount)
    }

    @Test
    fun testCustomDateRangeComputesOnlySelectedRangeWithoutAffectingDashboardTodayStats() {
        val customRange = recalculateSalesState(
            SalesUiState(
                fromDate = "2026-12-02",
                toDate = "2026-12-03",
                isShowAllMode = false,
                allLogs = sampleLogs
            )
        )
        assertEquals(2, customRange.visibleLogs.size)
        assertEquals(18080.0, customRange.totalAmount, 0.001)
        assertEquals(73, customRange.totalCardsCount)
        assertEquals(2, customRange.totalOperationsCount)

        // Dashboard Sales tile uses buildComprehensiveSalesReport(...).today — strictly today only
        val dashboardReport = buildComprehensiveSalesReport(
            logs = sampleLogs,
            today = "2026-12-05",
            yesterday = "2026-12-04",
            weekStart = "2026-11-29",
            monthStart = "2026-12-01"
        )
        assertEquals(360.0, dashboardReport.today.totalAmount, 0.001)
        assertEquals(2, dashboardReport.today.totalCards)
        assertEquals(18440.0, dashboardReport.allTime.totalAmount, 0.001)
        assertEquals(75, dashboardReport.allTime.totalCards)
    }

    @Test
    fun testVlanFilterWithinDateRangeComputesExactTotalsForVisibleLogs() {
        val state = SalesUiState(
            fromDate = "2026-12-05",
            toDate = "2026-12-05",
            isShowAllMode = false,
            selectedFilter = SalesFilterOption(SalesFilterKind.VLAN, "AP-57 (VLAN 57)", "AP-57 (VLAN 57)"),
            allLogs = sampleLogs
        )

        val result = recalculateSalesState(state)
        assertEquals(1, result.visibleLogs.size)
        assertEquals("AP-57 (VLAN 57)", result.visibleLogs.first().connectionVlan)
        assertEquals(180.0, result.totalAmount, 0.001)
        assertEquals(1, result.totalCardsCount)
        assertEquals(1, result.totalOperationsCount)
    }

    @Test
    fun testExplicitShowAllModeSumsAllDatesAccurately() {
        val state = SalesUiState(
            fromDate = "2026-12-05",
            toDate = "2026-12-05",
            isShowAllMode = true,
            allLogs = sampleLogs
        )

        val result = recalculateSalesState(state)
        assertTrue(result.isShowAllMode)
        assertEquals(4, result.visibleLogs.size)
        assertEquals(18440.0, result.totalAmount, 0.001)
        assertEquals(75, result.totalCardsCount)
        assertEquals(4, result.totalOperationsCount)
    }

    @Test
    fun testStrictLocalTimezoneBoundariesExcludeAdjacentDaysAndInvalidDates() {
        val tz = TimeZone.getTimeZone("Asia/Riyadh")
        val logs = listOf(
            // 1ms before 2026-12-08 00:00:00.000 -> MUST BE EXCLUDED
            PrintSalesLogEntity(
                id = 10L,
                cardUsername = "prev-day-edge",
                packageName = "100",
                cardsCount = 1,
                unitPrice = 100.0,
                totalAmount = 100.0,
                connectionVlan = "VLAN-10",
                operationType = SaleOperationType.DIRECT_SALE,
                dateKey = "",
                createdAt = localMillis(tz, 2026, 12, 7, 23, 59, 59, 999)
            ),
            // Exact start of day 2026-12-08 00:00:00.000 -> MUST BE INCLUDED
            PrintSalesLogEntity(
                id = 11L,
                cardUsername = "day-start",
                packageName = "180",
                cardsCount = 1,
                unitPrice = 180.0,
                totalAmount = 180.0,
                connectionVlan = "VLAN-20",
                operationType = SaleOperationType.DIRECT_SALE,
                dateKey = "",
                createdAt = localMillis(tz, 2026, 12, 8, 0, 0, 0, 0)
            ),
            // Midday on 2026-12-08 with explicit dateKey -> MUST BE INCLUDED
            PrintSalesLogEntity(
                id = 12L,
                cardUsername = "day-mid",
                packageName = "250",
                cardsCount = 2,
                unitPrice = 250.0,
                totalAmount = 500.0,
                connectionVlan = "VLAN-30",
                operationType = SaleOperationType.PRINT_SALE,
                dateKey = "2026/12/08",
                createdAt = localMillis(tz, 2026, 12, 8, 14, 30, 0, 0)
            ),
            // Exact end of day 2026-12-08 23:59:59.999 -> MUST BE INCLUDED
            PrintSalesLogEntity(
                id = 13L,
                cardUsername = "day-end",
                packageName = "80",
                cardsCount = 1,
                unitPrice = 80.0,
                totalAmount = 80.0,
                connectionVlan = "VLAN-20",
                operationType = SaleOperationType.DIRECT_SALE,
                dateKey = "",
                createdAt = localMillis(tz, 2026, 12, 8, 23, 59, 59, 999)
            ),
            // 1ms after 2026-12-08 23:59:59.999 -> MUST BE EXCLUDED
            PrintSalesLogEntity(
                id = 14L,
                cardUsername = "next-day-edge",
                packageName = "500",
                cardsCount = 1,
                unitPrice = 500.0,
                totalAmount = 500.0,
                connectionVlan = "VLAN-40",
                operationType = SaleOperationType.DIRECT_SALE,
                dateKey = "",
                createdAt = localMillis(tz, 2026, 12, 9, 0, 0, 0, 0)
            ),
            // Invalid sentinel dateKey with today's createdAt -> MUST BE EXCLUDED
            PrintSalesLogEntity(
                id = 15L,
                cardUsername = "bad-date-record",
                packageName = "1000",
                cardsCount = 5,
                unitPrice = 1000.0,
                totalAmount = 5000.0,
                operationType = SaleOperationType.DIRECT_SALE,
                dateKey = "never",
                createdAt = localMillis(tz, 2026, 12, 8, 12, 0, 0, 0)
            ),
            // Impossible calendar date -> MUST BE EXCLUDED
            PrintSalesLogEntity(
                id = 16L,
                cardUsername = "impossible-date",
                packageName = "1000",
                cardsCount = 1,
                unitPrice = 1000.0,
                totalAmount = 1000.0,
                operationType = SaleOperationType.DIRECT_SALE,
                dateKey = "2026-02-31",
                createdAt = localMillis(tz, 2026, 12, 8, 12, 0, 0, 0)
            )
        )

        val result = recalculateSalesState(
            state = SalesUiState(
                fromDate = "2026/12/08",
                toDate = "2026/12/08",
                isShowAllMode = false,
                allLogs = logs
            ),
            timeZone = tz
        )

        assertEquals("2026-12-08", result.fromDate)
        assertEquals("2026-12-08", result.toDate)
        assertEquals(listOf(11L, 12L, 13L), result.visibleLogs.map { it.id })
        assertEquals(result.visibleLogs.sumOf { it.totalAmount }, result.totalAmount, 0.001)
        assertEquals(result.visibleLogs.sumOf { it.cardsCount }, result.totalCardsCount)
        assertEquals(760.0, result.totalAmount, 0.001)
        assertEquals(4, result.totalCardsCount)
        assertFalse(
            "Out-of-range VLANs must not leak into active filter dropdown",
            result.availableFilters.any { it.value == "VLAN-10" || it.value == "VLAN-40" }
        )
    }

    @Test
    fun testUndatedConsumedCardFallbackNeverLeaksIntoSelectedDateRange() {
        val tz = TimeZone.getTimeZone("Asia/Riyadh")
        val logs = listOf(
            // Undated historical consumed-card fallback (dateKey = "", createdAt = 0L)
            PrintSalesLogEntity(
                id = 20L,
                cardUsername = "كروت مستهلكة • 200",
                packageName = "200",
                cardsCount = 450,
                unitPrice = 200.0,
                totalAmount = 90000.0,
                operationType = SaleOperationType.DIRECT_SALE,
                dateKey = "",
                createdAt = 0L
            ),
            // Real sale on 2026-12-08
            PrintSalesLogEntity(
                id = 21L,
                cardUsername = "card-real-today",
                packageName = "180",
                cardsCount = 1,
                unitPrice = 180.0,
                totalAmount = 180.0,
                connectionVlan = "AP-12 (VLAN 12)",
                operationType = SaleOperationType.DIRECT_SALE,
                dateKey = "2026-12-08",
                createdAt = localMillis(tz, 2026, 12, 8, 9, 15, 0)
            )
        )

        val dayOnly = recalculateSalesState(
            state = SalesUiState(
                fromDate = "2026/12/08",
                toDate = "2026/12/08",
                isShowAllMode = false,
                allLogs = logs
            ),
            timeZone = tz
        )
        assertEquals(listOf(21L), dayOnly.visibleLogs.map { it.id })
        assertEquals(1, dayOnly.totalCardsCount)
        assertEquals(180.0, dayOnly.totalAmount, 0.001)

        val showAll = recalculateSalesState(
            state = dayOnly.copy(isShowAllMode = true),
            timeZone = tz
        )
        assertEquals(2, showAll.visibleLogs.size)
        assertEquals(451, showAll.totalCardsCount)
        assertEquals(90180.0, showAll.totalAmount, 0.001)
    }

    @Test
    fun testExactParityAcrossDateChangesPackageFilterAndSearchQuery() {
        val tz = TimeZone.getTimeZone("Asia/Riyadh")
        val logs = listOf(
            PrintSalesLogEntity(
                id = 31L,
                cardUsername = "user-d7-a",
                packageName = "100",
                cardsCount = 1,
                unitPrice = 100.0,
                totalAmount = 100.0,
                connectionVlan = "VLAN-1",
                operationType = SaleOperationType.DIRECT_SALE,
                dateKey = "2026-12-07",
                createdAt = localMillis(tz, 2026, 12, 7, 10, 0, 0)
            ),
            PrintSalesLogEntity(
                id = 32L,
                cardUsername = "user-d8-a",
                packageName = "250",
                cardsCount = 3,
                unitPrice = 250.0,
                totalAmount = 750.0,
                connectionVlan = "VLAN-1",
                operationType = SaleOperationType.DIRECT_SALE,
                dateKey = "2026-12-08",
                createdAt = localMillis(tz, 2026, 12, 8, 11, 0, 0)
            ),
            PrintSalesLogEntity(
                id = 33L,
                cardUsername = "user-d8-b",
                packageName = "100",
                cardsCount = 2,
                unitPrice = 100.0,
                totalAmount = 200.0,
                connectionVlan = "VLAN-2",
                operationType = SaleOperationType.DIRECT_SALE,
                dateKey = "2026-12-08",
                createdAt = localMillis(tz, 2026, 12, 8, 16, 0, 0)
            ),
            PrintSalesLogEntity(
                id = 34L,
                cardUsername = "user-d9-a",
                packageName = "500",
                cardsCount = 1,
                unitPrice = 500.0,
                totalAmount = 500.0,
                connectionVlan = "VLAN-3",
                operationType = SaleOperationType.DIRECT_SALE,
                dateKey = "2026-12-09",
                createdAt = localMillis(tz, 2026, 12, 9, 8, 0, 0)
            )
        )

        // 1. Single day 2026-12-08 with ALL
        val day8All = recalculateSalesState(
            SalesUiState(fromDate = "2026-12-08", toDate = "2026-12-08", allLogs = logs),
            timeZone = tz
        )
        assertEquals(listOf(32L, 33L), day8All.visibleLogs.map { it.id })
        assertEquals(5, day8All.totalCardsCount)
        assertEquals(950.0, day8All.totalAmount, 0.001)

        // 2. Package filter on 2026-12-08
        val day8Pkg = recalculateSalesState(
            day8All.copy(selectedFilter = SalesFilterOption(SalesFilterKind.PACKAGE, "250", "250")),
            timeZone = tz
        )
        assertEquals(listOf(32L), day8Pkg.visibleLogs.map { it.id })
        assertEquals(3, day8Pkg.totalCardsCount)
        assertEquals(750.0, day8Pkg.totalAmount, 0.001)

        // 3. Search query narrows visible list, count, and amount identically
        val day8Search = recalculateSalesState(
            day8All.copy(searchQuery = "d8-b"),
            timeZone = tz
        )
        assertEquals(listOf(33L), day8Search.visibleLogs.map { it.id })
        assertEquals(2, day8Search.totalCardsCount)
        assertEquals(200.0, day8Search.totalAmount, 0.001)

        // 4. Changing date to empty day resets totals & stale filter cleanly
        val emptyDay = recalculateSalesState(
            day8Pkg.copy(fromDate = "2026-12-10", toDate = "2026-12-10"),
            timeZone = tz
        )
        assertTrue(emptyDay.visibleLogs.isEmpty())
        assertEquals(0, emptyDay.totalCardsCount)
        assertEquals(0.0, emptyDay.totalAmount, 0.001)
        assertEquals(SalesFilterOption.ALL, emptyDay.selectedFilter)
        assertEquals(listOf(SalesFilterOption.ALL), emptyDay.availableFilters)
    }

    @Test
    fun testUnpaddedArabicDigitsAndReversedDateRangeNormalizeCleanly() {
        val tz = TimeZone.getTimeZone("Asia/Riyadh")
        assertEquals("2026-12-08", DateTimeUtils.canonicalDateKey("2026/12/8"))
        assertEquals("2026-12-08", DateTimeUtils.canonicalDateKey("٢٠٢٦/١٢/٠٨"))
        assertNull(DateTimeUtils.canonicalDateKey("2026-02-30"))
        assertNull(DateTimeUtils.canonicalDateKey("never"))

        val logs = listOf(
            PrintSalesLogEntity(
                id = 41L,
                cardUsername = "c-unpadded",
                packageName = "150",
                cardsCount = 1,
                unitPrice = 150.0,
                totalAmount = 150.0,
                operationType = SaleOperationType.DIRECT_SALE,
                dateKey = "2026/12/8",
                createdAt = localMillis(tz, 2026, 12, 8, 12, 0, 0)
            )
        )

        val result = recalculateSalesState(
            SalesUiState(
                fromDate = "٢٠٢٦/١٢/٠٩",
                toDate = "2026/12/7",
                isShowAllMode = false,
                allLogs = logs
            ),
            timeZone = tz
        )
        assertEquals("2026-12-07", result.fromDate)
        assertEquals("2026-12-09", result.toDate)
        assertEquals(1, result.totalCardsCount)
        assertEquals(150.0, result.totalAmount, 0.001)
    }

    @Test
    fun testRouterOsDateParsingHandlesAllV6AndV7TimestampFormats() {
        val refToday = "2026-12-05"

        // Time-only shorthand used by RouterOS for today's events
        assertEquals("2026-12-05", MikrotikSyncManager.parseMikrotikDateKey("18:24:05", refToday))
        assertEquals("2026-12-05", MikrotikSyncManager.parseMikrotikDateKey("6:05:12", refToday))
        assertNotNull(MikrotikSyncManager.parseMikrotikTimestampMillis("18:24:05", refToday))

        // Standard RouterOS v6 MMM/dd/yyyy & yearless MMM/dd
        assertEquals("2026-12-05", MikrotikSyncManager.parseMikrotikDateKey("dec/05/2026 18:24:05", refToday))
        assertEquals("2026-12-05", MikrotikSyncManager.parseMikrotikDateKey("Dec/5/2026", refToday))
        assertEquals("2026-12-05", MikrotikSyncManager.parseMikrotikDateKey("dec-05-2026 09:10:00", refToday))
        assertEquals("2026-12-05", MikrotikSyncManager.parseMikrotikDateKey("05/dec/2026 09:10:00", refToday))
        assertEquals("2026-12-05", MikrotikSyncManager.parseMikrotikDateKey("dec/05 18:24:05", refToday))

        // RouterOS v7 ISO & slash-ISO
        assertEquals("2026-12-05", MikrotikSyncManager.parseMikrotikDateKey("2026-12-05 18:24:05", refToday))
        assertEquals("2026-12-05", MikrotikSyncManager.parseMikrotikDateKey("2026-12-05T18:24:05", refToday))
        assertEquals("2026-12-05", MikrotikSyncManager.parseMikrotikDateKey("2026/12/05 18:24:05", refToday))

        // Non-date sentinels
        assertNull(MikrotikSyncManager.parseMikrotikDateKey("never", refToday))
        assertNull(MikrotikSyncManager.parseMikrotikDateKey("", refToday))
        assertNull(MikrotikSyncManager.parseMikrotikDateKey("-", refToday))

        // Reverse formatting for RouterOS v6 targeted from-time queries
        assertEquals("dec/05/2026", MikrotikSyncManager.formatRouterOsV6Date("2026-12-05"))
        assertEquals("jan/01/2026", MikrotikSyncManager.formatRouterOsV6Date("2026/01/01"))
    }
}
