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

    suspend fun search(kind: PlaceKind, lat: Double, lng: Double, english: Boolean = true): List<NearbyPlace> = withContext(Dispatchers.IO) {
        val la = "%.3f".format(java.util.Locale.US, lat).toDouble(); val lo = "%.3f".format(java.util.Locale.US, lng).toDouble()
        val key = "$kind:$la:$lo:$english"
        cache[key]?.let { return@withContext it }
        // Widen the circle until there are a few results: a city block first, the district after.
        var out = emptyList<NearbyPlace>()
        var lastError: Exception? = null
        for (radiusKm in listOf(5, 15, 40)) {
            out = try { photon(kind, la, lo, radiusKm, lat, lng, english) } catch (e: Exception) {
                lastError = e
                OVERPASS.firstNotNullOfOrNull { url -> runCatching { overpass(url, kind, la, lo, radiusKm * 1000, lat, lng) }.getOrNull() }
                    ?: throw lastError!!
            }
            if (out.size >= 5) break
        }
        out.also { cache[key] = it }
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
        val url = "https://photon.komoot.io/reverse?lat=$la&lon=$lo&radius=$radiusKm&limit=40$tags" + if (english) "&lang=en" else ""
        val feats = JSONObject(get(url, 12_000)).optJSONArray("features") ?: return emptyList()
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
    suspend fun areaName(lat: Double, lng: Double, english: Boolean): String? = withContext(Dispatchers.IO) {
        runCatching {
            val la = "%.3f".format(java.util.Locale.US, lat); val lo = "%.3f".format(java.util.Locale.US, lng)
            val p = JSONObject(get("https://photon.komoot.io/reverse?lat=$la&lon=$lo&limit=1" + if (english) "&lang=en" else "", 8000))
                .getJSONArray("features").getJSONObject(0).getJSONObject("properties")
            listOf("locality", "district", "city", "county").mapNotNull { k -> p.optString(k).takeIf { it.isNotBlank() } }.distinct().take(2).joinToString(", ").ifBlank { null }
        }.getOrNull()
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
