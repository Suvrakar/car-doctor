@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.garidoctor.app.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garidoctor.app.data.VehicleEntity
import com.garidoctor.app.data.modelLabel
import com.garidoctor.app.data.today
import com.garidoctor.app.ui.*
import com.garidoctor.app.ui.theme.AppSurface
import com.garidoctor.app.ui.theme.Spacing
import com.garidoctor.app.ui.theme.Tone
import com.garidoctor.app.ui.theme.tone
import com.garidoctor.app.ui.theme.onContainer
import com.garidoctor.app.ui.theme.container
import com.garidoctor.core.Checkup
import com.garidoctor.core.VehicleRecords
import com.garidoctor.core.docs.DocumentExpiry
import com.garidoctor.core.docs.ExpiryState
import com.garidoctor.core.schedule.DueState
import com.garidoctor.core.symptom.Urgency

/** One actionable item on the home "Needs attention" list. Sorted by [severity], highest first. */
private sealed class Task(val vehicle: VehicleEntity, val severity: Int, val route: String) {
    class Service(v: VehicleEntity, val partName: String, val kmOver: Int?, val daysOver: Long?, overdue: Boolean) :
        Task(v, if (overdue) 80 else 40, "service/${v.id}")
    class Paper(v: VehicleEntity, val docName: String, val daysLeft: Long) :
        Task(v, if (daysLeft < 0) 90 else 60 - daysLeft.toInt(), "docs/${v.id}")
    class Problem(v: VehicleEntity, val summary: String, val urgency: Urgency) :
        Task(v, when (urgency) { Urgency.STOP_NOW -> 100; Urgency.THIS_WEEK -> 70; Urgency.SAFE -> 20 }, "vehicle/${v.id}")
}

/** Plain function (not composable) so the list is built once per data change, not on every recomposition. */
private fun buildTasks(vehicles: List<VehicleEntity>, checkups: Map<Long, Checkup>, records: Map<Long, VehicleRecords>,
                       symptoms: List<com.garidoctor.app.data.SymptomEntity>, lang: com.garidoctor.core.model.Lang): List<Task> {
    val out = mutableListOf<Task>()
    val day = today()
    vehicles.forEach { v ->
        checkups[v.id]?.parts?.filter { it.state != DueState.OK }?.forEach { s ->
            out += Task.Service(v, s.part.name.get(lang), s.kmRemaining?.let { -it }?.takeIf { s.drivenBy == "km" },
                s.daysRemaining?.let { -it }?.takeIf { s.drivenBy == "time" }, s.state == DueState.OVERDUE)
        }
        records[v.id]?.documents?.forEach { d ->
            val st = DocumentExpiry.status(d, day)
            if (st.state != ExpiryState.VALID) out += Task.Paper(v, d.type.label.get(lang), st.daysLeft)
        }
        symptoms.filter { it.vehicleId == v.id && !it.resolved }.forEach { s ->
            out += Task.Problem(v, s.summary, runCatching { Urgency.valueOf(s.urgency) }.getOrDefault(Urgency.THIS_WEEK))
        }
    }
    return out.sortedByDescending { it.severity }
}

