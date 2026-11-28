package com.garidoctor.core

import com.garidoctor.core.model.EfficiencyUnit
import com.garidoctor.core.region.DistanceUnit
import com.garidoctor.core.region.Region
import com.garidoctor.core.region.VolumeUnit
import kotlin.test.*

class RegionTests {
    @Test fun countryDefaults() {
        assertEquals(Region("US", "USD", DistanceUnit.MI, VolumeUnit.US_GALLON), Region.forCountry("us") { "USD" })
        val gb = Region.forCountry("GB") { "GBP" }
        assertEquals(DistanceUnit.MI, gb.distance); assertEquals(VolumeUnit.LITRE, gb.volume)
        val de = Region.forCountry("DE") { "EUR" }
        assertEquals(DistanceUnit.KM, de.distance); assertEquals("EUR", de.currency)
        assertEquals("BDT", Region.forCountry("BD").currency)
        assertTrue(Region.forCountry("IN").southAsia); assertFalse(de.southAsia)
    }

    @Test fun milesRoundTripThroughKm() {
        val us = Region.forCountry("US")
        assertEquals(5000.0 / 1.609344, us.km(5000), 0.001)
        assertEquals(8047, us.toKm(5000.0))
        assertEquals(5000, Region.forCountry("DE").toKm(5000.0))
    }

    @Test fun economyInLocalUnits() {
        val (mpg, label) = Region.forCountry("US").economy(12.75, EfficiencyUnit.KM_PER_LITRE)
        assertEquals("mpg", label); assertEquals(29.99, mpg, 0.05) // 12.75 km/L ≈ 30 mpg (US)
        val (ukMpg, _) = Region("GB", "GBP", DistanceUnit.MI, VolumeUnit.UK_GALLON).economy(12.75, EfficiencyUnit.KM_PER_LITRE)
        assertEquals(36.0, ukMpg, 0.1)
        assertEquals("km/L", Region.forCountry("DE").economy(15.0, EfficiencyUnit.KM_PER_LITRE).second)
    }

    @Test fun gallonsToLitres() = assertEquals(37.85, Region.forCountry("US").toLitres(10.0), 0.01)
}
