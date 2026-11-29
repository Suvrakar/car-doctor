package com.garidoctor.app.data

import android.content.Context
import com.garidoctor.core.model.Lang
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Small settings kept in SharedPreferences. Exposed as StateFlows so Compose recomposes. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("garidoctor", Context.MODE_PRIVATE)

    // First run follows the phone's language (Bangla on a Bangla phone, English otherwise when unsupported).
    private val _lang = MutableStateFlow(Lang.of(sp.getString("lang", null)) ?: Lang.of(java.util.Locale.getDefault().language) ?: Lang.EN)
    val lang: StateFlow<Lang> = _lang
    fun setLang(l: Lang) { sp.edit().putString("lang", l.code).putBoolean("lang_chosen", true).apply(); _lang.value = l; _langChosen.value = true }

    /** False until the user picks a language (first-launch picker). Existing installs count as chosen. */
    private val _langChosen = MutableStateFlow(sp.getBoolean("lang_chosen", sp.contains("lang")))
    val langChosen: StateFlow<Boolean> = _langChosen

    private val _pro = MutableStateFlow(sp.getBoolean("pro", false))
    val pro: StateFlow<Boolean> = _pro
    fun setPro(v: Boolean, code: String? = null) { sp.edit().putBoolean("pro", v).putString("pro_code", code).apply(); _pro.value = v }

    // ── Region & units ──
    private val appContext = context.applicationContext
    /** The SIM's country, else the network's, else the phone's locale; "US" if all are unknown. */
    fun detectedCountry(): String = runCatching {
        appContext.getSystemService(android.telephony.TelephonyManager::class.java)?.let { it.simCountryIso.ifBlank { it.networkCountryIso } }
    }.getOrNull()?.takeIf { it.length == 2 }?.uppercase() ?: java.util.Locale.getDefault().country.takeIf { it.length == 2 } ?: "US"

    private fun readRegion(): com.garidoctor.core.region.Region {
        val base = com.garidoctor.core.region.Region.forCountry(sp.getString("region_country", null) ?: detectedCountry()) { cc ->
            runCatching { java.util.Currency.getInstance(java.util.Locale("", cc)).currencyCode }.getOrNull()
        }
        return base.copy(
            currency = sp.getString("region_currency", null) ?: base.currency,
            distance = sp.getString("region_distance", null)?.let { runCatching { com.garidoctor.core.region.DistanceUnit.valueOf(it) }.getOrNull() } ?: base.distance,
            volume = sp.getString("region_volume", null)?.let { runCatching { com.garidoctor.core.region.VolumeUnit.valueOf(it) }.getOrNull() } ?: base.volume,
        )
    }
    private val _region = MutableStateFlow(readRegion())
    val region: StateFlow<com.garidoctor.core.region.Region> = _region
    /** Picking a country resets currency and units to that country's defaults. */
    fun setCountry(cc: String) { sp.edit().putString("region_country", cc).remove("region_currency").remove("region_distance").remove("region_volume").apply(); _region.value = readRegion() }
    fun setCurrency(code: String) { sp.edit().putString("region_currency", code).apply(); _region.value = readRegion() }
    fun setDistance(u: com.garidoctor.core.region.DistanceUnit) { sp.edit().putString("region_distance", u.name).apply(); _region.value = readRegion() }
    fun setVolume(u: com.garidoctor.core.region.VolumeUnit) { sp.edit().putString("region_volume", u.name).apply(); _region.value = readRegion() }

    init {
        // Removed features: don't keep personal data (SOS phone numbers) they left behind.
        if (sp.contains("sos") || sp.contains("share_driver")) sp.edit().remove("sos").remove("share_driver").apply()
    }

    // ---- Appearance ----
    // Key bumped to v2 when flat Material became the default, so existing installs get the new look;
    // anyone who prefers the neumorphic style can still pick Soft in Settings.
    private val _style = MutableStateFlow(sp.getString("ui_style_v2", "MATERIAL")!!)
    /** "MATERIAL" (flat, default) or "SOFT" (neumorphic). */
    val uiStyle: StateFlow<String> = _style
    fun setUiStyle(v: String) { sp.edit().putString("ui_style_v2", v).apply(); _style.value = v }

    private val _themeMode = MutableStateFlow(sp.getString("theme_mode", "SYSTEM")!!)
    /** "SYSTEM", "LIGHT" or "DARK". */
    val themeMode: StateFlow<String> = _themeMode
    fun setThemeMode(v: String) { sp.edit().putString("theme_mode", v).apply(); _themeMode.value = v }

    private val _accent = MutableStateFlow(sp.getString("accent", "TEAL")!!)
    /** "TEAL", "BLUE", "ORANGE" or "PURPLE". */
    val accent: StateFlow<String> = _accent
    fun setAccent(v: String) { sp.edit().putString("accent", v).apply(); _accent.value = v }

    // ---- Cloud AI consent (photos/voice text leave the phone only after this is true) ----
    private val _aiConsent = MutableStateFlow(sp.getBoolean("ai_consent", false))
    val aiConsent: StateFlow<Boolean> = _aiConsent
    fun setAiConsent(v: Boolean) { sp.edit().putBoolean("ai_consent", v).apply(); _aiConsent.value = v }

    // ---- Firebase news & tips (topic subscriptions). Reminders are local and unaffected. ----
    private val _push = MutableStateFlow(sp.getBoolean("push_news", true))
    val pushEnabled: StateFlow<Boolean> = _push
    fun setPushEnabled(v: Boolean) { sp.edit().putBoolean("push_news", v).apply(); _push.value = v }

    // ---- Performance: AUTO (decide from the device), FULL, LITE ----
    private val _perf = MutableStateFlow(sp.getString("perf_mode", "AUTO")!!)
    val perfMode: StateFlow<String> = _perf
    fun setPerfMode(v: String) { sp.edit().putString("perf_mode", v).apply(); _perf.value = v }

    /** Vehicle opened most recently: launcher shortcuts and quick actions go straight to it. */
    /** Last OBD adapter that worked: "bt:<mac>", "ble:<mac>", "wifi:<host>:<port>" or "usb". */
    var lastObd: String?
        get() = sp.getString("last_obd", null)
        set(v) { sp.edit().putString("last_obd", v).apply() }

    /** Name shown on the reconnect button. */
    var lastObdName: String?
        get() = sp.getString("last_obd_name", null)
        set(v) { sp.edit().putString("last_obd_name", v).apply() }

    var lastVehicleId: Long
        get() = sp.getLong("last_vehicle", -1L)
        set(v) { sp.edit().putLong("last_vehicle", v).apply() }

    /** Day the Home "papers to renew" banner was dismissed; it comes back the next day. */
    var papersBannerDismissedDay: Long
        get() = sp.getLong("papers_banner_day", -1)
        set(v) { sp.edit().putLong("papers_banner_day", v).apply() }

    var lastNotifiedDay: Long
        get() = sp.getLong("last_notified_day", 0)
        set(v) { sp.edit().putLong("last_notified_day", v).apply() }

    var askedNotifications: Boolean
        get() = sp.getBoolean("asked_notif", false)
        set(v) { sp.edit().putBoolean("asked_notif", v).apply() }
}
