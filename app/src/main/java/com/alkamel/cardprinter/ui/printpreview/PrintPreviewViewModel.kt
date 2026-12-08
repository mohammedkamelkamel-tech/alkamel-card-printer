package com.alkamel.cardprinter.ui.printpreview

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alkamel.cardprinter.data.local.entity.CardEntity
import com.alkamel.cardprinter.data.local.entity.CardTemplateEntity
import com.alkamel.cardprinter.data.local.entity.PrintSalesLogEntity
import com.alkamel.cardprinter.data.local.model.PrintMethod
import com.alkamel.cardprinter.data.local.model.SaleOperationType
import com.alkamel.cardprinter.data.local.util.DateTimeUtils
import com.alkamel.cardprinter.data.preferences.AppPreferencesManager
import com.alkamel.cardprinter.data.preferences.AppSettingsState
import com.alkamel.cardprinter.data.printing.CardBitmapRenderer
import com.alkamel.cardprinter.data.printing.CardLayoutMetrics
import com.alkamel.cardprinter.data.printing.PdfPrintEngine
import com.alkamel.cardprinter.data.printing.PdfResult
import com.alkamel.cardprinter.data.repository.CardPrinterRepository
import com.alkamel.cardprinter.data.session.LocalSessionHolder
import com.alkamel.cardprinter.data.session.PrintQueueHolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

