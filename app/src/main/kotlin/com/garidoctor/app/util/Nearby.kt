package com.garidoctor.app.util

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Looper
import com.garidoctor.app.data.Garages
import com.garidoctor.core.model.L10n
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.resume

/** Kinds of place a vehicle owner looks for. [osm] = OpenStreetMap tag filters; [google] = Maps search words. */
enum class PlaceKind(val label: L10n, val osm: List<String>, val google: String) {
    MECHANIC(L10n("Mechanic", "মেকানিক"), listOf("shop=car_repair", "craft=mechanic"), "car mechanic"),
    CAR_SERVICE(L10n("Car service centre", "কার সার্ভিস সেন্টার"), listOf("shop=car", "shop=car_parts"), "car service center"),
    FUEL(L10n("Fuel / CNG", "ফুয়েল / সিএনজি"), listOf("amenity=fuel"), "fuel station"),
    TYRES(L10n("Tyres", "টায়ার"), listOf("shop=tyres"), "tyre shop"),
    CAR_WASH(L10n("Car wash", "কার ওয়াশ"), listOf("amenity=car_wash"), "car wash"),
    BIKE_REPAIR(L10n("Bike repair", "বাইক মেরামত"), listOf("shop=motorcycle_repair", "shop=motorcycle"), "motorcycle repair"),
    OTHER(L10n("Other", "অন্যান্য"), emptyList(), "car repair");

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: OTHER
        val searchable = entries.filter { it.osm.isNotEmpty() }
    }
}

data class NearbyPlace(
    val name: String?, val kind: PlaceKind, val lat: Double, val lng: Double,
    val phone: String?, val address: String?, val hours: String?, val cng: Boolean, val distanceKm: Double,
)

/**
 * Free nearby search on OpenStreetMap data, no key and no billing: Photon (komoot) first, which is
 * fast, then the Overpass API (which also has phone numbers and hours) if Photon is unreachable.
 * Coordinates are rounded to about 100 m before they leave the phone. Google Maps itself is
 * reached by a free search link.
 */
object Nearby {
    private const val UA = "CarDoctorAI-Android/1.0"
    private val OVERPASS = listOf("https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter")
    private val cache = HashMap<String, List<NearbyPlace>>()
    /** Map entries whose "name" is only their category; shown as the category label instead. */
    private val GENERIC = setOf("car", "cars", "mechanic", "car repair", "car_repair", "fuel", "petrol pump", "tyres", "tyre", "car wash",
        "motorcycle", "motorcycle repair", "motorcycle_repair", "car parts", "car_parts", "garage", "workshop")

    /** ~1 km grid cell: small moves (a better GPS fix, walking down the road) reuse the same results. */
    private fun cell(lat: Double, lng: Double) = "%.2f,%.2f".format(java.util.Locale.US, lat, lng)
    private fun key(kind: PlaceKind, lat: Double, lng: Double, english: Boolean) = "$kind:${cell(lat, lng)}:$english"
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    /** Results kept from an earlier search here (memory, then disk, up to a day old); null if none. */
    fun cached(context: Context, kind: PlaceKind, lat: Double, lng: Double, english: Boolean): List<NearbyPlace>? {
        val k = key(kind, lat, lng, english)
        cache[k]?.let { return it }
        return runCatching {
            val f = java.io.File(context.cacheDir, "nearby/${k.replace(':', '_')}.json")
            if (!f.exists() || System.currentTimeMillis() - f.lastModified() > DAY_MS) return null
            val arr = org.json.JSONArray(f.readText())
            (0 until arr.length()).map { i -> arr.getJSONObject(i).let { o ->
                val plat = o.getDouble("lat"); val plng = o.getDouble("lng")
                NearbyPlace(o.optString("name").ifBlank { null }, kind, plat, plng, o.optString("phone").ifBlank { null },
                    o.optString("address").ifBlank { null }, o.optString("hours").ifBlank { null }, o.optBoolean("cng"), Garages.distanceKm(lat, lng, plat, plng))
            } }.sortedBy { it.distanceKm }.also { cache[k] = it }
        }.getOrNull()
    }

    private fun store(context: Context, k: String, list: List<NearbyPlace>) = runCatching {
        val dir = java.io.File(context.cacheDir, "nearby").apply { mkdirs() }
        val arr = org.json.JSONArray()
        list.forEach { p -> arr.put(JSONObject().put("name", p.name ?: "").put("lat", p.lat).put("lng", p.lng).put("phone", p.phone ?: "")
            .put("address", p.address ?: "").put("hours", p.hours ?: "").put("cng", p.cng)) }
        java.io.File(dir, "${k.replace(':', '_')}.json").writeText(arr.toString())
    }

