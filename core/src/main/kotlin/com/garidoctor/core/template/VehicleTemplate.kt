package com.garidoctor.core.template

import com.garidoctor.core.model.DocumentType
import com.garidoctor.core.model.EnergyType
import com.garidoctor.core.model.L10n
import kotlinx.serialization.Serializable

/** Health-score category a part belongs to (used for grouping and for icons in the UI). */
@Serializable
enum class PartCategory { ENGINE_OIL, BRAKES, TYRES, BATTERY, DRIVE, FILTER, IGNITION, COOLING, ELECTRICAL, TRACTION_BATTERY, CNG_KIT, BODY, OTHER }

/**
 * A maintainable part. Intervals are "whichever comes first". [weight] is the maximum
 * number of points this part can take off the health score.
 */
@Serializable
data class PartTemplate(
    val id: String,
    val name: L10n,
    val category: PartCategory,
    val intervalKm: Int? = null,
    val intervalMonths: Int? = null,
    val weight: Int,
    /** Id of a guided visual check for this part, if any. */
    val checkId: String? = null,
    /** Rough service cost in BDT shown next to reminders. */
    val costMinBdt: Int? = null,
    val costMaxBdt: Int? = null,
    /** Energy types this part exists on (engine oil: not on EVs; CNG kit: only CNG). Null = all. */
    val energies: List<EnergyType>? = null,
)

/** Per-model override of a part's interval (e.g. Yamaha FZ oil every 2,000 km). */
@Serializable
/**
 * The user's own setting for one service on one vehicle: a different interval, [hidden] for a
 * service the vehicle doesn't have, or, for an id starting with [CUSTOM_PREFIX], a whole service
 * the user added themselves ("custom:Dashcam check").
 */
data class IntervalOverride(val intervalKm: Int? = null, val intervalMonths: Int? = null, val hidden: Boolean = false) {
    companion object { const val CUSTOM_PREFIX = "custom:" }
}

@Serializable
data class ModelPreset(
    val id: String,
    val brand: String,
    val model: String,
    val energyType: EnergyType? = null,
    val overrides: Map<String, IntervalOverride> = emptyMap(),
)

@Serializable
data class GuidedCheck(
    val id: String,
    val title: L10n,
    val steps: List<L10n>,
    /** Reference states the user compares against; each maps to pass or fail. */
    val references: List<CheckReference>,
)

@Serializable
data class CheckReference(val label: L10n, val description: L10n, val passes: Boolean, val image: String? = null)

/**
 * A vehicle-type template. Adding a vehicle type means adding one of these JSON files
 * (bundled under resources/templates, overridable via Firebase Remote Config) — no code.
 */
@Serializable
data class VehicleTemplate(
    val id: String,
    val version: Int = 1,
    val name: L10n,
    val defaultEnergy: EnergyType,
    val parts: List<PartTemplate>,
    val documents: List<DocumentType>,
    val models: List<ModelPreset> = emptyList(),
    val checks: List<GuidedCheck> = emptyList(),
    val symptomTreeId: String? = null,
    val supportsObd: Boolean = false,
    val fleetFriendly: Boolean = false,
) {
    fun part(id: String): PartTemplate? = parts.firstOrNull { it.id == id }
    fun model(id: String?): ModelPreset? = id?.let { mid -> models.firstOrNull { it.id == mid } }

    /**
     * Preset matching a brand/model the user typed ("toyota", "corolla-axio" → Corolla Axio),
     * ignoring case, spaces and punctuation. Used to link "not listed" vehicles once their model
     * is added to the catalogue.
     */
    fun findModel(brand: String?, model: String?): ModelPreset? {
        val b = norm(brand).ifEmpty { return null }
        val m = norm(model).ifEmpty { return null }
        return models.firstOrNull { norm(it.brand) == b && norm(it.model) == m }
    }

    private fun norm(s: String?): String = s.orEmpty().lowercase().filter { it.isLetterOrDigit() }
    fun check(id: String?): GuidedCheck? = id?.let { cid -> checks.firstOrNull { it.id == cid } }

    /**
     * Effective interval for a part: template default → model preset override → the user's own
     * override for this vehicle (users can always edit intervals).
     */
    fun effectivePart(partId: String, modelId: String?, user: Map<String, IntervalOverride> = emptyMap()): PartTemplate? {
        var p = part(partId) ?: return null
        listOfNotNull(model(modelId)?.overrides?.get(partId), user[partId]).forEach { o ->
            p = p.copy(intervalKm = o.intervalKm ?: p.intervalKm, intervalMonths = o.intervalMonths ?: p.intervalMonths)
        }
        return p
    }

    /** Parts that apply to this vehicle ([energy] filters out e.g. engine oil on an EV), with effective intervals. */
    fun effectiveParts(modelId: String?, user: Map<String, IntervalOverride> = emptyMap(), energy: EnergyType? = null): List<PartTemplate> =
        parts.filter { (energy == null || it.energies == null || energy in it.energies) && user[it.id]?.hidden != true }
            .map { effectivePart(it.id, modelId, user)!! } + customParts(user)

    /** The user's own services, tracked like built-in ones (low weight: they are reminders, not safety items). */
    fun customParts(user: Map<String, IntervalOverride>): List<PartTemplate> = user
        .filter { (id, o) -> id.startsWith(IntervalOverride.CUSTOM_PREFIX) && !o.hidden && (o.intervalKm != null || o.intervalMonths != null) }
        .map { (id, o) ->
            val name = id.removePrefix(IntervalOverride.CUSTOM_PREFIX)
            PartTemplate(id, L10n(name, name), PartCategory.OTHER, o.intervalKm, o.intervalMonths, weight = 4)
        }.sortedBy { it.name.en.lowercase() }
}
