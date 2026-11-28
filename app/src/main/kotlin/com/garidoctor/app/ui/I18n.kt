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
    val f = java.text.NumberFormat.getCurrencyInstance(java.util.Locale(if (lang == Lang.BN) "en" else lang.code, r.country))
    runCatching { f.currency = java.util.Currency.getInstance(r.currency) }
    f.maximumFractionDigits = decimals; f.minimumFractionDigits = decimals
    return digits(f.format(v.toDouble()), lang)
}

/** The currency's symbol, for input labels: "Cost (৳)". */
@Composable @ReadOnlyComposable
fun currencySymbol(): String {
    val r = LocalRegion.current
    return runCatching { java.util.Currency.getInstance(r.currency).getSymbol(java.util.Locale("en", r.country)) }.getOrDefault(r.currency)
}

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
