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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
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
import com.garidoctor.app.util.isAhead
import com.garidoctor.app.util.travelling
import kotlinx.coroutines.launch

/** Whatever the details sheet is showing: a saved place, a map result, or a featured garage. */
private data class PlaceDetails(
    val name: String, val kind: PlaceKind, val lat: Double?, val lng: Double?, val phone: String?, val address: String?,
    val distanceKm: Double?, val saved: SavedPlaceEntity? = null, val verified: Boolean = false,
)

/**
 * Nearby: saved places, then what's around the user, in one consistent list style. Rows carry only
 * information (name, address, distance); actions live in the details sheet a tap opens, as in Maps.
 * Results come free from OpenStreetMap; Google Maps is one tap away for more.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun GaragesScreen(vm: MainViewModel, onBack: (() -> Unit)?, onPickLocation: () -> Unit = {}, bottomBar: @Composable () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = com.garidoctor.app.ui.rememberSafeScope()
    val saved by vm.savedPlaces.collectAsStateWithLifecycle()
    val lang = LocalLang.current
    val english = lang != com.garidoctor.core.model.Lang.BN
    fun granted() = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    var hasLoc by remember { mutableStateOf(granted()) }
    var here by remember { mutableStateOf<Location?>(null) }
    var locating by remember { mutableStateOf(false) }
    var area by remember { mutableStateOf<String?>(null) }
    var kind by rememberSaveable { mutableStateOf(PlaceKind.MECHANIC) }
    var results by remember { mutableStateOf<List<NearbyPlace>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var showAll by remember(kind) { mutableStateOf(false) }
    var details by remember { mutableStateOf<PlaceDetails?>(null) }
    var editing by remember { mutableStateOf<SavedPlaceEntity?>(null) }
    var deleting by remember { mutableStateOf<SavedPlaceEntity?>(null) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { hasLoc = granted() }
    fun askLocation() = perm.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
    fun dist(lat: Double?, lng: Double?) = here?.let { h -> if (lat != null && lng != null) Garages.distanceKm(h.latitude, h.longitude, lat, lng) else null }
    fun refresh() { scope.launch { locating = true; currentLocation(ctx)?.let { here = it }; locating = false; retry++ } }

    // A spot pinned on the map replaces GPS (re-read when returning from the picker).
    var resumes by remember { mutableIntStateOf(0) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumes++ }
        lifecycleOwner.lifecycle.addObserver(obs); onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val pinned = remember(resumes) { Nearby.pinned(ctx) }
    LaunchedEffect(pinned) { pinned?.let { (la, lo) -> here = Location("pinned").apply { latitude = la; longitude = lo } } }

    LaunchedEffect(hasLoc, pinned) {
        if (!hasLoc || pinned != null) return@LaunchedEffect
        // Start at once from what we already know (the phone's last fix, or where the user last searched),
        // then refine with a fresh fix.
        here = Places.lastLocation(ctx) ?: Nearby.lastPosition(ctx)?.let { (la, lo) -> Location("saved").apply { latitude = la; longitude = lo } }
        locating = true; currentLocation(ctx)?.let { here = it; Nearby.rememberPosition(ctx, it.latitude, it.longitude) }; locating = false
    }
    // Live position while this screen is visible (stops in the background): distances and order follow
    // the user for free; a new search only happens when they reach a new ~1 km area (see searchCell).
    val live by remember(hasLoc, pinned) { if (hasLoc && pinned == null) com.garidoctor.app.util.locationUpdates(ctx) else kotlinx.coroutines.flow.emptyFlow() }
        .collectAsStateWithLifecycle(initialValue = null)
    LaunchedEffect(live) { if (pinned == null) live?.let { here = it; Nearby.rememberPosition(ctx, it.latitude, it.longitude) } }
    val moving = pinned == null && live?.travelling() == true
    // The area searched last; a new search waits until the user is ~800 m from it and 20 s have passed.
    var searchAt by remember { mutableStateOf<Location?>(null) }
    var searchedAtMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(here) {
        val h = here ?: return@LaunchedEffect
        val last = searchAt
        val d = last?.let { h.distanceTo(it) }
        // Big jumps (a stale saved position, a long tunnel) refresh at once; normal driving at most every 20 s.
        if (d == null || d > 3000f || (d > 800f && System.currentTimeMillis() - searchedAtMs > 20_000)) { searchAt = h; searchedAtMs = System.currentTimeMillis() }
    }
    LaunchedEffect(searchAt) {
        searchAt?.let { area = Nearby.areaName(it.latitude, it.longitude, english) }
    }
    LaunchedEffect(kind, searchAt, retry) {
        val l = searchAt ?: return@LaunchedEffect
        failed = false
        // Stale-while-revalidate: show what we had for this spot instantly, refresh quietly behind it.
        val cached = Nearby.cached(ctx, kind, l.latitude, l.longitude, english)
        results = cached
        loading = cached == null
        try {
            results = Nearby.search(ctx, kind, l.latitude, l.longitude, english, fresh = cached != null || retry > 0)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // a newer search (better location / other chip) replaced this one
        } catch (e: Exception) {
            if (cached == null) failed = true
            if (com.garidoctor.app.BuildConfig.DEBUG) android.util.Log.w("Nearby", "search failed", e)
        }
        loading = false
        Nearby.prefetch(ctx, l.latitude, l.longitude, english, except = kind)
    }
    val featured = remember { vm.garages.filter { !it.sample } }
    // Re-sorted on every position update, on the phone (no network): nearest first, favouring places
    // ahead of the user while driving.
    val list = remember(results, here, moving) {
        val h = here
        results.orEmpty().map { p -> if (h == null) p else p.copy(distanceKm = Garages.distanceKm(h.latitude, h.longitude, p.lat, p.lng)) }
            // Places behind count as 3× as far: one just behind still beats one far ahead, but you're
            // not sent back past where you've been.
            .sortedBy { if (moving && h != null && !h.isAhead(it.lat, it.lng)) it.distanceKm * 3 else it.distanceKm }
    }
    val shown = if (showAll) list else list.take(8)

    Screen(t("Nearby", "কাছাকাছি"), onBack, large = onBack == null, bottomBar = bottomBar,
        actions = { IconButton(onClick = { editing = SavedPlaceEntity(name = "", category = PlaceKind.MECHANIC.name, createdEpochDay = today()) }) { Icon(Icons.Default.AddLocationAlt, t("Save a place", "স্থান সেভ করুন")) } }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(bottom = Spacing.xxl)) {
            // ── Pinned: where I am + what I'm looking for ──
            stickyHeader {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.fillMaxWidth().padding(bottom = Spacing.s)) {
                        if (hasLoc || pinned != null) Row(Modifier.fillMaxWidth().padding(start = Spacing.gutter, end = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (pinned != null) Icons.Default.PushPin else Icons.Default.NearMe, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(6.dp))
                            Text(when {
                                here == null -> t("Finding your location…", "আপনার লোকেশন খোঁজা হচ্ছে…")
                                moving -> t("Updating as you move", "চলার সাথে আপডেট হচ্ছে") + (area?.let { " · $it" } ?: "")
                                area != null -> area!!
                                else -> t("Around you", "আপনার আশেপাশে")
                            }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (pinned == null) IconButton(onClick = ::refresh, enabled = !locating) {
                                if (locating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Refresh, t("Update", "আপডেট"))
                            }
                            TextButton(onClick = onPickLocation) { Text(t("Change", "বদলান")) }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.gutter), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                            PlaceKind.searchable.forEach { k ->
                                FilterChip(kind == k, { kind = k }, { Text(k.label.tr()) },
                                    leadingIcon = { Icon(k.icon(), null, Modifier.size(FilterChipDefaults.IconSize)) })
                            }
                        }
                    }
                }
            }

            // ── Saved ──
            if (saved.isNotEmpty()) {
                item { GroupLabel(t("Saved", "সেভ করা")) }
                item {
                    ListGroup {
                        saved.forEachIndexed { i, p ->
                            if (i > 0) RowDivider()
                            val k = PlaceKind.of(p.category)
                            PlaceListRow(k.icon(), p.name, listOfNotNull(k.label.tr(), p.phone, p.note).joinToString(" · "), dist(p.lat, p.lng), highlight = true) {
                                details = PlaceDetails(p.name, k, p.lat, p.lng, p.phone, p.note, dist(p.lat, p.lng), saved = p)
                            }
                        }
                    }
                }
            }

            // ── Results ──
            item { GroupLabel(t("${kind.label.en} near you", "কাছের ${kind.label.bn}")) }
            when {
                !hasLoc && pinned == null -> item {
                    ListGroup {
                        Column(Modifier.fillMaxWidth().padding(Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                            IconBadge(Icons.Default.NearMe, Tone.NEUTRAL, 48.dp)
                            Text(t("See what's around you", "আশেপাশে কী আছে দেখুন"), style = MaterialTheme.typography.titleMedium)
                            Text(t("Your location is used only for this search.", "লোকেশন শুধু এই খোঁজার জন্য ব্যবহার হয়।"),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Button(onClick = ::askLocation) { Text(t("Use my location", "আমার লোকেশন ব্যবহার করুন")) }
                            TextButton(onClick = onPickLocation) { Text(t("Choose on map instead", "বরং ম্যাপে বেছে নিন")) }
                        }
                    }
                }
                (here == null || loading) && results == null -> item { ListGroup { repeat(5) { i -> if (i > 0) RowDivider(); SkeletonRow() } } }
                failed -> item {
                    ListGroup {
                        ListItem(headlineContent = { Text(t("Couldn't search right now", "এখন খোঁজা যাচ্ছে না")) },
                            supportingContent = { Text(t("Check your internet connection.", "ইন্টারনেট সংযোগ দেখুন।")) },
                            leadingContent = { IconBadge(Icons.Default.CloudOff, Tone.WARN) },
                            trailingContent = { TextButton(onClick = { retry++ }) { Text(t("Retry", "আবার")) } },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent))
                    }
                }
                else -> item {
                    ListGroup {
                        if (shown.isEmpty()) ListItem(
                            headlineContent = { Text(t("Nothing listed here yet", "এখানে এখনো কিছু নেই")) },
                            supportingContent = { Text(t("The free map is thin in this area. Try Google Maps below.", "এই এলাকায় ফ্রি ম্যাপে তথ্য কম। নিচে গুগল ম্যাপ দেখুন।")) },
                            leadingContent = { IconBadge(Icons.Default.SearchOff, Tone.NEUTRAL) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent))
                        shown.forEachIndexed { i, p ->
                            if (i > 0) RowDivider()
                            val name = p.name ?: p.kind.label.tr()
                            val isSaved = saved.firstOrNull { it.lat != null && it.lng != null && Garages.distanceKm(it.lat, it.lng, p.lat, p.lng) < 0.03 }
                            val dir = if (moving && here != null) (if (here!!.isAhead(p.lat, p.lng)) t("Ahead", "সামনে") else t("Behind", "পেছনে")) else null
                            PlaceListRow(p.kind.icon(), name, listOfNotNull(dir, p.address ?: p.kind.label.tr()).joinToString(" · "), p.distanceKm, saved = isSaved != null) {
                                details = PlaceDetails(name, p.kind, p.lat, p.lng, p.phone, p.address, p.distanceKm, saved = isSaved)
                            }
                        }
                        if (list.size > shown.size) {
                            RowDivider()
                            ListItem(headlineContent = { Text(t("Show ${list.size - shown.size} more", "আরও ${n(list.size - shown.size)}টি দেখুন"), color = MaterialTheme.colorScheme.primary) },
                                leadingContent = { Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Icon(Icons.Default.ExpandMore, null, tint = MaterialTheme.colorScheme.primary) } },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent), modifier = Modifier.clickableItem { showAll = true })
                        }
                        RowDivider()
                        ListItem(headlineContent = { Text(t("Search Google Maps", "গুগল ম্যাপে খুঁজুন"), color = MaterialTheme.colorScheme.primary) },
                            supportingContent = { Text(t("More places, reviews and opening hours", "আরও স্থান, রিভিউ ও খোলার সময়")) },
                            leadingContent = { Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Map, null, tint = MaterialTheme.colorScheme.primary) } },
                            trailingContent = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickableItem { Nearby.openGoogleMaps(ctx, kind, here?.latitude, here?.longitude) })
                    }
                }
            }

            // ── Featured (paid, verified listings from Remote Config) ──
            if (featured.isNotEmpty()) {
                item { GroupLabel(t("Featured garages", "ফিচার্ড গ্যারেজ")) }
                item {
                    ListGroup {
                        featured.forEachIndexed { i, g ->
                            if (i > 0) RowDivider()
                            PlaceListRow(Icons.Default.Verified, g.name, g.area, dist(g.lat, g.lng)) {
                                details = PlaceDetails(g.name, PlaceKind.MECHANIC, g.lat, g.lng, g.phone.ifBlank { null }, g.area, dist(g.lat, g.lng), verified = g.verified)
                            }
                        }
                    }
                }
            }
            if (saved.isEmpty() && hasLoc) item {
                Text(t("Tip: tap a place, then Save, to keep your trusted mechanic here.", "টিপ: কোনো স্থানে ট্যাপ করে সেভ চাপুন — বিশ্বস্ত মেকানিক এখানে থাকবে।"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.m))
            }
            item {
                Text(t("Map data © OpenStreetMap contributors", "ম্যাপ ডেটা © OpenStreetMap অবদানকারী"),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(Spacing.l), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }

    details?.let { d ->
        PlaceSheet(d, onDismiss = { details = null },
            onSave = {
                details = null
                editing = d.saved ?: SavedPlaceEntity(name = d.name, phone = d.phone, category = d.kind.name, lat = d.lat, lng = d.lng, note = d.address, createdEpochDay = today())
            },
            onDelete = d.saved?.let { s -> { details = null; deleting = s } })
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
private fun GroupLabel(text: String) = Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = Spacing.gutter + Spacing.l, top = Spacing.l, bottom = Spacing.s))

/** One rounded surface per group, like the grouped lists in Settings. */
@Composable
private fun ListGroup(content: @Composable ColumnScope.() -> Unit) =
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter)) {
        Column(Modifier.padding(vertical = Spacing.xs), content = content)
    }