@Composable
fun HomeScreen(vm: MainViewModel, onOpen: (Long) -> Unit, onAdd: () -> Unit, onNav: (String) -> Unit, bottomBar: @Composable () -> Unit = {}) {
    val st by vm.state.collectAsStateWithLifecycle()
    val pro by vm.pro.collectAsStateWithLifecycle()
    var showPro by remember { mutableStateOf(false) }
    var showAllTasks by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val expandedFab by remember { derivedStateOf { list.firstVisibleItemIndex == 0 } }
    val lang = LocalLang.current
    val histories = remember(st.snapshot, lang) {
        st.snapshot.vehicles.associate { v -> v.id to buildHistory(st.snapshot, v.id, st.registry.template(v.templateId), lang) }
    }
    val tasks = remember(st.snapshot, st.checkups, lang) { buildTasks(st.snapshot.vehicles, st.checkups, st.snapshot.records, st.snapshot.symptoms, lang) }

    Screen(
        title = t("Car Doctor AI", "কার ডক্টর AI"), onBack = null, large = true, bottomBar = bottomBar,
        leading = { AppMark() },
        subtitle = { HereLine { onNav("pick-location") } },
        actions = { InboxBell { onNav("inbox") } },
        fab = {
            if (st.snapshot.vehicles.isNotEmpty()) ExtendedFloatingActionButton(
                onClick = { if (vm.canAddVehicle()) onAdd() else showPro = true }, expanded = expandedFab,
                icon = { Icon(Icons.Default.Add, null) }, text = { Text(t("Add vehicle", "গাড়ি যোগ করুন")) },
            )
        },
    ) { pad ->
        if (!st.loaded) {
            Column(Modifier.padding(pad).padding(Spacing.gutter), verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
                repeat(2) { AppSurface(Modifier.fillMaxWidth().height(168.dp), radius = 28.dp) {} }
            }
            return@Screen
        }
        if (st.snapshot.vehicles.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(
                    Icons.Default.HealthAndSafety,
                    t("A health doctor for every vehicle", "প্রতিটি গাড়ির জন্য একজন হেলথ ডাক্তার"),
                    t("Cars, SUVs, motorcycles, scooters, vans and trucks. Each gets a 0–100 health score, service reminders and paper-expiry alerts. Everything stays on your phone.",
                        "কার, এসইউভি, মোটরসাইকেল, স্কুটার, মাইক্রোবাস ও ট্রাক। প্রতিটি পাবে ০–১০০ হেলথ স্কোর, সার্ভিস রিমাইন্ডার ও কাগজের মেয়াদের সতর্কতা। সব তথ্য আপনার ফোনেই থাকে।"),
                ) {
                    Button(onClick = onAdd, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)) {
                        Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text(t("Add your first vehicle", "প্রথম গাড়ি যোগ করুন"))
                    }
                }
            }
            return@Screen
        }
        val types = remember(st.snapshot.vehicles) { st.snapshot.vehicles.groupingBy { it.templateId }.eachCount().toList() }
        var typeFilter by rememberSaveable { mutableStateOf<String?>(null) }
        val active = typeFilter?.takeIf { f -> types.any { it.first == f } } // the filtered type may have been deleted
        val shownVehicles = remember(st.snapshot.vehicles, active) { st.snapshot.vehicles.filter { active == null || it.templateId == active } }
        // Two or more vehicles: one compact line each, most urgent first (big cards don't scale to a fleet).
        val compact = st.snapshot.vehicles.size >= 2
        // Papers that have expired or expire within a week, most overdue first.
        val papersDue = remember(st.snapshot) {
            val day = today()
            st.snapshot.vehicles.flatMap { v -> st.snapshot.records[v.id]?.documents.orEmpty()
                .filter { DocumentExpiry.needsAction(it, day) }.map { v to DocumentExpiry.status(it, day) } }
                .sortedBy { it.second.daysLeft }
        }
        var bannerDay by remember { mutableLongStateOf(vm.prefs.papersBannerDismissedDay) }
        var statusFilter by rememberSaveable { mutableStateOf<GarageStatus?>(null) }
        var query by rememberSaveable { mutableStateOf("") }
        val entries = garageEntries(shownVehicles, st, tasks)
        val counts = remember(entries) { entries.groupingBy { it.status }.eachCount() }
        val q = query.trim()
        val listed = remember(entries, statusFilter, q) {
            entries.filter { e ->
                (statusFilter == null || e.status == statusFilter) &&
                    (q.isEmpty() || listOfNotNull(e.vehicle.nickname, e.subtitle, e.vehicle.registrationNo, e.vehicle.driverName).any { it.contains(q, ignoreCase = true) })
            }
        }
        LazyColumn(
            state = list, modifier = Modifier.padding(pad),
            contentPadding = PaddingValues(start = Spacing.gutter, end = Spacing.gutter, top = Spacing.s, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.l),
        ) {
            if (!compact) item {
                val open = if (compact) counts[GarageStatus.ATTENTION] ?: 0 else tasks.size
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (open == 0) Icons.Default.CheckCircle else Icons.Default.Info, null, Modifier.size(20.dp),
                        tint = if (open == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(Spacing.s))
                    Text(
                        if (compact) t("${shownVehicles.size} vehicles", "${n(shownVehicles.size)}টি গাড়ি") + " · " +
                            (if (open == 0) t("all in good shape", "সব ভালো অবস্থায়") else t("$open need attention", "${n(open)}টিতে মনোযোগ দরকার"))
                        else if (open == 0) t("All vehicles are in good shape", "সব গাড়ি ভালো অবস্থায় আছে")
                        else t("$open thing(s) need your attention", "${n(open)}টি বিষয়ে মনোযোগ দরকার"),
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (papersDue.isNotEmpty() && bannerDay != today()) item(key = "papers") {
                PapersBanner(papersDue, multi = st.snapshot.vehicles.size > 1, onRenew = { onNav("docs/$it") },
                    onDismiss = { vm.prefs.papersBannerDismissedDay = today(); bannerDay = today() })
            }
            if (compact) item(key = "summary") { GarageSummary(counts, statusFilter) { statusFilter = it } }
            // Type filter appears once the garage holds more than one kind of vehicle.
            if (types.size > 1) item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    FilterChip(selected = active == null, onClick = { typeFilter = null }, label = { Text(t("All", "সব") + " · " + n(st.snapshot.vehicles.size)) })
                    types.forEach { (id, count) ->
                        FilterChip(selected = active == id, onClick = { typeFilter = if (active == id) null else id },
                            leadingIcon = { Icon(vehicleIcon(id), null, Modifier.size(FilterChipDefaults.IconSize)) },
                            label = { Text((st.registry.template(id)?.name?.tr() ?: id) + " · " + n(count)) })
                    }
                }
            }
            if (compact) {
                if (st.snapshot.vehicles.size >= SEARCH_FROM) item(key = "search") { GarageSearch(query) { query = it } }
                if (listed.isEmpty()) item(key = "none") {
                    Text(t("No vehicles match", "কোনো গাড়ি মেলেনি"), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(Spacing.l))
                }
                item(key = "list") {
                    // One block, so spacedBy doesn't separate the rows of the card.
                    Column { listed.forEachIndexed { i, e -> key(e.vehicle.id) { GarageRow(e, i, listed.size) { onOpen(e.vehicle.id) } } } }
                }
            } else items(shownVehicles, key = { it.id }) { v ->
                val tpl = st.registry.template(v.templateId)
                val editPhoto = rememberVehiclePhotoEditor(vm, v)
                // The nickname is often the model already; show the model (or type) and plate underneath.
                val model = tpl?.let { v.modelLabel(it) }
                VehicleCard(v, st.checkups[v.id], st.snapshot.records[v.id], histories[v.id].orEmpty(),
                    listOfNotNull(model?.takeIf { it != v.nickname } ?: tpl?.name?.tr(), v.registrationNo).joinToString(" · "),
                    onPhoto = editPhoto, obd = st.registry.template(v.templateId)?.supportsObd == true, onOpen = { onOpen(v.id) }, onOdometer = { onNav("odometer/${v.id}") }, onAction = { a -> onNav(when (a) { "fuel" -> "fuel/${v.id}"; "service" -> "service/${v.id}"; "obd" -> "obd/${v.id}"; else -> "vehicle/${v.id}?action=$a" }) })
            }
            item {
                SectionHeader(if (shownVehicles.size > 1) t("Insights · all vehicles", "বিশ্লেষণ · সব গাড়ি") else t("Insights", "বিশ্লেষণ"))
                SpendingCard(shownVehicles.flatMap { histories[it.id].orEmpty() }, today())
            }
            // With several vehicles each row already shows its top issue; the full to-do list lives on each vehicle.
            if (tasks.isNotEmpty() && !compact) {
                item { SectionHeader(t("Needs attention", "মনোযোগ দরকার")) }
                item {
                    AppSurface(Modifier.fillMaxWidth().animateContentSize()) { Column {
                        val shown = if (showAllTasks) tasks else tasks.take(5)
                        shown.forEachIndexed { i, task ->
                            if (i > 0) HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            TaskRow(task, multi = st.snapshot.vehicles.size > 1) { onNav(task.route) }
                        }
                        if (tasks.size > 5) TextButton(onClick = { showAllTasks = !showAllTasks }, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp)) {
                            Text(if (showAllTasks) t("Show less", "কম দেখান") else t("Show all ${tasks.size}", "সবগুলো দেখুন (${n(tasks.size)})"))
                        }
                    } }
                }
            }
            if (!pro) item { Box(Modifier.fillMaxWidth().padding(top = Spacing.s), contentAlignment = Alignment.Center) { com.garidoctor.app.ads.BannerAd() } }
        }
    }
    if (showPro) ProDialog(vm, t("The free version covers one vehicle. Pro is for families, rental cars and fleets: unlimited vehicles in one garage view that puts the ones needing attention first, search by plate or driver, plus live OBD graphs and no ads.",
        "ফ্রি ভার্সনে একটি গাড়ি। প্রো পরিবার, রেন্ট-এ-কার ও বহরের জন্য: এক তালিকায় যত খুশি গাড়ি, যেগুলোতে মনোযোগ দরকার সেগুলো আগে, নম্বর বা চালক দিয়ে খোঁজা, লাইভ OBD গ্রাফ এবং বিজ্ঞাপন নেই।")) { showPro = false }
}

