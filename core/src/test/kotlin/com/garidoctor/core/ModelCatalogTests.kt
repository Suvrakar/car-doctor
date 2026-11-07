package com.garidoctor.core

import com.garidoctor.core.template.TemplateRegistry
import kotlin.test.*

/** Model presets: bundled catalogue sanity, remote additions without an app update, and matching typed-in models. */
class ModelCatalogTests {
    private fun registry() = TemplateRegistry.fromClasspath()

    @Test fun bundledCatalogueCoversTheBangladeshMarket() {
        val r = registry()
        assertTrue(r.template("car")!!.models.size >= 70)
        assertTrue(r.template("motorcycle")!!.models.size >= 60)
        assertTrue(r.template("suv")!!.models.size >= 50)
    }

    @Test fun bundledModelIdsAreUniqueAndOriginalIdsStillExist() {
        val r = registry()
        r.all.forEach { t ->
            val ids = t.models.map { it.id }
            assertEquals(ids.size, ids.toSet().size, "duplicate model ids in ${t.id}")
        }
        // Saved vehicles reference these ids; they must never be renamed.
        listOf("toyota_axio", "toyota_avanza", "toyota_avanza_2012", "toyota_axio_cng").forEach { assertNotNull(r.template("car")!!.model(it), it) }
        assertNotNull(r.template("motorcycle")!!.model("bajaj_pulsar_150"))
    }

    @Test fun validateRejectsDuplicateModelIds() {
        val t = registry().template("car")!!
        val dup = t.copy(models = t.models + t.models.first())
        assertTrue(TemplateRegistry.validate(dup).any { "duplicate model" in it.message })
    }

    @Test fun remoteModelsAreAddedAndExistingOnesUpdated() {
        val r = registry()
        val before = r.template("car")!!.models.size
        val issues = r.applyRemoteModels("car", """[
            {"id":"toyota_corolla_2030","brand":"Toyota","model":"Corolla (2030)","overrides":{"engine_oil":{"intervalKm":10000}}},
            {"id":"toyota_axio","brand":"Toyota","model":"Corolla Axio","overrides":{"engine_oil":{"intervalKm":6000}}}
        ]""")
        assertEquals(emptyList(), issues)
        val car = r.template("car")!!
        assertEquals(before + 1, car.models.size)
        assertEquals(10000, car.effectivePart("engine_oil", "toyota_corolla_2030")!!.intervalKm)
        assertEquals(6000, car.effectivePart("engine_oil", "toyota_axio")!!.intervalKm)
    }

    @Test fun badRemoteModelsAreRejectedAndLeaveTheCatalogueUntouched() {
        val r = registry()
        val before = r.template("car")!!.models
        assertTrue(r.applyRemoteModels("car", "not json").isNotEmpty())
        assertTrue(r.applyRemoteModels("car", """[{"id":"x","brand":"B","model":"M","overrides":{"no_such_part":{"intervalKm":1}}}]""").isNotEmpty())
        assertTrue(r.applyRemoteModels("car", """[{"id":"","brand":"B","model":"M"}]""").isNotEmpty())
        assertTrue(r.applyRemoteModels("no_such_type", "[]").isNotEmpty())
        assertEquals(before, r.template("car")!!.models)
    }

    @Test fun typedInModelMatchesAPresetIgnoringCaseSpacingAndPunctuation() {
        val car = registry().template("car")!!
        assertEquals("toyota_axio", car.findModel("toyota", "corolla  axio")?.id)
        assertEquals("toyota_axio", car.findModel(" TOYOTA ", "Corolla-Axio")?.id)
        assertNull(car.findModel("Toyota", "Imaginary 9000"))
        assertNull(car.findModel(null, "Axio"))
    }
}

/** Parts only apply to the energy types that have them (no engine oil on an EV, no CNG kit on a petrol car). */
class EnergyPartsTests {
    private val car = TemplateRegistry.fromClasspath().template("car")!!
    private fun ids(e: com.garidoctor.core.model.EnergyType?) = car.effectiveParts(null, energy = e).map { it.id }

    @Test fun electricCarHasNoEngineParts() {
        val ev = ids(com.garidoctor.core.model.EnergyType.ELECTRIC_LITHIUM)
        listOf("engine_oil", "air_filter", "fuel_filter", "spark_plugs", "atf", "cng_kit_tune", "cng_filter").forEach { assertFalse(it in ev, it) }
        listOf("brake_pads", "tyres", "battery", "coolant", "ac_filter").forEach { assertTrue(it in ev, it) }
    }

    @Test fun petrolCarHasNoCngKitAndDieselHasNoSparkPlugs() {
        val octane = ids(com.garidoctor.core.model.EnergyType.OCTANE)
        assertTrue("engine_oil" in octane && "spark_plugs" in octane)
        assertFalse("cng_kit_tune" in octane)
        assertFalse("spark_plugs" in ids(com.garidoctor.core.model.EnergyType.DIESEL))
        assertTrue("cng_kit_tune" in ids(com.garidoctor.core.model.EnergyType.PETROL_CNG))
    }

    @Test fun noEnergyMeansEveryPart() = assertEquals(car.parts.size, ids(null).size)

    @Test fun electricModelsAreMarkedElectric() {
        val r = TemplateRegistry.fromClasspath()
        assertEquals(com.garidoctor.core.model.EnergyType.ELECTRIC_LITHIUM, r.template("car")!!.findModel("BYD", "Dolphin")?.energyType)
        assertEquals(com.garidoctor.core.model.EnergyType.ELECTRIC_LITHIUM, r.template("suv")!!.findModel("Tesla", "Model Y")?.energyType)
    }
}
