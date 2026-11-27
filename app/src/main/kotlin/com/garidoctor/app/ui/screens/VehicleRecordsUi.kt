package com.garidoctor.app.ui.screens

import com.garidoctor.app.data.Snapshot
import com.garidoctor.core.VehicleDoctor
import com.garidoctor.core.history.ExpenseCategory
import com.garidoctor.core.history.HistoryEntry
import com.garidoctor.core.history.HistoryKind
import com.garidoctor.core.model.EnergyType
import com.garidoctor.core.model.Lang
import com.garidoctor.core.symptom.Urgency
import com.garidoctor.core.template.VehicleTemplate

/** Every bill, fill-up, check and problem for one vehicle, as history lines in [lang]. */
fun buildHistory(s: Snapshot, vehicleId: Long, tpl: VehicleTemplate?, lang: Lang): List<HistoryEntry> = buildList {
    val v = s.vehicles.firstOrNull { it.id == vehicleId }
    val energy = v?.let { runCatching { EnergyType.valueOf(it.energyType) }.getOrNull() }
    val electric = energy != null && VehicleDoctor.isElectric(energy)
    s.services.filter { it.vehicleId == vehicleId }.forEach { e ->
        add(HistoryEntry(e.epochDay, HistoryKind.SERVICE, com.garidoctor.app.data.serviceLabel(tpl, e.partId, lang),
            e.note?.takeIf { it != "initial" }, e.costBdt, e.odometerKm, e.id, e.receiptPath))
    }
    s.fuel.filter { it.vehicleId == vehicleId }.forEach { f ->
        val qty = when {
            electric -> "${(f.amount * 100).toInt()}%"
            energy == EnergyType.CNG -> "%.1f m³".format(f.amount)
            else -> "%.1f L".format(f.amount)
        }
        add(HistoryEntry(f.epochDay, HistoryKind.FUEL, if (electric) lang.pick("Charge", "চার্জ") else lang.pick("Fuel", "জ্বালানি"),
            qty + if (f.full) " · " + lang.pick("full", "ফুল") else "", f.priceBdt, f.odometerKm, f.id))
    }
    s.expenses.filter { it.vehicleId == vehicleId }.forEach { e ->
        add(HistoryEntry(e.epochDay, HistoryKind.EXPENSE, ExpenseCategory.of(e.category).label.get(lang), e.note, e.amountBdt, null, e.id, e.receiptPath))
    }
    s.checks.filter { it.vehicleId == vehicleId }.forEach { c ->
        val name = tpl?.check(c.checkId)?.title?.get(lang) ?: tpl?.part(c.partId)?.name?.get(lang) ?: c.checkId
        add(HistoryEntry(c.epochDay, HistoryKind.CHECK, name, if (c.passed) lang.pick("Passed", "ঠিক আছে") else lang.pick("Needs work", "কাজ দরকার"), refId = c.id))
    }
    s.obdSessions.filter { it.vehicleId == vehicleId }.forEach { o ->
        val sum = com.garidoctor.core.obd.LiveSummary.fromJson(o.summaryJson)
        val detail = when {
            sum == null -> null
            sum.flags.isEmpty() -> lang.pick("All readings normal", "সব রিডিং স্বাভাবিক")
            else -> sum.flags.first().message.get(lang) + if (sum.flags.size > 1) " · +" + (sum.flags.size - 1) else ""
        }
        add(HistoryEntry(o.epochDay, HistoryKind.LIVE_CHECK, lang.pick("Live engine check", "লাইভ ইঞ্জিন চেক"), detail, odometerKm = o.odometerKm, refId = o.id))
    }
    s.symptoms.filter { it.vehicleId == vehicleId }.forEach { p ->
        val u = runCatching { Urgency.valueOf(p.urgency) }.getOrDefault(Urgency.THIS_WEEK)
        add(HistoryEntry(p.epochDay, HistoryKind.PROBLEM, p.summary, if (p.resolved) lang.pick("Fixed", "ঠিক হয়েছে") else u.label.get(lang), refId = p.id))
    }
}
