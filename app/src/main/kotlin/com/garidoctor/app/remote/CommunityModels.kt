package com.garidoctor.app.remote

import android.content.Context
import android.util.Log
import com.garidoctor.core.model.EnergyType
import com.garidoctor.core.template.ModelGuard
import com.garidoctor.core.template.ModelPreset
import com.garidoctor.core.template.TemplateRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Vehicle models from the community, kept in Firestore.
 *
 * - **Approved models** live in `models/{presetId}` (public read, written only by the admin tool) and
 *   reach every phone: the app pulls documents changed since its last sync and caches them on disk, so
 *   the catalogue grows without an app update and works offline.
 * - **Suggestions**: a model a user types in ("My model isn't listed") is saved on their own vehicle
 *   straight away, so it only ever shows on their phone, and, if they agree, is queued here and sent
 *   to `model_submissions` for review. Only text that passed [ModelGuard] is accepted, and the
 *   Firestore rules check it again. Once an admin approves it, it comes back through `models` and the
 *   user's vehicle links to it automatically.
 *
 * Without Firebase (no google-services.json) suggestions stay queued and approved models are skipped.
 */
class CommunityModels(private val context: Context) {
    private val sp = context.getSharedPreferences("community_models", Context.MODE_PRIVATE)
    private val cacheFile = File(context.filesDir, "community_models.json")
    private val json = TemplateRegistry.json
    private val cacheSerializer = MapSerializer(String.serializer(), ListSerializer(ModelPreset.serializer()))