    suspend fun search(context: Context, kind: PlaceKind, lat: Double, lng: Double, english: Boolean = true, fresh: Boolean = false): List<NearbyPlace> = withContext(Dispatchers.IO) {
        val k = key(kind, lat, lng, english)
        if (!fresh) cache[k]?.let { return@withContext it.map { p -> p.copy(distanceKm = Garages.distanceKm(lat, lng, p.lat, p.lng)) }.sortedBy { it.distanceKm } }
        val la = "%.3f".format(java.util.Locale.US, lat).toDouble(); val lo = "%.3f".format(java.util.Locale.US, lng).toDouble()
        // One request covers a town (10 km); only rural areas with almost nothing nearby widen to 40 km.
        var out = emptyList<NearbyPlace>()
        for (radiusKm in listOf(10, 40)) {
            out = try { photon(kind, la, lo, radiusKm, lat, lng, english) } catch (e: Exception) {
                OVERPASS.firstNotNullOfOrNull { url -> runCatching { overpass(url, kind, la, lo, radiusKm * 1000, lat, lng) }.getOrNull() } ?: throw e
            }
            if (out.size >= 3) break
        }
        out.also { cache[k] = it; store(context, k, it) }
    }

    /** Fills the cache for the other categories in the background, so switching chips is instant. */
    suspend fun prefetch(context: Context, lat: Double, lng: Double, english: Boolean, except: PlaceKind) {
        PlaceKind.searchable.filter { it != except && cached(context, it, lat, lng, english) == null }.forEach { k ->
            runCatching { search(context, k, lat, lng, english) }
            kotlinx.coroutines.delay(300) // be polite to the free server
        }
    }

    /** The last position the user searched from, so the next visit can start instantly. */
    fun rememberPosition(context: Context, lat: Double, lng: Double) =
        context.getSharedPreferences("nearby", Context.MODE_PRIVATE).edit().putFloat("lat", lat.toFloat()).putFloat("lng", lng.toFloat()).apply()

    // ── A location the user pinned on the map: used instead of GPS until they switch back ──
    fun pinned(context: Context): Pair<Double, Double>? = context.getSharedPreferences("nearby", Context.MODE_PRIVATE).let { sp ->
        if (sp.contains("pin_lat")) sp.getFloat("pin_lat", 0f).toDouble() to sp.getFloat("pin_lng", 0f).toDouble() else null
    }
    fun setPinned(context: Context, lat: Double, lng: Double) {
        context.getSharedPreferences("nearby", Context.MODE_PRIVATE).edit().putFloat("pin_lat", lat.toFloat()).putFloat("pin_lng", lng.toFloat()).apply()
        rememberPosition(context, lat, lng)
    }
    fun clearPinned(context: Context) = context.getSharedPreferences("nearby", Context.MODE_PRIVATE).edit().remove("pin_lat").remove("pin_lng").apply()

    fun lastPosition(context: Context): Pair<Double, Double>? = context.getSharedPreferences("nearby", Context.MODE_PRIVATE).let { sp ->
        if (sp.contains("lat")) sp.getFloat("lat", 0f).toDouble() to sp.getFloat("lng", 0f).toDouble() else null
    }

