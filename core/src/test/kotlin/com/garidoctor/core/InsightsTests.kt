package com.garidoctor.core

import com.garidoctor.core.analytics.HealthArea
import com.garidoctor.core.analytics.Insights
import com.garidoctor.core.health.Deduction
import com.garidoctor.core.health.DeductionKind
import com.garidoctor.core.health.HealthBand
import com.garidoctor.core.health.HealthReport
import com.garidoctor.core.history.HistoryEntry
import com.garidoctor.core.history.HistoryKind
import com.garidoctor.core.model.L10n
import java.time.LocalDate
import kotlin.test.*

class InsightsTests {
    private fun d(kind: DeductionKind, p: Int) = Deduction(kind, p, L10n("x", "x"))
    private fun day(s: String) = LocalDate.parse(s).toEpochDay()
    private fun e(date: String, kind: HistoryKind, bdt: Int) = HistoryEntry(day(date), kind, "t", amountBdt = bdt)

    @Test fun breakdownGroupsByAreaAndSumsToLostPoints() {
        val r = HealthReport(78, HealthBand.GOOD, listOf(d(DeductionKind.SERVICE_OVERDUE, 10), d(DeductionKind.SERVICE_DUE_SOON, 2), d(DeductionKind.DOCUMENT, 10)))
        val b = Insights.breakdown(r)
        assertEquals(22, b.sumOf { it.points })
        assertEquals(HealthArea.MAINTENANCE, b.first().area)
        assertEquals(12, b.first { it.area == HealthArea.MAINTENANCE }.points)
    }

    @Test fun breakdownScalesWhenScoreIsClampedAtZero() {
        val r = HealthReport(0, HealthBand.CRITICAL, listOf(d(DeductionKind.SERVICE_OVERDUE, 90), d(DeductionKind.FAULT_CODE, 60)))
        assertEquals(100, Insights.breakdown(r).sumOf { it.points })
    }

    @Test fun perfectScoreHasNoBreakdown() = assertTrue(Insights.breakdown(HealthReport(100, HealthBand.EXCELLENT, emptyList())).isEmpty())

    @Test fun monthlySplitsByKindOldestFirst() {
        val m = Insights.monthly(listOf(e("2026-11-03", HistoryKind.SERVICE, 1500), e("2026-11-20", HistoryKind.FUEL, 2000),
            e("2026-10-05", HistoryKind.EXPENSE, 300), e("2026-04-01", HistoryKind.FUEL, 999)), day("2026-11-27"), months = 3)
        assertEquals(listOf(9, 10, 11), m.map { it.month })
        assertEquals(3500, m.last().totalBdt); assertEquals(1500, m.last().serviceBdt)
        assertEquals(300, m[1].otherBdt); assertEquals(0, m[0].totalBdt)
    }

    @Test fun windowComparesWithThePreviousPeriod() {
        val w = Insights.window(listOf(e("2026-11-20", HistoryKind.FUEL, 3000), e("2026-10-10", HistoryKind.FUEL, 2000)), day("2026-11-27"))
        assertEquals(3000, w.currentBdt); assertEquals(2000, w.previousBdt); assertEquals(50, w.changePercent)
        assertNull(Insights.window(listOf(e("2026-11-20", HistoryKind.FUEL, 3000)), day("2026-11-27")).changePercent)
    }
}
