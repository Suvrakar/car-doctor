@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.garidoctor.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garidoctor.app.passport.PassportPdf
import com.garidoctor.app.ui.*
import com.garidoctor.app.ui.theme.AppSurface
import com.garidoctor.app.ui.theme.Spacing
import com.garidoctor.app.ui.theme.Tone
import com.garidoctor.app.ui.theme.tone
import com.garidoctor.app.data.today
import com.garidoctor.app.data.modelLabel
import com.garidoctor.core.VehicleDoctor
import com.garidoctor.core.fuel.FuelAnalyzer
import com.garidoctor.core.health.DeductionKind
import com.garidoctor.core.passport.VehiclePassport
import com.garidoctor.core.pro.ProFeature
import com.garidoctor.core.schedule.DueState
import com.garidoctor.core.schedule.PartStatus
import com.garidoctor.core.symptom.Urgency

private data class QuickAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

@Composable
fun VehicleScreen(vm: MainViewModel, id: Long, onBack: () -> Unit, startAction: String? = null, nav: (String) -> Unit) {
    val st by vm.state.collectAsStateWithLifecycle()
    val lang by vm.lang.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val v = st.snapshot.vehicles.firstOrNull { it.id == id } ?: run { if (st.loaded) LaunchedEffect(Unit) { onBack() }; return }
    val tpl = st.registry.template(v.templateId) ?: return
    val c = st.checkups[id] ?: return
    val rec = st.snapshot.records[id] ?: return
    var confirmDelete by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var showHealthy by remember { mutableStateOf(false) }
    var scanPaper by remember { mutableStateOf(false) }
    var scanBill by remember { mutableStateOf(false) }
    var speak by remember { mutableStateOf(false) }
    // Shortcuts and home quick actions open straight into a flow; remember this vehicle for next time.
    var actionDone by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(id) { vm.prefs.lastVehicleId = id }
    LaunchedEffect(startAction) {
        if (actionDone || startAction == null) return@LaunchedEffect
        actionDone = true
        when (startAction) { "speak" -> speak = true; "scan_paper" -> scanPaper = true; "scan_bill" -> scanBill = true }
    }
    val electric = VehicleDoctor.isElectric(rec.vehicle.energyType)
    val passportAction = rememberPassportAction(vm, id)
    val passport: () -> Unit = { passportAction(PassportMode.SHARE) }

    val actions = buildList {
        // AI-assisted logging first: no typing.
        add(QuickAction(Icons.Default.Mic, t("Speak", "বলুন")) { speak = true })
        add(QuickAction(Icons.Default.Receipt, t("Scan bill", "বিল স্ক্যান")) { scanBill = true })
        add(QuickAction(Icons.Default.DocumentScanner, t("Scan paper", "কাগজ স্ক্যান")) { scanPaper = true })
        add(QuickAction(Icons.Default.Build, t("Log service", "সার্ভিস লগ")) { nav("service/$id") })
        add(QuickAction(if (electric) Icons.Default.BatteryChargingFull else Icons.Default.LocalGasStation, if (electric) t("Charge", "চার্জ") else t("Fuel", "জ্বালানি")) { nav("fuel/$id") })
        add(QuickAction(Icons.Default.HealthAndSafety, t("Doctor", "ডাক্তার")) { nav("symptoms/$id") })
        add(QuickAction(Icons.Default.History, t("History", "ইতিহাস")) { nav("history/$id") })
        add(QuickAction(Icons.Default.Description, t("Papers", "কাগজ")) { nav("docs/$id") })
        add(QuickAction(Icons.Default.QrCode2, t("ID & QR", "পরিচয় ও QR")) { nav("vehicleid/$id") })
        add(QuickAction(Icons.Default.CameraAlt, t("Checks", "চেক")) { nav("checks/$id") })
        add(QuickAction(Icons.Default.Warning, t("Lights", "লাইট")) { nav("lights/$id") })
        if (tpl.supportsObd) add(QuickAction(Icons.Default.Bluetooth, "OBD") { nav("obd/$id") })
        if (electric) add(QuickAction(Icons.Default.BatteryStd, t("Battery", "ব্যাটারি")) { nav("battery/$id") })
        add(QuickAction(Icons.Default.PictureAsPdf, t("Passport", "পাসপোর্ট"), passport))
    }
    val overdue = c.parts.filter { it.state == DueState.OVERDUE }
    val soon = c.parts.filter { it.state == DueState.DUE_SOON }
    val healthy = c.parts.filter { it.state == DueState.OK }
    val activeSymptoms = st.snapshot.symptoms.filter { it.vehicleId == id && !it.resolved }

    Screen(v.nickname, onBack, actions = {
        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, t("More", "আরও")) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(t("Edit vehicle", "গাড়ির তথ্য সম্পাদনা")) }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menu = false; editing = true })
            DropdownMenuItem(text = { Text(t("Vehicle ID & driver", "গাড়ির পরিচয় ও চালক")) }, leadingIcon = { Icon(Icons.Default.QrCode2, null) }, onClick = { menu = false; nav("vehicleid/$id") })
            DropdownMenuItem(text = { Text(t("Share Vehicle Passport", "ভেহিকল পাসপোর্ট শেয়ার")) }, leadingIcon = { Icon(Icons.Default.PictureAsPdf, null) }, onClick = { menu = false; passport() })
            DropdownMenuItem(text = { Text(t("Print Vehicle Passport", "ভেহিকল পাসপোর্ট প্রিন্ট")) }, leadingIcon = { Icon(Icons.Default.Print, null) }, onClick = { menu = false; passportAction(PassportMode.PRINT) })
            DropdownMenuItem(text = { Text(t("Delete vehicle", "গাড়ি মুছুন")) }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { menu = false; confirmDelete = true })
        }
    }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(Spacing.gutter, Spacing.s, Spacing.gutter, Spacing.xxl), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            // ── Hero ──
            item {
                AppSurface(Modifier.fillMaxWidth(), radius = 32.dp, elevation = 9.dp) {
                    Column(Modifier.fillMaxWidth().padding(Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally) {
                        ScoreRing(c.health.score, 148.dp, 14.dp)
                        Gap(Spacing.m)
                        StatusPill(c.health.band.label.tr(), c.health.band.tone())
                        Gap(Spacing.s)
                        Text("${tpl.name.tr()}${v.modelLabel(tpl)?.let { " · $it" } ?: ""}${v.registrationNo?.let { " · $it" } ?: ""}",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        Gap(Spacing.s)
                        AssistChip(onClick = { nav("odometer/$id") }, label = { Text("${n(v.odometerKm)} ${t("km · update", "কিমি · আপডেট")}") },
                            leadingIcon = { Icon(Icons.Outlined.Speed, null, Modifier.size(AssistChipDefaults.IconSize)) })
                    }
                }
            }
            // ── Quick actions ──
            item {
                // A 4-column grid (nothing clipped off-screen): the most-used actions first, the rest behind "More".
                var expanded by rememberSaveable { mutableStateOf(false) }
                val shown = when {
                    actions.size <= 8 -> actions
                    expanded -> actions + QuickAction(Icons.Default.ExpandLess, t("Less", "কম")) { expanded = false }
                    else -> actions.take(7) + QuickAction(Icons.Default.Apps, t("More", "আরও")) { expanded = true }
                }
                Column(Modifier.fillMaxWidth().animateContentSize().padding(vertical = Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    shown.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { a -> ActionTile(a, Modifier.weight(1f)) }
                            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            // ── Why this score ──
            if (c.health.deductions.isNotEmpty()) {
                item { SectionHeader(t("What's lowering the score", "স্কোর কেন কমেছে")) }
                item {
                    GroupCard {
                        c.health.deductions.forEachIndexed { i, d ->
                            if (i > 0) RowDivider()
                            val (icon, route) = when (d.kind) {
                                DeductionKind.SERVICE_OVERDUE, DeductionKind.SERVICE_DUE_SOON -> Icons.Default.Build to "service/$id"
                                DeductionKind.FAILED_CHECK -> Icons.Default.CameraAlt to "checks/$id"
                                DeductionKind.SYMPTOM -> Icons.Default.HealthAndSafety to "symptoms/$id"
                                DeductionKind.LOW_VOLTAGE -> Icons.Default.BatteryAlert to "checks/$id"
                                DeductionKind.FAULT_CODE -> Icons.Default.Bluetooth to "obd/$id"
                                DeductionKind.EFFICIENCY_DROP -> Icons.Default.LocalGasStation to "fuel/$id"
                                DeductionKind.DOCUMENT -> Icons.Default.Description to "docs/$id"
                                DeductionKind.LIVE_DATA -> Icons.Default.Speed to "history/$id"
                            }
                            ActionRow(icon, d.reason.tr(), tone = if (d.points >= 10) Tone.BAD else Tone.WARN, trailing = { PointsPill(d.points) }, onClick = { nav(route) })
                        }
                    }
                }
            } else item {
                StatusBanner(Icons.Default.Verified, Tone.GOOD, t("Everything looks good", "সবকিছু ঠিক আছে"),
                    t("No overdue service, problems or expiring papers.", "কোনো বাকি সার্ভিস, সমস্যা বা মেয়াদোত্তীর্ণ কাগজ নেই।"))
            }
            // ── Mileage anomaly ──
            FuelAnalyzer.alert(c.fuel.trend, electric)?.let { a ->
                item {
                    val uiLang = LocalLang.current
                    StatusBanner(Icons.Default.TrendingDown, Tone.WARN, a.title.tr(),
                        t("Common causes: ", "সাধারণ কারণ: ") + a.causes.take(3).joinToString(" · ") { it.get(uiLang) }) { nav("fuel/$id") }
                }
            }
            // ── Open problems ──
            if (activeSymptoms.isNotEmpty()) {
                item { SectionHeader(t("Open problems", "চলমান সমস্যা")) }
                item {
                    GroupCard {
                        activeSymptoms.forEachIndexed { i, s ->
                            if (i > 0) RowDivider()
                            val u = runCatching { Urgency.valueOf(s.urgency) }.getOrDefault(Urgency.THIS_WEEK)
                            ActionRow(Icons.Default.HealthAndSafety, s.summary, u.label.tr(), u.tone(),
                                trailing = { TextButton(onClick = { vm.resolveSymptom(s.id) }) { Text(t("Fixed", "ঠিক হয়েছে")) } })
                        }
                    }
                }
            }
            // ── Parts ──
            if (overdue.isNotEmpty()) { item { SectionHeader(t("Due now", "এখনই করতে হবে")) }; item { PartsGroup(overdue, vm::sponsorTip) { nav("service/$id") } } }
            if (soon.isNotEmpty()) { item { SectionHeader(t("Coming up", "শীঘ্রই আসছে")) }; item { PartsGroup(soon, vm::sponsorTip) { nav("service/$id") } } }
            if (healthy.isNotEmpty()) {
                item {
                    SectionHeader(t("Healthy (${healthy.size})", "ভালো আছে (${n(healthy.size)})")) {
                        TextButton(onClick = { showHealthy = !showHealthy }) { Text(if (showHealthy) t("Hide", "লুকান") else t("Show", "দেখুন")) }
                    }
                }
                item { AnimatedVisibility(showHealthy) { PartsGroup(healthy) { nav("service/$id") } } }
            }
        }
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        icon = { Icon(Icons.Default.Delete, null) },
        title = { Text(t("Delete ${v.nickname}?", "${v.nickname} মুছবেন?")) },
        text = { Text(t("All logs and paper records for this vehicle will be deleted. This can't be undone.", "এই গাড়ির সব লগ ও কাগজের তথ্য মুছে যাবে। এটি ফেরানো যাবে না।")) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteVehicle(v); onBack() }) { Text(t("Delete", "মুছুন"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(t("Cancel", "বাতিল")) } })
    if (editing) EditVehicleDialog(vm, v) { editing = false }
    if (scanPaper) PaperScanFlow(vm, id, tpl.documents) { scanPaper = false }
    if (scanBill) ReceiptScanFlow(vm, v, tpl) { scanBill = false }
    if (speak) VoiceLogFlow(vm, v, tpl) { speak = false }
}

@Composable
private fun ActionTile(a: QuickAction, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(MaterialTheme.shapes.medium).clickable(onClickLabel = a.label, onClick = a.onClick)
            .padding(vertical = Spacing.s, horizontal = Spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconBadge(a.icon, Tone.NEUTRAL, 52.dp)
        Gap(6.dp)
        Text(a.label, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun GroupCard(content: @Composable ColumnScope.() -> Unit) {
    AppSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), content = content)
    }
}

@Composable
fun RowDivider() = HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant)

/** Full-width tinted banner (good news, warnings) with optional tap target. */
@Composable
fun StatusBanner(icon: ImageVector, tone: Tone, title: String, body: String, onClick: (() -> Unit)? = null) {
    val container = when (tone) { Tone.GOOD -> com.garidoctor.app.ui.theme.Status.colors.goodContainer; Tone.WARN -> com.garidoctor.app.ui.theme.Status.colors.warnContainer; Tone.BAD -> com.garidoctor.app.ui.theme.Status.colors.badContainer; Tone.NEUTRAL -> MaterialTheme.colorScheme.surfaceContainerHigh }
    val onContainer = when (tone) { Tone.GOOD -> com.garidoctor.app.ui.theme.Status.colors.onGoodContainer; Tone.WARN -> com.garidoctor.app.ui.theme.Status.colors.onWarnContainer; Tone.BAD -> com.garidoctor.app.ui.theme.Status.colors.onBadContainer; Tone.NEUTRAL -> MaterialTheme.colorScheme.onSurface }
    val inner: @Composable () -> Unit = {
        Row(Modifier.padding(Spacing.l), verticalAlignment = Alignment.Top) {
            Icon(icon, null, tint = onContainer)
            Spacer(Modifier.width(Spacing.m))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = onContainer)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = onContainer)
            }
        }
    }
    AppSurface(Modifier.fillMaxWidth(), tint = container, elevation = 5.dp, onClick = onClick) { inner() }
}

