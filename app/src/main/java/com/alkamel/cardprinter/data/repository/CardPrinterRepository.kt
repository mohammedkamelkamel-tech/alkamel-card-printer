package com.alkamel.cardprinter.data.repository

import androidx.room.withTransaction
import com.alkamel.cardprinter.data.local.AlkamelDatabase
import com.alkamel.cardprinter.data.local.entity.CardEntity
import com.alkamel.cardprinter.data.local.entity.CardPackageEntity
import com.alkamel.cardprinter.data.local.entity.CardSessionEntity
import com.alkamel.cardprinter.data.local.entity.CardTemplateEntity
import com.alkamel.cardprinter.data.local.entity.NetworkDeviceEntity
import com.alkamel.cardprinter.data.local.entity.NetworkDevicePingLogEntity
import com.alkamel.cardprinter.data.local.entity.PrintSalesLogEntity
import com.alkamel.cardprinter.data.local.entity.SavedNetworkEntity
import com.alkamel.cardprinter.data.local.entity.effectiveOperationsCount
import com.alkamel.cardprinter.data.local.entity.normalizedDateKey
import com.alkamel.cardprinter.data.local.model.CardCountsSummary
import com.alkamel.cardprinter.data.local.model.CardSalesMeta
import com.alkamel.cardprinter.data.local.model.ComprehensiveSalesReport
import com.alkamel.cardprinter.data.local.model.DeviceCheckMethod
import com.alkamel.cardprinter.data.local.model.DeviceConnectionStatus
import com.alkamel.cardprinter.data.local.model.NetworkDeviceCountsSummary
import com.alkamel.cardprinter.data.local.model.PackageCardCount
import com.alkamel.cardprinter.data.local.model.PeriodSalesSummary
import com.alkamel.cardprinter.data.local.model.SaleOperationType
import com.alkamel.cardprinter.data.local.model.TopSellingPackageStat
import com.alkamel.cardprinter.data.local.util.DateTimeUtils
import com.alkamel.cardprinter.data.mikrotik.MikrotikSyncManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class CardPrinterRepository(private val database: AlkamelDatabase) {

    private val networkDao get() = database.savedNetworkDao()
    private val packageDao get() = database.cardPackageDao()
    private val cardDao get() = database.cardDao()
    private val templateDao get() = database.cardTemplateDao()
    private val salesDao get() = database.printSalesLogDao()
    private val sessionDao get() = database.cardSessionDao()
    private val networkDeviceDao get() = database.networkDeviceDao()

    private suspend inline fun <T> safeDbCall(crossinline block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun observeAllNetworks(): Flow<List<SavedNetworkEntity>> = networkDao.observeAllNetworks()
    suspend fun saveNetwork(network: SavedNetworkEntity): Result<Long> = safeDbCall { networkDao.upsertNetwork(network) }
    suspend fun deleteNetwork(network: SavedNetworkEntity): Result<Unit> = safeDbCall { networkDao.deleteNetwork(network) }

    fun observeAllPackages(): Flow<List<CardPackageEntity>> = packageDao.observeAllPackages()
    fun observePackageCount(): Flow<Int> = packageDao.observePackageCount()
    suspend fun getAllPackagesOnce(): List<CardPackageEntity> = packageDao.getAllPackagesOnce()

    suspend fun savePackage(pkg: CardPackageEntity): Result<Long> = safeDbCall {
        database.withTransaction {
            val id = packageDao.upsertPackage(pkg)
            val cleanName = pkg.name.trim()
            if (cleanName.isNotBlank() && pkg.price > 0.0) {
                cardDao.updatePriceForPackage(cleanName, pkg.price)
            }
            if (cleanName.isNotBlank()) {
                val uptimeLimitMin = MikrotikSyncManager.parseRouterOsDurationSeconds(pkg.validityLabel) / 60L
                if (pkg.dataLimitMb > 0.0 || uptimeLimitMin > 0L) {
                    cardDao.markExpiredCardsForPackageLimits(
                        packageName = cleanName,
                        dataLimitMb = pkg.dataLimitMb,
                        uptimeLimitMinutes = uptimeLimitMin
                    )
                }
            }
            id
        }
    }

    suspend fun deletePackage(pkg: CardPackageEntity): Result<Unit> = safeDbCall { packageDao.deletePackage(pkg) }

    /**
     * Merges MikroTik User Manager profiles into Room while preserving any custom price/commission
     * configured locally by the operator when MikroTik returns 0.0 for price.
     */
    suspend fun mergePackagesFromMikrotik(remotePackages: List<CardPackageEntity>): Result<List<CardPackageEntity>> =
        safeDbCall {
            val existingList = packageDao.getAllPackagesOnce()
            val existingByName = existingList.associateBy { it.name.trim().lowercase() }
            val merged = remotePackages.map { remote ->
                val cleanName = remote.name.trim()
                val existing = existingByName[cleanName.lowercase()]
                if (existing != null) {
                    remote.copy(
                        id = existing.id,
                        name = cleanName,
                        price = if (remote.price > 0.0) remote.price else existing.price,
                        commission = if (existing.commission > 0.0) existing.commission else remote.commission,
                        validityLabel = remote.validityLabel.ifBlank { existing.validityLabel },
                        dataLimitMb = if (remote.dataLimitMb > 0.0) remote.dataLimitMb else existing.dataLimitMb
                    )
                } else {
                    remote.copy(name = cleanName)
                }
            }
            database.withTransaction {
                merged.forEach { packageDao.upsertPackage(it) }
            }
            packageDao.getAllPackagesOnce()
        }

    fun observeAllCards(): Flow<List<CardEntity>> = cardDao.observeAllCards()
    fun observeExpiredCards(): Flow<List<CardEntity>> = cardDao.observeExpiredCards()
    fun observeCardCounts(): Flow<CardCountsSummary> = cardDao.observeCardCounts()
    fun observePackageCardCounts(): Flow<List<PackageCardCount>> = cardDao.observePackageCardCounts()
    suspend fun getAllCardsOnce(): List<CardEntity> = cardDao.getAllCardsOnce()
    suspend fun getAllCardSalesMetaOnce(): List<CardSalesMeta> = cardDao.getAllCardSalesMetaOnce()
    suspend fun getAllUsernamesOnce(): List<String> = cardDao.getAllUsernamesOnce()

    suspend fun getCardsByUsernamesOnce(usernames: Collection<String>): List<CardEntity> {
        if (usernames.isEmpty()) return emptyList()
        val uniqueNames = usernames.distinct()
        val result = ArrayList<CardEntity>(uniqueNames.size)
        uniqueNames.chunked(500).forEach { chunk ->
            result.addAll(cardDao.getCardsByUsernames(chunk))
        }
        return result
    }

    suspend fun insertCardsIgnoringDuplicates(cards: List<CardEntity>): Result<Int> = safeDbCall {
        if (cards.isEmpty()) return@safeDbCall 0
        var inserted = 0
        database.withTransaction {
            cards.chunked(500).forEach { chunk ->
                inserted += cardDao.insertCardsIgnore(chunk).count { it != -1L }
            }
        }
        inserted
    }

    suspend fun upsertCards(cards: List<CardEntity>): Result<Int> = safeDbCall {
        if (cards.isEmpty()) return@safeDbCall 0
        database.withTransaction {
            val uniqueUsernames = cards.map { it.username }.distinct()
            val existingByUsername = HashMap<String, com.alkamel.cardprinter.data.local.model.CardSyncMeta>(
                (uniqueUsernames.size * 1.4f).toInt().coerceAtLeast(16)
            )
            uniqueUsernames.chunked(500).forEach { nameChunk ->
                cardDao.getCardSyncMetaByUsernames(nameChunk).forEach { meta ->
                    existingByUsername[meta.username] = meta
                }
            }
            val merged = cards.map { incoming ->
                val existing = existingByUsername[incoming.username]
                if (existing != null) {
                    incoming.copy(
                        id = existing.id,
                        price = if (incoming.price > 0.0) incoming.price else existing.price,
                        isPrinted = existing.isPrinted,
                        printedAt = existing.printedAt,
                        printedDateKey = existing.printedDateKey,
                        createdAt = existing.createdAt
                    )
                } else {
                    incoming
                }
            }
            merged.chunked(500).forEach { chunk ->
                cardDao.upsertCards(chunk)
            }
        }
        cards.size
    }

    /**
     * Authoritatively synchronizes the full User Manager card set into Room in a single atomic transaction.
     * Uses lightweight [CardSyncMeta] to handle 50,000+ cards without CursorWindow or OOM issues.
     * When [isCompleteSnapshot] is true, removes stale MikroTik-origin cards that were deleted on the router
     * while preserving locally imported offline cards (sourceFileName != null && mikrotikId == null).
     */
    suspend fun syncCardsFromMikrotik(
        remoteCards: List<CardEntity>,
        isCompleteSnapshot: Boolean = true
    ): Result<Int> = safeDbCall {
        database.withTransaction {
            val existingMeta = cardDao.getAllCardSyncMetaOnce()
            val existingByUsername = HashMap<String, com.alkamel.cardprinter.data.local.model.CardSyncMeta>(
                (existingMeta.size * 1.4f).toInt().coerceAtLeast(16)
            )
            existingMeta.forEach { existingByUsername[it.username] = it }

            val remoteUsernames = HashSet<String>((remoteCards.size * 1.4f).toInt().coerceAtLeast(16))
            val batchBuffer = ArrayList<CardEntity>(500)

            for (incoming in remoteCards) {
                remoteUsernames.add(incoming.username)
                val existing = existingByUsername[incoming.username]
                val resolved = if (existing != null) {
                    incoming.copy(
                        id = existing.id,
                        price = if (incoming.price > 0.0) incoming.price else existing.price,
                        isPrinted = existing.isPrinted,
                        printedAt = existing.printedAt,
                        printedDateKey = existing.printedDateKey,
                        createdAt = existing.createdAt,
                        sourceFileName = incoming.sourceFileName ?: existing.sourceFileName
                    )
                } else {
                    incoming
                }
                batchBuffer.add(resolved)
                if (batchBuffer.size >= 500) {
                    cardDao.upsertCards(batchBuffer)
                    batchBuffer.clear()
                }
            }
            if (batchBuffer.isNotEmpty()) {
                cardDao.upsertCards(batchBuffer)
                batchBuffer.clear()
            }

            if (isCompleteSnapshot) {
                val staleIds = existingMeta
                    .filter { meta ->
                        val isLocallyImportedOnly = meta.mikrotikId.isNullOrBlank() && !meta.sourceFileName.isNullOrBlank()
                        !isLocallyImportedOnly && meta.username !in remoteUsernames
                    }
                    .map { it.id }

                if (staleIds.isNotEmpty()) {
                    staleIds.chunked(500).forEach { chunk ->
                        cardDao.deleteCardsByIds(chunk)
                    }
                }
            }
        }
        remoteCards.size
    }

    suspend fun markCardsAsPrinted(cardIds: List<Long>, printedAt: Long, dateKey: String): Result<Unit> = safeDbCall {
        if (cardIds.isEmpty()) return@safeDbCall
        database.withTransaction {
            cardIds.chunked(500).forEach { chunk ->
                cardDao.markCardsPrinted(chunk, printedAt, dateKey)
            }
        }
    }

    suspend fun resetCardsToUnused(cardIds: List<Long>): Result<Unit> = safeDbCall {
        if (cardIds.isEmpty()) return@safeDbCall
        database.withTransaction {
            cardIds.chunked(500).forEach { chunk ->
                cardDao.resetCardsToUnused(chunk)
            }
        }
    }

    suspend fun markCardsAsExpired(cardIds: List<Long>): Result<Unit> = safeDbCall {
        if (cardIds.isEmpty()) return@safeDbCall
        database.withTransaction {
            cardIds.chunked(500).forEach { chunk ->
                cardDao.markCardsExpired(chunk)
            }
        }
    }

    suspend fun deleteCardsByIds(cardIds: List<Long>): Result<Unit> = safeDbCall {
        if (cardIds.isEmpty()) return@safeDbCall
        database.withTransaction {
            cardIds.chunked(500).forEach { chunk ->
                cardDao.deleteCardsByIds(chunk)
            }
        }
    }

    fun observeSessionsForUser(username: String): Flow<List<CardSessionEntity>> =
        sessionDao.observeSessionsForUser(username)

    suspend fun getSessionsForUserOnce(username: String): List<CardSessionEntity> =
        sessionDao.getSessionsForUserOnce(username)

    suspend fun replaceSessionsForUser(username: String, sessions: List<CardSessionEntity>): Result<Unit> =
        safeDbCall {
            database.withTransaction {
                sessionDao.deleteSessionsForUser(username)
                if (sessions.isNotEmpty()) {
                    sessionDao.insertSessions(sessions)
                }
            }
        }

    fun observeAllTemplates(): Flow<List<CardTemplateEntity>> = templateDao.observeAllTemplates()
    suspend fun saveTemplate(template: CardTemplateEntity): Result<Long> = safeDbCall { templateDao.upsertTemplate(template) }
    suspend fun deleteTemplate(template: CardTemplateEntity): Result<Unit> = safeDbCall { templateDao.deleteTemplate(template) }

    fun observeAllSalesLogs(): Flow<List<PrintSalesLogEntity>> = salesDao.observeAllSalesLogs()
    suspend fun getAllSalesLogsOnce(): List<PrintSalesLogEntity> = salesDao.getAllSalesLogsOnce()
    fun observeSalesLogsBetween(fromDateKey: String, toDateKey: String): Flow<List<PrintSalesLogEntity>> =
        salesDao.observeSalesLogsBetween(fromDateKey, toDateKey)
    suspend fun recordSalesLog(log: PrintSalesLogEntity): Result<Long> = safeDbCall { salesDao.insertSalesLog(log) }
    suspend fun deleteSalesLog(logId: Long): Result<Unit> = safeDbCall { salesDao.deleteSalesLogById(logId) }

    /**
     * Atomically replaces synced MikroTik User Manager sales logs ([SaleOperationType.DIRECT_SALE])
     * while preserving all local A4 print/export sales records ([SaleOperationType.PRINT_SALE], [SaleOperationType.BATCH_EXPORT]).
     */
    suspend fun replaceSyncedMikrotikSalesLogs(remoteSalesLogs: List<PrintSalesLogEntity>): Result<Int> = safeDbCall {
        database.withTransaction {
            salesDao.deleteSalesLogsByOperationType(SaleOperationType.DIRECT_SALE)
            remoteSalesLogs.chunked(500).forEach { chunk ->
                salesDao.insertSalesLogs(chunk)
            }
        }
        remoteSalesLogs.size
    }

    fun observeComprehensiveSalesReport(): Flow<ComprehensiveSalesReport> =
        salesDao.observeAllSalesLogs().map { logs ->
            buildComprehensiveSalesReport(
                logs = logs,
                today = DateTimeUtils.todayDateKey(),
                yesterday = DateTimeUtils.yesterdayDateKey(),
                weekStart = DateTimeUtils.daysAgoDateKey(6),
                monthStart = DateTimeUtils.monthStartDateKey()
            )
        }

    // =========================================================================
    // Local Network Devices Management & Ping History (100% Offline SQLite)
    // =========================================================================

    fun observeAllNetworkDevices(): Flow<List<NetworkDeviceEntity>> =
        networkDeviceDao.observeAllDevices()

    fun observeNetworkDeviceCounts(): Flow<NetworkDeviceCountsSummary> =
        networkDeviceDao.observeDeviceCounts()

    fun observeNetworkDeviceLocationGroups(): Flow<List<String>> =
        networkDeviceDao.observeDistinctLocationGroups()

    suspend fun getAllNetworkDevicesOnce(): List<NetworkDeviceEntity> =
        networkDeviceDao.getAllDevicesOnce()

    suspend fun saveNetworkDevice(device: NetworkDeviceEntity): Result<Long> = safeDbCall {
        networkDeviceDao.upsertDevice(device)
    }

    suspend fun saveRangeDevicesWithLogs(
        devices: List<NetworkDeviceEntity>,
        probeResultsByIp: Map<String, com.alkamel.cardprinter.data.network.NetworkDeviceCheckResult> = emptyMap()
    ): Result<Int> = safeDbCall {
        if (devices.isEmpty()) return@safeDbCall 0
        database.withTransaction {
            val insertedIds = networkDeviceDao.upsertDevices(devices)
            var savedCount = 0
            devices.forEachIndexed { index, device ->
                val savedId = insertedIds.getOrNull(index) ?: 0L
                if (savedId > 0L) {
                    savedCount++
                    val probed = probeResultsByIp[device.ipAddress.trim()]
                    if (probed != null) {
                        networkDeviceDao.insertPingLog(
                            NetworkDevicePingLogEntity(
                                deviceId = savedId,
                                status = probed.status,
                                latencyMs = probed.latencyMs,
                                packetLossPercent = probed.packetLossPercent,
                                packetsSent = probed.packetsSent,
                                packetsReceived = probed.packetsReceived,
                                checkMethod = probed.effectiveMethod,
                                errorMessage = probed.errorMessage,
                                checkedAtMillis = probed.checkedAtMillis
                            )
                        )
                    }
                }
            }
            savedCount
        }
    }

    suspend fun deleteNetworkDevice(device: NetworkDeviceEntity): Result<Unit> = safeDbCall {
        networkDeviceDao.deleteDevice(device)
    }

    fun observePingLogsForDevice(deviceId: Long, limit: Int = 30): Flow<List<NetworkDevicePingLogEntity>> =
        networkDeviceDao.observeRecentLogsForDevice(deviceId, limit)

    suspend fun recordNetworkDevicePingResult(
        deviceId: Long,
        status: DeviceConnectionStatus,
        latencyMs: Int?,
        packetLossPercent: Int,
        packetsSent: Int,
        packetsReceived: Int,
        checkMethod: DeviceCheckMethod,
        errorMessage: String,
        checkedAtMillis: Long
    ): Result<Unit> = safeDbCall {
        database.withTransaction {
            networkDeviceDao.updateDevicePingResult(
                deviceId = deviceId,
                status = status,
                latencyMs = latencyMs,
                packetLossPercent = packetLossPercent,
                errorMessage = errorMessage,
                checkedAtMillis = checkedAtMillis
            )
            networkDeviceDao.insertPingLog(
                NetworkDevicePingLogEntity(
                    deviceId = deviceId,
                    status = status,
                    latencyMs = latencyMs,
                    packetLossPercent = packetLossPercent,
                    packetsSent = packetsSent,
                    packetsReceived = packetsReceived,
                    checkMethod = checkMethod,
                    errorMessage = errorMessage,
                    checkedAtMillis = checkedAtMillis
                )
            )
            networkDeviceDao.pruneOldLogsForDevice(deviceId = deviceId, keepCount = 50)
        }
    }
}

internal fun buildComprehensiveSalesReport(
    logs: List<PrintSalesLogEntity>,
    today: String,
    yesterday: String,
    weekStart: String,
    monthStart: String
): ComprehensiveSalesReport {
    fun summarize(items: List<PrintSalesLogEntity>) = PeriodSalesSummary(
        totalAmount = items.sumOf { it.totalAmount },
        totalCards = items.sumOf { it.cardsCount },
        operationsCount = items.sumOf { it.effectiveOperationsCount() }
    )

    val monthLogs = logs.filter { it.normalizedDateKey() >= monthStart }
    val topSource = if (monthLogs.isNotEmpty()) monthLogs else logs
    val topPkg = topSource
        .filter { it.packageName.isNotBlank() }
        .groupBy { it.packageName }
        .map { (name, items) ->
            TopSellingPackageStat(
                packageName = name,
                totalCards = items.sumOf { it.cardsCount },
                totalAmount = items.sumOf { it.totalAmount }
            )
        }
        .maxByOrNull { it.totalCards }

    return ComprehensiveSalesReport(
        today = summarize(logs.filter { it.normalizedDateKey() == today }),
        yesterday = summarize(logs.filter { it.normalizedDateKey() == yesterday }),
        weekly = summarize(logs.filter { it.normalizedDateKey() >= weekStart }),
        monthly = summarize(monthLogs),
        allTime = summarize(logs),
        topSellingPackage = topPkg
    )
}
