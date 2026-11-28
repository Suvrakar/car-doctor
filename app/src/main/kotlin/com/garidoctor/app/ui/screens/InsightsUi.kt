package com.garidoctor.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.garidoctor.app.ui.*
import com.garidoctor.app.ui.theme.Spacing
import com.garidoctor.app.ui.theme.Tone
import com.garidoctor.app.ui.theme.color
import com.garidoctor.app.ui.theme.tone
import com.garidoctor.core.Checkup
import com.garidoctor.core.analytics.HealthArea
import com.garidoctor.core.analytics.Insights
import com.garidoctor.core.analytics.MonthSpend
import com.garidoctor.core.history.HistoryEntry
import com.garidoctor.core.model.EfficiencyUnit
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

@Composable
private fun HealthArea.color(): Color = when (this) {
    HealthArea.MAINTENANCE -> Tone.WARN.color()
    HealthArea.ENGINE -> Tone.BAD.color()
    HealthArea.CHECKS -> MaterialTheme.colorScheme.tertiary
    HealthArea.FUEL -> MaterialTheme.colorScheme.secondary
    HealthArea.PAPERS -> MaterialTheme.colorScheme.primary
}

@Composable
fun taka(v: Int) = money(v)

/**
 * Health as a 100-point bar: the score in its band colour, then the lost points coloured by area,
 * with a legend ("Maintenance −8"). Explains the number instead of just showing it.
 */
