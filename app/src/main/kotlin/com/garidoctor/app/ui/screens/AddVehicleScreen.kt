@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.garidoctor.app.ui.screens

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garidoctor.app.data.ServiceEntity
import com.garidoctor.app.data.VehicleEntity
import com.garidoctor.app.data.today
import com.garidoctor.app.ui.*
import com.garidoctor.app.ui.theme.AppSurface
import com.garidoctor.app.ui.theme.Spacing
import com.garidoctor.core.model.EnergyType
import com.garidoctor.core.template.ModelPreset
import com.garidoctor.core.template.ModelGuard
import com.garidoctor.core.template.VehicleTemplate

fun vehicleIcon(templateId: String): ImageVector = when (templateId) {
    "motorcycle" -> Icons.Default.TwoWheeler
    "scooter" -> Icons.Default.Moped
    "car" -> Icons.Default.DirectionsCar
    "cng_auto" -> Icons.Default.LocalTaxi
    "easy_bike" -> Icons.Default.BatteryChargingFull
    "e_scooter" -> Icons.Default.EvStation
    "microbus" -> Icons.Default.AirportShuttle
    "suv" -> Icons.Default.DirectionsCarFilled
    "bus" -> Icons.Default.DirectionsBus
    "pickup", "truck" -> Icons.Default.LocalShipping
    "other" -> Icons.Default.Commute
    else -> Icons.Default.DirectionsCar
}

/** Three short steps instead of one long form: type → model → details. */
@Composable
fun AddVehicleScreen(vm: MainViewModel, onBack: () -> Unit, onCreated: (Long) -> Unit) {
    val st by vm.state.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableIntStateOf(0) }
    var templateId by rememberSaveable { mutableStateOf<String?>(null) }
    var modelId by rememberSaveable { mutableStateOf<String?>(null) }
    // Search text carried into "not listed", so the user doesn't type their model twice.
    var typed by rememberSaveable { mutableStateOf("") }
    val tpl = templateId?.let { st.registry.template(it) }
    // Types without model presets (e.g. "Other vehicle") skip the model step both ways.
    val stepBack: () -> Unit = { step = if (step == 2 && tpl?.models.isNullOrEmpty()) 0 else step - 1 }
    val goBack: () -> Unit = { if (step > 0) stepBack() else onBack() }
    BackHandler(enabled = step > 0) { stepBack() }

    val titles = listOf(t("What do you drive?", "কোন গাড়ি চালান?"), t("Which model?", "কোন মডেল?"), t("A few details", "কিছু তথ্য"))
    Screen(t("Add vehicle", "গাড়ি যোগ করুন"), goBack) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            LinearProgressIndicator(progress = { (step + 1) / 3f }, modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter), drawStopIndicator = {})
            Text(t("Step ${step + 1} of 3", "ধাপ ${n(step + 1)} / ${n(3)}"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = Spacing.gutter, top = Spacing.m))
            Text(titles[step], style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.s))
            AnimatedContent(
                targetState = step, label = "step",
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally { it / 4 * dir } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 * dir } + fadeOut())
                },
            ) { s ->
                when (s) {
                    0 -> TypeStep(st.registry.all, templateId) { templateId = it; modelId = null; step = if (st.registry.template(it)?.models.isNullOrEmpty()) 2 else 1 }
                    1 -> if (tpl != null) {
                        // Models this user typed in themselves: shown only on their phone until approved.
                        val mine = remember(st.snapshot.vehicles, tpl.id) {
                            st.snapshot.vehicles.filter { it.templateId == tpl.id && it.modelPresetId == null && !it.customModel.isNullOrBlank() }
                                .map { it.customBrand.orEmpty() to it.customModel!! }.distinctBy { ModelGuard.key(it.first + it.second) }
                        }
                        ModelStep(tpl, modelId, mine, inReview = { b, m -> vm.modelSuggested(tpl.id, b, m) },
                            onOther = { q -> modelId = null; typed = q; step = 2 }) { modelId = it; step = 2 }
                    }
                    else -> if (tpl != null) DetailsStep(vm, tpl, st.registry.all, modelId, typed, onCreated)
                }
            }
        }
    }
}