@Composable
private fun PartsGroup(parts: List<PartStatus>, sponsor: (String) -> Pair<String, String>? = { null }, onClick: () -> Unit) {
    GroupCard {
        parts.forEachIndexed { i, s ->
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = Spacing.l), color = MaterialTheme.colorScheme.outlineVariant)
            val tone = when (s.state) { DueState.OVERDUE -> Tone.BAD; DueState.DUE_SOON -> Tone.WARN; DueState.OK -> Tone.GOOD }
            val remaining = buildList {
                s.kmRemaining?.let { add(if (it >= 0) t("${"%,d".format(it)} km left", "${n(it)} কিমি বাকি") else t("${"%,d".format(-it)} km over", "${n(-it)} কিমি পেরিয়েছে")) }
                s.daysRemaining?.let { add(if (it >= 0) t("$it days left", "${n(it)} দিন বাকি") else t("${-it} days over", "${n(-it)} দিন পেরিয়েছে")) }
            }.joinToString(" · ")
            Column(Modifier.fillMaxWidth().clickableItem(onClick).padding(horizontal = Spacing.l, vertical = Spacing.m), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.part.name.tr(), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (s.state != DueState.OK && s.part.costMinBdt != null)
                        Text("৳${n(s.part.costMinBdt!!)}–${n(s.part.costMaxBdt ?: 0)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                UsageBar(s.ratio.toFloat(), tone)
                Text(remaining, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.state != DueState.OK) sponsor(s.part.category.name)?.let { (brand, text) ->
                    Text(t("Sponsored", "স্পন্সরড") + " · $brand: $text", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                }
            }
        }
    }
}