data class PrintPreviewUiState(
    val cardsToPrint: List<CardEntity> = emptyList(),
    val templates: List<CardTemplateEntity> = emptyList(),
    val activeTemplate: CardTemplateEntity = CardLayoutMetrics.sanitize(CardTemplateEntity(name = "قالب الكامل A4")),
    val recipientStoreName: String = "",
    val previewPdfFileName: String = PdfPrintEngine.buildPrintPdfFileName(storeName = null),
    val settings: AppSettingsState = AppSettingsState(),
    val currentPageIndex: Int = 0,
    val totalPages: Int = 1,
    val previewPageBitmap: Bitmap? = null,
    val isRenderingPreview: Boolean = false,
    val isGeneratingPdf: Boolean = false,
    val pdfCurrentPage: Int = 0,
    val pdfTotalPages: Int = 0,
    val lastGeneratedPdfFile: File? = null,
    val lastSavedPdfLabel: String? = null,
    val showFullZoomPreview: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class PrintPreviewViewModel(
    private val repository: CardPrinterRepository,
    private val preferencesManager: AppPreferencesManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(PrintPreviewUiState())
    val uiState: StateFlow<PrintPreviewUiState> = _uiState.asStateFlow()

    private var userManuallyPickedTemplateId: Long? = null
    private var userManuallyEditedStoreName: Boolean = false
    private var previewRenderJob: Job? = null
    private var pdfGenerationJob: Job? = null

    init {
        viewModelScope.launch {
            combine(
                PrintQueueHolder.queue,
                repository.observeAllTemplates(),
                repository.observeAllCards(),
                preferencesManager.settingsFlow
            ) { queue, templates, allCards, settings ->
                QueueSnapshot(queue.cards, queue.template, queue.recipientStoreName, templates, allCards, settings)
            }.collect { snap ->
                val effectiveCards = if (snap.queuedCards.isNotEmpty()) {
                    snap.queuedCards
                } else {
                    snap.allCards.filter { !it.isPrinted }.ifEmpty { snap.allCards.take(100) }
                }
                val batchPackageName = effectiveCards.firstOrNull()?.packageName

                var nextState: PrintPreviewUiState? = null
                _uiState.update { current ->
                    val manualSelection = userManuallyPickedTemplateId?.let { id ->
                        snap.templates.firstOrNull { it.id == id }
                    }
                    val matchedByPackage = CardLayoutMetrics.selectBestTemplateForPackage(
                        templates = snap.templates,
                        packageName = batchPackageName
                    )
                    val freshQueued = snap.queuedTemplate?.let { qt ->
                        snap.templates.firstOrNull { it.id == qt.id } ?: qt
                    }
                    val chosenTemplate = CardLayoutMetrics.sanitize(
                        manualSelection
                            ?: matchedByPackage
                            ?: freshQueued
                            ?: current.activeTemplate
                    )

                    val resolvedStore = if (userManuallyEditedStoreName) {
                        current.recipientStoreName
                    } else {
                        snap.queuedStoreName.ifBlank { current.recipientStoreName }
                    }
                    val fallbackLabel = resolveFallbackLabel(effectiveCards, chosenTemplate)
                    val previewName = PdfPrintEngine.buildPrintPdfFileName(
                        storeName = resolvedStore,
                        fallbackPackageOrTemplate = fallbackLabel,
                        includeTime = false
                    )

                    val perPage = (chosenTemplate.columnsPerPage.coerceIn(1, 6) * chosenTemplate.rowsPerPage.coerceIn(1, 30)).coerceAtLeast(1)
                    val pages = ceil(maxOf(1, effectiveCards.size).toDouble() / perPage).toInt()
                    val clampedPage = current.currentPageIndex.coerceIn(0, (pages - 1).coerceAtLeast(0))
                    val updated = current.copy(
                        cardsToPrint = effectiveCards,
                        templates = snap.templates,
                        activeTemplate = chosenTemplate,
                        recipientStoreName = resolvedStore,
                        previewPdfFileName = previewName,
                        settings = snap.settings,
                        totalPages = pages,
                        currentPageIndex = clampedPage
                    )
                    nextState = updated
                    updated
                }
                nextState?.let { scheduleA4PreviewRender(it) }
            }
        }
    }

    fun onRecipientStoreNameChange(value: String) {
        userManuallyEditedStoreName = true
        val cleaned = value.take(60)
        var nextState: PrintPreviewUiState? = null
        _uiState.update { current ->
            val fallbackLabel = resolveFallbackLabel(current.cardsToPrint, current.activeTemplate)
            val previewName = PdfPrintEngine.buildPrintPdfFileName(
                storeName = cleaned,
                fallbackPackageOrTemplate = fallbackLabel,
                includeTime = false
            )
            val updated = current.copy(
                recipientStoreName = cleaned,
                previewPdfFileName = previewName
            )
            nextState = updated
            updated
        }
        nextState?.let { scheduleA4PreviewRender(it) }
    }

    fun currentPrintJobName(): String {
        val state = _uiState.value
        val fallbackLabel = resolveFallbackLabel(state.cardsToPrint, state.activeTemplate)
        return PdfPrintEngine.buildPrintPdfFileName(
            storeName = state.recipientStoreName,
            fallbackPackageOrTemplate = fallbackLabel,
            includeTime = false
        ).removeSuffix(".pdf")
    }

    fun selectTemplate(template: CardTemplateEntity) {
        val safe = CardLayoutMetrics.sanitize(template)
        userManuallyPickedTemplateId = safe.id
        var nextState: PrintPreviewUiState? = null
        _uiState.update { current ->
            val perPage = (safe.columnsPerPage.coerceIn(1, 6) * safe.rowsPerPage.coerceIn(1, 30)).coerceAtLeast(1)
            val pages = ceil(maxOf(1, current.cardsToPrint.size).toDouble() / perPage).toInt()
            val fallbackLabel = resolveFallbackLabel(current.cardsToPrint, safe)
            val previewName = PdfPrintEngine.buildPrintPdfFileName(
                storeName = current.recipientStoreName,
                fallbackPackageOrTemplate = fallbackLabel,
                includeTime = false
            )
            val updated = current.copy(
                activeTemplate = safe,
                previewPdfFileName = previewName,
                totalPages = pages,
                currentPageIndex = 0
            )
            nextState = updated
            updated
        }
        nextState?.let { scheduleA4PreviewRender(it) }
    }

    fun nextPage() {
        var nextState: PrintPreviewUiState? = null
        _uiState.update {
            if (it.currentPageIndex + 1 < it.totalPages) {
                val updated = it.copy(currentPageIndex = it.currentPageIndex + 1)
                nextState = updated
                updated
            } else it
        }
        nextState?.let { scheduleA4PreviewRender(it) }
    }

    fun previousPage() {
        var nextState: PrintPreviewUiState? = null
        _uiState.update {
            if (it.currentPageIndex > 0) {
                val updated = it.copy(currentPageIndex = it.currentPageIndex - 1)
                nextState = updated
                updated
            } else it
        }
        nextState?.let { scheduleA4PreviewRender(it) }
    }

    fun clearMessages() = _uiState.update { it.copy(statusMessage = null, errorMessage = null) }

    fun openFullZoomPreview() = _uiState.update { it.copy(showFullZoomPreview = true) }

    fun closeFullZoomPreview() = _uiState.update { it.copy(showFullZoomPreview = false) }

    private fun resolveFallbackLabel(cards: List<CardEntity>, template: CardTemplateEntity): String {
        val cardPkg = cards.firstOrNull()?.packageName?.trim().orEmpty()
        if (cardPkg.isNotBlank() && cardPkg != "الكل") return cardPkg
        val tplPkg = template.packageName.trim()
        if (tplPkg.isNotBlank() && tplPkg != "الكل") return tplPkg
        val tplName = template.name.trim()
        if (tplName.isNotBlank()) return tplName
        return PdfPrintEngine.DEFAULT_FALLBACK_FILE_BASE
    }

    /**
     * Renders the exact ISO A4 page preview using the identical CardBitmapRenderer.renderA4PageBitmap
     * engine used by PdfPrintEngine so on-screen preview and exported PDF match 100%.
     */
    private fun scheduleA4PreviewRender(state: PrintPreviewUiState) {
        previewRenderJob?.cancel()
        if (state.cardsToPrint.isEmpty()) {
            _uiState.update { it.copy(previewPageBitmap = null, isRenderingPreview = false) }
            return
        }
        previewRenderJob = viewModelScope.launch {
            _uiState.update { it.copy(isRenderingPreview = true) }
            try {
                val rendered = withContext(Dispatchers.Default) {
                    val tpl = CardLayoutMetrics.sanitize(state.activeTemplate)
                    val cols = tpl.columnsPerPage.coerceIn(1, 6)
                    val rows = tpl.rowsPerPage.coerceIn(1, 30)
                    val perPage = (cols * rows).coerceAtLeast(1)
                    val startIdx = state.currentPageIndex * perPage
                    val slice = if (startIdx >= state.cardsToPrint.size) {
                        emptyList()
                    } else {
                        state.cardsToPrint.subList(startIdx, minOf(startIdx + perPage, state.cardsToPrint.size))
                    }
                    val dateStr = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date())
                    val storeSuffix = state.recipientStoreName.trim().takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                    val pkgSuffix = if (tpl.packageName == "الكل") "" else " • ${tpl.packageName}"
                    CardBitmapRenderer.renderA4PageBitmap(
                        cardsOnPage = slice,
                        template = tpl,
                        headerTitle = "الكامل-طباعة الكروت$storeSuffix • ${tpl.name}$pkgSuffix (${state.cardsToPrint.size} كرت)",
                        headerMeta = "A4 • صفحة ${state.currentPageIndex + 1}/${state.totalPages}  |  $dateStr",
                        showCutGuides = state.settings.showCutGuidesOnA4,
                        showPageHeader = state.settings.showHeaderOnA4,
                        pageWidthPx = 1428,
                        pageHeightPx = 2020
                    )
                }
                _uiState.update { it.copy(previewPageBitmap = rendered, isRenderingPreview = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(
                        isRenderingPreview = false,
                        errorMessage = "تعذر رسم معاينة صفحة A4 بسبب نقص الذاكرة."
                    )
                }
            }
        }
    }

    fun cancelPdfGeneration() {
        pdfGenerationJob?.cancel()
    }

    fun generateAndPrintA4(
        context: Context,
        launchDirectPrint: Boolean,
        onPdfReady: (File) -> Unit
    ) {
        val state = _uiState.value
        if (state.isGeneratingPdf) return
        if (state.cardsToPrint.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "لا توجد كروت جاهزة للطباعة.") }
            return
        }
        val safeTemplate = CardLayoutMetrics.sanitize(state.activeTemplate)
        val perPage = (safeTemplate.columnsPerPage.coerceIn(1, 6) * safeTemplate.rowsPerPage.coerceIn(1, 30)).coerceAtLeast(1)
        val estimatedPages = ceil(state.cardsToPrint.size.toDouble() / perPage).toInt().coerceAtLeast(1)
        val fallbackLabel = resolveFallbackLabel(state.cardsToPrint, safeTemplate)

        pdfGenerationJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isGeneratingPdf = true,
                    pdfCurrentPage = 0,
                    pdfTotalPages = estimatedPages,
                    errorMessage = null
                )
            }
            try {
                val result = PdfPrintEngine.generateCardsGridPdf(
                    context = context,
                    cards = state.cardsToPrint,
                    template = safeTemplate,
                    title = "الكامل-طباعة الكروت",
                    showCutGuides = state.settings.showCutGuidesOnA4,
                    showPageHeader = state.settings.showHeaderOnA4,
                    storeName = state.recipientStoreName.trim(),
                    fallbackLabel = fallbackLabel,
                    onProgress = { currentPage, totalPages ->
                        _uiState.update {
                            it.copy(
                                pdfCurrentPage = currentPage,
                                pdfTotalPages = totalPages
                            )
                        }
                    }
                )
                when (result) {
                    is PdfResult.Success -> {
                        markPrintedAndLogSale(
                            cards = state.cardsToPrint,
                            method = if (launchDirectPrint) PrintMethod.ANDROID_PRINT_A4 else PrintMethod.PDF_A4_GRID
                        )
                        _uiState.update {
                            it.copy(
                                isGeneratingPdf = false,
                                pdfCurrentPage = 0,
                                pdfTotalPages = 0,
                                lastGeneratedPdfFile = result.file,
                                statusMessage = "تم تجهيز ملف ${result.file.name} (${state.cardsToPrint.size} كرت • $estimatedPages صفحة) بنجاح."
                            )
                        }
                        onPdfReady(result.file)
                    }
                    is PdfResult.Error -> {
                        _uiState.update {
                            it.copy(
                                isGeneratingPdf = false,
                                pdfCurrentPage = 0,
                                pdfTotalPages = 0,
                                errorMessage = result.message
                            )
                        }
                    }
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        isGeneratingPdf = false,
                        pdfCurrentPage = 0,
                        pdfTotalPages = 0,
                        statusMessage = "تم إلغاء تجهيز ملف PDF."
                    )
                }
            } finally {
                pdfGenerationJob = null
            }
        }
    }

    /**
     * Generates the full multi-page A4 PDF, permanently saves it into device Downloads/AlkamelCards
     * named `{storeName}_{yyyy-MM-dd}.pdf`, and opens it immediately so the user can inspect or access it anytime.
     */
    fun generateSaveToDownloadsAndOpenA4(
        context: Context,
        onOpenPdfUri: (Uri) -> Unit
    ) {
        generateAndPrintA4(context = context, launchDirectPrint = false) { pdfFile ->
            val current = _uiState.value
            val fallbackLabel = resolveFallbackLabel(current.cardsToPrint, current.activeTemplate)
            viewModelScope.launch {
                val saveRes = PdfPrintEngine.savePdfToDeviceDownloads(
                    context = context,
                    sourcePdfFile = pdfFile,
                    storeName = current.recipientStoreName.trim(),
                    fallbackLabel = fallbackLabel
                )
                saveRes.onSuccess { saved ->
                    _uiState.update {
                        it.copy(
                            lastSavedPdfLabel = saved.locationLabel,
                            statusMessage = "تم حفظ الملف (${saved.displayName}) في الذاكرة وجاري فتحه للمعاينة."
                        )
                    }
                    onOpenPdfUri(saved.uri)
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "تعذر حفظ ملف PDF في الذاكرة.")
                    }
                }
            }
        }
    }

    private suspend fun markPrintedAndLogSale(cards: List<CardEntity>, method: PrintMethod) {
        val now = System.currentTimeMillis()
        val dateKey = DateTimeUtils.todayDateKey()
        val persistedIds = cards.map { it.id }.filter { it > 0L }
        if (persistedIds.isNotEmpty()) {
            repository.markCardsAsPrinted(persistedIds, now, dateKey)
        }
        val first = cards.first()
        val totalAmount = cards.sumOf { it.price }
        val totalCommission = cards.sumOf { it.commission }
        val account = first.serverAccount.ifBlank { LocalSessionHolder.activeSession.value?.username.orEmpty() }
        repository.recordSalesLog(
            PrintSalesLogEntity(
                cardUsername = if (cards.size == 1) first.username else "دفعة ${cards.size} كرت (${first.username})",
                packageName = first.packageName,
                cardsCount = cards.size,
                unitPrice = first.price,
                totalAmount = totalAmount,
                commissionTotal = totalCommission,
                serverAccount = account,
                downloadLabel = "0 MB",
                downloadMb = 0.0,
                printMethod = method,
                operationType = SaleOperationType.PRINT_SALE,
                dateKey = dateKey,
                createdAt = now
            )
        )
    }

    private data class QueueSnapshot(
        val queuedCards: List<CardEntity>,
        val queuedTemplate: CardTemplateEntity?,
        val queuedStoreName: String,
        val templates: List<CardTemplateEntity>,
        val allCards: List<CardEntity>,
        val settings: AppSettingsState
    )
}