private const val SEARCH_FROM = 5

/** The app's mark for the Home bar: the logo glyph on the brand colour. */
@Composable
private fun AppMark() {
    Box(Modifier.size(36.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center) {
        Icon(androidx.compose.ui.res.painterResource(com.garidoctor.app.R.drawable.ic_launcher_monochrome), null,
            tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(34.dp))
    }
}

/**
 * "📍 Gulshan, Dhaka · 🇧🇩 Bangladesh" under the title. Shows the saved name at once, then refines it with
 * a fresh location fix; a spot the user pinned on the map wins over GPS. Without location permission,
 * just the country the app is set to. Tapping opens the map to set the exact location.
 */
@Composable
private fun HereLine(onClick: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val lang = LocalLang.current
    val region = LocalRegion.current
    val granted = androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
    // Re-read when coming back to Home (e.g. from the map picker).
    var resumes by remember { mutableIntStateOf(0) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumes++ }
        lifecycle.addObserver(obs); onDispose { lifecycle.removeObserver(obs) }
    }
    val pinned = remember(resumes) { com.garidoctor.app.util.Nearby.pinned(ctx) }
    val english = lang.code != "bn"
    val here by produceState<com.garidoctor.app.util.Nearby.Place?>(null, granted, lang, resumes) {
        val n = com.garidoctor.app.util.Nearby
        if (pinned != null) { value = n.here(ctx, english, pinned); return@produceState }
        if (!granted) return@produceState
        value = n.here(ctx, english) // saved / last known: instant
        com.garidoctor.app.util.currentLocation(ctx)?.let { l -> // fresh fix: correct
            n.rememberPosition(ctx, l.latitude, l.longitude)
            n.here(ctx, english, l.latitude to l.longitude)?.let { value = it }
        }
    }
    val cc = here?.countryCode ?: region.country
    val country = java.util.Locale("", cc).getDisplayCountry(java.util.Locale(lang.code))
    val flag = cc.takeIf { it.length == 2 && it.all { c -> c in 'A'..'Z' } }?.let { c -> String(Character.toChars(0x1F1E6 + (c[0] - 'A'))) + String(Character.toChars(0x1F1E6 + (c[1] - 'A'))) }
    val text = listOfNotNull(here?.area, listOfNotNull(flag, country).joinToString(" ")).joinToString(" · ")
    Row(Modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onClick).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(if (pinned != null) Icons.Default.PushPin else Icons.Default.LocationOn, if (pinned != null) t("Pinned location", "পিন করা লোকেশন") else null,
            Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false))
        Icon(Icons.Default.ArrowDropDown, t("Change location", "লোকেশন বদলান"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Short paper names for tight places (the full names are for forms): "Fitness", not "Inspection / roadworthiness (MOT, fitness)". */
@Composable
fun docShort(type: com.garidoctor.core.model.DocumentType): String = when (type) {
    com.garidoctor.core.model.DocumentType.REGISTRATION -> t("Registration", "রেজিস্ট্রেশন")
    com.garidoctor.core.model.DocumentType.FITNESS -> t("Fitness", "ফিটনেস")
    com.garidoctor.core.model.DocumentType.TAX_TOKEN -> t("Road tax", "ট্যাক্স টোকেন")
    com.garidoctor.core.model.DocumentType.INSURANCE -> t("Insurance", "ইন্স্যুরেন্স")
    com.garidoctor.core.model.DocumentType.DRIVING_LICENCE -> t("Licence", "লাইসেন্স")
    com.garidoctor.core.model.DocumentType.ROUTE_PERMIT -> t("Permit", "পারমিট")
    com.garidoctor.core.model.DocumentType.CNG_CYLINDER_RETEST -> t("Cylinder test", "সিলিন্ডার টেস্ট")
}

/** Red (expired) or amber (this week) banner at the top of Home, so a lapsed paper can't be missed. */
@Composable
private fun PapersBanner(due: List<Pair<VehicleEntity, com.garidoctor.core.docs.DocumentStatus>>, multi: Boolean, onRenew: (Long) -> Unit, onDismiss: () -> Unit) {
    val (v, first) = due.first()
    val expired = due.any { it.second.daysLeft < 0 }
    val tone = if (expired) Tone.BAD else Tone.WARN
    val name = docShort(first.doc.type)
    val title = when {
        due.size > 1 && expired -> t("${due.size} papers need renewing", "${n(due.size)}টি কাগজ নবায়ন করতে হবে")
        due.size > 1 -> t("${due.size} papers expire this week", "এই সপ্তাহে ${n(due.size)}টি কাগজের মেয়াদ শেষ")
        first.daysLeft < 0 -> t("$name expired", "$name এর মেয়াদ শেষ")
        first.daysLeft == 0L -> t("$name expires today", "আজ $name এর মেয়াদ শেষ")
        else -> t("$name expires in ${first.daysLeft} days", "${n(first.daysLeft)} দিনে $name এর মেয়াদ শেষ")
    }
    val names = due.take(3).map { (dv, ds) -> (if (multi) "${dv.nickname}: " else "") + docShort(ds.doc.type) } // map is inline: composable calls allowed
    val body = if (due.size > 1) names.joinToString(" · ") +
            (if (due.size > 3) t(" and ${due.size - 3} more", " এবং আরও ${n(due.size - 3)}টি") else "")
        else (if (multi) "${v.nickname} · " else "") + (if (first.daysLeft < 0) t("Expired ${-first.daysLeft} day(s) ago. Driving without it can mean a fine.",
            "${n(-first.daysLeft)} দিন আগে মেয়াদ শেষ। এটি ছাড়া চালালে জরিমানা হতে পারে।") else t("Renew it before it lapses.", "মেয়াদ শেষের আগে নবায়ন করুন।"))
    Surface(color = tone.container(), shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = Spacing.l, top = Spacing.m, bottom = Spacing.s, end = Spacing.xs), verticalAlignment = Alignment.Top) {
            Icon(if (expired) Icons.Default.Error else Icons.Default.Warning, null, tint = tone.onContainer(), modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.width(Spacing.m))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = tone.onContainer())
                Text(body, style = MaterialTheme.typography.bodyMedium, color = tone.onContainer())
                TextButton(onClick = { onRenew(v.id) }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text(if (due.size > 1 && due.map { it.first.id }.distinct().size > 1) t("Review papers", "কাগজ দেখুন") else t("Renew", "নবায়ন করুন"),
                        color = tone.onContainer(), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                }
            }
            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, t("Hide for today", "আজকের জন্য লুকান"), tint = tone.onContainer()) }
        }
    }
}