private fun t2(lang: com.garidoctor.core.model.Lang, en: String, bn: String) = lang.pick(en, bn)

@Composable
private fun EditVehicleDialog(vm: MainViewModel, v: com.garidoctor.app.data.VehicleEntity, onDismiss: () -> Unit) {
    var nickname by remember { mutableStateOf(v.nickname) }
    var range by remember { mutableStateOf(v.ratedRangeKm?.toInt()?.toString() ?: "") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(t("Edit vehicle", "গাড়ির তথ্য সম্পাদনা")) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(nickname, { nickname = it }, label = { Text(t("Nickname", "নাম")) }, singleLine = true)
            if (VehicleDoctor.isElectric(v.toModelEnergy())) NumberField(range, { range = it }, t("Rated range per charge (km)", "এক চার্জে রেঞ্জ (কিমি)"))
            Text(t("Registration, engine and chassis numbers and the driver are under Vehicle ID & QR.", "রেজিস্ট্রেশন, ইঞ্জিন ও চেসিস নম্বর এবং চালকের তথ্য 'গাড়ির পরিচয় ও QR' অংশে।"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = {
        TextButton(enabled = nickname.isNotBlank(), onClick = {
            vm.updateVehicle(v.copy(nickname = nickname.trim(), ratedRangeKm = range.toDoubleOrNull() ?: v.ratedRangeKm))
            onDismiss()
        }) { Text(t("Save", "সেভ")) }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel", "বাতিল")) } })
}

private fun com.garidoctor.app.data.VehicleEntity.toModelEnergy() =
    runCatching { com.garidoctor.core.model.EnergyType.valueOf(energyType) }.getOrDefault(com.garidoctor.core.model.EnergyType.OCTANE)
