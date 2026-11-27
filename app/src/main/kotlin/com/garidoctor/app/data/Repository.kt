package com.garidoctor.app.data

import com.garidoctor.core.VehicleDoctor
import com.garidoctor.core.VehicleRecords
import com.garidoctor.core.fuel.FuelEntry
import com.garidoctor.core.model.CheckResult
import com.garidoctor.core.model.DocumentType
import com.garidoctor.core.model.EnergyType
import com.garidoctor.core.model.ReportedSymptom
import com.garidoctor.core.model.ServiceEvent
import com.garidoctor.core.model.Vehicle
import com.garidoctor.core.model.VehicleDocument
import com.garidoctor.core.model.VoltageReading
import com.garidoctor.core.obd.DiagnosticTroubleCode
import com.garidoctor.core.obd.DtcInfo
import com.garidoctor.core.template.IntervalOverride
import com.garidoctor.core.template.TemplateRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate

fun today(): Long = LocalDate.now().toEpochDay()

fun VehicleEntity.toModel() = Vehicle(id, templateId, modelPresetId, nickname, registrationNo, odometerKm,
    runCatching { EnergyType.valueOf(energyType) }.getOrDefault(EnergyType.OCTANE), createdAtEpochDay)
fun ServiceEntity.toModel() = ServiceEvent(partId, odometerKm, epochDay, costBdt, note)
fun FuelEntity.toModel() = FuelEntry(odometerKm, amount, priceBdt, full, epochDay)
fun DocumentEntity.toModel() = runCatching { VehicleDocument(DocumentType.valueOf(type), expiryEpochDay, number) }.getOrNull()

/** Everything the UI shows, recomputed whenever any table changes. */
data class Snapshot(
    val vehicles: List<VehicleEntity> = emptyList(),
    val records: Map<Long, VehicleRecords> = emptyMap(),
    val services: List<ServiceEntity> = emptyList(),
    val fuel: List<FuelEntity> = emptyList(),
    val documents: List<DocumentEntity> = emptyList(),
    val symptoms: List<SymptomEntity> = emptyList(),
    val faultCodes: List<FaultCodeEntity> = emptyList(),
    val voltages: List<VoltageEntity> = emptyList(),
    val checks: List<CheckEntity> = emptyList(),
    val overrides: List<IntervalOverrideEntity> = emptyList(),
    val expenses: List<ExpenseEntity> = emptyList(),
    val obdSessions: List<ObdSessionEntity> = emptyList(),
)

class Repository(private val dao: GariDao, val registry: () -> TemplateRegistry, private val dtcLoader: () -> Map<String, DtcInfo>) {
    val savedPlaces: Flow<List<SavedPlaceEntity>> = dao.savedPlaces()
    suspend fun savePlace(p: SavedPlaceEntity) = dao.upsert(p)
    suspend fun deletePlace(id: Long) = dao.deleteSavedPlace(id)

    /** Fault-code dictionary, loaded the first time it's needed (rarely: only cars with OBD codes). */
    val dtc: Map<String, DtcInfo> get() = dtcLoader()

    val snapshot: Flow<Snapshot> = combine(
        combine(dao.vehicles(), dao.services(), dao.fuel(), dao.documents()) { v, s, f, d -> Quad(v, s, f, d) },
        combine(dao.symptoms(), dao.faultCodes(), dao.voltages(), dao.checks()) { sy, fc, vo, ch -> Quad(sy, fc, vo, ch) },
        dao.intervalOverrides(),
        dao.expenses(),
        dao.obdSessions(),
    ) { a, b, o, e, obd -> build(a.a, a.b, a.c, a.d, b.a, b.b, b.c, b.d, o, obd).copy(expenses = e, obdSessions = obd) }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    private fun build(
        v: List<VehicleEntity>, s: List<ServiceEntity>, f: List<FuelEntity>, d: List<DocumentEntity>,
        sy: List<SymptomEntity>, fc: List<FaultCodeEntity>, vo: List<VoltageEntity>, ch: List<CheckEntity>,
        ov: List<IntervalOverrideEntity>, obd: List<ObdSessionEntity>,
    ): Snapshot {
        val records = v.associate { ve ->
            ve.id to records(ve, s.filter { it.vehicleId == ve.id }, f.filter { it.vehicleId == ve.id }, d.filter { it.vehicleId == ve.id },
                sy.filter { it.vehicleId == ve.id }, fc.filter { it.vehicleId == ve.id }, vo.filter { it.vehicleId == ve.id }.maxByOrNull { it.epochDay },
                ch.filter { it.vehicleId == ve.id }, ov.filter { it.vehicleId == ve.id }, obd.firstOrNull { it.vehicleId == ve.id })
        }
        return Snapshot(v, records, s, f, d, sy, fc, vo, ch, ov)
    }

    private fun records(
        ve: VehicleEntity, s: List<ServiceEntity>, f: List<FuelEntity>, d: List<DocumentEntity>, sy: List<SymptomEntity>,
        fc: List<FaultCodeEntity>, vo: VoltageEntity?, ch: List<CheckEntity>, ov: List<IntervalOverrideEntity>, live: ObdSessionEntity?,
    ) = VehicleRecords(
        vehicle = ve.toModel(),
        baselineKm = ve.baselineKm,
        services = s.map { it.toModel() },
        documents = d.mapNotNull { it.toModel() },
        fuel = f.map { it.toModel() },
        checks = ch.map { CheckResult(it.partId, it.passed, it.epochDay) },
        symptoms = sy.map { ReportedSymptom(it.partId, it.symptomId, it.epochDay, it.resolved) },
        voltage = vo?.let { VoltageReading(it.volts, it.nominalVolts, it.epochDay) },
        faultCodes = if (fc.isEmpty()) emptyList() else fc.map { DiagnosticTroubleCode(it.code, dtc[it.code]) },
        intervalOverrides = ov.associate { it.partId to IntervalOverride(it.intervalKm, it.intervalMonths, it.hidden) },
        liveCheck = live?.let { com.garidoctor.core.obd.LiveSummary.fromJson(it.summaryJson) },
        liveCheckEpochDay = live?.epochDay,
    )