/** Status, subtitle and one-line summary per vehicle, most urgent first. */
@Composable
private fun garageEntries(vehicles: List<VehicleEntity>, st: UiState, tasks: List<Task>): List<GarageEntry> {
    val byVehicle = remember(tasks) { tasks.groupBy { it.vehicle.id } }
    val texts = vehicles.associate { v -> v.id to byVehicle[v.id]?.firstOrNull()?.let { taskText(it, "") } }
    val nextLabel = t("Next: ", "পরবর্তী: ")
    val allGood = t("All good", "সব ঠিক আছে")
    val inDays = t(" days", " দিন")
    val names = vehicles.associate { v ->
        val tpl = st.registry.template(v.templateId)
        v.id to listOfNotNull(tpl?.let { v.modelLabel(it) }?.takeIf { it != v.nickname } ?: tpl?.name?.tr(), v.registrationNo, v.driverName).joinToString(" · ")
    }
    val distances = vehicles.associate { v -> v.id to st.checkups[v.id]?.let { com.garidoctor.core.analytics.Insights.nextService(it.parts) }?.kmLeft?.let { dist(it) } }
    val parts = vehicles.associate { v -> v.id to st.checkups[v.id]?.let { com.garidoctor.core.analytics.Insights.nextService(it.parts) }?.partName?.tr() }
    return remember(vehicles, st.checkups, tasks, texts.hashCode(), names.hashCode()) {
        vehicles.map { v ->
            val c = st.checkups[v.id]
            val top = byVehicle[v.id]?.firstOrNull()
            val status = when {
                top != null && (top.severity >= 70 || texts[v.id]?.d == Tone.BAD) -> GarageStatus.ATTENTION
                top != null -> GarageStatus.DUE_SOON
                c != null && c.health.band.tone() != Tone.GOOD -> GarageStatus.DUE_SOON
                else -> GarageStatus.GOOD
            }
            val line = texts[v.id]?.let { "${it.b} · ${it.c}" }
                ?: c?.let { com.garidoctor.core.analytics.Insights.nextService(it.parts) }?.let { ns ->
                    nextLabel + (parts[v.id] ?: "") + (distances[v.id]?.let { " · $it" } ?: ns.daysLeft?.let { " · ${it}$inDays" } ?: "")
                } ?: allGood
            GarageEntry(v, names[v.id].orEmpty(), c?.health?.score, status, line)
        }.sortedWith(compareBy({ it.status.ordinal }, { it.score ?: 100 }))
    }
}