/** The four kinds most people own, as big cards; everything else is one tap away under "More types". */
private val MAIN_TYPES = listOf("car", "suv", "motorcycle", "scooter")
/** Shown only where these vehicles exist (South Asia). */
private val REGIONAL_TYPES = setOf("cng_auto", "easy_bike")

@Composable
private fun TypeStep(all: List<VehicleTemplate>, selected: String?, onPick: (String) -> Unit) {
    val region = LocalRegion.current
    val byId = all.associateBy { it.id }
    val main = MAIN_TYPES.mapNotNull { byId[it] }
    val more = all.filter { it.id !in MAIN_TYPES && (it.id !in REGIONAL_TYPES || region.southAsia) }
        .sortedBy { if (it.id == "other") 1 else 0 }
    var showMore by rememberSaveable { mutableStateOf(selected != null && selected !in MAIN_TYPES) }
    LazyVerticalGrid(GridCells.Fixed(2), contentPadding = PaddingValues(Spacing.gutter), horizontalArrangement = Arrangement.spacedBy(Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        items(main, key = { it.id }) { tpl ->
            val sel = tpl.id == selected
            val label = simpleName(tpl)
            Surface(
                onClick = { onPick(tpl.id) },
                color = if (sel) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.extraLarge,
                border = if (sel) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                modifier = Modifier.height(132.dp).semantics { contentDescription = label },
            ) {
                Column(Modifier.fillMaxSize().padding(Spacing.m), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(vehicleIcon(tpl.id), null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                    Gap(Spacing.m)
                    Text(simpleName(tpl), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 1)
                }
            }
        }
        item(span = { GridItemSpan(2) }) {
            TextButton(onClick = { showMore = !showMore }, modifier = Modifier.padding(top = Spacing.s)) {
                Text(if (showMore) t("Fewer types", "কম দেখান") else t("More types: van, pickup, truck, bus…", "আরও: মাইক্রোবাস, পিকআপ, ট্রাক, বাস…"))
                Spacer(Modifier.width(4.dp)); Icon(if (showMore) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.size(18.dp))
            }
        }
        if (showMore) item(span = { GridItemSpan(2) }) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(vertical = Spacing.xs)) {
                    more.forEachIndexed { i, tpl ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 56.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        ListItem(
                            headlineContent = { Text(simpleName(tpl)) },
                            leadingContent = { Icon(vehicleIcon(tpl.id), null, tint = MaterialTheme.colorScheme.primary) },
                            trailingContent = if (tpl.id == selected) { { Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary) } } else null,
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                            modifier = Modifier.clickableItem { onPick(tpl.id) },
                        )
                    }
                }
            }
        }
    }
}

/** Short, global names for the type picker ("SUV" rather than "SUV / jeep", "Van" rather than "Microbus"). */
@Composable
private fun simpleName(tpl: VehicleTemplate): String = when (tpl.id) {
    "car" -> t("Car", "কার")
    "suv" -> t("SUV", "এসইউভি")
    "motorcycle" -> t("Motorcycle", "মোটরসাইকেল")
    "scooter" -> t("Scooter", "স্কুটার")
    "microbus" -> t("Van / minibus", "মাইক্রোবাস")
    "pickup" -> t("Pickup", "পিকআপ")
    "truck" -> t("Truck", "ট্রাক")
    "bus" -> t("Bus", "বাস")
    "e_scooter" -> t("Electric scooter / e-bike", "ইলেকট্রিক স্কুটার")
    "other" -> t("Something else", "অন্য কিছু")
    else -> tpl.name.tr()
}

