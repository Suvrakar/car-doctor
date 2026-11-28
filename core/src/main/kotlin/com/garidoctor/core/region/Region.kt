package com.garidoctor.core.region

import com.garidoctor.core.model.EfficiencyUnit
import kotlin.math.roundToInt

enum class DistanceUnit(val symbol: String) { KM("km"), MI("mi") }
enum class VolumeUnit(val symbol: String) { LITRE("L"), US_GALLON("gal"), UK_GALLON("gal") }

/**
 * Where the user is and how they measure. Everything is stored metric (km, litres); this only
 * changes what's shown and how typed numbers are read. [currency] is an ISO 4217 code; amounts are
 * kept as typed (no exchange rates).
 */
data class Region(
    val country: String,
    val currency: String,
    val distance: DistanceUnit,
    val volume: VolumeUnit,
) {
    val southAsia: Boolean get() = country in SOUTH_ASIA

    fun km(km: Number): Double = if (distance == DistanceUnit.MI) km.toDouble() / KM_PER_MI else km.toDouble()
    /** A distance the user typed in their unit, as whole km for storage. */
    fun toKm(value: Double): Int = (if (distance == DistanceUnit.MI) value * KM_PER_MI else value).roundToInt()

    fun litres(l: Double): Double = when (volume) { VolumeUnit.LITRE -> l; VolumeUnit.US_GALLON -> l / L_PER_US_GAL; VolumeUnit.UK_GALLON -> l / L_PER_UK_GAL }
    fun toLitres(v: Double): Double = when (volume) { VolumeUnit.LITRE -> v; VolumeUnit.US_GALLON -> v * L_PER_US_GAL; VolumeUnit.UK_GALLON -> v * L_PER_UK_GAL }

    /** Fuel economy in the local convention: km/L, mpg (US or UK). CNG (km/m³) and EV (km/charge) only convert the distance. */
    fun economy(value: Double, unit: EfficiencyUnit): Pair<Double, String> = when {
        unit == EfficiencyUnit.KM_PER_LITRE && distance == DistanceUnit.MI && volume != VolumeUnit.LITRE ->
            (value * (if (volume == VolumeUnit.US_GALLON) L_PER_US_GAL else L_PER_UK_GAL) / KM_PER_MI) to "mpg"
        unit == EfficiencyUnit.KM_PER_LITRE && distance == DistanceUnit.MI -> value / KM_PER_MI to "mi/L"
        unit == EfficiencyUnit.KM_PER_M3 && distance == DistanceUnit.MI -> value / KM_PER_MI to "mi/m³"
        unit == EfficiencyUnit.KM_PER_CHARGE && distance == DistanceUnit.MI -> value / KM_PER_MI to "mi/charge"
        else -> value to unit.label.en
    }

    /** Running cost per km becomes per mile where miles are used. */
    fun perDistance(costPerKm: Double): Double = if (distance == DistanceUnit.MI) costPerKm * KM_PER_MI else costPerKm

    companion object {
        const val KM_PER_MI = 1.609344
        const val L_PER_US_GAL = 3.785411784
        const val L_PER_UK_GAL = 4.54609
        val SOUTH_ASIA = setOf("BD", "IN", "PK", "NP", "LK", "BT", "MV", "AF")
        private val MILES = setOf("US", "GB", "LR", "MM", "PR", "VI", "GU", "AS", "MP", "BS", "BZ", "KY", "VG", "FK", "AG", "DM", "GD", "KN", "LC", "VC", "WS")
        private val US_GALLONS = setOf("US", "PR", "VI", "GU", "AS", "MP", "LR", "MM", "BZ", "EC", "SV", "GT", "HN", "NI", "CO", "PE")

        /** Sensible defaults for a country code ("BD", "US", "GB", "DE"…); unknown → metric, USD. */
        fun forCountry(code: String?, currencyOf: (String) -> String? = { null }): Region {
            val cc = code?.uppercase()?.takeIf { it.length == 2 } ?: "US"
            return Region(
                country = cc,
                currency = currencyOf(cc) ?: if (cc == "BD") "BDT" else "USD",
                distance = if (cc in MILES) DistanceUnit.MI else DistanceUnit.KM,
                volume = if (cc in US_GALLONS) VolumeUnit.US_GALLON else VolumeUnit.LITRE,
            )
        }
    }
}

/** The distance unit used when core writes sentences ("Engine oil is 250 mi overdue"). Set by the app from the user's region. */
object DisplayUnits {
    @Volatile var distance: DistanceUnit = DistanceUnit.KM
    fun dist(km: Int): Int = if (distance == DistanceUnit.MI) (km / Region.KM_PER_MI).roundToInt() else km
    val en: String get() = distance.symbol
    val bn: String get() = if (distance == DistanceUnit.MI) "মাইল" else "কিমি"
}