@Composable
fun HealthBreakdown(c: Checkup) {
    val score = c.health.score
    val losses = remember(c.health) { Insights.breakdown(c.health) }
    val scoreColor = c.health.band.tone().color()
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val areaColors = losses.map { it.area.color() }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$score", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold, color = scoreColor)
            Text(" / 100", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
            Spacer(Modifier.weight(1f))
            StatusPill(c.health.band.label.tr(), c.health.band.tone(), Modifier.padding(bottom = 6.dp))
        }
        Canvas(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))
            .semantics { contentDescription = "Health $score of 100" }) {
            drawRect(track)
            val unit = size.width / 100f
            drawRect(scoreColor, size = Size(score * unit, size.height))
            var x = score * unit
            losses.forEachIndexed { i, l ->
                val w = l.points * unit
                drawRect(areaColors[i].copy(alpha = 0.85f), topLeft = Offset(x + 1.5f, 0f), size = Size((w - 1.5f).coerceAtLeast(0f), size.height))
                x += w
            }
        }
        if (losses.isEmpty()) Text(t("No points lost — everything is up to date", "কোনো পয়েন্ট কাটা যায়নি — সব ঠিক আছে"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else FlowRowCompat {
            losses.forEachIndexed { i, l ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(areaColors[i], CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text("${l.area.label.tr()} −${n(l.points)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowCompat(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.l), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }

/** Four key numbers for one vehicle, each with what it means. Missing data says how to get it. */
@Composable
fun VehicleStats(c: Checkup, entries: List<HistoryEntry>, unit: EfficiencyUnit, today: Long) {
    val window = remember(entries, today) { Insights.window(entries, today) }
    val next = remember(c.parts) { Insights.nextService(c.parts) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            StatTile(Icons.Outlined.Build, t("Next service", "পরবর্তী সার্ভিস"), Modifier.weight(1f),
                value = next?.partName?.tr() ?: "—",
                caption = next?.let { s ->
                    when {
                        s.overdue && s.kmLeft != null && s.kmLeft!! < 0 -> dist(-s.kmLeft!!) + t(" overdue", " পেরিয়েছে")
                        s.overdue && s.daysLeft != null && s.daysLeft!! < 0 -> t("${n(-s.daysLeft!!)} days overdue", "${n(-s.daysLeft!!)} দিন পেরিয়েছে")
                        s.kmLeft != null -> t("in ", "") + dist(s.kmLeft!!) + t("", " পরে")
                        s.daysLeft != null -> t("in ${n(s.daysLeft!!)} days", "${n(s.daysLeft!!)} দিন পরে")
                        else -> null
                    }
                }, captionTone = if (next?.overdue == true) Tone.BAD else null)
            val pct = window.changePercent
            StatTile(Icons.Outlined.Payments, t("Spent · 30 days", "খরচ · ৩০ দিন"), Modifier.weight(1f),
                value = taka(window.currentBdt),
                caption = when {
                    pct == null && window.currentBdt == 0 -> t("No bills yet", "এখনো কোনো বিল নেই")
                    pct == null -> null
                    pct == 0 -> t("Same as last month", "গত মাসের সমান")
                    else -> (if (pct > 0) "▲ " else "▼ ") + t("${abs(pct)}% vs last month", "গত মাসের চেয়ে ${n(abs(pct))}%")
                }, captionTone = pct?.let { if (it > 15) Tone.WARN else if (it < 0) Tone.GOOD else null })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            val trend = c.fuel.trend
            StatTile(Icons.Outlined.LocalGasStation, t("Fuel economy", "জ্বালানি সাশ্রয়"), Modifier.weight(1f),
                value = c.fuel.average?.let { LocalRegion.current.economy(it, unit).let { (v, u) -> "%.1f".format(v) + " " + u } } ?: "—",
                caption = when {
                    c.fuel.average == null -> t("Log 2 full fill-ups", "২ বার ফুল ট্যাংক লগ করুন")
                    trend == null -> t("Your average", "আপনার গড়")
                    trend.dropPercent >= 5 -> "▼ " + t("${trend.dropPercent.toInt()}% lately", "সম্প্রতি ${n(trend.dropPercent.toInt())}% কম")
                    trend.dropPercent <= -5 -> "▲ " + t("${(-trend.dropPercent).toInt()}% better lately", "সম্প্রতি ${n((-trend.dropPercent).toInt())}% ভালো")
                    else -> t("Steady", "স্থির")
                }, captionTone = trend?.let { if (it.dropPercent >= 15) Tone.BAD else if (it.dropPercent >= 5) Tone.WARN else if (it.dropPercent <= -5) Tone.GOOD else null })
            StatTile(Icons.Outlined.Route, t("Running cost", "চলার খরচ"), Modifier.weight(1f),
                value = c.fuel.costPerKmBdt?.let { money(LocalRegion.current.perDistance(it), 1) + "/" + distUnit() } ?: "—",
                caption = c.fuel.avgKmPerDay?.let { t("~", "দিনে ~") + dist(it) + t(" a day", "") } ?: t("From your fuel log", "জ্বালানি লগ থেকে"))
        }
    }
}

@Composable
private fun StatTile(icon: ImageVector, label: String, modifier: Modifier, value: String, caption: String?, captionTone: Tone? = null) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(Spacing.m), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            caption?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = captionTone?.color() ?: MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** Six months of spending across the shown vehicles: stacked bars (service / fuel / other) with totals. */
@Composable
fun SpendingCard(entries: List<HistoryEntry>, today: Long, modifier: Modifier = Modifier) {
    val months = remember(entries, today) { Insights.monthly(entries, today, 6) }
    val total = months.sumOf { it.totalBdt }
    val active = months.count { it.totalBdt > 0 }.coerceAtLeast(1)
    val cService = MaterialTheme.colorScheme.primary
    val cFuel = MaterialTheme.colorScheme.tertiary
    val cOther = MaterialTheme.colorScheme.outline
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val locale = Locale.forLanguageTag(LocalLang.current.code)
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(28.dp)) {
        Column(Modifier.padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(t("Spending · 6 months", "খরচ · ৬ মাস"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(taka(total), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(t("Monthly average", "মাসিক গড়"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(taka(total / active), style = MaterialTheme.typography.titleSmall)
                }
            }
            if (total == 0) {
                Text(t("Add bills, services or fill-ups to see where your money goes.", "টাকা কোথায় যাচ্ছে দেখতে বিল, সার্ভিস বা জ্বালানি যোগ করুন।"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val max = (months.maxOfOrNull { it.totalBdt } ?: 0).coerceAtLeast(1)
            Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.Bottom) {
                months.forEach { m -> MonthBar(m, max, cService, cFuel, cOther, track, Modifier.weight(1f).fillMaxHeight()) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                months.forEach { m ->
                    Text(java.time.Month.of(m.month).getDisplayName(TextStyle.SHORT, locale), Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.l)) {
                Legend(cService, t("Service", "সার্ভিস") + " " + taka(months.sumOf { it.serviceBdt }))
                Legend(cFuel, t("Fuel", "জ্বালানি") + " " + taka(months.sumOf { it.fuelBdt }))
                Legend(cOther, t("Other", "অন্যান্য") + " " + taka(months.sumOf { it.otherBdt }))
            }
        }
    }
}

@Composable
private fun MonthBar(m: MonthSpend, max: Int, cs: Color, cf: Color, co: Color, track: Color, modifier: Modifier) {
    Canvas(modifier) {
        val r = CornerRadius(6.dp.toPx())
        drawRoundRect(track.copy(alpha = 0.5f), cornerRadius = r)
        if (m.totalBdt == 0) return@Canvas
        val h = size.height * m.totalBdt / max
        var y = size.height
        // Bottom to top: service, fuel, other. Clip the stack to a rounded bar.
        val parts = listOf(m.serviceBdt to cs, m.fuelBdt to cf, m.otherBdt to co).filter { it.first > 0 }
        clipPath(androidx.compose.ui.graphics.Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, size.height - h, size.width, size.height, r))
        }) {
            parts.forEach { (v, col) ->
                val ph = size.height * v / max
                drawRect(col, topLeft = Offset(0f, y - ph), size = Size(size.width, ph))
                y -= ph
            }
        }
    }
}

@Composable
private fun Legend(color: Color, label: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(8.dp).clip(CircleShape).background(color))
    Spacer(Modifier.width(6.dp))
    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
}
