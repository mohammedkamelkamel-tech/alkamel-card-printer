package com.alkamel.cardprinter.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.alkamel.cardprinter.data.local.model.DefaultDeviceLocationGroups
import com.alkamel.cardprinter.data.local.model.DeviceCheckMethod
import com.alkamel.cardprinter.data.local.model.DeviceConnectionStatus
import com.alkamel.cardprinter.data.local.model.NetworkDeviceType

@Entity(
    tableName = "network_devices",
    indices = [
        Index(value = ["locationGroup"]),
        Index(value = ["lastStatus"]),
        Index(value = ["ipAddress"])
    ]
)
data class NetworkDeviceEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val ipAddress: String,
    val macAddress: String = "",
    val deviceType: NetworkDeviceType = NetworkDeviceType.MIKROTIK,
    val manufacturer: String = "",
    val locationGroup: String = DefaultDeviceLocationGroups.MAIN_SITE,
    val deviceNumber: String = "",
    val checkMethod: DeviceCheckMethod = DeviceCheckMethod.AUTO,
    val port: Int = 8291,
    val username: String = "",
    val encryptedPassword: String = "",
    val notes: String = "",
    val lastStatus: DeviceConnectionStatus = DeviceConnectionStatus.UNCHECKED,
    val lastLatencyMs: Int? = null,
    val lastPacketLossPercent: Int? = null,
    val lastErrorMessage: String = "",
    val lastCheckedAtMillis: Long = 0L,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "network_device_ping_logs",
    foreignKeys = [
        ForeignKey(
            entity = NetworkDeviceEntity::class,
            parentColumns = ["id"],
            childColumns = ["deviceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["deviceId"]),
        Index(value = ["checkedAtMillis"])
    ]
)
data class NetworkDevicePingLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val deviceId: Long,
    val status: DeviceConnectionStatus,
    val latencyMs: Int? = null,
    val packetLossPercent: Int = 100,
    val packetsSent: Int = 0,
    val packetsReceived: Int = 0,
    val checkMethod: DeviceCheckMethod = DeviceCheckMethod.AUTO,
    val errorMessage: String = "",
    val checkedAtMillis: Long = System.currentTimeMillis()
)
