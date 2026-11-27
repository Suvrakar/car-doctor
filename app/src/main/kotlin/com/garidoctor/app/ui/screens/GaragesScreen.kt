@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.garidoctor.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garidoctor.app.data.Garages
import com.garidoctor.app.data.SavedPlaceEntity
import com.garidoctor.app.data.today
import com.garidoctor.app.ui.*
import com.garidoctor.app.ui.theme.Spacing
import com.garidoctor.app.ui.theme.Tone
import com.garidoctor.app.util.Nearby
import com.garidoctor.app.util.NearbyPlace
import com.garidoctor.app.util.PlaceKind
import com.garidoctor.app.util.Places
import com.garidoctor.app.util.currentLocation
import kotlinx.coroutines.launch

/**
 * Mechanics: the user's own saved mechanics and stations (number, place, note), then what's nearby,
 * found free on OpenStreetMap, with a one-tap Google Maps search for more.
 */
@Composable
fun GaragesScreen(vm: MainViewModel, onBack: (() -> Unit)?, bottomBar: @Composable () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved by vm.savedPlaces.collectAsStateWithLifecycle()
    val lang = LocalLang.current
    fun granted() = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    var hasLoc by remember { mutableStateOf(granted()) }
    var here by remember { mutableStateOf<Location?>(null) }
    var locating by remember { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf(PlaceKind.MECHANIC) }
    var results by remember { mutableStateOf<List<NearbyPlace>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SavedPlaceEntity?>(null) }
    var deleting by remember { mutableStateOf<SavedPlaceEntity?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { hasLoc = granted() }
    fun askLocation() = perm.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))

    LaunchedEffect(hasLoc) {
        if (!hasLoc) return@LaunchedEffect
        here = Places.lastLocation(ctx) // instant, possibly stale
        locating = true; currentLocation(ctx)?.let { here = it }; locating = false
    }
    LaunchedEffect(kind, here?.latitude?.let { "%.3f".format(it) }, here?.longitude?.let { "%.3f".format(it) }, retry) {
        val l = here ?: return@LaunchedEffect
        loading = true; failed = false
        results = try {
            Nearby.search(kind, l.latitude, l.longitude, english = lang != com.garidoctor.core.model.Lang.BN)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // a newer search (better location / other chip) replaced this one
        } catch (e: Exception) {
            failed = true; if (com.garidoctor.app.BuildConfig.DEBUG) android.util.Log.w("Nearby", "search failed", e); null
        }
        loading = false
    }
    val featured = remember { vm.garages.filter { !it.sample } }
    var area by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(here?.latitude?.let { "%.2f".format(it) }, here?.longitude?.let { "%.2f".format(it) }) {
        here?.let { area = Nearby.areaName(it.latitude, it.longitude, english = lang != com.garidoctor.core.model.Lang.BN) }
    }
    var showAll by remember(kind) { mutableStateOf(false) }
    fun refresh() { scope.launch { locating = true; currentLocation(ctx)?.let { here = it }; locating = false; retry++ } }
    fun newPlace() { editing = SavedPlaceEntity(name = "", category = PlaceKind.MECHANIC.name, createdEpochDay = today()) }

    Screen(t("Nearby", "কাছাকাছি"), onBack, large = onBack == null, bottomBar = bottomBar,
        actions = { if (hasLoc) IconButton(onClick = ::refresh, enabled = !locating) { Icon(Icons.Default.MyLocation, t("Refresh location", "লোকেশন রিফ্রেশ")) } }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(bottom = Spacing.xxl), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            // ── Where am I ──
            if (hasLoc) item {
                Row(Modifier.padding(horizontal = Spacing.gutter), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.NearMe, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(6.dp))
                    Text(when {
                        locating && here == null -> t("Finding your location…", "আপনার লোকেশন খোঁজা হচ্ছে…")
                        area != null -> t("Near $area", "$area এর কাছে")
                        else -> t("Around you", "আপনার আশেপাশে")
                    }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            // ── Saved: a horizontal row of compact cards, like Google Maps' saved places ──
            item {
                Row(Modifier.fillMaxWidth().padding(start = Spacing.gutter, end = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Saved", "সেভ করা") + if (saved.isNotEmpty()) " · ${n(saved.size)}" else "", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = ::newPlace) { Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(t("Add", "যোগ")) }
                }
                if (saved.isEmpty()) {
                    OutlinedCard(onClick = ::newPlace, modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter)) {
                        Row(Modifier.padding(Spacing.l), verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(Icons.Default.Handyman, Tone.NEUTRAL)
                            Spacer(Modifier.width(Spacing.l))
                            Column(Modifier.weight(1f)) {
                                Text(t("Save your trusted mechanic", "আপনার বিশ্বস্ত মেকানিক সেভ করুন"), style = MaterialTheme.typography.titleSmall)
                                Text(t("Number, place and a note. Call or get directions in one tap.", "নম্বর, ঠিকানা ও নোট। এক ট্যাপে কল বা ম্যাপ।"),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                } else {
                    androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = Spacing.gutter), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        items(saved.size, key = { saved[it].id }) { i ->
                            val p = saved[i]
                            val dist = if (here != null && p.lat != null && p.lng != null) Garages.distanceKm(here!!.latitude, here!!.longitude, p.lat, p.lng) else null
                            SavedCard(p, dist?.let { km(it) }, onEdit = { editing = p }, onDelete = { deleting = p })
                        }
                    }
                }
            }

            // ── Explore nearby ──
            item {
                Text(t("Explore", "খুঁজুন"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = Spacing.gutter, top = Spacing.s))
                Gap(Spacing.s)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.gutter), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    PlaceKind.searchable.forEach { k ->
                        FilterChip(kind == k, { kind = k }, { Text(k.label.tr()) },
                            leadingIcon = { Icon(k.icon(), null, Modifier.size(FilterChipDefaults.IconSize)) })
                    }
                }
            }
            val shown = results.orEmpty().let { if (showAll) it else it.take(8) }
            when {
                !hasLoc -> item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.l), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        IconBadge(Icons.Default.NearMe, Tone.NEUTRAL, 56.dp)
                        Text(t("See what's around you", "আশেপাশে কী আছে দেখুন"), style = MaterialTheme.typography.titleMedium)
                        Text(t("Mechanics, fuel and CNG, service centres, tyres and car washes near you. Your location is used only for this search.",
                            "কাছের মেকানিক, ফুয়েল ও সিএনজি, সার্ভিস সেন্টার, টায়ার ও কার ওয়াশ। লোকেশন শুধু এই খোঁজার জন্য ব্যবহার হয়।"),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Button(onClick = ::askLocation) { Icon(Icons.Default.MyLocation, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(t("Use my location", "আমার লোকেশন ব্যবহার করুন")) }
                    }
                }
                here == null || loading -> items(4) { SkeletonRow() }
                failed -> item {
                    Column(Modifier.padding(horizontal = Spacing.gutter)) {
                        StatusBanner(Icons.Default.CloudOff, Tone.WARN, t("Couldn't search right now", "এখন খোঁজা যাচ্ছে না"),
                            t("Check your internet, or open Google Maps below.", "ইন্টারনেট দেখুন, অথবা নিচে গুগল ম্যাপ খুলুন।"))
                        TextButton(onClick = { retry++ }) { Text(t("Try again", "আবার চেষ্টা করুন")) }
                    }
                }
                shown.isEmpty() -> item {
                    Text(t("Nothing listed on the free map here yet. Google Maps usually has more.", "এখানে ফ্রি ম্যাপে এখনো কিছু নেই। গুগল ম্যাপে সাধারণত বেশি পাওয়া যায়।"),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = Spacing.gutter))
                }
                else -> {
                    items(shown.size, key = { "%.5f,%.5f".format(shown[it].lat, shown[it].lng) }) { i ->
                        val p = shown[i]
                        val name = p.name ?: p.kind.label.tr()
                        val isSaved = saved.any { it.lat != null && it.lng != null && Garages.distanceKm(it.lat, it.lng, p.lat, p.lng) < 0.03 }
                        ResultRow(p, name, isSaved = isSaved,
                            onSave = { editing = SavedPlaceEntity(name = name, phone = p.phone, category = p.kind.name, lat = p.lat, lng = p.lng, note = p.address, createdEpochDay = today()) })
                    }
                    if (!showAll && results.orEmpty().size > shown.size) item {
                        TextButton(onClick = { showAll = true }, modifier = Modifier.padding(horizontal = Spacing.s)) {
                            Text(t("Show ${results!!.size - shown.size} more", "আরও ${n(results!!.size - shown.size)}টি দেখুন"))
                        }
                    }
                }
            }
            item {
                OutlinedButton(onClick = { Nearby.openGoogleMaps(ctx, kind, here?.latitude, here?.longitude) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter)) {
                    Icon(Icons.Outlined.Map, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(t("More in Google Maps", "গুগল ম্যাপে আরও দেখুন"))
                }
            }
            item {
                Text(t("Map data © OpenStreetMap contributors. Check opening times by phone.", "ম্যাপ ডেটা © OpenStreetMap অবদানকারী। খোলার সময় ফোনে জেনে নিন।"),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }

            // ── Featured (paid, verified listings from Remote Config) ──
            if (featured.isNotEmpty()) {
                item { Text(t("Featured garages", "ফিচার্ড গ্যারেজ"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = Spacing.gutter, top = Spacing.s)) }
                items(featured.size) { i ->
                    val g = featured[i]
                    ResultRow(NearbyPlace(g.name, PlaceKind.MECHANIC, g.lat, g.lng, g.phone.ifBlank { null }, g.area, null, false,
                        here?.let { Garages.distanceKm(it.latitude, it.longitude, g.lat, g.lng) } ?: -1.0), g.name, onSave = null, verified = g.verified)
                }
            }
        }
    }

    editing?.let { p ->
        SavePlaceDialog(p, canUseLocation = hasLoc, here = here, onAskLocation = ::askLocation,
            onSave = { vm.savePlace(it); editing = null }, onDismiss = { editing = null })
    }
    deleting?.let { p ->
        AlertDialog(onDismissRequest = { deleting = null }, icon = { Icon(Icons.Default.Delete, null) },
            title = { Text(t("Delete ${p.name}?", "${p.name} মুছবেন?")) },
            confirmButton = { TextButton(onClick = { vm.deletePlace(p.id); deleting = null }) { Text(t("Delete", "মুছুন"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(t("Cancel", "বাতিল")) } })
    }
}

@Composable
private fun km(d: Double) = if (d < 1) t("${(d * 1000).toInt()} m", "${n((d * 1000).toInt())} মি") else t("%.1f km".format(d), "%.1f কিমি".format(d))

/** A saved place as a compact card: icon, name, type and distance, then Call and Directions. */
@Composable
private fun SavedCard(p: SavedPlaceEntity, distance: String?, onEdit: () -> Unit, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    val kind = PlaceKind.of(p.category)
    var menu by remember { mutableStateOf(false) }
    Surface(onClick = onEdit, color = MaterialTheme.colorScheme.surfaceContainer, shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp), modifier = Modifier.width(220.dp)) {
        Column(Modifier.padding(Spacing.m), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(kind.icon(), Tone.NEUTRAL, 36.dp)
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.MoreVert, t("More", "আরও"), Modifier.size(20.dp)) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(t("Edit", "সম্পাদনা")) }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menu = false; onEdit() })
                        DropdownMenuItem(text = { Text(t("Delete", "মুছুন")) }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { menu = false; onDelete() })
                    }
                }
            }
            Gap(4.dp)
            Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(kind.label.tr(), distance).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(p.note ?: p.phone ?: " ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Gap(Spacing.s)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                FilledTonalButton(onClick = { p.phone?.let { Places.call(ctx, it) } }, enabled = p.phone != null, contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.height(36.dp)) {
                    Icon(Icons.Default.Call, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(t("Call", "কল"))
                }
                OutlinedButton(onClick = { if (p.lat != null && p.lng != null) Places.directions(ctx, p.lat, p.lng, p.name) }, enabled = p.lat != null,
                    contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.height(36.dp)) {
                    Icon(Icons.Default.Directions, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(t("Go", "যান"))
                }
            }
        }
    }
}