    private fun get(url: String, timeoutMs: Int): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = timeoutMs; readTimeout = timeoutMs; setRequestProperty("User-Agent", UA) }
        try {
            if (conn.responseCode != 200) throw java.io.IOException("Map server busy (${conn.responseCode})")
            return conn.inputStream.bufferedReader().readText()
        } finally { conn.disconnect() }
    }

    private fun photon(kind: PlaceKind, la: Double, lo: Double, radiusKm: Int, myLat: Double, myLng: Double, english: Boolean): List<NearbyPlace> {
        val tags = kind.osm.joinToString("") { "&osm_tag=" + it.replace('=', ':') }
        val url = "https://photon.komoot.io/reverse?lat=$la&lon=$lo&radius=$radiusKm&limit=50$tags" + if (english) "&lang=en" else ""
        val feats = JSONObject(get(url, 8_000)).optJSONArray("features") ?: return emptyList()
        return (0 until feats.length()).mapNotNull { i ->
            val f = feats.getJSONObject(i)
            val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            val p = f.optJSONObject("properties") ?: JSONObject()
            fun prop(k: String) = p.optString(k).takeIf { it.isNotBlank() }
            NearbyPlace(
                name = prop("name")?.takeUnless { it.lowercase() in GENERIC }, kind = kind, lat = c.getDouble(1), lng = c.getDouble(0),
                phone = null, address = listOfNotNull(prop("street"), prop("locality") ?: prop("district")).distinct().joinToString(", ").ifBlank { null },
                hours = null, cng = false, distanceKm = Garages.distanceKm(myLat, myLng, c.getDouble(1), c.getDouble(0)),
            )
        }.distinctBy { "%.4f,%.4f".format(it.lat, it.lng) }.sortedBy { it.distanceKm }
    }

    private fun overpass(endpoint: String, kind: PlaceKind, la: Double, lo: Double, radius: Int, myLat: Double, myLng: Double): List<NearbyPlace> {
        val body = buildString {
            append("[out:json][timeout:15];(")
            kind.osm.forEach { f -> append("nwr[$f](around:$radius,$la,$lo);") }
            append(");out center tags 60;")
        }
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 8000; readTimeout = 18000
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        try {
            conn.outputStream.use { it.write(("data=" + URLEncoder.encode(body, "UTF-8")).toByteArray()) }
            if (conn.responseCode != 200) throw java.io.IOException("Map server busy (${conn.responseCode})")
            val els = JSONObject(conn.inputStream.bufferedReader().readText()).optJSONArray("elements") ?: return emptyList()
            return (0 until els.length()).mapNotNull { i ->
                val e = els.getJSONObject(i)
                val c = e.optJSONObject("center")
                val plat = if (e.has("lat")) e.getDouble("lat") else c?.optDouble("lat") ?: return@mapNotNull null
                val plng = if (e.has("lon")) e.getDouble("lon") else c?.optDouble("lon") ?: return@mapNotNull null
                val t = e.optJSONObject("tags") ?: JSONObject()
                fun tag(vararg k: String) = k.firstNotNullOfOrNull { t.optString(it).takeIf { v -> v.isNotBlank() } }
                NearbyPlace(
                    name = tag("name:en", "name", "brand", "operator", "name:bn"),
                    kind = kind, lat = plat, lng = plng,
                    phone = tag("phone", "contact:phone", "contact:mobile")?.split(';', ',')?.first()?.trim(),
                    address = listOfNotNull(tag("addr:street"), tag("addr:suburb", "addr:city")).joinToString(", ").ifBlank { null },
                    hours = tag("opening_hours"),
                    cng = t.optString("fuel:cng") == "yes",
                    distanceKm = Garages.distanceKm(myLat, myLng, plat, plng),
                )
            }.distinctBy { "%.4f,%.4f".format(it.lat, it.lng) }.sortedBy { it.distanceKm }.take(40)
        } finally { conn.disconnect() }
    }

    /** "Gulshan 2, Dhaka": the neighbourhood around a point, for the header. Null if offline. */
    suspend fun areaName(lat: Double, lng: Double, english: Boolean): String? = place(lat, lng, english)?.area

    /** Area name ("Gulshan, Dhaka") and ISO country code ("BD") for a point; location rounded to ~100 m. */
    class Place(val area: String?, val countryCode: String?)

    suspend fun place(lat: Double, lng: Double, english: Boolean): Place? = withContext(Dispatchers.IO) {
        runCatching {
            val la = "%.3f".format(java.util.Locale.US, lat); val lo = "%.3f".format(java.util.Locale.US, lng)
            val p = JSONObject(get("https://photon.komoot.io/reverse?lat=$la&lon=$lo&limit=1" + if (english) "&lang=en" else "", 8000))
                .getJSONArray("features").getJSONObject(0).getJSONObject("properties")
            Place(
                listOf("locality", "district", "city", "county").mapNotNull { k -> p.optString(k).takeIf { it.isNotBlank() } }.distinct().take(2).joinToString(", ").ifBlank { null },
                p.optString("countrycode").takeIf { it.length == 2 }?.uppercase(),
            )
        }.getOrNull()
    }

    /**
     * Where the user is, for the Home header. Uses the phone's last known location (no GPS fix) and
     * asks Photon only when the user has moved to a new ~100 m cell; otherwise answers from the cache.
     * Null without location permission or any known position.
     */
    suspend fun here(context: Context, english: Boolean, at: Pair<Double, Double>? = null): Place? {
        val loc = at ?: pinned(context) ?: com.garidoctor.app.util.Places.lastLocation(context)?.let { it.latitude to it.longitude } ?: lastPosition(context) ?: return null
        val sp = context.getSharedPreferences("nearby", Context.MODE_PRIVATE)
        val cell = "%.3f,%.3f,%b".format(java.util.Locale.US, loc.first, loc.second, english)
        if (sp.getString("here_cell", null) == cell) return Place(sp.getString("here_area", null), sp.getString("here_cc", null))
        val p = place(loc.first, loc.second, english) ?: return sp.getString("here_area", null)?.let { Place(it, sp.getString("here_cc", null)) }
        sp.edit().putString("here_cell", cell).putString("here_area", p.area).putString("here_cc", p.countryCode).apply()
        return p
    }

    /** Opens Google Maps (app or web) searching [kind] around the user: Google's own data, free. */
    fun openGoogleMaps(context: Context, kind: PlaceKind, lat: Double?, lng: Double?) {
        val q = Uri.encode(kind.google)
        val uri = if (lat != null && lng != null) Uri.parse("geo:$lat,$lng?q=$q") else Uri.parse("https://www.google.com/maps/search/$q")
        val maps = Intent(Intent.ACTION_VIEW, uri).setPackage("com.google.android.apps.maps").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(maps) }.onFailure {
            val web = Uri.parse("https://www.google.com/maps/search/$q" + if (lat != null && lng != null) "/@$lat,$lng,14z" else "")
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, web).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}

