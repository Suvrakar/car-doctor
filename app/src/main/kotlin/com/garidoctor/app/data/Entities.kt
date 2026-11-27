package com.garidoctor.app.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "vehicles")
data class VehicleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val templateId: String,
    val modelPresetId: String?,
    val nickname: String,
    val registrationNo: String?,
    val odometerKm: Int,
    /** Odometer when added; parts never serviced count from here. */
    val baselineKm: Int,
    val energyType: String,
    val createdAtEpochDay: Long,
    val driverName: String? = null,
    val driverPhone: String? = null,
    /** Rated range per full charge for EVs (km). */
    val ratedRangeKm: Double? = null,
    // Unique references (schema v2). Must not repeat across the user's vehicles; checked on save.
    val engineNo: String? = null,
    val chassisNo: String? = null,
    val driverLicenceNo: String? = null,
    // Schema v3: what the user typed when their model wasn't in the catalogue. Linked to a preset
    // automatically once that model is added (bundled or via Remote Config `models_<type>`).
    val customBrand: String? = null,
    val customModel: String? = null,
    /** Schema v4: the owner's own photo of this vehicle, under files/photos (never uploaded). */
    val photoPath: String? = null,
)

/** "Toyota Corolla Axio": the catalogue preset if linked, else what the user typed; null if neither. */
fun VehicleEntity.modelLabel(tpl: com.garidoctor.core.template.VehicleTemplate?): String? =
    tpl?.model(modelPresetId)?.let { "${it.brand} ${it.model}" }
        ?: listOfNotNull(customBrand, customModel).joinToString(" ").trim().ifBlank { null }


@Serializable
@Entity(tableName = "services", foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)], indices = [Index("vehicleId")])
data class ServiceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val partId: String,
    val odometerKm: Int,
    val epochDay: Long,
    val costBdt: Int? = null,
    val note: String? = null,
    /** Receipt photo kept on the phone only (never uploaded). */
    val receiptPath: String? = null,
)

@Serializable
@Entity(tableName = "fuel", foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)], indices = [Index("vehicleId")])
data class FuelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val odometerKm: Int,
    /** Litres, m³ CNG, or charge fraction (1.0 = full) for EVs. */
    val amount: Double,
    val priceBdt: Int?,
    val full: Boolean,
    val epochDay: Long,
    /** EVs: km actually driven on the previous full charge. */
    val rangeKm: Double? = null,
)

@Serializable
@Entity(tableName = "documents", foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)], indices = [Index("vehicleId")])
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val type: String,
    val expiryEpochDay: Long,
    val number: String? = null,
)

@Serializable
@Entity(tableName = "checks", foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)], indices = [Index("vehicleId")])
data class CheckEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val partId: String,
    val checkId: String,
    val passed: Boolean,
    val epochDay: Long,
)

@Serializable
@Entity(tableName = "symptoms", foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)], indices = [Index("vehicleId")])
data class SymptomEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val partId: String,
    val symptomId: String,
    val urgency: String,
    val summary: String,
    val epochDay: Long,
    val resolved: Boolean = false,
)

@Serializable
@Entity(tableName = "voltages", foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)], indices = [Index("vehicleId")])
data class VoltageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val volts: Double,
    val nominalVolts: Double,
    val epochDay: Long,
)

@Serializable
@Entity(tableName = "fault_codes", foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)], indices = [Index("vehicleId")])
data class FaultCodeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val code: String,
    val epochDay: Long,
    val cleared: Boolean = false,
)

@Serializable
@Entity(tableName = "odometer_log", foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)], indices = [Index("vehicleId")])
data class OdometerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val km: Int,
    val epochDay: Long,
    /** manual | photo | gps | fuel | obd */
    val source: String,
)

/** A bill that isn't a part service or fuel: paper fees, insurance, tolls, fines, repairs... (schema v2) */
@Serializable
@Entity(tableName = "expenses", foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)], indices = [Index("vehicleId")])
data class ExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    /** [com.garidoctor.core.history.ExpenseCategory] name. */
    val category: String,
    val amountBdt: Int,
    val epochDay: Long,
    val note: String? = null,
    /** Bill photo kept on the phone only. */
    val receiptPath: String? = null,
)

/** A saved live-data check from the OBD screen: min/max/avg per reading and what was flagged (schema v2). */
@Serializable
@Entity(tableName = "obd_sessions", foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)], indices = [Index("vehicleId")])
data class ObdSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val epochDay: Long,
    val startedAtMillis: Long,
    val durationSec: Long,
    /** [com.garidoctor.core.obd.LiveLevel] name of the worst finding. */
    val worst: String,
    val flagCount: Int,
    /** [com.garidoctor.core.obd.LiveSummary] as JSON. */
    val summaryJson: String,
    val odometerKm: Int? = null,
)

/** User-edited service interval for one part of one vehicle ("defaults per model, editable by the user"). */
@Serializable
@Entity(tableName = "interval_overrides", primaryKeys = ["vehicleId", "partId"], foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)])
data class IntervalOverrideEntity(
    val vehicleId: Long,
    val partId: String,
    val intervalKm: Int?,
    val intervalMonths: Int?,
    /** Schema v5: the user hid this service (not on their vehicle). */
    val hidden: Boolean = false,
)

/** Prefix for services the user logged under their own name ("custom:Wheel alignment"). */
const val CUSTOM_PART_PREFIX = "custom:"

/** Display name for a service entry: the template part's name, or the user's own text. */
fun serviceLabel(tpl: com.garidoctor.core.template.VehicleTemplate?, partId: String, lang: com.garidoctor.core.model.Lang): String =
    tpl?.part(partId)?.name?.get(lang) ?: partId.removePrefix(CUSTOM_PART_PREFIX)

/** A mechanic, garage or station the user saved (schema v6). Location optional; never uploaded except in a backup. */
@Serializable
@Entity(tableName = "saved_places")
data class SavedPlaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String? = null,
    /** [com.garidoctor.app.util.PlaceKind] name. */
    val category: String,
    val lat: Double? = null,
    val lng: Double? = null,
    val note: String? = null,
    val createdEpochDay: Long,
)
