package com.garidoctor.core.template

import com.garidoctor.core.symptom.SymptomTree
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Validation problem found in a template. Templates that fail validation are rejected. */
data class TemplateIssue(val templateId: String, val message: String)

/**
 * Holds all vehicle templates and symptom trees. Bundled JSON is loaded first; remote JSON
 * (Firebase Remote Config) replaces a bundled template only if its version is newer and it validates.
 */
class TemplateRegistry private constructor(
    private val templates: MutableMap<String, VehicleTemplate>,
    private val trees: MutableMap<String, SymptomTree>,
) {
    val isEmpty: Boolean get() = templates.isEmpty()
    val all: List<VehicleTemplate> get() = templates.values.sortedBy { ORDER.indexOf(it.id).let { i -> if (i < 0) 99 else i } }
    fun template(id: String): VehicleTemplate? = templates[id]
    fun tree(id: String?): SymptomTree? = id?.let { trees[it] }
    val allTrees: Collection<SymptomTree> get() = trees.values

    /** Apply a remote template JSON. Returns issues; empty list means it was accepted (or older and ignored). */
    fun applyRemoteTemplate(jsonText: String): List<TemplateIssue> {
        val t = try { json.decodeFromString(VehicleTemplate.serializer(), jsonText) } catch (e: Exception) {
            return listOf(TemplateIssue("?", "parse error: ${e.message}"))
        }
        val issues = validate(t)
        if (issues.isNotEmpty()) return issues
        val current = templates[t.id]
        if (current == null || t.version > current.version) templates[t.id] = t
        return emptyList()
    }

    /**
     * Add or update model presets for one vehicle type from a JSON array of [ModelPreset]
     * (Remote Config key `models_<templateId>`), so new models ship without an app update.
     * Presets with an existing id replace it; new ids are appended. All-or-nothing: if any entry
     * is invalid nothing changes. Returns issues; empty means accepted.
     */
    fun applyRemoteModels(templateId: String, jsonText: String): List<TemplateIssue> {
        val t = templates[templateId] ?: return listOf(TemplateIssue(templateId, "unknown template"))
        val incoming = try { json.decodeFromString(ListSerializer(ModelPreset.serializer()), jsonText) } catch (e: Exception) {
            return listOf(TemplateIssue(templateId, "parse error: ${e.message}"))
        }
        val blank = incoming.filter { it.id.isBlank() || it.brand.isBlank() || it.model.isBlank() }
        if (blank.isNotEmpty()) return listOf(TemplateIssue(templateId, "model with blank id, brand or model"))
        val byId = LinkedHashMap<String, ModelPreset>()
        t.models.forEach { byId[it.id] = it }
        incoming.forEach { byId[it.id] = it }
        val merged = t.copy(models = byId.values.sortedWith(compareBy({ it.brand.lowercase() }, { it.model.lowercase() })))
        val issues = validate(merged)
        if (issues.isNotEmpty()) return issues
        templates[templateId] = merged
        return emptyList()
    }

    fun applyRemoteTree(jsonText: String): Boolean = try {
        val tree = json.decodeFromString(SymptomTree.serializer(), jsonText)
        if (tree.validate().isEmpty()) { trees[tree.id] = tree; true } else false
    } catch (_: Exception) { false }

    companion object {
        val json = Json { ignoreUnknownKeys = true; isLenient = true }
        private val ORDER = listOf("motorcycle", "scooter", "car", "cng_auto", "easy_bike", "e_scooter", "suv", "microbus", "bus", "pickup", "truck", "other")
        val BUNDLED_TEMPLATES = ORDER
        val BUNDLED_TREES = listOf("motorcycle", "car", "easy_bike", "cng_auto", "heavy")

        fun validate(t: VehicleTemplate): List<TemplateIssue> {
            val out = mutableListOf<TemplateIssue>()
            if (t.parts.isEmpty()) out += TemplateIssue(t.id, "no parts")
            val ids = t.parts.map { it.id }
            if (ids.size != ids.toSet().size) out += TemplateIssue(t.id, "duplicate part ids")
            t.parts.forEach { p ->
                if (p.weight !in 1..40) out += TemplateIssue(t.id, "part ${p.id} weight ${p.weight} out of 1..40")
                if (p.intervalKm == null && p.intervalMonths == null) out += TemplateIssue(t.id, "part ${p.id} has no interval")
                if (p.energies != null && p.energies.isEmpty()) out += TemplateIssue(t.id, "part ${p.id} has an empty energies list")
                if (p.checkId != null && t.checks.none { it.id == p.checkId }) out += TemplateIssue(t.id, "part ${p.id} references missing check ${p.checkId}")
            }
            val modelIds = t.models.map { it.id }
            if (modelIds.size != modelIds.toSet().size) out += TemplateIssue(t.id, "duplicate model ids")
            t.models.forEach { m -> m.overrides.keys.filter { it !in ids }.forEach { out += TemplateIssue(t.id, "model ${m.id} overrides unknown part $it") } }
            return out
        }

        /** Load from a resource reader (classpath in tests, Android assets in the app). */
        fun load(read: (String) -> String?): TemplateRegistry {
            val templates = LinkedHashMap<String, VehicleTemplate>()
            BUNDLED_TEMPLATES.forEach { id ->
                val text = read("templates/$id.json") ?: return@forEach
                val t = json.decodeFromString(VehicleTemplate.serializer(), text)
                val issues = validate(t)
                require(issues.isEmpty()) { "Bundled template $id invalid: $issues" }
                templates[t.id] = t
            }
            val trees = LinkedHashMap<String, SymptomTree>()
            BUNDLED_TREES.forEach { id ->
                val text = read("symptoms/$id.json") ?: return@forEach
                val tree = json.decodeFromString(SymptomTree.serializer(), text)
                val issues = tree.validate()
                require(issues.isEmpty()) { "Bundled tree $id invalid: $issues" }
                trees[tree.id] = tree
            }
            return TemplateRegistry(templates, trees)
        }

        /** Placeholder used while the real registry loads in the background. */
        fun empty(): TemplateRegistry = TemplateRegistry(LinkedHashMap(), LinkedHashMap())

        fun fromClasspath(): TemplateRegistry = load { path ->
            TemplateRegistry::class.java.classLoader.getResourceAsStream(path)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }
    }
}