    /** Records loaded directly (for workers that don't observe flows). */
    suspend fun recordsOnce(ve: VehicleEntity) = records(
        ve, dao.servicesOnce(ve.id), dao.fuelOnce(ve.id), dao.documentsOnce(ve.id), dao.symptomsOnce(ve.id),
        dao.faultCodesOnce(ve.id), dao.latestVoltage(ve.id), dao.checksOnce(ve.id), dao.intervalOverridesOnce(ve.id), dao.latestObdSession(ve.id),
    )

    fun checkup(r: VehicleRecords) = registry().template(r.vehicle.templateId)?.let { VehicleDoctor.checkup(it, r, today()) }

    // ---- writes ----
    suspend fun addVehicle(v: VehicleEntity): Long {
        val id = dao.insert(v)
        dao.insert(OdometerEntity(vehicleId = id, km = v.odometerKm, epochDay = v.createdAtEpochDay, source = "manual"))
        return id
    }
    suspend fun updateVehicle(v: VehicleEntity) = dao.update(v)

    /**
     * Vehicles added as "not listed" get linked to their catalogue preset (and its service
     * intervals) as soon as that model appears. Runs whenever the templates (re)load.
     */
    suspend fun linkCustomModels(reg: TemplateRegistry): Int {
        var linked = 0
        dao.vehiclesOnce().filter { it.modelPresetId == null && !it.customModel.isNullOrBlank() }.forEach { v ->
            reg.template(v.templateId)?.findModel(v.customBrand, v.customModel)?.let { p ->
                dao.update(v.copy(modelPresetId = p.id)); linked++
            }
        }
        return linked
    }
    suspend fun deleteVehicle(v: VehicleEntity) = dao.delete(v)

    /** Odometer only moves forward; returns false if the reading was lower than the current one. */
    suspend fun updateOdometer(vehicleId: Long, km: Int, source: String): Boolean {
        val v = dao.vehicle(vehicleId) ?: return false
        if (km < v.odometerKm) return false
        dao.update(v.copy(odometerKm = km))
        dao.insert(OdometerEntity(vehicleId = vehicleId, km = km, epochDay = today(), source = source))
        return true
    }

    suspend fun addService(s: ServiceEntity) { dao.insert(s); updateOdometer(s.vehicleId, s.odometerKm, "manual") }
    suspend fun deleteService(id: Long) = dao.deleteService(id)
    suspend fun addFuel(f: FuelEntity) { dao.insert(f); updateOdometer(f.vehicleId, f.odometerKm, "fuel") }
    suspend fun deleteFuel(id: Long) = dao.deleteFuel(id)
    suspend fun addExpense(e: ExpenseEntity) = dao.insert(e)
    suspend fun deleteExpense(id: Long) = dao.deleteExpense(id)
    suspend fun addObdSession(o: ObdSessionEntity) = dao.insert(o)
    suspend fun deleteObdSession(id: Long) = dao.deleteObdSession(id)
    suspend fun addDocument(d: DocumentEntity) = dao.insert(d)
    suspend fun updateDocument(d: DocumentEntity) = dao.update(d)
    suspend fun deleteDocument(id: Long) = dao.deleteDocument(id)
    suspend fun addCheck(c: CheckEntity) = dao.insert(c)
    suspend fun addSymptom(s: SymptomEntity) = dao.insert(s)
    suspend fun resolveSymptom(id: Long) = dao.resolveSymptom(id)
    suspend fun addVoltage(v: VoltageEntity) = dao.insert(v)
    suspend fun replaceFaultCodes(vehicleId: Long, codes: List<String>) {
        dao.clearFaultCodes(vehicleId)
        codes.forEach { dao.insert(FaultCodeEntity(vehicleId = vehicleId, code = it, epochDay = today())) }
    }
    suspend fun vehiclesOnce() = dao.vehiclesOnce()
    private suspend fun override(vehicleId: Long, partId: String) = dao.intervalOverridesOnce(vehicleId).firstOrNull { it.partId == partId }

    /** Saves a row, or drops it when it no longer changes anything (built-in, default interval, not hidden). */
    private suspend fun save(o: IntervalOverrideEntity) =
        if (!o.partId.startsWith(CUSTOM_PART_PREFIX) && o.intervalKm == null && o.intervalMonths == null && !o.hidden) dao.deleteOverride(o.vehicleId, o.partId)
        else dao.upsert(o)

    suspend fun setInterval(vehicleId: Long, partId: String, km: Int?, months: Int?) =
        save((override(vehicleId, partId) ?: IntervalOverrideEntity(vehicleId, partId, null, null)).copy(intervalKm = km, intervalMonths = months))

    suspend fun setHidden(vehicleId: Long, partId: String, hidden: Boolean) =
        save((override(vehicleId, partId) ?: IntervalOverrideEntity(vehicleId, partId, null, null)).copy(hidden = hidden))

    /** A service the user tracks themselves; its log entries ("custom:<name>") link to it by name. */
    suspend fun addCustomService(vehicleId: Long, name: String, km: Int?, months: Int?) =
        dao.upsert(IntervalOverrideEntity(vehicleId, CUSTOM_PART_PREFIX + name.trim(), km, months))

    /** Stops tracking a custom service; its past log entries stay in the history. */
    suspend fun removeCustomService(vehicleId: Long, partId: String) = dao.deleteOverride(vehicleId, partId)
}