/** Information only: icon, name, one line of detail, distance on the right. The whole row opens the details sheet. */
@Composable
private fun PlaceListRow(icon: ImageVector, title: String, detail: String?, distanceKm: Double?, highlight: Boolean = false, saved: Boolean = false, onClick: () -> Unit) {
    ListItem(
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (saved) Icon(Icons.Default.Bookmark, t("Saved", "সেভ করা"), Modifier.padding(start = 6.dp).size(16.dp), tint = MaterialTheme.colorScheme.primary)
            }
        },
        supportingContent = detail?.takeIf { it.isNotBlank() }?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        leadingContent = { IconBadge(icon, if (highlight) Tone.GOOD else Tone.NEUTRAL) },
        trailingContent = distanceKm?.let { { Text(km(it), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickableItem(onClick),
    )
}

/** Details and every action for one place, in one sheet (Google Maps' place sheet, simplified). */
@Composable
private fun PlaceSheet(d: PlaceDetails, onDismiss: () -> Unit, onSave: () -> Unit, onDelete: (() -> Unit)?) {
    val ctx = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = Spacing.gutter, end = Spacing.gutter, bottom = Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(d.kind.icon(), Tone.NEUTRAL, 48.dp)
                Spacer(Modifier.width(Spacing.l))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(d.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (d.verified) Icon(Icons.Default.Verified, null, Modifier.padding(start = 6.dp).size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Text(listOfNotNull(d.kind.label.tr(), d.distanceKm?.let { km(it) }).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            d.address?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            d.phone?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Gap(Spacing.s)
            // Primary action first and widest; the rest as equal-weight icon+label buttons.
            if (d.lat != null && d.lng != null) Button(onClick = { Places.directions(ctx, d.lat, d.lng, d.name) }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Icon(Icons.Default.Directions, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(t("Directions", "দিকনির্দেশ"))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                SheetAction(Icons.Default.Call, t("Call", "কল"), enabled = d.phone != null) { d.phone?.let { Places.call(ctx, it) } }
                SheetAction(if (d.saved != null) Icons.Default.Edit else Icons.Outlined.BookmarkAdd, if (d.saved != null) t("Edit", "সম্পাদনা") else t("Save", "সেভ"), onClick = onSave)
                SheetAction(Icons.Default.Share, t("Share", "শেয়ার")) {
                    val text = listOfNotNull(d.name, d.phone, d.address, if (d.lat != null && d.lng != null) "https://maps.google.com/?q=${d.lat},${d.lng}" else null).joinToString("\n")
                    runCatching { ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text), null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                if (onDelete != null) SheetAction(Icons.Default.Delete, t("Delete", "মুছুন"), onClick = onDelete)
            }
            if (d.phone == null && d.saved == null) Text(t("No phone number on the map. Save it and add the number you know.", "ম্যাপে ফোন নম্বর নেই। সেভ করে নিজের জানা নম্বর যোগ করুন।"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RowScope.SheetAction(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) =
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.weight(1f).height(64.dp), contentPadding = PaddingValues(4.dp),
        shape = MaterialTheme.shapes.large) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(20.dp)); Gap(2.dp); Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }

/** Placeholder row while results load (shapes, not a spinner, so the layout doesn't jump). */
@Composable
private fun SkeletonRow() {
    val c = MaterialTheme.colorScheme.surfaceContainerHighest
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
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
