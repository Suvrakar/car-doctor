package com.garidoctor.core

import com.garidoctor.core.model.EnergyType
import com.garidoctor.core.template.IntervalOverride
import com.garidoctor.core.template.TemplateRegistry
import kotlin.test.*

/** Users add their own tracked services and hide ones their vehicle doesn't have. */
class CustomServiceTests {
    private val car = TemplateRegistry.fromClasspath().template("car")!!

    @Test fun customServiceIsTrackedWithItsOwnInterval() {
        val parts = car.effectiveParts(null, mapOf("custom:Dashcam check" to IntervalOverride(intervalMonths = 3)), EnergyType.OCTANE)
        val p = parts.single { it.id == "custom:Dashcam check" }
        assertEquals("Dashcam check", p.name.en)
        assertEquals(3, p.intervalMonths)
        assertNull(p.intervalKm)
    }

    @Test fun customServiceWithoutAnyIntervalIsIgnored() =
        assertTrue(car.effectiveParts(null, mapOf("custom:Wash" to IntervalOverride())).none { it.id == "custom:Wash" })

    @Test fun hiddenPartIsLeftOut() {
        val ids = car.effectiveParts(null, mapOf("timing_belt" to IntervalOverride(hidden = true))).map { it.id }
        assertFalse("timing_belt" in ids)
        assertTrue("engine_oil" in ids)
    }

    @Test fun newBuiltInServicesExist() {
        listOf("wheel_alignment", "suspension_check", "drive_belt", "timing_belt", "throttle_cleaning", "power_steering_fluid").forEach { assertNotNull(car.part(it), it) }
        assertNotNull(TemplateRegistry.fromClasspath().template("suv")!!.part("differential_oil"))
        assertNotNull(TemplateRegistry.fromClasspath().template("motorcycle")!!.part("general_service"))
    }

    @Test fun timingBeltIsNotOnAnElectricCar() =
        assertFalse("timing_belt" in car.effectiveParts(null, energy = EnergyType.ELECTRIC_LITHIUM).map { it.id })
}
