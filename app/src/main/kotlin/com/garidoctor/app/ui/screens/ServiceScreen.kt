@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.garidoctor.app.ui.screens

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
                                PartRow(s, onLog = { adding = s.part.id }, onEdit = { editPart = s.part.id })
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
        val base = tpl.effectivePart(pid, v.modelPresetId)!!
        val current = c.parts.first { it.part.id == pid }.part
        IntervalDialog(base.name.tr(), base.intervalKm, base.intervalMonths, current.intervalKm, current.intervalMonths,
            onSave = { km, months -> vm.setInterval(id, pid, km, months) }, onDismiss = { editPart = null })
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
private fun PartRow(s: PartStatus, onLog: () -> Unit, onEdit: () -> Unit) {
    val tone = when (s.state) { DueState.OVERDUE -> Tone.BAD; DueState.DUE_SOON -> Tone.WARN; DueState.OK -> Tone.GOOD }
    val every = listOfNotNull(s.part.intervalKm?.let { t("Every ${"%,d".format(it)} km", "প্রতি ${n(it)} কিমি") }, s.part.intervalMonths?.let { t("$it months", "${n(it)} মাস") }).joinToString(" · ")
    val last = s.lastService?.let { t("Last at ${"%,d".format(it.odometerKm)} km", "শেষ ${n(it.odometerKm)} কিমিতে") } ?: t("Not logged yet", "এখনো লগ হয়নি")
    ListItem(
        headlineContent = { Text(s.part.name.tr(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                Text("$every\n$last", style = MaterialTheme.typography.bodySmall)
                UsageBar(s.ratio.toFloat(), tone)
            }
        },
        leadingContent = { IconBadge(Icons.Default.Build, if (s.state == DueState.OK) Tone.NEUTRAL else tone) },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                if (s.state != DueState.OK) StatusPill(if (s.state == DueState.OVERDUE) t("Overdue", "সময় পেরিয়েছে") else t("Due soon", "শীঘ্রই"), tone)
                IconButton(onClick = onEdit) { Icon(Icons.Default.Tune, t("Edit interval", "সময়সূচি বদলান"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        modifier = Modifier.clickableItem(onLog),
    )
}

@Composable
private fun HistoryRow(name: String, h: ServiceEntity, onDelete: () -> Unit) {
    val meta = listOfNotNull(
        LocalDate.ofEpochDay(h.epochDay).toString(), "${n(h.odometerKm)} ${t("km", "কিমি")}", h.costBdt?.let { "৳${n(it)}" },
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
            SummaryStat("৳" + n(spent), t("spent", "খরচ"))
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
    var km by remember { mutableStateOf(currentKm.toString()) }
    var day by remember { mutableLongStateOf(today()) }
    var cost by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var receipt by remember { mutableStateOf<String?>(null) }
    var pendingPath by remember { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) receipt = pendingPath }
    val other = partId == CUSTOM_PART_PREFIX
    val label = when { partId == null -> ""; other -> t("Other", "অন্যান্য"); else -> parts.firstOrNull { it.first == partId }?.second ?: partId!! }
    val valid = km.toIntOrNull() != null && partId != null && (!other || custom.isNotBlank())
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
            NumberField(km, { km = it }, t("Odometer (km)", "ওডোমিটার (কিমি)"))
            DateButton(day, { day = it }, t("Date", "তারিখ"))
            NumberField(cost, { cost = it }, t("Cost ৳ (optional)", "খরচ ৳ (ঐচ্ছিক)"))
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
            vm.addService(ServiceEntity(vehicleId = vehicleId, partId = pid, odometerKm = km.toInt(), epochDay = day,
                costBdt = cost.toIntOrNull(), note = note.trim().ifBlank { null }, receiptPath = receipt))
            onDismiss()
        }) { Text(t("Save", "সেভ")) }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel", "বাতিল")) } })
}

/** "Defaults per model, editable by the user": override km / months for one part of this vehicle. */
@Composable
private fun IntervalDialog(name: String, defKm: Int?, defMonths: Int?, curKm: Int?, curMonths: Int?, onSave: (Int?, Int?) -> Unit, onDismiss: () -> Unit) {
    var km by remember { mutableStateOf(curKm?.toString() ?: "") }
    var months by remember { mutableStateOf(curMonths?.toString() ?: "") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(name) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t("Whichever comes first. Default: ", "যেটা আগে আসে। ডিফল্ট: ") +
                listOfNotNull(defKm?.let { "${n(it)} ${t("km", "কিমি")}" }, defMonths?.let { "${n(it)} ${t("months", "মাস")}" }).joinToString(" / "),
                style = MaterialTheme.typography.bodySmall)
            NumberField(km, { km = it }, t("Every … km", "প্রতি … কিমি"))
            NumberField(months, { months = it }, t("Every … months", "প্রতি … মাস"))
        }
    }, confirmButton = {
        TextButton(enabled = km.toIntOrNull()?.let { it > 0 } ?: true, onClick = {
            val k = km.toIntOrNull()?.takeIf { it > 0 && it != defKm }
            val m = months.toIntOrNull()?.takeIf { it > 0 && it != defMonths }
            onSave(k, m); onDismiss()
        }) { Text(t("Save", "সেভ")) }
    }, dismissButton = {
        TextButton(onClick = { onSave(null, null); onDismiss() }) { Text(t("Reset to default", "ডিফল্টে ফেরান")) }
    })
}
