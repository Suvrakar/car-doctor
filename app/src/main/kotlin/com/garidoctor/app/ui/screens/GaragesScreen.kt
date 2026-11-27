@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.garidoctor.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Info
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.garidoctor.app.ui.theme.Spacing
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garidoctor.app.data.Garages
import com.garidoctor.app.util.Places
import com.garidoctor.app.ui.*

@Composable
fun GaragesScreen(vm: MainViewModel, onBack: (() -> Unit)?, bottomBar: @Composable () -> Unit = {}) {
    val ctx = LocalContext.current
    var type by remember { mutableStateOf<String?>(null) }
    var hasLoc by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasLoc = it }
    val here = remember(hasLoc) { if (hasLoc) Places.lastLocation(ctx) else null }
    val types = listOf("bike_mechanic" to t("Bike mechanic", "বাইক মেকানিক"), "car_workshop" to t("Car workshop", "কার ওয়ার্কশপ"),
        "battery_shop" to t("Easy-bike battery", "ইজি বাইক ব্যাটারি"), "cng_kit" to t("CNG kit", "সিএনজি কিট"))
    val list = vm.garages.filter { type == null || it.type == type }
        .sortedWith(compareByDescending<com.garidoctor.app.data.Garage> { it.featured }.thenBy { g -> here?.let { Garages.distanceKm(it.latitude, it.longitude, g.lat, g.lng) } ?: 0.0 })

    Screen(t("Mechanics", "মেকানিক"), onBack, large = onBack == null, bottomBar = bottomBar) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(Spacing.gutter, Spacing.s, Spacing.gutter, Spacing.xxl), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            if (!hasLoc) item {
                // Distance sorting needs a rough location; ask once, in context, never on launch.
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(Spacing.l), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.MyLocation, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(Spacing.m))
                        Text(t("Show the nearest mechanics first", "সবচেয়ে কাছের মেকানিক আগে দেখান"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { perm.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }) { Text(t("Allow", "অনুমতি")) }
                    }
                }
            }
            item { SectionHeader(t("Nearby mechanics", "কাছাকাছি মেকানিক")) }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    FilterChip(type == null, { type = null }, { Text(t("All", "সব")) })
                    types.forEach { (k, l) -> FilterChip(type == k, { type = if (type == k) null else k }, { Text(l) }) }
                }
            }
            if (vm.garages.any { it.sample }) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Info, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(Spacing.s))
                    Text(t("Pilot directory: these listings are samples. Verified garages are being added area by area.", "ডিরেক্টরি পাইলট পর্যায়ে: নিচের তালিকা নমুনা। এলাকাভিত্তিক যাচাই করা গ্যারেজ যোগ হচ্ছে।"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                GroupCard {
                    if (list.isEmpty()) Text(t("No garages of this type yet.", "এই ধরনের গ্যারেজ এখনো নেই।"),
                        Modifier.padding(Spacing.l), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    list.forEachIndexed { i, g ->
                        if (i > 0) RowDivider()
                        val dist = here?.let { " · ${"%.1f".format(Garages.distanceKm(it.latitude, it.longitude, g.lat, g.lng))} km" } ?: ""
                        ListItem(
                            headlineContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(g.name, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                    if (g.verified) Icon(Icons.Default.Verified, t("Verified", "যাচাইকৃত"), Modifier.padding(start = 4.dp).size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                }
                            },
                            overlineContent = if (g.featured) { { Text(t("Featured", "ফিচার্ড"), color = MaterialTheme.colorScheme.tertiary) } } else null,
                            supportingContent = { Text(types.firstOrNull { it.first == g.type }?.second.orEmpty() + " · " + g.area + dist, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingContent = { IconBadge(garageIcon(g.type)) },
                            trailingContent = {
                                Row {
                                    if (g.phone.isNotBlank()) IconButton(onClick = { Places.call(ctx, g.phone) }) { Icon(Icons.Default.Call, t("Call", "কল")) }
                                    IconButton(onClick = { Places.directions(ctx, g.lat, g.lng, g.name) }) { Icon(Icons.Default.Directions, t("Directions", "ম্যাপ"), tint = MaterialTheme.colorScheme.primary) }
                                }
                            },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        )
                    }
                }
            }
            item {
                Text(t("Own a garage? Get a featured listing — pay monthly via bKash/Nagad.", "আপনার গ্যারেজ আছে? ফিচার্ড লিস্টিং নিন — মাসিক বিকাশ/নগদে পেমেন্ট।"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

private fun garageIcon(type: String): ImageVector = when (type) {
    "bike_mechanic" -> Icons.Default.TwoWheeler
    "car_workshop" -> Icons.Default.CarRepair
    "battery_shop" -> Icons.Default.BatteryChargingFull
    "cng_kit" -> Icons.Default.LocalGasStation
    else -> Icons.Default.Build
}