@Composable
private fun VehicleCard(v: VehicleEntity, c: Checkup?, rec: VehicleRecords?, history: List<com.garidoctor.core.history.HistoryEntry>, subtitle: String, onPhoto: () -> Unit, obd: Boolean, onOpen: () -> Unit, onOdometer: () -> Unit, onAction: (String) -> Unit) {
    val overdue = c?.parts?.count { it.state == DueState.OVERDUE } ?: 0
    val papers = rec?.documents?.count { DocumentExpiry.status(it, today()).state != ExpiryState.VALID } ?: 0
    AppSurface(Modifier.fillMaxWidth(), radius = 28.dp, elevation = 8.dp, onClick = onOpen, contentDescription = v.nickname) {
        Column {
            VehicleHeader(v, subtitle, onPhoto)
            Column(Modifier.padding(start = Spacing.l, end = Spacing.l, top = Spacing.l, bottom = Spacing.s)) {
                // Health explained: the score as a 100-point bar, coloured by where points were lost.
                if (c != null) HealthBreakdown(c)
                c?.health?.deductions?.firstOrNull()?.let {
                    Gap(Spacing.s)
                    Text(t("Top issue: ", "প্রধান সমস্যা: ") + it.reason.tr(), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Gap(Spacing.m)
                if (c != null) VehicleStats(c, history,
                    com.garidoctor.core.model.EfficiencyUnit.of(runCatching { com.garidoctor.core.model.EnergyType.valueOf(v.energyType) }.getOrDefault(com.garidoctor.core.model.EnergyType.OCTANE)), today())
                Gap(Spacing.m)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    AssistChip(onClick = onOdometer, label = { Text(dist(v.odometerKm)) },
                        leadingIcon = { Icon(Icons.Outlined.Speed, null, Modifier.size(AssistChipDefaults.IconSize)) })
                    if (overdue > 0) StatusPill(t("$overdue overdue", "${n(overdue)}টি বাকি"), Tone.BAD, Modifier.align(Alignment.CenterVertically))
                    if (papers > 0) StatusPill(t("$papers paper(s)", "${n(papers)}টি কাগজ"), Tone.WARN, Modifier.align(Alignment.CenterVertically))
                }
                HorizontalDivider(Modifier.padding(top = Spacing.m, bottom = Spacing.xs), color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth()) {
                    if (obd) QuickButton(Icons.Default.Sensors, t("OBD scan", "OBD স্ক্যান")) { onAction("obd") }
                    QuickButton(Icons.Default.Build, t("Service log", "সার্ভিস লগ")) { onAction("service") }
                    QuickButton(Icons.Default.Receipt, t("Scan bill", "বিল স্ক্যান")) { onAction("scan_bill") }
                    QuickButton(Icons.Default.DocumentScanner, t("Scan paper", "কাগজ স্ক্যান")) { onAction("scan_paper") }
                }
            }
        }
    }
}

/**
 * The card's top: a real photo with the name over a dark scrim. The owner's own photo when they've
 * added one; until then a sample photo of the same model (or vehicle type), marked as a sample.
 */
@Composable
private fun VehicleHeader(v: VehicleEntity, subtitle: String, onPhoto: () -> Unit) {
    val image = rememberVehicleImage(v)
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val white = androidx.compose.ui.graphics.Color.White
    Box(Modifier.fillMaxWidth().aspectRatio(2f).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        if (image != null) {
            androidx.compose.foundation.Image(image.bitmap, null, Modifier.matchParentSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            Box(Modifier.matchParentSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(
                0.35f to androidx.compose.ui.graphics.Color.Transparent, 1f to androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.78f))))
        } else {
            Icon(vehicleIcon(v.templateId), null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f),
                modifier = Modifier.align(Alignment.Center).size(88.dp))
        }
        val fg = if (image != null) white else MaterialTheme.colorScheme.onSurface
        Column(Modifier.align(Alignment.BottomStart).padding(Spacing.l).fillMaxWidth(0.85f)) {
            Text(v.nickname, style = MaterialTheme.typography.headlineSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = fg.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (image != null && !image.own) {
            Text(t("Sample photo", "নমুনা ছবি"), style = MaterialTheme.typography.labelSmall, color = white,
                modifier = Modifier.align(Alignment.TopStart).padding(Spacing.m)
                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f), androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp))
        }
        FilledTonalIconButton(onClick = onPhoto, modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.s),
            colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f), contentColor = white)) {
            Icon(if (image?.own == true) Icons.Default.PhotoCamera else Icons.Default.AddAPhoto,
                if (image?.own == true) t("Change photo", "ছবি বদলান") else t("Add your photo", "আপনার ছবি যোগ করুন"))
        }
    }
}

