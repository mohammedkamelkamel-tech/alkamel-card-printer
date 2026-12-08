package com.alkamel.cardprinter.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.alkamel.cardprinter.AlkamelCardPrinterApplication
import com.alkamel.cardprinter.data.local.converter.AlkamelTypeConverters
import com.alkamel.cardprinter.data.local.dao.CardDao
import com.alkamel.cardprinter.data.local.dao.CardPackageDao
import com.alkamel.cardprinter.data.local.dao.CardSessionDao
import com.alkamel.cardprinter.data.local.dao.CardTemplateDao
import com.alkamel.cardprinter.data.local.dao.NetworkDeviceDao
import com.alkamel.cardprinter.data.local.dao.PrintSalesLogDao
import com.alkamel.cardprinter.data.local.dao.SavedNetworkDao
import com.alkamel.cardprinter.data.local.entity.CardEntity
import com.alkamel.cardprinter.data.local.entity.CardPackageEntity
import com.alkamel.cardprinter.data.local.entity.CardSessionEntity
import com.alkamel.cardprinter.data.local.entity.CardTemplateEntity
import com.alkamel.cardprinter.data.local.entity.NetworkDeviceEntity
import com.alkamel.cardprinter.data.local.entity.NetworkDevicePingLogEntity
import com.alkamel.cardprinter.data.local.entity.PrintSalesLogEntity
import com.alkamel.cardprinter.data.local.entity.SavedNetworkEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@Database(
    entities = [
        SavedNetworkEntity::class,
        CardPackageEntity::class,
        CardEntity::class,
        CardTemplateEntity::class,
        PrintSalesLogEntity::class,
        CardSessionEntity::class,
        NetworkDeviceEntity::class,
        NetworkDevicePingLogEntity::class
    ],
    version = 6,
    exportSchema = false
)
@TypeConverters(AlkamelTypeConverters::class)
abstract class AlkamelDatabase : RoomDatabase() {

    abstract fun savedNetworkDao(): SavedNetworkDao
    abstract fun cardPackageDao(): CardPackageDao
    abstract fun cardDao(): CardDao
    abstract fun cardTemplateDao(): CardTemplateDao
    abstract fun printSalesLogDao(): PrintSalesLogDao
    abstract fun cardSessionDao(): CardSessionDao
    abstract fun networkDeviceDao(): NetworkDeviceDao

    companion object {
        @Volatile
        private var INSTANCE: AlkamelDatabase? = null
        private val seedScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun getInstance(context: Context): AlkamelDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext).also { db ->
                    INSTANCE = db
                    seedScope.launch { DatabaseSeeder.seedIfEmpty(db) }
                }
            }
        }

        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE print_sales_logs ADD COLUMN connectionVlan TEXT NOT NULL DEFAULT ''")
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `network_devices` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `ipAddress` TEXT NOT NULL,
                        `macAddress` TEXT NOT NULL,
                        `deviceType` TEXT NOT NULL,
                        `manufacturer` TEXT NOT NULL,
                        `locationGroup` TEXT NOT NULL,
                        `deviceNumber` TEXT NOT NULL,
                        `checkMethod` TEXT NOT NULL,
                        `port` INTEGER NOT NULL,
                        `username` TEXT NOT NULL,
                        `encryptedPassword` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `lastStatus` TEXT NOT NULL,
                        `lastLatencyMs` INTEGER,
                        `lastPacketLossPercent` INTEGER,
                        `lastErrorMessage` TEXT NOT NULL,
                        `lastCheckedAtMillis` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_network_devices_locationGroup` ON `network_devices` (`locationGroup`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_network_devices_lastStatus` ON `network_devices` (`lastStatus`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_network_devices_ipAddress` ON `network_devices` (`ipAddress`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `network_device_ping_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `deviceId` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `latencyMs` INTEGER,
                        `packetLossPercent` INTEGER NOT NULL,
                        `packetsSent` INTEGER NOT NULL,
                        `packetsReceived` INTEGER NOT NULL,
                        `checkMethod` TEXT NOT NULL,
                        `errorMessage` TEXT NOT NULL,
                        `checkedAtMillis` INTEGER NOT NULL,
                        FOREIGN KEY(`deviceId`) REFERENCES `network_devices`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_network_device_ping_logs_deviceId` ON `network_device_ping_logs` (`deviceId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_network_device_ping_logs_checkedAtMillis` ON `network_device_ping_logs` (`checkedAtMillis`)")
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `network_devices` ADD COLUMN `latitude` REAL")
                db.execSQL("ALTER TABLE `network_devices` ADD COLUMN `longitude` REAL")
            }
        }

        private fun buildDatabase(appContext: Context): AlkamelDatabase {
            return Room.databaseBuilder(
                appContext,
                AlkamelDatabase::class.java,
                AlkamelCardPrinterApplication.DATABASE_NAME
            )
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .fallbackToDestructiveMigration()
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addCallback(
                    object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            seedScope.launch {
                                INSTANCE?.let { DatabaseSeeder.seedIfEmpty(it) }
                            }
                        }
                    }
                )
                .build()
        }
    }
}