    private val firebaseReady: Boolean
        get() = runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)

    // ── Approved models ──

    /** Add the cached approved models to [reg] (call before curated Remote Config models, which win). */
    fun applyCached(reg: TemplateRegistry) {
        readCache().forEach { (templateId, presets) ->
            if (presets.isEmpty()) return@forEach
            val issues = reg.applyRemoteModels(templateId, json.encodeToString(ListSerializer(ModelPreset.serializer()), presets))
            if (issues.isNotEmpty()) Log.w(TAG, "cached $templateId rejected: $issues")
        }
    }

    /** Pull approved models changed since the last sync. Returns true if the cache changed. */
    suspend fun sync(): Boolean = withContext(Dispatchers.IO) {
        if (!firebaseReady) return@withContext false
        runCatching {
            val since = sp.getLong(KEY_SYNCED, 0L)
            val docs = FirebaseFirestore.getInstance().collection("models")
                .whereGreaterThan("updated", Timestamp(since / 1000, ((since % 1000) * 1_000_000).toInt()))
                .orderBy("updated").limit(500).get().await().documents
            if (docs.isEmpty()) return@runCatching false
            val cache = readCache().mapValues { (_, v) -> v.associateBy { it.id }.toMutableMap() }.toMutableMap()
            var newest = since
            docs.forEach { d ->
                newest = maxOf(newest, d.getTimestamp("updated")?.toDate()?.time ?: since)
                val templateId = d.getString("templateId") ?: return@forEach
                val bucket = cache.getOrPut(templateId) { mutableMapOf() }
                if (d.getBoolean("hidden") == true) { bucket.remove(d.id); return@forEach }
                val brand = d.getString("brand")?.trim().orEmpty()
                val model = d.getString("model")?.trim().orEmpty()
                if (brand.isEmpty() || model.isEmpty()) return@forEach
                val energy = d.getString("energyType")?.let { runCatching { EnergyType.valueOf(it) }.getOrNull() }
                bucket[d.id] = ModelPreset(id = d.id, brand = brand, model = model, energyType = energy)
            }
            writeCache(cache.mapValues { (_, v) -> v.values.toList() })
            sp.edit().putLong(KEY_SYNCED, newest).apply()
            true
        }.onFailure { Log.w(TAG, "sync failed", it) }.getOrDefault(false)
    }

    private fun readCache(): Map<String, List<ModelPreset>> = runCatching {
        if (cacheFile.exists()) json.decodeFromString(cacheSerializer, cacheFile.readText()) else emptyMap()
    }.getOrDefault(emptyMap())

    private fun writeCache(map: Map<String, List<ModelPreset>>) {
        val tmp = File(cacheFile.path + ".tmp")
        tmp.writeText(json.encodeToString(cacheSerializer, map))
        tmp.renameTo(cacheFile)
    }

    // ── Suggestions ──

    /** True if this model was already suggested from this phone (shown as "In review"). */
    fun wasSuggested(templateId: String, brand: String?, model: String?): Boolean =
        key(templateId, brand.orEmpty(), model.orEmpty()) in sp.getStringSet(KEY_SUGGESTED, emptySet()).orEmpty()

    /** Suggestions left today (a small daily cap keeps the review queue clean). */
    fun suggestionsLeftToday(): Int {
        val today = System.currentTimeMillis() / 86_400_000
        val used = if (sp.getLong(KEY_DAY, -1) == today) sp.getInt(KEY_DAY_COUNT, 0) else 0
        return (DAILY_LIMIT - used).coerceAtLeast(0)
    }

    /**
     * Queue a model for review and try to send it. [brand] and [model] must already have passed
     * [ModelGuard]; anything else is dropped here too.
     */
    suspend fun suggest(templateId: String, brand: String, model: String, energy: EnergyType?, catalogue: TemplateRegistry, lang: String) {
        val v = ModelGuard.check(templateId, brand, model, catalogue.all)
        if (!v.ok || suggestionsLeftToday() == 0 || wasSuggested(templateId, v.brand, v.model)) return
        val today = System.currentTimeMillis() / 86_400_000
        val used = if (sp.getLong(KEY_DAY, -1) == today) sp.getInt(KEY_DAY_COUNT, 0) else 0
        val item = JSONObject().put("templateId", templateId).put("brand", v.brand).put("model", v.model)
            .put("energy", energy?.name ?: JSONObject.NULL).put("lang", lang)
        val queue = queue().put(item)
        sp.edit()
            .putString(KEY_QUEUE, queue.toString())
            .putStringSet(KEY_SUGGESTED, sp.getStringSet(KEY_SUGGESTED, emptySet()).orEmpty() + key(templateId, v.brand, v.model))
            .putLong(KEY_DAY, today).putInt(KEY_DAY_COUNT, used + 1)
            .apply()
        flush()
    }

    /** Send queued suggestions. Safe to call any time; does nothing offline or without Firebase. */
    suspend fun flush() = withContext(Dispatchers.IO) {
        if (!firebaseReady) return@withContext
        val queue = queue()
        if (queue.length() == 0) return@withContext
        val uid = runCatching {
            val auth = FirebaseAuth.getInstance()
            auth.currentUser?.uid ?: auth.signInAnonymously().await().user!!.uid
        }.getOrElse { Log.w(TAG, "no auth", it); return@withContext }
        val left = JSONArray()
        for (i in 0 until queue.length()) {
            val it = queue.getJSONObject(i)
            val templateId = it.getString("templateId"); val brand = it.getString("brand"); val model = it.getString("model")
            val doc = mutableMapOf<String, Any>(
                "templateId" to templateId, "brand" to brand, "model" to model, "uid" to uid,
                "lang" to it.optString("lang", "en"), "status" to "pending", "created" to FieldValue.serverTimestamp(),
            )
            if (!it.isNull("energy")) doc["energy"] = it.getString("energy")
            // One document per user per model: a repeat is refused by the rules and simply dropped.
            val id = sha("$uid|${key(templateId, brand, model)}")
            try {
                FirebaseFirestore.getInstance().collection("model_submissions").document(id).set(doc).await()
            } catch (e: FirebaseFirestoreException) {
                if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) left.put(it) // retry later
                else Log.w(TAG, "suggestion refused (duplicate or invalid): $brand $model")
            } catch (e: Exception) { left.put(it) }
        }
        sp.edit().putString(KEY_QUEUE, left.toString()).apply()
    }

    /** Remove this user's suggestions (account deletion). */
    suspend fun deleteMine(uid: String) {
        val db = FirebaseFirestore.getInstance()
        db.collection("model_submissions").whereEqualTo("uid", uid).get().await().documents.forEach { it.reference.delete().await() }
        sp.edit().remove(KEY_QUEUE).apply()
    }

    private fun queue(): JSONArray = runCatching { JSONArray(sp.getString(KEY_QUEUE, "[]")) }.getOrDefault(JSONArray())

    private fun key(templateId: String, brand: String, model: String) = "$templateId|${ModelGuard.key(brand)}|${ModelGuard.key(model)}"

    private fun sha(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    companion object {
        private const val TAG = "CommunityModels"
        private const val KEY_SYNCED = "synced_ms"
        private const val KEY_QUEUE = "queue"
        private const val KEY_SUGGESTED = "suggested"
        private const val KEY_DAY = "day"
        private const val KEY_DAY_COUNT = "day_count"
        const val DAILY_LIMIT = 5
    }
}
