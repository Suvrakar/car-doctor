@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.garidoctor.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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

    Screen(t("Mechanics", "মেকানিক"), onBack, large = onBack == null, bottomBar = bottomBar,
        fab = {
            ExtendedFloatingActionButton(onClick = { editing = SavedPlaceEntity(name = "", category = PlaceKind.MECHANIC.name, createdEpochDay = today()) },
                icon = { Icon(Icons.Default.PersonAdd, null) }, text = { Text(t("Save a mechanic", "মেকানিক সেভ করুন")) })
        }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(Spacing.gutter, Spacing.s, Spacing.gutter, 104.dp), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            // ── My mechanics ──
            item { SectionHeader(t("My mechanics", "আমার মেকানিক")) }
            if (saved.isEmpty()) item {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    ListItem(
                        headlineContent = { Text(t("Keep your trusted mechanics here", "বিশ্বস্ত মেকানিকদের এখানে রাখুন")) },
                        supportingContent = { Text(t("Save their number and where they are. Call or get directions in one tap.", "নম্বর ও ঠিকানা সেভ করুন। এক ট্যাপে কল বা ম্যাপ।")) },
                        leadingContent = { IconBadge(Icons.Default.Handyman, Tone.NEUTRAL) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent))
                }
            } else item {
                GroupCard {
                    saved.forEachIndexed { i, p ->
                        if (i > 0) RowDivider()
                        val kindOf = PlaceKind.of(p.category)
                        val dist = if (here != null && p.lat != null && p.lng != null) Garages.distanceKm(here!!.latitude, here!!.longitude, p.lat, p.lng) else null
                        PlaceRow(
                            icon = kindOf.icon(), title = p.name,
                            subtitle = listOfNotNull(kindOf.label.tr(), p.phone, dist?.let { km(it) }, p.note).joinToString(" · "),
                            phone = p.phone, lat = p.lat, lng = p.lng,
                            menu = { close ->
                                DropdownMenuItem(text = { Text(t("Edit", "সম্পাদনা")) }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { close(); editing = p })
                                DropdownMenuItem(text = { Text(t("Delete", "মুছুন")) }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { close(); deleting = p })
                            })
                    }
                }
            }

            // ── Nearby ──
            item { SectionHeader(t("Nearby", "কাছাকাছি"), Modifier.padding(top = Spacing.s)) }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    PlaceKind.searchable.forEach { k ->
                        FilterChip(kind == k, { kind = k }, { Text(k.label.tr()) },
                            leadingIcon = { Icon(k.icon(), null, Modifier.size(FilterChipDefaults.IconSize)) })
                    }
                }
            }
            when {
                !hasLoc -> item {
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.MyLocation, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(Spacing.m))
                                Text(t("Find mechanics, fuel and service centres near you", "আপনার কাছের মেকানিক, ফুয়েল ও সার্ভিস সেন্টার খুঁজুন"), style = MaterialTheme.typography.titleSmall)
                            }
                            Text(t("Your location is only used to search nearby. It isn't saved or shared with anyone else.", "লোকেশন শুধু কাছাকাছি খুঁজতে ব্যবহার হয়। সেভ বা অন্য কারো সাথে শেয়ার করা হয় না।"),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Button(onClick = ::askLocation) { Text(t("Use my location", "আমার লোকেশন ব্যবহার করুন")) }
                        }
                    }
                }
                here == null -> item { Progress(t("Finding your location…", "আপনার লোকেশন খোঁজা হচ্ছে…")) }
                loading -> item { Progress(t("Searching nearby…", "কাছাকাছি খোঁজা হচ্ছে…")) }
                failed -> item {
                    StatusBanner(Icons.Default.CloudOff, Tone.WARN, t("Couldn't search right now", "এখন খোঁজা যাচ্ছে না"),
                        t("Check your internet, or open Google Maps below.", "ইন্টারনেট দেখুন, অথবা নিচে গুগল ম্যাপ খুলুন।"))
                }
                results.isNullOrEmpty() -> item {
                    Text(t("Nothing listed on the free map here yet. Google Maps usually has more.", "এখানে ফ্রি ম্যাপে এখনো কিছু নেই। গুগল ম্যাপে সাধারণত বেশি পাওয়া যায়।"),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> item {
                    GroupCard {
                        results!!.forEachIndexed { i, p ->
                            if (i > 0) RowDivider()
                            val name = p.name ?: p.kind.label.tr()
                            PlaceRow(
                                icon = p.kind.icon(), title = name,
                                subtitle = listOfNotNull(km(p.distanceKm), if (p.cng) "CNG" else null, p.address, p.hours).joinToString(" · "),
                                phone = p.phone, lat = p.lat, lng = p.lng,
                                save = { editing = SavedPlaceEntity(name = name, phone = p.phone, category = p.kind.name, lat = p.lat, lng = p.lng, note = p.address, createdEpochDay = today()) })
                        }
                    }
                }
            }
            item {
                OutlinedButton(onClick = { Nearby.openGoogleMaps(ctx, kind, here?.latitude, here?.longitude) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Map, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(t("Search “${kind.label.en}” in Google Maps", "গুগল ম্যাপে “${kind.label.bn}” খুঁজুন"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (hasLoc && failed) item { TextButton(onClick = { retry++ }) { Text(t("Try again", "আবার চেষ্টা করুন")) } }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Info, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(6.dp))
                    Text(t("Nearby places: © OpenStreetMap contributors, via Photon. Check opening times by phone.", "কাছাকাছি স্থান: © OpenStreetMap অবদানকারী। খোলার সময় ফোনে জেনে নিন।"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // ── Featured (paid, verified listings from Remote Config) ──
            if (featured.isNotEmpty()) {
                item { SectionHeader(t("Featured garages", "ফিচার্ড গ্যারেজ"), Modifier.padding(top = Spacing.s)) }
                item {
                    GroupCard {
                        featured.forEachIndexed { i, g ->
                            if (i > 0) RowDivider()
                            PlaceRow(Icons.Default.Verified, g.name, listOfNotNull(g.area, here?.let { km(Garages.distanceKm(it.latitude, it.longitude, g.lat, g.lng)) }).joinToString(" · "),
                                g.phone.ifBlank { null }, g.lat, g.lng)
                        }
                    }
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

@Composable
private fun Progress(text: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = Spacing.s)) {
    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** One place: icon, name, details, then Call / Directions and either Save or a ⋮ menu. */
@Composable
private fun PlaceRow(
    icon: ImageVector, title: String, subtitle: String, phone: String?, lat: Double?, lng: Double?,
    save: (() -> Unit)? = null, menu: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    ListItem(
        headlineContent = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { if (subtitle.isNotBlank()) Text(subtitle, maxLines = 3, overflow = TextOverflow.Ellipsis) },
        leadingContent = { IconBadge(icon) },
        trailingContent = {
            Row {
                if (phone != null) IconButton(onClick = { Places.call(ctx, phone) }) { Icon(Icons.Default.Call, t("Call", "কল"), tint = MaterialTheme.colorScheme.primary) }
                if (lat != null && lng != null) IconButton(onClick = { Places.directions(ctx, lat, lng, title) }) { Icon(Icons.Default.Directions, t("Directions", "দিকনির্দেশ"), tint = MaterialTheme.colorScheme.primary) }
                if (save != null) IconButton(onClick = save) { Icon(Icons.Outlined.BookmarkAdd, t("Save", "সেভ")) }
                if (menu != null) Box {
                    var open by remember { mutableStateOf(false) }
                    IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, t("More", "আরও")) }
                    DropdownMenu(open, { open = false }) { menu { open = false } }
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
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
