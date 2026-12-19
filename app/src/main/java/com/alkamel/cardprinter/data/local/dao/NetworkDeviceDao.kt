package com.alkamel.cardprinter.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.alkamel.cardprinter.data.local.entity.NetworkDeviceEntity
import com.alkamel.cardprinter.data.local.entity.NetworkDevicePingLogEntity
import com.alkamel.cardprinter.data.local.model.DeviceConnectionStatus
import com.alkamel.cardprinter.data.local.model.NetworkDeviceCountsSummary
import kotlinx.coroutines.flow.Flow

@Dao
interface NetworkDeviceDao {

    @Query(
        """
        SELECT * FROM network_devices
        ORDER BY
            CASE
                WHEN TRIM(ipAddress) GLOB '[0-9]*.[0-9]*.[0-9]*.[0-9]*'
                 AND TRIM(ipAddress) NOT GLOB '*[^0-9.]*'
                 AND TRIM(ipAddress) NOT GLOB '*.*.*.*.*'
                THEN 0
                ELSE 1
            END ASC,
            CASE
                WHEN TRIM(ipAddress) GLOB '[0-9]*.[0-9]*.[0-9]*.[0-9]*'
                 AND TRIM(ipAddress) NOT GLOB '*[^0-9.]*'
                 AND TRIM(ipAddress) NOT GLOB '*.*.*.*.*'
                THEN (
                    CAST(SUBSTR(TRIM(ipAddress), 1, INSTR(TRIM(ipAddress), '.') - 1) AS INTEGER) * 16777216 +
                    CAST(SUBSTR(
                        SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1),
                        1,
                        INSTR(SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1), '.') - 1
                    ) AS INTEGER) * 65536 +
                    CAST(SUBSTR(
                        SUBSTR(
                            SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1),
                            INSTR(SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1), '.') + 1
                        ),
                        1,
                        INSTR(
                            SUBSTR(
                                SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1),
                                INSTR(SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1), '.') + 1
                            ),
                            '.'
                        ) - 1
                    ) AS INTEGER) * 256 +
                    CAST(SUBSTR(
                        SUBSTR(
                            SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1),
                            INSTR(SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1), '.') + 1
                        ),
                        INSTR(
                            SUBSTR(
                                SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1),
                                INSTR(SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1), '.') + 1
                            ),
                            '.'
                        ) + 1
                    ) AS INTEGER)
                )
                ELSE 0
            END ASC,
            ipAddress COLLATE NOCASE ASC,
            name COLLATE NOCASE ASC,
            id ASC
        """
    )
    fun observeAllDevices(): Flow<List<NetworkDeviceEntity>>

    @Query(
        """
        SELECT * FROM network_devices
        ORDER BY
            CASE
                WHEN TRIM(ipAddress) GLOB '[0-9]*.[0-9]*.[0-9]*.[0-9]*'
                 AND TRIM(ipAddress) NOT GLOB '*[^0-9.]*'
                 AND TRIM(ipAddress) NOT GLOB '*.*.*.*.*'
                THEN 0
                ELSE 1
            END ASC,
            CASE
                WHEN TRIM(ipAddress) GLOB '[0-9]*.[0-9]*.[0-9]*.[0-9]*'
                 AND TRIM(ipAddress) NOT GLOB '*[^0-9.]*'
                 AND TRIM(ipAddress) NOT GLOB '*.*.*.*.*'
                THEN (
                    CAST(SUBSTR(TRIM(ipAddress), 1, INSTR(TRIM(ipAddress), '.') - 1) AS INTEGER) * 16777216 +
                    CAST(SUBSTR(
                        SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1),
                        1,
                        INSTR(SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1), '.') - 1
                    ) AS INTEGER) * 65536 +
                    CAST(SUBSTR(
                        SUBSTR(
                            SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1),
                            INSTR(SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1), '.') + 1
                        ),
                        1,
                        INSTR(
                            SUBSTR(
                                SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1),
                                INSTR(SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1), '.') + 1
                            ),
                            '.'
                        ) - 1
                    ) AS INTEGER) * 256 +
                    CAST(SUBSTR(
                        SUBSTR(
                            SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1),
                            INSTR(SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1), '.') + 1
                        ),
                        INSTR(
                            SUBSTR(
                                SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1),
                                INSTR(SUBSTR(TRIM(ipAddress), INSTR(TRIM(ipAddress), '.') + 1), '.') + 1
                            ),
                            '.'
                        ) + 1
                    ) AS INTEGER)
                )
                ELSE 0
            END ASC,
            ipAddress COLLATE NOCASE ASC,
            name COLLATE NOCASE ASC,
            id ASC
        """
    )
    suspend fun getAllDevicesOnce(): List<NetworkDeviceEntity>