@Composable
private fun TaskRow(task: Task, multi: Boolean, onClick: () -> Unit) {
    val (icon, title, sub, tone) = taskText(task, if (multi) "${task.vehicle.nickname} · " else "")
    ActionRow(icon, title, sub, tone, onClick = onClick)
}

@Composable
private fun taskText(task: Task, prefix: String): Quad<ImageVector, String, String, Tone> =
    when (task) {
        is Task.Service -> Quad(Icons.Default.Build, task.partName, prefix + when {
            task.kmOver != null && task.kmOver > 0 -> dist(task.kmOver) + t(" overdue", " পেরিয়েছে")
            task.daysOver != null && task.daysOver > 0 -> t("${task.daysOver} days overdue", "${n(task.daysOver)} দিন পেরিয়েছে")
            task.kmOver != null -> t("due in ", "") + dist(-task.kmOver) + t("", " এর মধ্যে")
            task.daysOver != null -> t("due in ${-task.daysOver} days", "${n(-task.daysOver)} দিনের মধ্যে")
            else -> t("due soon", "শীঘ্রই")
        }, if (task.severity >= 80) Tone.BAD else Tone.WARN)
        is Task.Paper -> Quad(Icons.Default.Description, task.docName, prefix +
            if (task.daysLeft < 0) t("expired ${-task.daysLeft} days ago", "${n(-task.daysLeft)} দিন আগে মেয়াদ শেষ") else t("expires in ${task.daysLeft} days", "${n(task.daysLeft)} দিনে মেয়াদ শেষ"),
            if (task.daysLeft < 0 || task.daysLeft <= 7) Tone.BAD else Tone.WARN)
        is Task.Problem -> Quad(Icons.Default.HealthAndSafety, task.summary, prefix + task.urgency.label.tr(), task.urgency.tone())
    }

