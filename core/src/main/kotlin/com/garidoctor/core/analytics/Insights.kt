package com.garidoctor.core.analytics

import com.garidoctor.core.health.DeductionKind
import com.garidoctor.core.health.HealthReport
import com.garidoctor.core.history.HistoryEntry
import com.garidoctor.core.history.HistoryKind
import com.garidoctor.core.model.L10n
import com.garidoctor.core.schedule.DueState
import com.garidoctor.core.schedule.PartStatus
import java.time.LocalDate
import kotlin.math.roundToInt

/** Where the health score's lost points went, grouped the way an owner thinks about the car. */
enum class HealthArea(val label: L10n) {
    MAINTENANCE(L10n("Maintenance", "রক্ষণাবেক্ষণ")),
    CHECKS(L10n("Checks", "চেক")),
    ENGINE(L10n("Engine & electrics", "ইঞ্জিন ও ইলেকট্রিক")),
    FUEL(L10n("Fuel economy", "জ্বালানি সাশ্রয়")),
    PAPERS(L10n("Papers", "কাগজপত্র"));

    companion object {
        fun of(kind: DeductionKind) = when (kind) {
            DeductionKind.SERVICE_OVERDUE, DeductionKind.SERVICE_DUE_SOON -> MAINTENANCE
            DeductionKind.FAILED_CHECK -> CHECKS
            DeductionKind.SYMPTOM, DeductionKind.FAULT_CODE, DeductionKind.LIVE_DATA, DeductionKind.LOW_VOLTAGE -> ENGINE
            DeductionKind.EFFICIENCY_DROP -> FUEL
            DeductionKind.DOCUMENT -> PAPERS
        }
    }
}

data class AreaLoss(val area: HealthArea, val points: Int)

data class MonthSpend(val year: Int, val month: Int, val serviceBdt: Int, val fuelBdt: Int, val otherBdt: Int) {
    val totalBdt get() = serviceBdt + fuelBdt + otherBdt
}

/** Spending in the last [days] days against the [days] before that. [changePercent] is null without a previous period. */
data class SpendWindow(val currentBdt: Int, val previousBdt: Int, val changePercent: Int?)

/** The service that comes due first, by distance or time, whichever is nearer. */
data class NextService(val partName: L10n, val kmLeft: Int?, val daysLeft: Long?, val overdue: Boolean)

object Insights {
    /** Points lost per area, largest first; areas with no loss are left out. Sums to 100 − score. */
    fun breakdown(report: HealthReport): List<AreaLoss> {
        val lost = 100 - report.score
        if (lost <= 0) return emptyList()
        val raw = report.deductions.groupBy { HealthArea.of(it.kind) }.mapValues { (_, d) -> d.sumOf { it.points } }
        val sum = raw.values.sum().takeIf { it > 0 } ?: return emptyList()
        // Deductions can exceed what the score shows (it's clamped at 0), so scale to the real loss.
        val scaled = raw.mapValues { (_, p) -> (p.toDouble() * lost / sum).roundToInt() }.toMutableMap()
        val fix = lost - scaled.values.sum()
        if (fix != 0) scaled.maxByOrNull { it.value }?.let { scaled[it.key] = it.value + fix }
        return scaled.filterValues { it > 0 }.map { AreaLoss(it.key, it.value) }.sortedByDescending { it.points }
    }

    /** The last [months] calendar months (oldest first, current month last), split by kind. */
    fun monthly(entries: List<HistoryEntry>, todayEpochDay: Long, months: Int = 6): List<MonthSpend> {
        val today = LocalDate.ofEpochDay(todayEpochDay)
        return (months - 1 downTo 0).map { back ->
            val m = today.minusMonths(back.toLong())
            val inMonth = entries.filter { e ->
                val d = LocalDate.ofEpochDay(e.epochDay); d.year == m.year && d.monthValue == m.monthValue && (e.amountBdt ?: 0) > 0
            }
            MonthSpend(m.year, m.monthValue,
                serviceBdt = inMonth.filter { it.kind == HistoryKind.SERVICE }.sumOf { it.amountBdt!! },
                fuelBdt = inMonth.filter { it.kind == HistoryKind.FUEL }.sumOf { it.amountBdt!! },
                otherBdt = inMonth.filter { it.kind != HistoryKind.SERVICE && it.kind != HistoryKind.FUEL }.sumOf { it.amountBdt!! })
        }
    }

    fun window(entries: List<HistoryEntry>, todayEpochDay: Long, days: Int = 30): SpendWindow {
        fun sum(from: Long, to: Long) = entries.filter { it.epochDay in from..to }.sumOf { it.amountBdt ?: 0 }
        val cur = sum(todayEpochDay - days + 1, todayEpochDay)
        val prev = sum(todayEpochDay - 2 * days + 1, todayEpochDay - days)
        return SpendWindow(cur, prev, if (prev > 0) ((cur - prev) * 100.0 / prev).roundToInt() else null)
    }

    /** Overdue parts first (most overdue), then the one closest to due. */
    fun nextService(parts: List<PartStatus>): NextService? =
        parts.maxByOrNull { it.ratio }?.let { p ->
            NextService(p.part.name, p.kmRemaining, p.daysRemaining, p.state == DueState.OVERDUE)
        }
}
