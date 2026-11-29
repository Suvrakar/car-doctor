package com.garidoctor.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.garidoctor.app.data.VehicleEntity
import com.garidoctor.app.ui.n
import com.garidoctor.app.ui.t
import com.garidoctor.app.ui.theme.Spacing
import com.garidoctor.app.ui.theme.Tone
import com.garidoctor.app.ui.theme.color
import com.garidoctor.app.ui.theme.container
import com.garidoctor.app.ui.theme.onContainer

/**
 * The garage when it holds several vehicles (families, rentals, small fleets): one line per vehicle,
 * most urgent first, with a status summary to filter by, instead of a tall card for each.
 */
enum class GarageStatus { ATTENTION, DUE_SOON, GOOD }

fun GarageStatus.tone() = when (this) { GarageStatus.ATTENTION -> Tone.BAD; GarageStatus.DUE_SOON -> Tone.WARN; GarageStatus.GOOD -> Tone.GOOD }

/** One vehicle's line: [line] is its most important issue, or what's next. */
class GarageEntry(val vehicle: VehicleEntity, val subtitle: String, val score: Int?, val status: GarageStatus, val line: String)

/** Three tappable counts: needs attention / due soon / good. Tapping one filters the list. */
@Composable
fun GarageSummary(counts: Map<GarageStatus, Int>, selected: GarageStatus?, onSelect: (GarageStatus?) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        GarageStatus.entries.forEach { s ->
            val count = counts[s] ?: 0
            val label = when (s) {
                GarageStatus.ATTENTION -> t("Need attention", "মনোযোগ দরকার")
                GarageStatus.DUE_SOON -> t("Due soon", "শীঘ্রই")
                GarageStatus.GOOD -> t("Good", "ভালো")
            }
            val active = count > 0 || s == GarageStatus.GOOD
            val sel = selected == s
            Surface(
                onClick = { onSelect(if (sel) null else s) },
                enabled = count > 0,
                shape = MaterialTheme.shapes.large,
                color = if (active && count > 0) s.tone().container() else MaterialTheme.colorScheme.surfaceContainer,
                border = if (sel) BorderStroke(2.dp, s.tone().color()) else null,
                modifier = Modifier.weight(1f).semantics { contentDescription = "$count $label" },
            ) {
                Column(Modifier.padding(horizontal = Spacing.m, vertical = Spacing.m)) {
                    val fg = if (count > 0) s.tone().onContainer() else MaterialTheme.colorScheme.onSurfaceVariant
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(n(count), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = fg, modifier = Modifier.weight(1f))
                        Icon(when (s) {
                            GarageStatus.ATTENTION -> androidx.compose.material.icons.Icons.Default.ErrorOutline
                            GarageStatus.DUE_SOON -> androidx.compose.material.icons.Icons.Default.Schedule
                            GarageStatus.GOOD -> androidx.compose.material.icons.Icons.Default.CheckCircleOutline
                        }, null, tint = fg.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
                    }
                    Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = fg)
                }
            }
        }
    }
}

@Composable
fun GarageSearch(query: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        query, onChange, singleLine = true, shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth(),
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = if (query.isNotEmpty()) { { IconButton(onClick = { onChange("") }) { Icon(Icons.Default.Close, t("Clear", "মুছুন")) } } } else null,
        placeholder = { Text(t("Search name, plate, model or driver", "নাম, নম্বর, মডেল বা চালক খুঁজুন"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}

/** Rounded only at the top of the first row and the bottom of the last, so lazy rows read as one card. */
fun garageSegment(i: Int, count: Int): RoundedCornerShape {
    val r = 24.dp; val z = 0.dp
    return RoundedCornerShape(topStart = if (i == 0) r else z, topEnd = if (i == 0) r else z,
        bottomStart = if (i == count - 1) r else z, bottomEnd = if (i == count - 1) r else z)
}

@Composable
fun GarageRow(e: GarageEntry, index: Int, count: Int, onClick: () -> Unit) {
    val image = rememberVehicleImage(e.vehicle, targetPx = 240)
    val tone = e.status.tone()
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.surfaceContainer, shape = garageSegment(index, count),
        modifier = Modifier.semantics { contentDescription = "${e.vehicle.nickname}, ${e.line}" }) {
        Column {
            if (index > 0) HorizontalDivider(Modifier.padding(start = 88.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                    if (image != null) Image(image.bitmap, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                    else Icon(vehicleIcon(e.vehicle.templateId), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(Spacing.l))
                Column(Modifier.weight(1f)) {
                    Text(e.vehicle.nickname, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (e.subtitle.isNotBlank()) Text(e.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(tone.color()))
                        Spacer(Modifier.width(6.dp))
                        Text(e.line, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (e.status == GarageStatus.GOOD) MaterialTheme.colorScheme.onSurfaceVariant else tone.color())
                    }
                }
                if (e.score != null) {
                    Spacer(Modifier.width(Spacing.m))
                    Box(Modifier.size(44.dp).clip(CircleShape).background(tone.container()), contentAlignment = Alignment.Center) {
                        Text(n(e.score), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = tone.onContainer())
                    }
                }
            }
        }
    }
}
