@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.garidoctor.app.ui.screens

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garidoctor.app.data.CUSTOM_PART_PREFIX
import com.garidoctor.app.data.ServiceEntity
import com.garidoctor.app.data.serviceLabel
import com.garidoctor.app.data.today
import com.garidoctor.app.ui.*
import com.garidoctor.app.ui.theme.Spacing
import com.garidoctor.app.ui.theme.Tone
import com.garidoctor.core.schedule.DueState
import com.garidoctor.core.schedule.PartStatus
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class ServiceTab { PARTS, HISTORY }

/**
 * Service log: what each part needs (Parts) and everything done so far (History), one search box
 * over both, "Add service" for manual entries (any part, or a custom one) and Scan bill.
 */
@Composable
fun ServiceScreen(vm: MainViewModel, id: Long, onBack: () -> Unit) {
    val st by vm.state.collectAsStateWithLifecycle()
    val lang = LocalLang.current
    val v = st.snapshot.vehicles.firstOrNull { it.id == id } ?: return
    val tpl = st.registry.template(v.templateId) ?: return
    val c = st.checkups[id] ?: return
    var tab by rememberSaveable { mutableStateOf(ServiceTab.PARTS) }
    var query by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf<String?>(null) } // part id, "" = choose in the dialog
    var editPart by remember { mutableStateOf<String?>(null) }
    var newCustom by remember { mutableStateOf(false) }
    var removeCustom by remember { mutableStateOf<String?>(null) }
    var showHidden by rememberSaveable { mutableStateOf(false) }
    val hiddenIds = remember(st.snapshot.overrides, id) { st.snapshot.overrides.filter { it.vehicleId == id && it.hidden }.map { it.partId } }
    var confirmDelete by remember { mutableStateOf<ServiceEntity?>(null) }
    var scanning by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val expandedFab by remember { derivedStateOf { list.firstVisibleItemIndex == 0 } }

    val q = query.trim().lowercase()
    val history = remember(st.snapshot.services, id) {
        st.snapshot.services.filter { it.vehicleId == id }.sortedWith(compareByDescending<ServiceEntity> { it.epochDay }.thenByDescending { it.odometerKm })
    }
    // Search matches the part name in both languages, garage/note, cost, km and date.
    fun matches(h: ServiceEntity): Boolean = q.isEmpty() || listOfNotNull(
        serviceLabel(tpl, h.partId, lang), tpl.part(h.partId)?.name?.en, h.note, h.costBdt?.toString(), h.odometerKm.toString(), LocalDate.ofEpochDay(h.epochDay).toString(),
    ).any { q in it.lowercase() }
    fun matches(s: PartStatus): Boolean = q.isEmpty() || s.part.name.get(lang).lowercase().contains(q) || s.part.name.en.lowercase().contains(q)
    val parts = c.parts.filter(::matches).sortedBy { when (it.state) { DueState.OVERDUE -> 0; DueState.DUE_SOON -> 1; DueState.OK -> 2 } }
    val shownHistory = history.filter(::matches)

    Screen(
        t("Service log", "সার্ভিস লগ"), onBack,
        actions = { IconButton(onClick = { scanning = true }) { Icon(Icons.Default.DocumentScanner, t("Scan bill", "বিল স্ক্যান")) } },
        fab = {
            ExtendedFloatingActionButton(onClick = { adding = "" }, expanded = expandedFab,
                icon = { Icon(Icons.Default.Add, null) }, text = { Text(t("Add service", "সার্ভিস যোগ")) })
        },
    ) { pad ->
        LazyColumn(state = list, modifier = Modifier.padding(pad), contentPadding = PaddingValues(Spacing.gutter, Spacing.xs, Spacing.gutter, 104.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            item {
                OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(50),
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, t("Clear", "মুছুন")) } },
                    placeholder = { Text(t("Search parts, garage, notes, cost", "পার্টস, গ্যারেজ, নোট, খরচ খুঁজুন")) })
            }
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(tab == ServiceTab.PARTS, { tab = ServiceTab.PARTS }, SegmentedButtonDefaults.itemShape(0, 2),
                        icon = { SegmentedButtonDefaults.Icon(tab == ServiceTab.PARTS) { Icon(Icons.Default.Build, null, Modifier.size(SegmentedButtonDefaults.IconSize)) } }) {
                        Text(t("Parts", "পার্টস") + " · " + n(parts.size))
                    }
                    SegmentedButton(tab == ServiceTab.HISTORY, { tab = ServiceTab.HISTORY }, SegmentedButtonDefaults.itemShape(1, 2),
                        icon = { SegmentedButtonDefaults.Icon(tab == ServiceTab.HISTORY) { Icon(Icons.Default.History, null, Modifier.size(SegmentedButtonDefaults.IconSize)) } }) {
                        Text(t("History", "ইতিহাস") + " · " + n(shownHistory.size))
                    }
                }
            }
            when (tab) {
                ServiceTab.PARTS -> {
                    if (parts.isEmpty()) item { NoResults(query) } else item {
                        GroupCard {
                            parts.forEachIndexed { i, s ->
                                if (i > 0) RowDivider()
                                val custom = s.part.id.startsWith(CUSTOM_PART_PREFIX)
                                PartRow(s, custom, onLog = { adding = s.part.id }, onEdit = { editPart = s.part.id },
                                    onHideOrRemove = { if (custom) removeCustom = s.part.id else vm.setServiceHidden(id, s.part.id, true) })
                            }
                        }
                    }
                    // The user's own services sit alongside the built-in ones; this is how they're made.
                    if (q.isEmpty()) item {
                        OutlinedCard(onClick = { newCustom = true }, modifier = Modifier.fillMaxWidth()) {
                            ListItem(
                                headlineContent = { Text(t("Add your own service", "নিজের সার্ভিস যোগ করুন")) },
                                supportingContent = { Text(t("Anything you want reminders for: car wash, dashcam, roof rack…", "যেকোনো কিছুর রিমাইন্ডার: গাড়ি ধোয়া, ড্যাশক্যাম, রুফ র‍্যাক…")) },
                                leadingContent = { IconBadge(Icons.Default.AddTask, Tone.NEUTRAL) },
                                colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                            )
                        }
                    }
                    if (q.isEmpty() && hiddenIds.isNotEmpty()) {
                        item {
                            TextButton(onClick = { showHidden = !showHidden }) {
                                Icon(if (showHidden) Icons.Default.ExpandLess else Icons.Default.VisibilityOff, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                                Text(t("Hidden services · ${hiddenIds.size}", "লুকানো সার্ভিস · ${n(hiddenIds.size)}"))
                            }
                        }
                        if (showHidden) item {
                            GroupCard {
                                hiddenIds.forEachIndexed { i, pid ->
                                    if (i > 0) RowDivider()
                                    ListItem(
                                        headlineContent = { Text(serviceLabel(tpl, pid, lang)) },
                                        supportingContent = { Text(t("Not tracked for this vehicle", "এই গাড়ির জন্য ট্র্যাক হচ্ছে না")) },
                                        leadingContent = { IconBadge(Icons.Default.VisibilityOff, Tone.NEUTRAL) },
                                        trailingContent = { TextButton(onClick = { vm.setServiceHidden(id, pid, false) }) { Text(t("Show", "দেখান")) } },
                                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                                    )
                                }
                            }
                        }
                    }
                }
                ServiceTab.HISTORY -> {
                    if (history.isEmpty()) item {
                        EmptyState(Icons.Default.History, t("No services yet", "এখনো কোনো সার্ভিস নেই"),
                            t("Tap “Add service” to log one, or scan a garage bill and the app fills it in.", "“সার্ভিস যোগ” চাপুন, অথবা গ্যারেজের বিল স্ক্যান করুন — অ্যাপ নিজেই পূরণ করবে।"))
                    } else if (shownHistory.isEmpty()) item { NoResults(query) } else {
                        item { HistorySummary(shownHistory) }
                        val fmt = DateTimeFormatter.ofPattern("MMMM yyyy", if (lang.code == "bn") Locale.forLanguageTag("bn-BD") else Locale.ENGLISH)
                        shownHistory.groupBy { LocalDate.ofEpochDay(it.epochDay).withDayOfMonth(1) }.forEach { (month, rows) ->
                            item(key = "m$month") { SectionHeader(month.format(fmt)) }
                            item(key = "g$month") {
                                GroupCard {
                                    rows.forEachIndexed { i, h ->
                                        if (i > 0) RowDivider()
                                        HistoryRow(serviceLabel(tpl, h.partId, lang), h) { confirmDelete = h }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (scanning) ReceiptScanFlow(vm, v, tpl) { scanning = false }
    editPart?.let { pid ->
        val current = c.parts.firstOrNull { it.part.id == pid }?.part
        val base = tpl.effectivePart(pid, v.modelPresetId)
        when {
            current == null -> LaunchedEffect(pid) { editPart = null }
            base == null -> CustomServiceDialog(existing = current, taken = emptySet(), onSave = { _, km, months -> vm.setInterval(id, pid, km, months) }, onDismiss = { editPart = null })
            else -> IntervalDialog(base.name.tr(), base.intervalKm, base.intervalMonths, current.intervalKm, current.intervalMonths,
                onSave = { km, months -> vm.setInterval(id, pid, km, months) }, onDismiss = { editPart = null })
        }
    }
    if (newCustom) CustomServiceDialog(existing = null,
        taken = (c.parts.map { it.part.name.en.lowercase() } + c.parts.map { it.part.name.get(lang).lowercase() }).toSet(),
        onSave = { name, km, months -> vm.addCustomService(id, name, km, months) }, onDismiss = { newCustom = false })
    removeCustom?.let { pid ->
        AlertDialog(onDismissRequest = { removeCustom = null }, icon = { Icon(Icons.Default.Delete, null) },
            title = { Text(t("Stop tracking “${serviceLabel(tpl, pid, lang)}”?", "“${serviceLabel(tpl, pid, lang)}” ট্র্যাক বন্ধ করবেন?")) },
            text = { Text(t("Reminders stop. Entries you already logged stay in the history.", "রিমাইন্ডার বন্ধ হবে। আগের লগ ইতিহাসে থেকে যাবে।")) },
            confirmButton = { TextButton(onClick = { vm.removeCustomService(id, pid); removeCustom = null }) { Text(t("Remove", "সরান"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { removeCustom = null }) { Text(t("Cancel", "বাতিল")) } })
    }
    adding?.let { pid ->
        AddServiceDialog(vm, id, c.parts.map { it.part.id to it.part.name.tr() }, pid.ifEmpty { null }, v.odometerKm) { adding = null }
    }
    confirmDelete?.let { h ->
        AlertDialog(onDismissRequest = { confirmDelete = null }, icon = { Icon(Icons.Default.Delete, null) },
            title = { Text(t("Delete this entry?", "এই এন্ট্রি মুছবেন?")) },
            text = { Text(serviceLabel(tpl, h.partId, lang) + " · " + LocalDate.ofEpochDay(h.epochDay)) },
            confirmButton = { TextButton(onClick = { vm.deleteService(h.id); confirmDelete = null }) { Text(t("Delete", "মুছুন"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(t("Cancel", "বাতিল")) } })
    }
}

@Composable
private fun PartRow(s: PartStatus, custom: Boolean, onLog: () -> Unit, onEdit: () -> Unit, onHideOrRemove: () -> Unit) {
    val tone = when (s.state) { DueState.OVERDUE -> Tone.BAD; DueState.DUE_SOON -> Tone.WARN; DueState.OK -> Tone.GOOD }
    val kmText = s.part.intervalKm?.let { t("Every ", "প্রতি ") + distInterval(it) }
    val monthText = s.part.intervalMonths?.let { m ->
        when {
            kmText != null -> t(if (m == 1) "1 month" else "$m months", "${n(m)} মাস")
            m == 1 -> t("Every month", "প্রতি মাসে")
            else -> t("Every $m months", "প্রতি ${n(m)} মাস")
        }
    }
    val every = listOfNotNull(kmText, monthText).joinToString(" · ")
    val last = s.lastService?.let { t("Last at ", "শেষ ") + dist(it.odometerKm) } ?: t("Not logged yet", "এখনো লগ হয়নি")
    ListItem(
        headlineContent = { Text(s.part.name.tr(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                Text("$every\n$last", style = MaterialTheme.typography.bodySmall)
                UsageBar(s.ratio.toFloat(), tone)
            }
        },
        overlineContent = if (custom) { { Text(t("Your service", "আপনার সার্ভিস"), color = MaterialTheme.colorScheme.primary) } } else null,
        leadingContent = { IconBadge(if (custom) Icons.Default.Bookmark else Icons.Default.Build, if (s.state == DueState.OK) Tone.NEUTRAL else tone) },
        trailingContent = {
            var menu by remember { mutableStateOf(false) }
            Column(horizontalAlignment = Alignment.End) {
                if (s.state != DueState.OK) StatusPill(if (s.state == DueState.OVERDUE) t("Overdue", "সময় পেরিয়েছে") else t("Due soon", "শীঘ্রই"), tone)
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, t("Options", "অপশন"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(t("Log this service", "এই সার্ভিস লগ করুন")) }, leadingIcon = { Icon(Icons.Default.Add, null) }, onClick = { menu = false; onLog() })
                        DropdownMenuItem(text = { Text(t("Change how often", "কতদিন পরপর বদলান")) }, leadingIcon = { Icon(Icons.Default.Tune, null) }, onClick = { menu = false; onEdit() })
                        DropdownMenuItem(
                            text = { Text(if (custom) t("Remove service", "সার্ভিস সরান") else t("Hide · not on my vehicle", "লুকান · আমার গাড়িতে নেই")) },
                            leadingIcon = { Icon(if (custom) Icons.Default.Delete else Icons.Default.VisibilityOff, null) },
                            onClick = { menu = false; onHideOrRemove() })
                    }
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        modifier = Modifier.clickableItem(onLog),
    )
}

@Composable
private fun HistoryRow(name: String, h: ServiceEntity, onDelete: () -> Unit) {
    val meta = listOfNotNull(
        LocalDate.ofEpochDay(h.epochDay).toString(), dist(h.odometerKm), h.costBdt?.let { money(it) },
    ).joinToString(" · ")
    ListItem(
        headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(meta + (h.note?.let { "\n$it" } ?: ""), maxLines = 3, overflow = TextOverflow.Ellipsis) },
        leadingContent = { IconBadge(if (h.receiptPath != null) Icons.Default.Receipt else Icons.Default.Build) },
        trailingContent = { IconButton(onClick = onDelete) { Icon(Icons.Default.DeleteOutline, t("Delete", "মুছুন"), tint = MaterialTheme.colorScheme.onSurfaceVariant) } },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
    )
}

@Composable
private fun HistorySummary(rows: List<ServiceEntity>) {
    val spent = rows.sumOf { it.costBdt ?: 0 }
    SectionCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
            SummaryStat(n(rows.size), t("services", "সার্ভিস"))
            SummaryStat(money(spent), t("spent", "খরচ"))
            SummaryStat(rows.maxOfOrNull { it.epochDay }?.let { LocalDate.ofEpochDay(it).toString() } ?: "—", t("last", "শেষ"))
        }
    }
}

@Composable
private fun SummaryStat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NoResults(query: String) = EmptyState(Icons.Default.SearchOff, t("No matches", "কিছু পাওয়া যায়নি"),
    t("Nothing matches “$query”.", "“$query” এর সাথে কিছু মেলেনি।"))

/**
 * Manual entry: pick a part (or "Other" and type a name), odometer, date, cost, garage/note and an
 * optional receipt photo. [preset] pre-selects a part when opened from its row.
 */
@Composable
private fun AddServiceDialog(vm: MainViewModel, vehicleId: Long, parts: List<Pair<String, String>>, preset: String?, currentKm: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var partId by remember { mutableStateOf(preset) }
    var custom by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val region = LocalRegion.current
    var km by remember { mutableStateOf(kotlin.math.round(region.km(currentKm)).toLong().toString()) }
    var day by remember { mutableLongStateOf(today()) }
    var cost by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var receipt by remember { mutableStateOf<String?>(null) }
    var pendingPath by remember { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) receipt = pendingPath }
    val other = partId == CUSTOM_PART_PREFIX
    val label = when { partId == null -> ""; other -> t("Other", "অন্যান্য"); else -> parts.firstOrNull { it.first == partId }?.second ?: partId!! }
    val valid = km.toDoubleOrNull() != null && partId != null && (!other || custom.isNotBlank())
    AlertDialog(onDismissRequest = onDismiss, icon = { Icon(Icons.Default.Build, null) },
        title = { Text(t("Add service", "সার্ভিস যোগ")) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            ExposedDropdownMenuBox(expanded = menu, onExpandedChange = { menu = it }) {
                OutlinedTextField(label, {}, readOnly = true, singleLine = true, label = { Text(t("Part", "পার্টস")) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(menu) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable))
                ExposedDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    parts.forEach { (pid, name) -> DropdownMenuItem(text = { Text(name) }, onClick = { partId = pid; menu = false }) }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(t("Other (type a name)", "অন্যান্য (নাম লিখুন)")) }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                        onClick = { partId = CUSTOM_PART_PREFIX; menu = false })
                }
            }
            if (other) OutlinedTextField(custom, { custom = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(t("What was done", "কী করা হয়েছে")) }, placeholder = { Text(t("e.g. Wheel alignment", "যেমন: হুইল অ্যালাইনমেন্ট")) })
            NumberField(km, { km = it }, t("Odometer (${distUnit()})", "ওডোমিটার (${distUnit()})"))
            DateButton(day, { day = it }, t("Date", "তারিখ"))
            NumberField(cost, { cost = it }, t("Cost (${currencySymbol()}, optional)", "খরচ (${currencySymbol()}, ঐচ্ছিক)"))
            OutlinedTextField(note, { note = it }, label = { Text(t("Garage / note (optional)", "গ্যারেজ / নোট (ঐচ্ছিক)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = {
                val (uri, path) = Photos.newPhoto(ctx, "receipt")
                pendingPath = path
                camera.launch(uri)
            }, modifier = Modifier.fillMaxWidth()) {
                Icon(if (receipt == null) Icons.Default.PhotoCamera else Icons.Default.CheckCircle, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(if (receipt == null) t("Add receipt photo", "রসিদের ছবি যোগ") else t("Receipt saved", "রসিদ সেভ হয়েছে"))
            }
        }
    }, confirmButton = {
        TextButton(enabled = valid, onClick = {
            val pid = if (other) CUSTOM_PART_PREFIX + custom.trim() else partId!!
            vm.addService(ServiceEntity(vehicleId = vehicleId, partId = pid, odometerKm = region.toKm(km.toDouble()), epochDay = day,
                costBdt = cost.toIntOrNull(), note = note.trim().ifBlank { null }, receiptPath = receipt))
            onDismiss()
        }) { Text(t("Save", "সেভ")) }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel", "বাতিল")) } })
}

/**
 * Create (or edit the interval of) the user's own tracked service. Needs a name and at least one
 * interval; "whichever comes first", like the built-in ones.
 */
@Composable
private fun CustomServiceDialog(existing: com.garidoctor.core.template.PartTemplate?, taken: Set<String>, onSave: (String, Int?, Int?) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(existing?.name?.en ?: "") }
    val region = LocalRegion.current
    var km by remember { mutableStateOf(existing?.intervalKm?.let { kotlin.math.round(region.km(it)).toLong().toString() } ?: "") }
    var months by remember { mutableStateOf(existing?.intervalMonths?.toString() ?: "") }
    val k = km.toDoubleOrNull()?.takeIf { it > 0 }?.let { region.toKm(it) }
    val m = months.toIntOrNull()?.takeIf { it > 0 }
    val clash = existing == null && name.trim().lowercase() in taken
    val valid = name.isNotBlank() && !name.contains(':') && !clash && (k != null || m != null)
    AlertDialog(onDismissRequest = onDismiss, icon = { Icon(Icons.Default.AddTask, null) },
        title = { Text(if (existing == null) t("Your own service", "নিজের সার্ভিস") else existing.name.en) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                if (existing == null) {
                    OutlinedTextField(name, { name = it.take(40) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text(t("Service name", "সার্ভিসের নাম")) }, placeholder = { Text(t("e.g. Car wash", "যেমন: গাড়ি ধোয়া")) },
                        isError = clash, supportingText = if (clash) { { Text(t("Already in your list", "তালিকায় আগে থেকেই আছে")) } } else null)
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf(t("Car wash", "গাড়ি ধোয়া") to (null to 1), t("Engine flush", "ইঞ্জিন ফ্লাশ") to (20000 to 24), t("Headlight bulbs", "হেডলাইট বাল্ব") to (null to 24),
                            t("Seat covers", "সিট কভার") to (null to 24), t("Fire extinguisher", "অগ্নিনির্বাপক") to (null to 12)).forEach { (label, iv) ->
                            SuggestionChip(onClick = { name = label; km = iv.first?.let { kotlin.math.round(region.km(it)).toLong().toString() } ?: ""; months = iv.second?.toString() ?: "" }, label = { Text(label) })
                        }
                    }
                }
                Text(t("Remind me every… (whichever comes first)", "রিমাইন্ডার দিন প্রতি… (যেটা আগে আসে)"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    Box(Modifier.weight(1f)) { NumberField(km, { km = it }, distUnit()) }
                    Box(Modifier.weight(1f)) { NumberField(months, { months = it }, t("months", "মাস")) }
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onSave(name.trim(), k, m); onDismiss() }) { Text(t("Save", "সেভ")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel", "বাতিল")) } })
}

/** "Defaults per model, editable by the user": override km / months for one part of this vehicle. */
@Composable
private fun IntervalDialog(name: String, defKm: Int?, defMonths: Int?, curKm: Int?, curMonths: Int?, onSave: (Int?, Int?) -> Unit, onDismiss: () -> Unit) {
    val region = LocalRegion.current
    var km by remember { mutableStateOf(curKm?.let { kotlin.math.round(region.km(it)).toLong().toString() } ?: "") }
    var months by remember { mutableStateOf(curMonths?.toString() ?: "") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(name) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t("Whichever comes first. Default: ", "যেটা আগে আসে। ডিফল্ট: ") +
                listOfNotNull(defKm?.let { distInterval(it) }, defMonths?.let { "${n(it)} ${t("months", "মাস")}" }).joinToString(" / "),
                style = MaterialTheme.typography.bodySmall)
            NumberField(km, { km = it }, t("Every … ${distUnit()}", "প্রতি … ${distUnit()}"))
            NumberField(months, { months = it }, t("Every … months", "প্রতি … মাস"))
        }
    }, confirmButton = {
        TextButton(enabled = km.toDoubleOrNull()?.let { it > 0 } ?: true, onClick = {
            val k = km.toDoubleOrNull()?.takeIf { it > 0 }?.let { region.toKm(it) }?.takeIf { kotlin.math.abs(it - (defKm ?: -99)) > 2 }
            val m = months.toIntOrNull()?.takeIf { it > 0 && it != defMonths }
            onSave(k, m); onDismiss()
        }) { Text(t("Save", "সেভ")) }
    }, dismissButton = {
        TextButton(onClick = { onSave(null, null); onDismiss() }) { Text(t("Reset to default", "ডিফল্টে ফেরান")) }
    })
}
