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
import com.garidoctor.app.data.SosContact
import com.garidoctor.app.sos.Sos
import com.garidoctor.app.ui.*

@Composable
fun GaragesScreen(vm: MainViewModel, onBack: (() -> Unit)?, bottomBar: @Composable () -> Unit = {}) {
    val ctx = LocalContext.current
    val st by vm.state.collectAsStateWithLifecycle()
    val lang by vm.lang.collectAsStateWithLifecycle()
    val contacts by vm.sos.collectAsStateWithLifecycle()
    var type by remember { mutableStateOf<String?>(null) }
    var hasLoc by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasLoc = it }
    val here = remember(hasLoc) { if (hasLoc) Sos.lastLocation(ctx) else null }
    var sosOpen by remember { mutableStateOf(false) }
    val types = listOf("bike_mechanic" to t("Bike mechanic", "বাইক মেকানিক"), "car_workshop" to t("Car workshop", "কার ওয়ার্কশপ"),
        "battery_shop" to t("Easy-bike battery", "ইজি বাইক ব্যাটারি"), "cng_kit" to t("CNG kit", "সিএনজি কিট"))
    val list = vm.garages.filter { type == null || it.type == type }
        .sortedWith(compareByDescending<com.garidoctor.app.data.Garage> { it.featured }.thenBy { g -> here?.let { Garages.distanceKm(it.latitude, it.longitude, g.lat, g.lng) } ?: 0.0 })

    Screen(t("Help & SOS", "সাহায্য ও SOS"), onBack, large = onBack == null, bottomBar = bottomBar) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(Spacing.gutter, Spacing.s, Spacing.gutter, Spacing.xxl), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            item {
                // Emergency action: large, high-contrast, icon-led — never an emoji.
                Button(
                    onClick = { if (!hasLoc) perm.launch(Manifest.permission.ACCESS_FINE_LOCATION); sosOpen = true },
                    colors = ButtonDefaults.buttonColors(containerColor = SosRed, contentColor = androidx.compose.ui.graphics.Color.White),
                    shape = MaterialTheme.shapes.large,
                    contentPadding = PaddingValues(horizontal = Spacing.l, vertical = Spacing.l),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Sos, null, Modifier.size(28.dp))
                    Spacer(Modifier.width(Spacing.m))
                    Column(Modifier.weight(1f)) {
                        Text(t("Send SOS", "SOS পাঠান"), style = MaterialTheme.typography.titleMedium)
                        Text(t("Share my location & problem by SMS or WhatsApp", "আমার লোকেশন ও সমস্যা SMS বা WhatsApp-এ পাঠান"),
                            style = MaterialTheme.typography.bodySmall, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f))
                    }
                }
            }
            item { SectionHeader(t("Nearby help", "কাছাকাছি সাহায্য"), Modifier.padding(top = Spacing.s)) }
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
                                    if (g.phone.isNotBlank()) IconButton(onClick = { Sos.call(ctx, g.phone) }) { Icon(Icons.Default.Call, t("Call", "কল")) }
                                    IconButton(onClick = { Sos.directions(ctx, g.lat, g.lng, g.name) }) { Icon(Icons.Default.Directions, t("Directions", "ম্যাপ"), tint = MaterialTheme.colorScheme.primary) }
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

    if (sosOpen) {
        var vehicleId by remember { mutableStateOf(st.snapshot.vehicles.firstOrNull()?.id) }
        var name by remember { mutableStateOf("") }
        var phone by remember { mutableStateOf("") }
        val v = st.snapshot.vehicles.firstOrNull { it.id == vehicleId }
        val diag = st.snapshot.symptoms.filter { it.vehicleId == vehicleId && !it.resolved }.maxByOrNull { it.epochDay }?.summary
            ?: vehicleId?.let { st.checkups[it] }?.health?.deductions?.firstOrNull()?.reason?.get(lang)
        val text = Sos.message(lang, v?.nickname ?: "-", v?.registrationNo, diag, Sos.lastLocation(ctx))
        AlertDialog(onDismissRequest = { sosOpen = false }, title = { Text("SOS") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    st.snapshot.vehicles.forEach { ve -> FilterChip(vehicleId == ve.id, { vehicleId = ve.id }, { Text(ve.nickname) }) }
                }
                Text(text, style = MaterialTheme.typography.bodySmall)
                contacts.forEach { c ->
                    Row {
                        Text(c.name, Modifier.weight(1f).padding(top = 12.dp))
                        TextButton(onClick = { Sos.sms(ctx, c, text) }) { Text("SMS") }
                        TextButton(onClick = { Sos.whatsapp(ctx, c, text) }) { Text("WhatsApp") }
                    }
                }
                Text(t("Add a contact (mechanic / family)", "কন্টাক্ট যোগ করুন (মেকানিক / পরিবার)"), style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(name, { name = it }, label = { Text(t("Name", "নাম")) }, singleLine = true)
                NumberField(phone, { phone = it }, t("Phone (01XXXXXXXXX)", "ফোন (০১XXXXXXXXX)"))
                TextButton(enabled = name.isNotBlank() && phone.length >= 11, onClick = { vm.setSos(contacts + SosContact(name.trim(), phone)); name = ""; phone = "" }) { Text(t("Add", "যোগ")) }
            }
        }, confirmButton = { TextButton(onClick = { sosOpen = false }) { Text(t("Close", "বন্ধ")) } })
    }
}

private fun garageIcon(type: String): ImageVector = when (type) {
    "bike_mechanic" -> Icons.Default.TwoWheeler
    "car_workshop" -> Icons.Default.CarRepair
    "battery_shop" -> Icons.Default.BatteryChargingFull
    "cng_kit" -> Icons.Default.LocalGasStation
    else -> Icons.Default.Build
}

/** Emergency red, the same in light and dark themes so SOS always reads as urgent (white text: 5.6:1 contrast). */
private val SosRed = androidx.compose.ui.graphics.Color(0xFFC62828)
