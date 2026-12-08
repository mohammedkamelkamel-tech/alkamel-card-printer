package com.alkamel.cardprinter.ui.generation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alkamel.cardprinter.data.local.entity.CardPackageEntity
import com.alkamel.cardprinter.data.local.entity.CardTemplateEntity
import com.alkamel.cardprinter.data.local.model.CardCountsSummary
import com.alkamel.cardprinter.data.local.model.NetworkLoadType
import com.alkamel.cardprinter.data.mikrotik.MikrotikSyncManager
import com.alkamel.cardprinter.data.printing.CardLayoutMetrics
import com.alkamel.cardprinter.data.repository.CardPrinterRepository
import com.alkamel.cardprinter.data.session.ActiveSession
import com.alkamel.cardprinter.data.session.LocalSessionHolder
import com.alkamel.cardprinter.data.session.PrintQueueHolder
import com.alkamel.cardprinter.data.util.CardGenerationConfig
import com.alkamel.cardprinter.data.util.CardGeneratorEngine
import com.alkamel.cardprinter.data.util.GenerationCharset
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

class CardGenerationViewModel(
    private val repository: CardPrinterRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(CardGenerationUiState())
    val uiState: StateFlow<CardGenerationUiState> = _uiState.asStateFlow()

    private var serverPushJob: Job? = null

    init {
        viewModelScope.launch {
            combine(
                LocalSessionHolder.activeSession,
                repository.observeAllPackages(),
                repository.observeAllTemplates(),
                repository.observeCardCounts()
            ) { session, pkgs, templates, counts ->
                GenerationInputs(session, pkgs, templates, counts)
            }.collect { input ->
                val session = input.session
                val connected = session?.isConnectedToMikrotik == true
                val hostLabel = session?.takeIf { it.hostAddress.isNotBlank() }?.let { "${it.hostAddress}:${it.port}" }.orEmpty()

                _uiState.update { current ->
                    val needsInitialPkg = current.selectedPackageName.isBlank() && input.packages.isNotEmpty()
                    val firstPkg = input.packages.firstOrNull()
                    val updatedAccount = session?.username?.ifBlank { current.accountName } ?: current.accountName
                    if (needsInitialPkg && firstPkg != null) {
                        current.copy(
                            accountName = updatedAccount,
                            mikrotikHostLabel = hostLabel,
                            isConnectedToMikrotik = connected,
                            packages = input.packages,
                            templates = input.templates,
                            selectedPackageId = firstPkg.id,
                            selectedPackageName = firstPkg.name,
                            priceInput = if (firstPkg.price > 0) firstPkg.price.toLong().toString() else "",
                            commissionInput = if (firstPkg.commission > 0) firstPkg.commission.toLong().toString() else ""
                        )
                    } else {
                        current.copy(
                            accountName = updatedAccount,
                            mikrotikHostLabel = hostLabel,
                            isConnectedToMikrotik = connected,
                            packages = input.packages,
                            templates = input.templates
                        )
                    }
                }
            }
        }
    }

    fun onAccountChange(value: String) = _uiState.update { it.copy(accountName = value) }
    fun onStoreNameChange(value: String) = _uiState.update { it.copy(storeNameInput = value.take(60)) }
    fun onCharsetChange(charset: GenerationCharset) = _uiState.update { it.copy(charset = charset) }
    fun onUsernameOnlyChange(usernameOnly: Boolean) = _uiState.update { it.copy(usernameOnly = usernameOnly) }
    fun onPackageNameManualChange(value: String) = _uiState.update { it.copy(selectedPackageName = value, selectedPackageId = null) }
    fun onPriceChange(value: String) = _uiState.update { it.copy(priceInput = value.filter { c -> c.isDigit() || c == '.' }) }
    fun onCountChange(value: String) {
        val digits = value.filter { c -> c.isDigit() }.take(5)
        val parsed = digits.toIntOrNull()
        val warning = when {
            parsed != null && parsed > CardGeneratorEngine.MAX_BATCH_SIZE ->
                "الحد الأقصى للدفعة الواحدة هو ${CardGeneratorEngine.MAX_BATCH_SIZE} كرت — سيتم ضبط العدد تلقائياً عند التوليد."
            parsed != null && parsed > 1000 ->
                "دفعة كبيرة ($parsed كرت): سيتم الرفع إلى يوزر منجر تلقائياً على دفعات آمنة مع إعادة اتصال تلقائي."
            else -> null
        }
        _uiState.update { it.copy(countInput = digits, countWarningMessage = warning) }
    }
    fun onUsernameLengthChange(value: String) = _uiState.update { it.copy(usernameLengthInput = value.filter { c -> c.isDigit() }.take(2)) }
    fun onPasswordLengthChange(value: String) = _uiState.update { it.copy(passwordLengthInput = value.filter { c -> c.isDigit() }.take(2)) }
    fun onCommissionChange(value: String) = _uiState.update { it.copy(commissionInput = value.filter { c -> c.isDigit() || c == '.' }) }
    fun onSuffixChange(value: String) = _uiState.update { it.copy(suffixInput = value.take(8)) }
    fun onPrefixChange(value: String) = _uiState.update { it.copy(prefixInput = value.take(8)) }
    fun onBindFirstDeviceChange(checked: Boolean) = _uiState.update { it.copy(bindFirstDevice = checked) }
    fun clearMessages() = _uiState.update { it.copy(statusMessage = null, errorMessage = null) }

    fun onPackageSelected(pkg: CardPackageEntity) {
        _uiState.update {
            it.copy(
                selectedPackageId = pkg.id,
                selectedPackageName = pkg.name,
                priceInput = if (pkg.price > 0) pkg.price.toLong().toString() else "",
                commissionInput = if (pkg.commission > 0) pkg.commission.toLong().toString() else ""
            )
        }
    }

    fun generateLocalCards() {
        val state = _uiState.value
        val pkgName = state.selectedPackageName.trim()
        if (pkgName.isBlank()) {
            _uiState.update {
                it.copy(errorMessage = "يرجى اختيار باقة من المايكروتيك أو كتابة اسم الباقة أولاً.")
            }
            return
        }
        val requestedCount = state.countInput.toIntOrNull() ?: 100
        val wasClamped = requestedCount > CardGeneratorEngine.MAX_BATCH_SIZE
        val count = requestedCount.coerceIn(1, CardGeneratorEngine.MAX_BATCH_SIZE)
        val userLen = state.usernameLengthInput.toIntOrNull()?.coerceIn(3, 24) ?: 10
        val passLen = state.passwordLengthInput.toIntOrNull()?.coerceIn(2, 16) ?: 4
        val price = state.priceInput.toDoubleOrNull() ?: 0.0
        val commission = state.commissionInput.toDoubleOrNull() ?: 0.0

        val config = CardGenerationConfig(
            accountName = state.accountName.ifBlank { "admin" },
            charset = state.charset,
            usernameOnly = state.usernameOnly,
            packageId = state.selectedPackageId,
            packageName = pkgName,
            price = price,
            commission = commission,
            count = count,
            usernameLength = userLen,
            passwordLength = passLen,
            prefix = state.prefixInput.trim(),
            suffix = state.suffixInput.trim(),
            bindFirstDevice = state.bindFirstDevice
        )

        viewModelScope.launch {
            val existingUsernames = repository.getAllUsernamesOnce().toSet()
            val generated = withContext(Dispatchers.Default) {
                CardGeneratorEngine.generateCards(
                    config = config,
                    existingUsernames = existingUsernames
                )
            }

            if (generated.isEmpty()) {
                _uiState.update {
                    it.copy(errorMessage = "تعذر توليد كروت فريدة بهذه الإعدادات. جرّب زيادة طول اسم المستخدم.")
                }
                return@launch
            }

            val clampNote = if (wasClamped) {
                "تم ضبط العدد للحد الأقصى (${CardGeneratorEngine.MAX_BATCH_SIZE} كرت). "
            } else {
                ""
            }
            val updatedWarning = if (generated.size > 1000) {
                "دفعة كبيرة (${generated.size} كرت): سيتم الرفع إلى يوزر منجر على دفعات آمنة مع حفظ تدريجي في قاعدة البيانات."
            } else {
                null
            }

            _uiState.update {
                it.copy(
                    countInput = if (wasClamped) count.toString() else it.countInput,
                    countWarningMessage = updatedWarning,
                    generatedCards = generated,
                    isAddedToServer = false,
                    additionCompleted = false,
                    additionProgressPercent = 0,
                    addedCardsCount = 0,
                    failedCardsCount = 0,
                    targetAdditionCount = generated.size,
                    currentPushChunk = 0,
                    totalPushChunks = 0,
                    pushReconnectedCount = 0,
                    modalErrorMessage = null,
                    statusMessage = "${clampNote}تم توليد ${generated.size} كرت. اضغط «اضافة الى السرفر» لرفعها إلى يوزر منجر."
                )
            }
        }
    }

    fun startAddCardsToServer() {
        val state = _uiState.value
        val cardsToPush = state.generatedCards
        if (cardsToPush.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "قم بتوليد الكروت أولاً قبل الإضافة إلى السيرفر.") }
            return
        }
        val session = LocalSessionHolder.activeSession.value
        if (session == null || !session.hasConfiguredRouter) {
            _uiState.update {
                it.copy(
                    errorMessage = "غير متصل بسيرفر المايكروتيك. يرجى الربط الفعلي بالمايكروتيك أولاً لإضافة الكروت إلى السيرفر."
                )
            }
            return
        }
        if (state.isAddingToServer) return

        serverPushJob = viewModelScope.launch {
            val total = cardsToPush.size
            val estChunks = ((total + CardGeneratorEngine.RECOMMENDED_SAFE_CHUNK_SIZE - 1) / CardGeneratorEngine.RECOMMENDED_SAFE_CHUNK_SIZE).coerceAtLeast(1)
            _uiState.update {
                it.copy(
                    showServerAdditionDialog = true,
                    isAddingToServer = true,
                    additionCompleted = false,
                    additionProgressPercent = 1,
                    addedCardsCount = 0,
                    failedCardsCount = 0,
                    targetAdditionCount = total,
                    currentPushChunk = 1,
                    totalPushChunks = estChunks,
                    pushReconnectedCount = 0,
                    modalErrorMessage = null,
                    errorMessage = null
                )
            }

            try {
                val pushResult = MikrotikSyncManager.pushCardsToMikrotik(
                    credentials = session.toCredentials(),
                    loadType = NetworkLoadType.LOAD_USER_MANAGER,
                    cards = cardsToPush,
                    repository = repository,
                    onProgress = { prog ->
                        _uiState.update {
                            it.copy(
                                addedCardsCount = prog.addedToRouterCount,
                                failedCardsCount = prog.failedCount,
                                additionProgressPercent = prog.percent,
                                currentPushChunk = prog.currentChunk,
                                totalPushChunks = prog.totalChunks,
                                pushReconnectedCount = prog.reconnectedCount
                            )
                        }
                    }
                )

                pushResult.onSuccess { pushed ->
                    LocalSessionHolder.updateConnectionStatus(isConnected = true, errorMessage = null)
                    val pushedUsernames = pushed.map { it.username }
                    val persistedCards = repository.getCardsByUsernamesOnce(pushedUsernames)
                    val resolvedCards = if (persistedCards.isNotEmpty()) persistedCards else pushed

                    _uiState.update {
                        it.copy(
                            generatedCards = resolvedCards,
                            isAddedToServer = true,
                            isAddingToServer = false,
                            additionCompleted = true,
                            additionProgressPercent = 100,
                            addedCardsCount = pushed.size,
                            statusMessage = "تمت إضافة ${pushed.size} من أصل $total كرت فعلياً إلى يوزر منجر بنجاح."
                        )
                    }
                }.onFailure { err ->
                    val msg = err.localizedMessage ?: "فشل إرسال الكروت إلى سيرفر يوزر منجر."
                    _uiState.update {
                        it.copy(
                            isAddingToServer = false,
                            additionCompleted = false,
                            modalErrorMessage = msg,
                            errorMessage = msg
                        )
                    }
                }
            } catch (_: CancellationException) {
                val alreadyAdded = _uiState.value.addedCardsCount
                val savedSoFar = if (alreadyAdded > 0) {
                    repository.getCardsByUsernamesOnce(cardsToPush.map { it.username })
                } else {
                    emptyList()
                }
                _uiState.update {
                    it.copy(
                        generatedCards = if (savedSoFar.isNotEmpty()) savedSoFar else it.generatedCards,
                        isAddedToServer = savedSoFar.isNotEmpty(),
                        isAddingToServer = false,
                        additionCompleted = false,
                        showServerAdditionDialog = false,
                        statusMessage = if (alreadyAdded > 0) {
                            "تم إيقاف الإضافة بأمان بعد حفظ $alreadyAdded كرت في يوزر منجر."
                        } else {
                            "تم إلغاء عملية الإضافة إلى السيرفر."
                        }
                    )
                }
            } finally {
                serverPushJob = null
            }
        }
    }

    fun cancelAddCardsToServer() {
        serverPushJob?.cancel()
    }

    fun dismissServerAdditionDialog() {
        if (_uiState.value.isAddingToServer) return
        _uiState.update { it.copy(showServerAdditionDialog = false, modalErrorMessage = null) }
    }

    fun prepareCardsForA4Print(): Boolean {
        val state = _uiState.value
        val cards = state.generatedCards
        if (cards.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "لا توجد كروت مولدة للطباعة. اضغط «توليد» أولاً.") }
            return false
        }
        val pkgName = state.selectedPackageName
        val matchingTemplate = CardLayoutMetrics.selectBestTemplateForPackage(
            templates = state.templates,
            packageName = pkgName
        )

        PrintQueueHolder.setQueue(
            cards = cards,
            template = matchingTemplate,
            recipientStoreName = state.storeNameInput.trim()
        )
        return true
    }

    private data class GenerationInputs(
        val session: ActiveSession?,
        val packages: List<CardPackageEntity>,
        val templates: List<CardTemplateEntity>,
        val counts: CardCountsSummary
    )
}
