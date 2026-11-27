package com.garidoctor.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [VehicleEntity::class, ServiceEntity::class, FuelEntity::class, DocumentEntity::class, CheckEntity::class,
        SymptomEntity::class, VoltageEntity::class, FaultCodeEntity::class, OdometerEntity::class, IntervalOverrideEntity::class, ExpenseEntity::class, ObdSessionEntity::class, SavedPlaceEntity::class],
    version = 6,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): GariDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        /** v2: engine/chassis numbers and the driver's licence number on each vehicle; the expenses and obd_sessions tables. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vehicles ADD COLUMN engineNo TEXT")
                db.execSQL("ALTER TABLE vehicles ADD COLUMN chassisNo TEXT")
                db.execSQL("ALTER TABLE vehicles ADD COLUMN driverLicenceNo TEXT")
                // Same SQL Room generates for ExpenseEntity, so the schema check after migrating passes.
                db.execSQL("CREATE TABLE IF NOT EXISTS `expenses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `vehicleId` INTEGER NOT NULL, `category` TEXT NOT NULL, `amountBdt` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL, `note` TEXT, `receiptPath` TEXT, FOREIGN KEY(`vehicleId`) REFERENCES `vehicles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_vehicleId` ON `expenses` (`vehicleId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `obd_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `vehicleId` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL, `startedAtMillis` INTEGER NOT NULL, `durationSec` INTEGER NOT NULL, `worst` TEXT NOT NULL, `flagCount` INTEGER NOT NULL, `summaryJson` TEXT NOT NULL, `odometerKm` INTEGER, FOREIGN KEY(`vehicleId`) REFERENCES `vehicles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_obd_sessions_vehicleId` ON `obd_sessions` (`vehicleId`)")
            }
        }
        /** v3: brand/model typed by the user when their model isn't in the catalogue. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vehicles ADD COLUMN customBrand TEXT")
                db.execSQL("ALTER TABLE vehicles ADD COLUMN customModel TEXT")
            }
        }
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vehicles ADD COLUMN photoPath TEXT")
            }
        }
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE interval_overrides ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
            }
        }
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `saved_places` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `phone` TEXT, `category` TEXT NOT NULL, `lat` REAL, `lng` REAL, `note` TEXT, `createdEpochDay` INTEGER NOT NULL)")
            }
        }
        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "garidoctor.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).build().also { instance = it }
        }
    }
}