    @Query("SELECT * FROM network_devices WHERE id = :deviceId LIMIT 1")
    suspend fun getDeviceById(deviceId: Long): NetworkDeviceEntity?

    @Query(
        """
        SELECT
            COUNT(*) AS totalCount,
            COALESCE(SUM(CASE WHEN lastStatus = 'ONLINE' THEN 1 ELSE 0 END), 0) AS onlineCount,
            COALESCE(SUM(CASE WHEN lastStatus = 'OFFLINE' THEN 1 ELSE 0 END), 0) AS offlineCount,
            COALESCE(SUM(CASE WHEN lastStatus = 'SLOW' THEN 1 ELSE 0 END), 0) AS slowCount,
            COALESCE(SUM(CASE WHEN lastStatus = 'UNCHECKED' THEN 1 ELSE 0 END), 0) AS uncheckedCount
        FROM network_devices
        """
    )
    fun observeDeviceCounts(): Flow<NetworkDeviceCountsSummary>

    @Query(
        """
        SELECT DISTINCT locationGroup FROM network_devices
        WHERE TRIM(locationGroup) != ''
        ORDER BY locationGroup COLLATE NOCASE ASC
        """
    )
    fun observeDistinctLocationGroups(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDevice(device: NetworkDeviceEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDevices(devices: List<NetworkDeviceEntity>): List<Long>

    @Delete
    suspend fun deleteDevice(device: NetworkDeviceEntity)

    @Query("DELETE FROM network_devices WHERE id = :deviceId")
    suspend fun deleteDeviceById(deviceId: Long)

    @Query(
        """
        UPDATE network_devices
        SET lastStatus = :status,
            lastLatencyMs = :latencyMs,
            lastPacketLossPercent = :packetLossPercent,
            lastErrorMessage = :errorMessage,
            lastCheckedAtMillis = :checkedAtMillis,
            updatedAtMillis = :checkedAtMillis
        WHERE id = :deviceId
        """
    )
    suspend fun updateDevicePingResult(
        deviceId: Long,
        status: DeviceConnectionStatus,
        latencyMs: Int?,
        packetLossPercent: Int?,
        errorMessage: String,
        checkedAtMillis: Long
    )

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPingLog(log: NetworkDevicePingLogEntity): Long

    @Query(
        """
        SELECT * FROM network_device_ping_logs
        WHERE deviceId = :deviceId
        ORDER BY checkedAtMillis DESC
        LIMIT :limit
        """
    )
    fun observeRecentLogsForDevice(deviceId: Long, limit: Int = 30): Flow<List<NetworkDevicePingLogEntity>>

    @Query(
        """
        DELETE FROM network_device_ping_logs
        WHERE deviceId = :deviceId
          AND id NOT IN (
              SELECT id FROM network_device_ping_logs
              WHERE deviceId = :deviceId
              ORDER BY checkedAtMillis DESC
              LIMIT :keepCount
          )
        """
    )
    suspend fun pruneOldLogsForDevice(deviceId: Long, keepCount: Int = 50)
}
