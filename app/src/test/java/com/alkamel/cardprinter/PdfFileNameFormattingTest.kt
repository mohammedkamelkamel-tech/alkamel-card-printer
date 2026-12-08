package com.alkamel.cardprinter

import com.alkamel.cardprinter.data.printing.PdfPrintEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class PdfFileNameFormattingTest {

    private fun sampleMillis(year: Int, month1Based: Int, day: Int, hour: Int, minute: Int, second: Int): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.YEAR, year)
        cal.set(Calendar.MONTH, month1Based - 1)
        cal.set(Calendar.DAY_OF_MONTH, day)
        cal.set(Calendar.HOUR_OF_DAY, hour)
        cal.set(Calendar.MINUTE, minute)
        cal.set(Calendar.SECOND, second)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    @Test
    fun buildPrintPdfFileName_withArabicStoreName_startsWithSanitizedStoreAndDate() {
        val ts = sampleMillis(2026, 12, 8, 14, 35, 12)
        val fileName = PdfPrintEngine.buildPrintPdfFileName(
            storeName = "  بقالة   البركة / فرع 1  ",
            fallbackPackageOrTemplate = "باقة 200",
            printDateMillis = ts,
            includeTime = false
        )
        assertEquals("بقالة_البركة_فرع_1_2026-12-08.pdf", fileName)
    }

    @Test
    fun buildPrintPdfFileName_withIncludeTime_appendsTimeSuffixToAvoidCollision() {
        val ts = sampleMillis(2026, 12, 8, 9, 5, 4)
        val fileName = PdfPrintEngine.buildPrintPdfFileName(
            storeName = "بقالة الأمل",
            fallbackPackageOrTemplate = "180",
            printDateMillis = ts,
            includeTime = true
        )
        assertEquals("بقالة_الأمل_2026-12-08_09-05-04.pdf", fileName)
    }

    @Test
    fun buildPrintPdfFileName_whenStoreBlank_fallsBackToPackageOrTemplate() {
        val ts = sampleMillis(2026, 12, 8, 10, 0, 0)
        val fileName = PdfPrintEngine.buildPrintPdfFileName(
            storeName = "   ",
            fallbackPackageOrTemplate = "قالب 200 ريال",
            printDateMillis = ts,
            includeTime = false
        )
        assertEquals("قالب_200_ريال_2026-12-08.pdf", fileName)
    }

    @Test
    fun buildPrintPdfFileName_whenStoreBlankAndFallbackAllOrEmpty_usesUserManagerDefault() {
        val ts = sampleMillis(2026, 12, 8, 10, 0, 0)
        val fromAll = PdfPrintEngine.buildPrintPdfFileName(
            storeName = null,
            fallbackPackageOrTemplate = "الكل",
            printDateMillis = ts,
            includeTime = false
        )
        val fromEmpty = PdfPrintEngine.buildPrintPdfFileName(
            storeName = "///:::***",
            fallbackPackageOrTemplate = "",
            printDateMillis = ts,
            includeTime = false
        )
        assertEquals("يوزر_منجر_2026-12-08.pdf", fromAll)
        assertEquals("يوزر_منجر_2026-12-08.pdf", fromEmpty)
    }

    @Test
    fun sanitizeFileNameSegment_stripsIllegalFilesystemCharactersAndCapsLength() {
        val dirty = """بقالة:*?"<>|\/ النور   الكبرى___"""
        val cleaned = PdfPrintEngine.sanitizeFileNameSegment(dirty)
        assertEquals("بقالة_النور_الكبرى", cleaned)

        val longName = "أ".repeat(90)
        val capped = PdfPrintEngine.sanitizeFileNameSegment(longName, maxLength = 40)
        assertTrue(capped.length <= 40)
        assertEquals(40, capped.length)
    }
}
