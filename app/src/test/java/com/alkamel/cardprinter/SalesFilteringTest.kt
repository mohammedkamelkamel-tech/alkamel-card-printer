package com.alkamel.cardprinter

import com.alkamel.cardprinter.data.local.entity.PrintSalesLogEntity
import com.alkamel.cardprinter.data.local.model.SaleOperationType
import com.alkamel.cardprinter.data.mikrotik.MikrotikSyncManager
import com.alkamel.cardprinter.data.repository.buildComprehensiveSalesReport
import com.alkamel.cardprinter.ui.sales.SalesFilterKind
import com.alkamel.cardprinter.ui.sales.SalesFilterOption
import com.alkamel.cardprinter.ui.sales.SalesUiState
import com.alkamel.cardprinter.ui.sales.recalculateSalesState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SalesFilteringTest {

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
