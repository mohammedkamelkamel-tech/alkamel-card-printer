package com.alkamel.cardprinter.data.printing

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import com.alkamel.cardprinter.data.local.entity.CardEntity
import com.alkamel.cardprinter.data.local.entity.CardTemplateEntity
import com.alkamel.cardprinter.data.local.entity.PrintSalesLogEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

sealed class PdfResult {
    data class Success(val file: File, val uri: Uri) : PdfResult()
    data class Error(val message: String) : PdfResult()
}

data class SavedPdfOutput(
    val uri: Uri,
    val displayName: String,
    val locationLabel: String
)

object PdfPrintEngine {

    private const val A4_W = CardLayoutMetrics.A4_PDF_WIDTH
    private const val A4_H = CardLayoutMetrics.A4_PDF_HEIGHT
    const val DEFAULT_FALLBACK_FILE_BASE = "يوزر_منجر"

    /**
     * Sanitizes a store, package, or template label into a clean filesystem-safe segment
     * preserving Arabic/Latin letters, digits, and hyphens while collapsing whitespace and
     * removing illegal filename characters (/, \, :, *, ?, ", <, >, |, etc.).
     */
    fun sanitizeFileNameSegment(raw: String?, maxLength: Int = 48): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return ""
        val sanitized = trimmed
            .replace(Regex("""[^\p{L}\p{N}-]+"""), "_")
            .replace(Regex("""_+"""), "_")
            .trim('_', '-')
        if (sanitized.isBlank()) return ""
        return sanitized.take(maxLength).trim('_', '-')
    }

    /**
     * Builds a clean print PDF filename starting with the grocery store / distributor name
     * followed by the print date (e.g. `بقالة_الأمل_2026-12-08.pdf`, or with time suffix
     * `بقالة_الأمل_2026-12-08_14-35-12.pdf` when needed to avoid collisions).
     * Falls back cleanly to package/template name or `يوزر_منجر` when no store name is specified.
     */
    fun buildPrintPdfFileName(
        storeName: String?,
        fallbackPackageOrTemplate: String? = null,
        printDateMillis: Long = System.currentTimeMillis(),
        includeTime: Boolean = false
    ): String {
        val safeStore = sanitizeFileNameSegment(storeName)
        val rawFallback = fallbackPackageOrTemplate?.trim().orEmpty()
        val safeFallback = if (rawFallback == "الكل") "" else sanitizeFileNameSegment(rawFallback)
        val base = when {
            safeStore.isNotBlank() -> safeStore
            safeFallback.isNotBlank() -> safeFallback
            else -> DEFAULT_FALLBACK_FILE_BASE
        }
        val date = Date(printDateMillis)
        val datePart = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(date)
        return if (includeTime) {
            val timePart = SimpleDateFormat("HH-mm-ss", Locale.US).format(date)
            "${base}_${datePart}_${timePart}.pdf"
        } else {
            "${base}_${datePart}.pdf"
        }
    }

    suspend fun generateCardsGridPdf(
        context: Context,
        cards: List<CardEntity>,
        template: CardTemplateEntity,
        title: String = "الكامل-طباعة الكروت",
        showCutGuides: Boolean = true,
        showPageHeader: Boolean = true,
        storeName: String? = null,
        fallbackLabel: String? = null,
        onProgress: (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> }
    ): PdfResult = withContext(Dispatchers.IO) {
        if (cards.isEmpty()) return@withContext PdfResult.Error("لا توجد كروت لتوليد ملف PDF A4.")
        val safeTemplate = CardLayoutMetrics.sanitize(template)
        val cols = safeTemplate.columnsPerPage.coerceIn(1, 6)
        val rows = safeTemplate.rowsPerPage.coerceIn(1, 30)
        val perPage = (cols * rows).coerceAtLeast(1)
        val pages = ceil(cards.size.toDouble() / perPage).toInt().coerceAtLeast(1)
        val doc = PdfDocument()
        val preloadedBg = CardBitmapRenderer.decodeBackgroundBitmap(safeTemplate)
        try {
            val nowMillis = System.currentTimeMillis()
            val dateStr = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date(nowMillis))
            val cleanStoreTitle = storeName?.trim().orEmpty()
            val storeSuffix = if (cleanStoreTitle.isNotBlank()) " • $cleanStoreTitle" else ""
            val pkgSuffix = if (safeTemplate.packageName == "الكل") "" else " • ${safeTemplate.packageName}"

            for (p in 0 until pages) {
                coroutineContext.ensureActive()
                onProgress(p + 1, pages)
                val page = doc.startPage(PdfDocument.PageInfo.Builder(A4_W, A4_H, p + 1).create())
                val slice = cards.subList(p * perPage, minOf((p + 1) * perPage, cards.size))
                CardBitmapRenderer.drawA4PageOnCanvas(
                    canvas = page.canvas,
                    pageWidth = A4_W.toFloat(),
                    pageHeight = A4_H.toFloat(),
                    cardsOnPage = slice,
                    template = safeTemplate,
                    headerTitle = "$title$storeSuffix • ${safeTemplate.name}$pkgSuffix (${cards.size} كرت)",
                    headerMeta = "A4 • صفحة ${p + 1}/$pages  |  $dateStr",
                    showCutGuides = showCutGuides,
                    showPageHeader = showPageHeader,
                    preloadedBackground = preloadedBg
                )
                doc.finishPage(page)
            }
            coroutineContext.ensureActive()
            val resolvedFallback = fallbackLabel?.takeIf { it.isNotBlank() && it != "الكل" }
                ?: cards.firstOrNull()?.packageName?.takeIf { it.isNotBlank() && it != "الكل" }
                ?: safeTemplate.packageName.takeIf { it.isNotBlank() && it != "الكل" }
                ?: safeTemplate.name
            saveNamedDocument(
                context = context,
                doc = doc,
                storeName = storeName,
                fallbackLabel = resolvedFallback,
                timestampMillis = nowMillis
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: OutOfMemoryError) {
            PdfResult.Error(
                "نفدت ذاكرة الجهاز أثناء توليد ملف PDF ($pages صفحة / ${cards.size} كرت). " +
                    "جرّب تقليل عدد الكروت في الدفعة أو تعطيل رمز QR أو استخدام صورة خلفية أصغر."
            )
        } catch (e: Throwable) {
            PdfResult.Error("تعذر توليد ملف PDF A4: ${e.localizedMessage ?: "خطأ غير متوقع"}")
        } finally {
            preloadedBg?.recycle()
            runCatching { doc.close() }
        }
    }

    suspend fun generateSalesReportPdf(
        context: Context,
        fromDateKey: String,
        toDateKey: String,
        logs: List<PrintSalesLogEntity>,
        totalAmount: Double,
        totalCards: Int,
        topPackage: String
    ): PdfResult = withContext(Dispatchers.IO) {
        val doc = PdfDocument()
        try {
            val reportW = 1240
            val reportH = 1754
            val rowsPerPage = 24
            val pages = ceil(maxOf(1, logs.size).toDouble() / rowsPerPage).toInt()
            val bannerPaint = Paint().apply { color = Color.parseColor("#111B2E") }
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE; textSize = 30f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); textAlign = Paint.Align.RIGHT
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#CBD5E1"); textSize = 19f; textAlign = Paint.Align.RIGHT
            }
            val headBg = Paint().apply { color = Color.parseColor("#1D4E89") }
            val headTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE; textSize = 19f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); textAlign = Paint.Align.RIGHT
            }
            val cellTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A"); textSize = 18f; textAlign = Paint.Align.RIGHT
            }
            val linePaint = Paint().apply { color = Color.parseColor("#CBD5E1"); strokeWidth = 1.2f }
            val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

            for (p in 0 until pages) {
                coroutineContext.ensureActive()
                val page = doc.startPage(PdfDocument.PageInfo.Builder(A4_W, A4_H, p + 1).create())
                val c = page.canvas
                c.save()
                c.scale(A4_W.toFloat() / reportW.toFloat(), A4_H.toFloat() / reportH.toFloat())
                c.drawColor(Color.WHITE)
                c.drawRect(0f, 0f, reportW.toFloat(), 145f, bannerPaint)
                c.drawText("الكامل-طباعة الكروت | تقرير المبيعات (A4)", reportW - 44f, 64f, titlePaint)
                c.drawText("الفترة: $fromDateKey إلى $toDateKey  •  صفحة ${p + 1}/$pages", reportW - 44f, 108f, subPaint)

                var y = 170f
                if (p == 0) {
                    c.drawRoundRect(RectF(40f, y, reportW - 40f, y + 96f), 14f, 14f, Paint().apply { color = Color.parseColor("#F1F5F9") })
                    val boldCell = Paint(cellTxt).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); textSize = 21f }
                    c.drawText("إجمالي المبيعات: ${totalAmount.toLong()} ريال", reportW - 64f, y + 40f, boldCell)
                    c.drawText("عدد الكروت: $totalCards كرت  |  الأكثر مبيعاً: $topPackage", reportW - 64f, y + 78f, cellTxt)
                    y += 120f
                }

                c.drawRect(40f, y, reportW - 40f, y + 46f, headBg)
                c.drawText("رقم الكرت / العملية", reportW - 54f, y + 30f, headTxt)
                c.drawText("الباقة", reportW - 350f, y + 30f, headTxt)
                c.drawText("السعر", reportW - 520f, y + 30f, headTxt)
                c.drawText("VLAN", reportW - 680f, y + 30f, headTxt)
                c.drawText("التحميل", reportW - 840f, y + 30f, headTxt)
                c.drawText("التاريخ", reportW - 1010f, y + 30f, headTxt)
                y += 48f

                val slice = if (logs.isEmpty()) emptyList() else logs.subList(p * rowsPerPage, minOf((p + 1) * rowsPerPage, logs.size))
                if (slice.isEmpty()) {
                    c.drawText("لا توجد عمليات مبيعات خلال الفترة المحددة.", reportW - 64f, y + 42f, cellTxt)
                } else {
                    slice.forEach { log ->
                        val rowY = y + 30f
                        val vlanOrFallback = log.connectionVlan.ifBlank { log.serverAccount.ifBlank { "-" } }
                        c.drawText(log.cardUsername.take(18), reportW - 54f, rowY, cellTxt)
                        c.drawText(log.packageName.take(12), reportW - 350f, rowY, cellTxt)
                        c.drawText("${log.totalAmount.toLong()}", reportW - 520f, rowY, cellTxt)
                        c.drawText(vlanOrFallback.take(14), reportW - 680f, rowY, cellTxt)
                        c.drawText(log.downloadLabel.ifBlank { "0 MB" }.take(10), reportW - 840f, rowY, cellTxt)
                        c.drawText(df.format(Date(log.createdAt)), reportW - 1010f, rowY, cellTxt)
                        y += 44f
                        c.drawLine(40f, y, reportW - 40f, y, linePaint)
                    }
                }
                c.restore()
                doc.finishPage(page)
            }
            coroutineContext.ensureActive()
            saveDocument(context, doc, "تقرير_المبيعات")
        } catch (e: CancellationException) {
            throw e
        } catch (_: OutOfMemoryError) {
            PdfResult.Error("نفدت ذاكرة الجهاز أثناء توليد تقرير المبيعات PDF. جرّب تقليص نطاق التواريخ.")
        } catch (e: Throwable) {
            PdfResult.Error("تعذر توليد تقرير PDF: ${e.localizedMessage ?: ""}")
        } finally {
            runCatching { doc.close() }
        }
    }

    fun printPdfWithAndroidPrintManager(
        context: Context,
        pdfFile: File,
        jobName: String = "الكامل-طباعة الكروت A4"
    ): Boolean {
        val activity = context.findActivity() ?: return false
        val printManager = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return false
        val attributes = PrintAttributes.Builder()
            .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
            .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .build()
        val cleanJobName = jobName.trim().ifBlank { "الكامل-طباعة الكروت A4" }
        printManager.print(cleanJobName, PdfFilePrintDocumentAdapter(pdfFile, cleanJobName), attributes)
        return true
    }

    fun createSharePdfIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            "مشاركة ملف PDF (A4)"
        )
    }

    fun createOpenPdfIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return createOpenPdfUriIntent(uri)
    }

    fun createOpenPdfUriIntent(uri: Uri): Intent {
        return Intent.createChooser(
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            "فتح ملف PDF (A4)"
        )
    }

    /**
     * Permanently saves [sourcePdfFile] into device storage (`Downloads/AlkamelCards` on Android 10+,
     * or app external Downloads folder on Android 7-9 without needing legacy storage permissions)
     * named `{storeName}_{yyyy-MM-dd}.pdf` (appending time automatically if a file with the same
     * name already exists to prevent overwriting), and returns a directly openable content Uri.
     */
    suspend fun savePdfToDeviceDownloads(
        context: Context,
        sourcePdfFile: File,
        desiredNamePrefix: String = DEFAULT_FALLBACK_FILE_BASE,
        storeName: String? = null,
        fallbackLabel: String? = null
    ): Result<SavedPdfOutput> = withContext(Dispatchers.IO) {
        try {
            if (!sourcePdfFile.exists() || sourcePdfFile.length() <= 0L) {
                return@withContext Result.failure(IllegalStateException("ملف PDF غير موجود للحفظ."))
            }
            val nowMillis = System.currentTimeMillis()
            val effectiveFallback = fallbackLabel?.takeIf { it.isNotBlank() && it != "الكل" }
                ?: desiredNamePrefix.takeIf { it.isNotBlank() && it != "alkamel_a4_cards" }
            val primaryName = buildPrintPdfFileName(
                storeName = storeName,
                fallbackPackageOrTemplate = effectiveFallback,
                printDateMillis = nowMillis,
                includeTime = false
            )
            val uniqueWithTimeName = buildPrintPdfFileName(
                storeName = storeName,
                fallbackPackageOrTemplate = effectiveFallback,
                printDateMillis = nowMillis,
                includeTime = true
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val targetRelativePath = "${Environment.DIRECTORY_DOWNLOADS}/AlkamelCards"
                val fileName = if (mediaStoreDownloadExists(resolver, primaryName, targetRelativePath)) {
                    uniqueWithTimeName
                } else {
                    primaryName
                }
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                    put(MediaStore.Downloads.RELATIVE_PATH, targetRelativePath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext Result.failure(IllegalStateException("تعذر إنشاء ملف PDF داخل مجلد التنزيلات."))
                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        FileInputStream(sourcePdfFile).use { inp ->
                            inp.copyTo(out)
                            out.flush()
                        }
                    } ?: throw IllegalStateException("تعذر الكتابة إلى ملف التنزيلات.")
                    val doneValues = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    resolver.update(itemUri, doneValues, null, null)
                    Result.success(
                        SavedPdfOutput(
                            uri = itemUri,
                            displayName = fileName,
                            locationLabel = "Downloads/AlkamelCards/$fileName"
                        )
                    )
                } catch (e: Throwable) {
                    runCatching { resolver.delete(itemUri, null, null) }
                    if (e is CancellationException) throw e
                    Result.failure(e)
                }
            } else {
                val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: File(context.cacheDir, "pdfs")
                val targetDir = File(baseDir, "AlkamelCards").apply { mkdirs() }
                val primaryFile = File(targetDir, primaryName)
                val destFile = if (primaryFile.exists()) File(targetDir, uniqueWithTimeName) else primaryFile
                FileInputStream(sourcePdfFile).use { inp ->
                    FileOutputStream(destFile).use { out ->
                        inp.copyTo(out)
                        out.flush()
                    }
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", destFile)
                Result.success(
                    SavedPdfOutput(
                        uri = uri,
                        displayName = destFile.name,
                        locationLabel = destFile.name
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private fun mediaStoreDownloadExists(
        resolver: android.content.ContentResolver,
        displayName: String,
        relativePath: String
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return runCatching {
            val selection = "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
            val args = arrayOf(displayName, "$relativePath%")
            resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Downloads._ID),
                selection,
                args,
                null
            )?.use { cursor ->
                cursor.moveToFirst()
            } ?: false
        }.getOrDefault(false)
    }

    private fun saveNamedDocument(
        context: Context,
        doc: PdfDocument,
        storeName: String?,
        fallbackLabel: String?,
        timestampMillis: Long
    ): PdfResult {
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val primaryName = buildPrintPdfFileName(
            storeName = storeName,
            fallbackPackageOrTemplate = fallbackLabel,
            printDateMillis = timestampMillis,
            includeTime = false
        )
        val candidate = File(dir, primaryName)
        val file = if (candidate.exists()) {
            val timedName = buildPrintPdfFileName(
                storeName = storeName,
                fallbackPackageOrTemplate = fallbackLabel,
                printDateMillis = timestampMillis,
                includeTime = true
            )
            File(dir, timedName)
        } else {
            candidate
        }
        FileOutputStream(file).use { doc.writeTo(it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return PdfResult.Success(file, uri)
    }

    private fun saveDocument(context: Context, doc: PdfDocument, prefix: String): PdfResult {
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val fileName = buildPrintPdfFileName(
            storeName = null,
            fallbackPackageOrTemplate = prefix,
            printDateMillis = System.currentTimeMillis(),
            includeTime = true
        )
        val file = File(dir, fileName)
        FileOutputStream(file).use { doc.writeTo(it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return PdfResult.Success(file, uri)
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    private class PdfFilePrintDocumentAdapter(
        private val file: File,
        private val documentName: String
    ) : PrintDocumentAdapter() {

        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes?,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback?,
            extras: Bundle?
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback?.onLayoutCancelled()
                return
            }
            val info = PrintDocumentInfo.Builder(documentName)
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                .build()
            callback?.onLayoutFinished(info, true)
        }

        override fun onWrite(
            pages: Array<out PageRange>?,
            destination: ParcelFileDescriptor?,
            cancellationSignal: CancellationSignal?,
            callback: WriteResultCallback?
        ) {
            if (destination == null || !file.exists()) {
                callback?.onWriteFailed("تعذر قراءة ملف PDF للطباعة.")
                return
            }
            try {
                FileInputStream(file).use { input ->
                    FileOutputStream(destination.fileDescriptor).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } > 0) {
                            if (cancellationSignal?.isCanceled == true) {
                                callback?.onWriteCancelled()
                                return
                            }
                            output.write(buffer, 0, bytesRead)
                        }
                        output.flush()
                    }
                }
                callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback?.onWriteFailed(e.localizedMessage ?: "فشلت الطباعة")
            }
        }
    }
}