@Composable
private fun ModelStep(tpl: VehicleTemplate, selected: String?, mine: List<Pair<String, String>>, inReview: (String, String) -> Boolean, onOther: (String) -> Unit, onPick: (String?) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    // Labels are built once per type; filtering while typing is then a cheap string match.
    val all = remember(tpl) { tpl.models.map { it to "${it.brand} ${it.model}" } }
    val q = query.trim()
    val models = remember(all, q) { if (q.isEmpty()) all else all.filter { it.second.contains(q, ignoreCase = true) } }
    val electric = t("Electric", "ইলেকট্রিক")
    val oilEvery = t("Oil every ", "তেল বদল প্রতি ")
    val icon = vehicleIcon(tpl.id)
    val container = MaterialTheme.colorScheme.surfaceContainer
    val last = models.size // index of the trailing "not listed" row
    Column {
        OutlinedTextField(query, { query = it }, leadingIcon = { Icon(Icons.Default.Search, null) }, placeholder = { Text(t("Search brand or model", "ব্র্যান্ড বা মডেল খুঁজুন")) },
            singleLine = true, shape = CircleShape50, modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter))
        // Lazy rows: only what's on screen is composed (cars alone have 200+ models).
        val myMatches = remember(mine, q) { mine.filter { q.isEmpty() || "${it.first} ${it.second}".contains(q, ignoreCase = true) } }
        val onlyHere = t("Only on this phone", "শুধু এই ফোনে")
        val reviewing = t("In review · only on this phone until approved", "যাচাই চলছে · অনুমোদনের আগে শুধু এই ফোনে")
        LazyColumn(contentPadding = PaddingValues(Spacing.gutter, Spacing.s, Spacing.gutter, Spacing.xxl)) {
            if (myMatches.isNotEmpty()) {
                item(key = "mine-title") {
                    Text(t("Added by you", "আপনার যোগ করা"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = Spacing.xs, bottom = Spacing.s))
                }
                itemsIndexed(myMatches, key = { _, it -> "mine:" + it.first + "|" + it.second }) { i, (b, m) ->
                    Surface(color = container, shape = segment(i, myMatches.size)) {
                        Column {
                            if (i > 0) RowDivider()
                            ActionRow(Icons.Default.PersonOutline, "$b $m".trim(), if (inReview(b, m)) reviewing else onlyHere, onClick = { onOther("$b $m".trim()) })
                        }
                    }
                }
                item(key = "mine-gap") { Gap(Spacing.l) }
            }
            itemsIndexed(models, key = { _, it -> it.first.id }) { i, (m, label) ->
                Surface(color = container, shape = segment(i, last + 1)) {
                    Column {
                        if (i > 0) RowDivider()
                        ActionRow(icon, label,
                            if (m.energyType == EnergyType.ELECTRIC_LITHIUM || m.energyType == EnergyType.ELECTRIC_LEAD_ACID) electric
                            else m.overrides["engine_oil"]?.intervalKm?.let { oilEvery + distInterval(it) },
                            trailing = { if (m.id == selected) Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary) }, onClick = { onPick(m.id) })
                    }
                }
            }
            item(key = "other") {
                Surface(color = container, shape = segment(last, last + 1)) {
                    Column {
                        if (last > 0) RowDivider()
                        if (q.isNotEmpty() && models.isEmpty())
                            ActionRow(Icons.Default.Add, t("Add “$q”", "“$q” যোগ করুন"), t("Not in our list yet — we'll use typical intervals and link it when it's added", "এখনো তালিকায় নেই — সাধারণ সময়সূচি ব্যবহার হবে, যোগ হলে মিলিয়ে নেওয়া হবে"),
                                onClick = { onOther(q) })
                        else
                            ActionRow(Icons.Default.MoreHoriz, t("My model isn't listed", "আমার মডেল তালিকায় নেই"), t("Type the brand and model on the next step", "পরের ধাপে ব্র্যান্ড ও মডেল লিখুন"),
                                onClick = { onOther(q) })
                    }
                }
            }
        }
    }
}

/** Rounded only at the top of the first row and the bottom of the last, so lazy rows read as one card. */
private fun segment(i: Int, count: Int): androidx.compose.ui.graphics.Shape {
    val r = 24.dp; val z = 0.dp
    return androidx.compose.foundation.shape.RoundedCornerShape(
        topStart = if (i == 0) r else z, topEnd = if (i == 0) r else z,
        bottomStart = if (i == count - 1) r else z, bottomEnd = if (i == count - 1) r else z,
    )
}

private val CircleShape50 = androidx.compose.foundation.shape.RoundedCornerShape(50)