/** A nearby result: name, "1.4 km · area", then Directions (primary) and Save. Tapping the row also opens directions. */
@Composable
private fun ResultRow(p: NearbyPlace, name: String, onSave: (() -> Unit)?, verified: Boolean = false, isSaved: Boolean = false) {
    val ctx = LocalContext.current
    ListItem(
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (verified) Icon(Icons.Default.Verified, t("Verified", "যাচাইকৃত"), Modifier.padding(start = 4.dp).size(16.dp), tint = MaterialTheme.colorScheme.primary)
            }
        },
        supportingContent = {
            Text(listOfNotNull(p.distanceKm.takeIf { it >= 0 }?.let { km(it) }, p.address).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        leadingContent = { IconBadge(p.kind.icon(), Tone.NEUTRAL) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (p.phone != null) IconButton(onClick = { Places.call(ctx, p.phone) }) { Icon(Icons.Default.Call, t("Call", "কল")) }
                if (isSaved) Icon(Icons.Default.Bookmark, t("Saved", "সেভ করা"), Modifier.padding(12.dp), tint = MaterialTheme.colorScheme.primary)
                else if (onSave != null) IconButton(onClick = onSave) { Icon(Icons.Outlined.BookmarkAdd, t("Save", "সেভ")) }
                FilledTonalIconButton(onClick = { Places.directions(ctx, p.lat, p.lng, name) }) { Icon(Icons.Default.Directions, t("Directions", "দিকনির্দেশ")) }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickableItem { Places.directions(ctx, p.lat, p.lng, name) }.padding(horizontal = Spacing.s),
    )
}

/** Placeholder row while results load (shapes, not a spinner, so the layout doesn't jump). */
@Composable
private fun SkeletonRow() {
    val c = MaterialTheme.colorScheme.surfaceContainerHigh
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).background(c, androidx.compose.foundation.shape.CircleShape))
        Spacer(Modifier.width(Spacing.l))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.fillMaxWidth(0.6f).height(14.dp).background(c, androidx.compose.foundation.shape.RoundedCornerShape(4.dp)))
            Box(Modifier.fillMaxWidth(0.4f).height(12.dp).background(c, androidx.compose.foundation.shape.RoundedCornerShape(4.dp)))
        }
    }
}

