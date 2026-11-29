package com.garidoctor.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import com.garidoctor.core.health.Bn
import com.garidoctor.core.model.L10n
import com.garidoctor.core.model.Lang

/** UI strings live next to their usage as (English, Bangla) pairs, same as template text. */
val LocalLang = staticCompositionLocalOf { Lang.EN }

/** Country, currency and units for display (data is stored metric: km, litres). */
val LocalRegion = staticCompositionLocalOf { com.garidoctor.core.region.Region.forCountry("US") }

@Composable @ReadOnlyComposable
fun t(en: String, bn: String): String = LocalLang.current.pick(en, bn)

@Composable @ReadOnlyComposable
fun L10n.tr(): String = get(LocalLang.current)

/** Numbers in the user's script. */
@Composable @ReadOnlyComposable
fun n(v: Number): String = if (LocalLang.current == Lang.BN) Bn.digits("%,d".format(v.toLong())) else "%,d".format(v.toLong())

private fun digits(s: String, lang: Lang) = if (lang == Lang.BN) Bn.digits(s) else s

/** An amount in the user's currency ("৳1,500", "$1,500", "1.500 €"). No exchange rates: amounts are as typed. */
@Composable @ReadOnlyComposable
fun money(v: Number, decimals: Int = 0): String {
    val r = LocalRegion.current; val lang = LocalLang.current
    val locale = java.util.Locale(if (lang == Lang.BN) "en" else lang.code, r.country)
    val f = java.text.NumberFormat.getCurrencyInstance(locale)
    runCatching { f.currency = java.util.Currency.getInstance(r.currency) }
    f.maximumFractionDigits = decimals; f.minimumFractionDigits = decimals
    var out = f.format(v.toDouble())
    // Java writes the ISO code ("BDT 1,200") for currencies it has no English symbol for; use the
    // local symbol instead ("৳1,200").
    val local = localSymbol(r.currency)
    if (local != null && out.contains(r.currency)) {
        out = out.replace(r.currency, local)
        // "৳ 1,200" → "৳1,200"; letter symbols keep their space ("Rs 1,200", "kr 100").
        if (local.none { it in 'A'..'Z' || it in 'a'..'z' }) out = out.replace("$local\u00A0", local).replace("$local ", local)
    }
    return digits(out, lang)
}

/** The currency's symbol, for input labels: "Cost (৳)". */
@Composable @ReadOnlyComposable
fun currencySymbol(): String {
    val r = LocalRegion.current
    val java = runCatching { java.util.Currency.getInstance(r.currency).getSymbol(java.util.Locale("en", r.country)) }.getOrDefault(r.currency)
    return if (java == r.currency) localSymbol(r.currency) ?: java else java
}

/** Symbols people actually write, for currencies where Java's English locale only knows the ISO code. */
private fun localSymbol(code: String): String? = LOCAL_SYMBOLS[code]

private val LOCAL_SYMBOLS = mapOf(
    "BDT" to "৳", "INR" to "₹", "PKR" to "Rs", "LKR" to "Rs", "NPR" to "Rs", "MUR" to "Rs", "NGN" to "₦", "GHS" to "GH₵",
    "KES" to "KSh", "UGX" to "USh", "TZS" to "TSh", "ZAR" to "R", "EGP" to "E£", "MAD" to "DH", "PHP" to "₱", "VND" to "₫",
    "THB" to "฿", "KRW" to "₩", "KHR" to "៛", "LAK" to "₭", "MNT" to "₮", "MYR" to "RM", "IDR" to "Rp", "UAH" to "₴",
    "TRY" to "₺", "ILS" to "₪", "RUB" to "₽", "KZT" to "₸", "GEL" to "₾", "AZN" to "₼", "PLN" to "zł", "CZK" to "Kč",
    "HUF" to "Ft", "RON" to "lei", "SEK" to "kr", "NOK" to "kr", "DKK" to "kr", "ISK" to "kr", "BRL" to "R$", "ARS" to "$",
    "CLP" to "$", "COP" to "$", "MXN" to "$", "PEN" to "S/", "NZD" to "NZ$",
    "SGD" to "S$", "HKD" to "HK$", "TWD" to "NT$", "CNY" to "¥", "JPY" to "¥", "MMK" to "K", "AFN" to "؋", "IRR" to "﷼",
)

/** "km" or "mi", in the user's language. */
@Composable @ReadOnlyComposable
fun distUnit(): String = if (LocalRegion.current.distance == com.garidoctor.core.region.DistanceUnit.MI) t("mi", "মাইল") else t("km", "কিমি")

/** A stored km value shown in the user's unit: "5,000 km" / "3,107 mi". */
@Composable @ReadOnlyComposable
fun dist(km: Number): String = n(kotlin.math.round(LocalRegion.current.km(km))) + " " + distUnit()

/** A service interval in the user's unit, rounded the way schedules are written ("3,100 mi", not "3,107 mi"). */
@Composable @ReadOnlyComposable
fun distInterval(km: Number): String {
    val r = LocalRegion.current
    if (r.distance == com.garidoctor.core.region.DistanceUnit.KM) return dist(km)
    val v = r.km(km); val step = if (v >= 1000) 100.0 else 10.0
    return n(kotlin.math.round(v / step) * step) + " " + distUnit()
}

/** A stored km value as the number to put in an input field, in the user's unit. */
@Composable @ReadOnlyComposable
fun distInput(km: Int?): String = km?.let { kotlin.math.round(LocalRegion.current.km(it)).toLong().toString() } ?: ""

/** "L" / "gal". */
@Composable @ReadOnlyComposable
fun volUnit(): String = if (LocalRegion.current.volume == com.garidoctor.core.region.VolumeUnit.LITRE) t("L", "লিটার") else t("gal", "গ্যালন")