@Composable
private fun DetailsStep(vm: MainViewModel, tpl: VehicleTemplate, catalogue: List<VehicleTemplate>, modelId: String?, typed: String, onCreated: (Long) -> Unit) {
    val preset = tpl.model(modelId)
    // "Not listed": split the search text into brand + model when the first word is a known brand.
    val knownBrands = remember(tpl, catalogue) { ModelGuard.suggestions(tpl.id, catalogue) }
    val typedBrand = knownBrands.sortedByDescending { it.length }.firstOrNull { typed.startsWith(it, ignoreCase = true) && (typed.length == it.length || typed[it.length] == ' ') }
    var brand by rememberSaveable { mutableStateOf(typedBrand ?: "") }
    var model by rememberSaveable { mutableStateOf(typedBrand?.let { typed.drop(it.length).trim() } ?: typed) }
    val custom = preset == null && tpl.models.isNotEmpty()
    // Typed-in models must look like a real vehicle before they can be saved (see ModelGuard).
    val verdict = remember(brand, model, catalogue) { ModelGuard.check(tpl.id, brand, model, catalogue) }
    val alreadyListed = remember(verdict) { if (verdict.ok) tpl.findModel(verdict.brand, verdict.model) else null }
    val canSuggest = custom && verdict.ok && alreadyListed == null && remember { vm.suggestionsLeftToday() > 0 }
    var suggest by rememberSaveable { mutableStateOf(true) }
    var nickname by rememberSaveable { mutableStateOf(preset?.model ?: model) }
    var reg by rememberSaveable { mutableStateOf("") }
    var odo by rememberSaveable { mutableStateOf("") }
    var energy by rememberSaveable { mutableStateOf(preset?.energyType ?: tpl.defaultEnergy) }
    var range by rememberSaveable { mutableStateOf("") }
    var driver by rememberSaveable { mutableStateOf("") }
    var lastOilKm by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val region = LocalRegion.current
    val km = odo.toDoubleOrNull()?.let { region.toKm(it) }
    val lastOil = lastOilKm.toDoubleOrNull()?.let { region.toKm(it) }
    val oilError = lastOil?.let { km != null && it > km } ?: false
    val electric = energy == EnergyType.ELECTRIC_LEAD_ACID || energy == EnergyType.ELECTRIC_LITHIUM

    Column(Modifier.verticalScroll(rememberScrollState()).padding(Spacing.gutter).imePadding(), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        if (custom) {
            val brandProblem = verdict.problem?.takeIf { brand.isNotBlank() && it in BRAND_PROBLEMS }
            val modelProblem = verdict.problem?.takeIf { model.isNotBlank() && it !in BRAND_PROBLEMS }
            BrandField(brand, { brand = it }, knownBrands, brandProblem?.let { guardMessage(it, tpl) })
            OutlinedTextField(model, { if (nickname.isBlank() || nickname == model) nickname = it; model = it }, label = { Text(t("Model", "মডেল")) },
                isError = modelProblem != null,
                supportingText = { Text(modelProblem?.let { guardMessage(it, tpl) }
                    ?: t("We'll use typical service intervals and switch to this model's own once it's in our list.", "সাধারণ সার্ভিস সময়সূচি ব্যবহার হবে; মডেলটি তালিকায় এলে এর নিজস্ব সময়সূচিতে বদলে যাবে।")) },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            if (canSuggest) Row(Modifier.fillMaxWidth().clickableItem { suggest = !suggest }, verticalAlignment = Alignment.Top) {
                Checkbox(suggest, { suggest = it })
                Column(Modifier.padding(top = 12.dp)) {
                    Text(t("Suggest this model for everyone", "সবার জন্য এই মডেলটি প্রস্তাব করুন"), style = MaterialTheme.typography.bodyLarge)
                    Text(t("We check it first. Until it's approved it shows only on your phone.", "আমরা আগে যাচাই করি। অনুমোদনের আগে এটি শুধু আপনার ফোনে দেখাবে।"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        OutlinedTextField(nickname, { nickname = it }, label = { Text(t("Nickname", "নাম")) }, placeholder = { Text(t("e.g. My Pulsar", "যেমন: আমার পালসার")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        NumberField(odo, { odo = it }, t("Current odometer (${distUnit()})", "বর্তমান ওডোমিটার (${distUnit()})"), supporting = t("Read it from the meter", "মিটার দেখে লিখুন"))
        NumberField(lastOilKm, { lastOilKm = it }, t("Last engine-oil change at (${distUnit()}) — optional", "শেষ ইঞ্জিন অয়েল বদল (${distUnit()}) — ঐচ্ছিক"),
            supporting = if (oilError) t("Can't be more than the odometer", "ওডোমিটারের চেয়ে বেশি হতে পারে না") else t("Makes your first score accurate", "প্রথম স্কোর সঠিক করে"))
        Text(t("Fuel / energy", "জ্বালানি / শক্তি"), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            energyChoices(energy).forEach { e ->
                FilterChip(selected = energy == e, onClick = { energy = e }, label = { Text(energyLabel(e)) },
                    leadingIcon = if (energy == e) { { Icon(Icons.Default.Check, null, Modifier.size(FilterChipDefaults.IconSize)) } } else null)
            }
        }
        if (electric) NumberField(range, { range = it }, t("Range on a full charge when new (${distUnit()})", "নতুন অবস্থায় এক চার্জে রেঞ্জ (${distUnit()})"))
        OutlinedTextField(reg, { reg = it }, label = { Text(t("Registration no. — optional", "রেজিস্ট্রেশন নম্বর — ঐচ্ছিক")) }, placeholder = { Text("DHAKA METRO-LA 12-3456") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (tpl.fleetFriendly) OutlinedTextField(driver, { driver = it }, label = { Text(t("Driver name — optional", "চালকের নাম — ঐচ্ছিক")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Gap(Spacing.s)
        Button(
            enabled = !saving && km != null && nickname.isNotBlank() && !oilError && (!custom || verdict.ok),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            onClick = {
                saving = true
                // A typed model that is actually in the catalogue is linked right away.
                val matched = if (custom) alreadyListed?.id else null
                val v = VehicleEntity(templateId = tpl.id, modelPresetId = modelId ?: matched,
                    customBrand = verdict.brand.takeIf { custom }, customModel = verdict.model.takeIf { custom }, nickname = nickname.trim(), registrationNo = reg.trim().ifBlank { null },
                    odometerKm = km!!, baselineKm = km, energyType = energy.name, createdAtEpochDay = today(),
                    driverName = driver.trim().ifBlank { null }, ratedRangeKm = range.toDoubleOrNull()?.let { region.toKm(it).toDouble() })
                if (canSuggest && suggest) vm.suggestModel(tpl.id, verdict.brand, verdict.model, energy)
                vm.addVehicle(v) { id ->
                    lastOil?.takeIf { it <= km && tpl.part("engine_oil") != null }?.let {
                        vm.addService(ServiceEntity(vehicleId = id, partId = "engine_oil", odometerKm = it, epochDay = today(), note = "initial"))
                    }
                    onCreated(id)
                }
            },
        ) { Text(t("Run first checkup", "প্রথম চেকআপ করুন")) }
        Text(t("Parts without a logged service are counted from today. You can log past services on the next screen.",
            "যে পার্টসের সার্ভিস লগ নেই সেগুলো আজ থেকে গণনা হবে। আগের সার্ভিসগুলো পরের স্ক্রিনে লগ করতে পারবেন।"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val BRAND_PROBLEMS = setOf(ModelGuard.Problem.BRAND_EMPTY, ModelGuard.Problem.BRAND_UNKNOWN, ModelGuard.Problem.BRAND_WRONG_TYPE)

/** Brand box with matching makers listed underneath as you type. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrandField(value: String, onChange: (String) -> Unit, brands: List<String>, error: String?) {
    var open by remember { mutableStateOf(false) }
    val q = ModelGuard.key(value)
    val matches = remember(q, brands) {
        if (q.isEmpty()) emptyList()
        else brands.filter { ModelGuard.key(it).startsWith(q) }.plus(brands.filter { ModelGuard.key(it).contains(q) }).distinct()
            .filter { ModelGuard.key(it) != q }.take(6)
    }
    ExposedDropdownMenuBox(expanded = open && matches.isNotEmpty(), onExpandedChange = { open = it }) {
        OutlinedTextField(value, { onChange(it); open = true }, label = { Text(t("Brand", "ব্র্যান্ড")) },
            // While matching makers are listed, the list is the hint; the error shows once nothing matches.
            placeholder = { Text(brands.take(3).joinToString(", ")) }, isError = error != null && matches.isEmpty(),
            supportingText = error?.takeIf { matches.isEmpty() }?.let { { Text(it) } }, singleLine = true,
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryEditable))
        ExposedDropdownMenu(expanded = open && matches.isNotEmpty(), onDismissRequest = { open = false }) {
            matches.forEach { b -> DropdownMenuItem(text = { Text(b) }, onClick = { onChange(b); open = false }) }
        }
    }
}

@Composable
private fun guardMessage(p: ModelGuard.Problem, tpl: VehicleTemplate): String = when (p) {
    ModelGuard.Problem.BRAND_EMPTY -> t("Enter the brand", "ব্র্যান্ড লিখুন")
    ModelGuard.Problem.BRAND_UNKNOWN -> t("We don't know this maker. Pick one from the list.", "এই নির্মাতাকে আমরা চিনি না। তালিকা থেকে বেছে নিন।")
    ModelGuard.Problem.BRAND_WRONG_TYPE -> t("This maker doesn't build this kind of vehicle. Check the brand or go back and change the type.", "এই নির্মাতা এ ধরনের গাড়ি বানায় না। ব্র্যান্ড দেখুন বা ফিরে গিয়ে ধরন বদলান।")
    ModelGuard.Problem.MODEL_EMPTY -> t("Enter the model", "মডেল লিখুন")
    ModelGuard.Problem.TOO_LONG -> t("Too long: just the model name, up to ${ModelGuard.MAX_MODEL} characters", "খুব লম্বা: শুধু মডেলের নাম, সর্বোচ্চ ${ModelGuard.MAX_MODEL} অক্ষর")
    ModelGuard.Problem.BAD_CHARACTERS -> t("Use letters, numbers and - . / ( ) only", "শুধু অক্ষর, সংখ্যা এবং - . / ( ) ব্যবহার করুন")
    ModelGuard.Problem.CONTACT_OR_LINK -> t("No links, emails or phone numbers", "লিংক, ইমেইল বা ফোন নম্বর নয়")
    ModelGuard.Problem.OFFENSIVE -> t("Please enter the real model name", "আসল মডেলের নাম লিখুন")
    ModelGuard.Problem.NOT_A_MODEL -> t("That doesn't look like a model name, e.g. ", "এটি মডেলের নাম মনে হচ্ছে না, যেমন ") +
        (tpl.models.firstOrNull()?.model ?: "Corolla")
}

/**
 * Fuel names as people say them where they live: "Octane" is Bangladesh's word for premium petrol,
 * Americans say gasoline. Lead-acid electric and petrol+CNG only exist as choices in South Asia.
 */
@Composable
fun energyLabel(e: EnergyType): String {
    val r = LocalRegion.current
    val petrol = if (r.country in setOf("US", "CA", "MX", "PH", "PR")) t("Gasoline", "গ্যাসোলিন") else t("Petrol", "পেট্রোল")
    return when (e) {
        EnergyType.PETROL -> if (r.southAsia) t("Petrol", "পেট্রোল") else petrol
        EnergyType.OCTANE -> if (r.southAsia) t("Octane", "অকটেন") else "$petrol " + t("(premium)", "(প্রিমিয়াম)")
        EnergyType.DIESEL -> t("Diesel", "ডিজেল")
        EnergyType.CNG -> t("CNG", "সিএনজি")
        EnergyType.PETROL_CNG -> t("Petrol + CNG", "পেট্রোল + সিএনজি")
        EnergyType.ELECTRIC_LEAD_ACID -> t("Electric (lead-acid)", "ইলেকট্রিক (লেড-অ্যাসিড)")
        EnergyType.ELECTRIC_LITHIUM -> if (r.southAsia) t("Electric (lithium)", "ইলেকট্রিক (লিথিয়াম)") else t("Electric", "ইলেকট্রিক")
    }
}

/** The fuel choices worth showing here; the current one is always kept. */
@Composable
fun energyChoices(current: EnergyType): List<EnergyType> {
    val r = LocalRegion.current
    val regional = setOf(EnergyType.PETROL_CNG, EnergyType.ELECTRIC_LEAD_ACID)
    return EnergyType.entries.filter { r.southAsia || it !in regional || it == current }
}