/** Add or edit a saved place. Location: kept from the map, or "use where I am now". */
@Composable
private fun SavePlaceDialog(p: SavedPlaceEntity, canUseLocation: Boolean, here: Location?, onAskLocation: () -> Unit, onSave: (SavedPlaceEntity) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(p.name) }
    var phone by remember { mutableStateOf(p.phone.orEmpty()) }
    var kind by remember { mutableStateOf(PlaceKind.of(p.category)) }
    var note by remember { mutableStateOf(p.note.orEmpty()) }
    var lat by remember { mutableStateOf(p.lat) }
    var lng by remember { mutableStateOf(p.lng) }
    val phoneOk = phone.isBlank() || phone.count { it.isDigit() } >= 5
    AlertDialog(onDismissRequest = onDismiss, icon = { Icon(Icons.Default.Handyman, null) },
        title = { Text(if (p.id == 0L) t("Save a mechanic", "মেকানিক সেভ করুন") else t("Edit", "সম্পাদনা")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                OutlinedTextField(name, { name = it.take(60) }, singleLine = true, label = { Text(t("Name", "নাম")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(phone, { phone = it.filter { c -> c.isDigit() || c in "+ -" }.take(20) }, singleLine = true, isError = !phoneOk,
                    label = { Text(t("Phone (optional)", "ফোন (ঐচ্ছিক)")) }, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Phone))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PlaceKind.entries.forEach { k -> FilterChip(kind == k, { kind = k }, { Text(k.label.tr()) }) }
                }
                OutlinedTextField(note, { note = it.take(120) }, label = { Text(t("Note (optional)", "নোট (ঐচ্ছিক)")) }, placeholder = { Text(t("e.g. good with Toyota, closed Friday", "যেমন: টয়োটায় ভালো, শুক্রবার বন্ধ")) }, modifier = Modifier.fillMaxWidth())
                if (lat != null && lng != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Place, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(6.dp))
                        Text(t("Location saved", "লোকেশন সেভ হয়েছে"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { lat = null; lng = null }) { Text(t("Remove", "সরান")) }
                    }
                } else {
                    OutlinedButton(onClick = { if (!canUseLocation) onAskLocation() else here?.let { lat = it.latitude; lng = it.longitude } },
                        enabled = !canUseLocation || here != null, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.MyLocation, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(t("I'm here now — save this location", "আমি এখন এখানে — এই লোকেশন সেভ করুন"))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && phoneOk, onClick = {
                onSave(p.copy(name = name.trim(), phone = phone.trim().ifBlank { null }, category = kind.name, note = note.trim().ifBlank { null }, lat = lat, lng = lng))
            }) { Text(t("Save", "সেভ")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel", "বাতিল")) } })
}

private fun PlaceKind.icon(): ImageVector = when (this) {
    PlaceKind.MECHANIC -> Icons.Default.CarRepair
    PlaceKind.CAR_SERVICE -> Icons.Default.Build
    PlaceKind.FUEL -> Icons.Default.LocalGasStation
    PlaceKind.TYRES -> Icons.Default.TireRepair
    PlaceKind.CAR_WASH -> Icons.Default.LocalCarWash
    PlaceKind.BIKE_REPAIR -> Icons.Default.TwoWheeler
    PlaceKind.OTHER -> Icons.Default.Handyman
}