/** Icon in a tonal circle with its label underneath (Google Pay / Maps shortcut style). */
@Composable
private fun RowScope.QuickButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).clip(MaterialTheme.shapes.medium).clickable(onClickLabel = label, onClick = onClick).padding(vertical = Spacing.s),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconBadge(icon, Tone.NEUTRAL, 44.dp)
        Gap(6.dp)
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
/** Pro unlock: promo/bundle code redemption (Play Billing hooks in here for paid unlocks). */
@Composable
fun ProDialog(vm: MainViewModel, reason: String, onDismiss: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val price by vm.proPrice.collectAsStateWithLifecycle()
    val pro by vm.pro.collectAsStateWithLifecycle()
    LaunchedEffect(pro) { if (pro) onDismiss() }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(t("Car Doctor AI Pro", "কার ডক্টর AI প্রো")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(reason)
                price?.let { p ->
                    Button(onClick = { ctx.findActivity()?.let { vm.buyPro(it) } }, modifier = Modifier.fillMaxWidth()) { Text(t("Buy Pro · $p (one-time)", "প্রো কিনুন · $p (এককালীন)")) }
                }
                Text(t("Have a code from a Facebook group, garage or dongle bundle?", "ফেসবুক গ্রুপ, গ্যারেজ বা ডঙ্গল বান্ডেলের কোড আছে?"), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(code, { code = it; error = false }, label = { Text("GD-XXXX-XXXX-XXXX") }, isError = error, singleLine = true)
                if (error) Text(t("Invalid code", "কোডটি সঠিক নয়"), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = { if (vm.redeem(code)) onDismiss() else error = true }) { Text(t("Redeem", "রিডিম")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Later", "পরে")) } })
}