/** A fresh location fix (network first: quick and good enough for "nearby"), else the last known one. */
@SuppressLint("MissingPermission")
suspend fun currentLocation(context: Context): Location? = withContext(Dispatchers.Main) {
    val lm = context.getSystemService(LocationManager::class.java) ?: return@withContext null
    val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
    val fresh = withTimeoutOrNull(12_000) {
        suspendCancellableCoroutine<Location?> { cont ->
            if (providers.isEmpty()) { cont.resume(null); return@suspendCancellableCoroutine }
            val listener = object : LocationListener {
                override fun onLocationChanged(l: Location) { lm.removeUpdates(this); if (cont.isActive) cont.resume(l) }
                @Deprecated("Deprecated in Java") override fun onStatusChanged(p: String?, s: Int, b: android.os.Bundle?) {}
                override fun onProviderDisabled(provider: String) {}
                override fun onProviderEnabled(provider: String) {}
            }
            try { providers.forEach { lm.requestLocationUpdates(it, 0L, 0f, listener, Looper.getMainLooper()) } }
            catch (_: SecurityException) { cont.resume(null); return@suspendCancellableCoroutine }
            cont.invokeOnCancellation { lm.removeUpdates(listener) }
        }
    }
    fresh ?: Places.lastLocation(context)
}

/**
 * Position updates while the caller is collecting (the Nearby screen collects only while visible):
 * every ~10 s or 150 m, from the network provider (cheap) and GPS (accurate when available).
 * No background location: the flow stops as soon as collection stops.
 */
@SuppressLint("MissingPermission")
fun locationUpdates(context: Context, intervalMs: Long = 10_000, minMeters: Float = 150f): kotlinx.coroutines.flow.Flow<Location> = kotlinx.coroutines.flow.callbackFlow {
    val lm = context.getSystemService(LocationManager::class.java) ?: run { close(); return@callbackFlow }
    val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) { trySend(l) }
        @Deprecated("Deprecated in Java") override fun onStatusChanged(p: String?, s: Int, b: android.os.Bundle?) {}
        override fun onProviderDisabled(provider: String) {}
        override fun onProviderEnabled(provider: String) {}
    }
    try {
        listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
            .forEach { lm.requestLocationUpdates(it, intervalMs, minMeters, listener, Looper.getMainLooper()) }
    } catch (_: SecurityException) { close() }
    awaitClose { lm.removeUpdates(listener) }
}

/** Moving fast enough that "ahead of me" means something (≈ 18 km/h), with a usable heading. */
fun Location.travelling(): Boolean = hasSpeed() && speed > 5f && hasBearing()

/** True when [lat],[lng] lies within ±70° of the direction of travel. */
fun Location.isAhead(lat: Double, lng: Double): Boolean {
    val to = Location("p").apply { latitude = lat; longitude = lng }
    val diff = ((bearingTo(to) - bearing + 540f) % 360f) - 180f
    return kotlin.math.abs(diff) <= 70f
}
