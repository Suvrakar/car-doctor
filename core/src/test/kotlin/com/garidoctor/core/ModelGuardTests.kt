package com.garidoctor.core

import com.garidoctor.core.template.ModelGuard
import com.garidoctor.core.template.ModelGuard.Problem
import com.garidoctor.core.template.TemplateRegistry
import kotlin.test.*

/** Typed-in models must look like real vehicles before they're saved or sent for review. */
class ModelGuardTests {
    private val all = TemplateRegistry.fromClasspath().all

    private fun check(type: String, brand: String, model: String) = ModelGuard.check(type, brand, model, all)
    private fun problem(type: String, brand: String, model: String) = check(type, brand, model).problem

    @Test fun realModelsPass() {
        listOf(
            Triple("car", "Toyota", "Corolla Cross"), Triple("car", "Ford", "F-150"), Triple("car", "Peugeot", "3008"),
            Triple("car", "Tesla", "Model 3"), Triple("suv", "Land Rover", "Defender 110"), Triple("car", "Alfa Romeo", "Giulia"),
            Triple("motorcycle", "Yamaha", "R15 V4"), Triple("motorcycle", "Royal Enfield", "Classic 350"), Triple("scooter", "Vespa", "GTS 300"),
            Triple("truck", "Scania", "R 450"), Triple("bus", "Volvo", "B11R"), Triple("car", "Mercedes-Benz", "C 200 (W206)"),
            Triple("car", "BMW", "M3"), Triple("car", "Toyota", "86"), Triple("car", "Mitsubishi", "Lancer Evolution X"),
        ).forEach { (t, b, m) -> assertNull(problem(t, b, m), "$b $m should pass") }
    }

    @Test fun brandSpellingIsNormalised() {
        assertEquals("Škoda", check("car", "skoda", "Octavia").brand)
        assertEquals("Mercedes-Benz", check("car", "mercedes", "E 300").brand)
        assertEquals("Volkswagen", check("car", "VW", "Golf").brand)
        assertEquals("Toyota", check("car", "  toyota ", "Yaris").brand)
    }

    @Test fun brandRepeatedInModelIsDropped() {
        val v = check("car", "Toyota", "Toyota  Corolla")
        assertTrue(v.ok); assertEquals("Corolla", v.model)
    }

    @Test fun unknownAndWrongTypeBrandsAreBlocked() {
        assertEquals(Problem.BRAND_EMPTY, problem("car", " ", "Corolla"))
        assertEquals(Problem.BRAND_UNKNOWN, problem("car", "Apple", "Car"))
        assertEquals(Problem.BRAND_UNKNOWN, problem("car", "Banana", "Split"))
        assertEquals(Problem.BRAND_WRONG_TYPE, problem("motorcycle", "Tesla", "Cyberbike"))
        assertEquals(Problem.BRAND_WRONG_TYPE, problem("car", "Royal Enfield", "Classic"))
        assertEquals(Problem.BRAND_WRONG_TYPE, problem("car", "Scania", "R 450"))
    }

    @Test fun junkModelsAreBlocked() {
        assertEquals(Problem.MODEL_EMPTY, problem("car", "Toyota", ""))
        assertEquals(Problem.TOO_LONG, problem("car", "Toyota", "C".repeat(41)))
        assertEquals(Problem.BAD_CHARACTERS, problem("car", "Toyota", "Corolla 🚗"))
        assertEquals(Problem.BAD_CHARACTERS, problem("car", "Toyota", "Corolla <script>"))
        assertEquals(Problem.CONTACT_OR_LINK, problem("car", "Toyota", "www.cheapcars"))
        assertEquals(Problem.CONTACT_OR_LINK, problem("car", "Toyota", "call 01712345678"))
        assertEquals(Problem.CONTACT_OR_LINK, problem("car", "Toyota", "me@mail"))
        assertEquals(Problem.OFFENSIVE, problem("car", "Toyota", "Fuck"))
        assertEquals(Problem.OFFENSIVE, problem("car", "Toyota", "bullshitmobile"))
        listOf("test", "asdf", "unknown", "My car", "N/A", "aaaaaa", "xkcdq", "qwerty123", "Toyota", "iPhone 15",
            "this is my car please", "a b c d e f g").forEach { assertEquals(Problem.NOT_A_MODEL, problem("car", "Toyota", it), it) }
    }

    /** The guard must never block a model that is genuinely in our catalogue. */
    @Test fun everyCatalogueModelPasses() {
        val blocked = all.flatMap { t -> t.models.filter { it.brand != "Generic" }.mapNotNull { m ->
            check(t.id, m.brand, m.model).problem?.let { "${t.id}: ${m.brand} ${m.model} → $it" } } }
        assertTrue(blocked.isEmpty(), blocked.joinToString("\n"))
    }

    @Test fun suggestionsAreThePickersBrands() {
        val moto = ModelGuard.suggestions("motorcycle", all)
        assertTrue("Yamaha" in moto && "Royal Enfield" in moto)
        assertFalse("Tesla" in moto)
        assertTrue("Toyota" in ModelGuard.suggestions("car", all))
    }
}
