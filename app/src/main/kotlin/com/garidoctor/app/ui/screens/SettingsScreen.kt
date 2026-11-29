@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.garidoctor.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garidoctor.app.BuildConfig
import com.garidoctor.app.GariDoctorApp
import com.garidoctor.app.data.today
import com.garidoctor.app.ui.*
import com.garidoctor.app.ui.theme.Accent
import com.garidoctor.app.ui.theme.DevicePerf
import com.garidoctor.app.ui.theme.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings, laid out like Android's own: grouped lists of one-line rows. Each row shows its current
 * value underneath, toggles flip in place, and choices open a small dialog. No inline forms.
 */
@Composable
fun SettingsScreen(vm: MainViewModel, onBack: (() -> Unit)?, bottomBar: @Composable () -> Unit = {}) {
    val ctx = LocalContext.current
    val lang by vm.lang.collectAsStateWithLifecycle()
    val pro by vm.pro.collectAsStateWithLifecycle()
    val style by vm.prefs.uiStyle.collectAsStateWithLifecycle()
    val mode by vm.prefs.themeMode.collectAsStateWithLifecycle()
    val accent by vm.prefs.accent.collectAsStateWithLifecycle()
    val perf by vm.prefs.perfMode.collectAsStateWithLifecycle()
    val push by vm.prefs.pushEnabled.collectAsStateWithLifecycle()
    val aiConsent by vm.aiConsent.collectAsStateWithLifecycle()
    val quota by vm.ai.quota.collectAsStateWithLifecycle()
    val region by vm.prefs.region.collectAsStateWithLifecycle()
    LaunchedEffect(aiConsent) { if (aiConsent) vm.ai.refreshQuota() }
    val lowEnd = remember { DevicePerf.isLowEnd(ctx) }

    var sheet by remember { mutableStateOf<Sheet?>(null) }

    val themeOpts = listOf(
        Choice("SYSTEM", t("System default", "সিস্টেম অনুযায়ী")),
        Choice("LIGHT", t("Light", "লাইট")),
        Choice("DARK", t("Dark", "ডার্ক")),
    )
    val styleOpts = listOf(
        Choice("MATERIAL", t("Material", "ম্যাটেরিয়াল"), t("Clean, flat cards", "পরিষ্কার, সমতল কার্ড")),
        Choice("SOFT", t("Soft", "সফট"), t("Raised, tactile surfaces", "উঁচু, স্পর্শযোগ্য সারফেস")),
    )
    val perfOpts = listOf(
        Choice("AUTO", t("Automatic", "অটো"), if (lowEnd) t("Lite on this phone", "এই ফোনে লাইট") else t("Full effects on this phone", "এই ফোনে পূর্ণ ইফেক্ট")),
        Choice("FULL", t("Full effects", "পূর্ণ ইফেক্ট"), t("Shadows and animations", "ছায়া ও অ্যানিমেশন")),
        Choice("LITE", t("Lite", "লাইট"), t("Fastest, saves battery", "সবচেয়ে দ্রুত, ব্যাটারি বাঁচে")),
    )
    val accentNames = mapOf(Accent.TEAL to t("Teal", "টিল"), Accent.BLUE to t("Blue", "নীল"),
        Accent.ORANGE to t("Orange", "কমলা"), Accent.PURPLE to t("Purple", "বেগুনি"))
    val accentName: (Accent) -> String = { accentNames[it] ?: it.name }
    val currentAccent = Accent.entries.firstOrNull { it.name == accent } ?: Accent.TEAL

    Screen(t("Settings", "সেটিংস"), onBack, large = true, bottomBar = bottomBar) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(Spacing.gutter, Spacing.s, Spacing.gutter, Spacing.xxl)) {
            item { ProCard(pro) { sheet = Sheet.PRO } }

            item { GroupTitle(t("General", "সাধারণ")) }
            item {
                SettingsGroup {
                    NavRow(Icons.Outlined.Translate, t("Language", "ভাষা"), lang.nativeName) { sheet = Sheet.LANGUAGE }
                    RowDivider()
                    SwitchRow(Icons.Outlined.Notifications, t("News & tips", "খবর ও টিপস"),
                        t("Care tips, recalls and offers", "যত্নের টিপস, রিকল ও অফার"), push) { vm.prefs.setPushEnabled(it) }
                    RowDivider()
                    NavRow(Icons.Outlined.Inbox, t("Notification inbox", "নোটিফিকেশন ইনবক্স"), null) { vm.open("inbox", null) }
                    RowDivider()
                    NavRow(Icons.Outlined.NotificationsActive, t("System notification settings", "ফোনের নোটিফিকেশন সেটিংস"),
                        t("Sound, vibration, lock screen", "শব্দ, ভাইব্রেশন, লক স্ক্রিন"), external = true) {
                        val i = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                        runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                }
            }

            item { GroupTitle(t("Region & units", "অঞ্চল ও একক")) }
            item {
                val countryName = java.util.Locale("", region.country).getDisplayCountry(java.util.Locale(if (lang.code == "bn") "bn" else lang.code))
                val cur = runCatching { java.util.Currency.getInstance(region.currency) }.getOrNull()
                SettingsGroup {
                    NavRow(Icons.Outlined.Public, t("Country", "দেশ"), countryName) { sheet = Sheet.COUNTRY }
                    RowDivider()
                    NavRow(Icons.Outlined.Payments, t("Currency", "মুদ্রা"), cur?.let { "${it.getDisplayName(java.util.Locale.ENGLISH)} (${currencySymbol()})" } ?: region.currency) { sheet = Sheet.CURRENCY }
                    RowDivider()
                    NavRow(Icons.Outlined.Straighten, t("Distance", "দূরত্ব"), if (region.distance == com.garidoctor.core.region.DistanceUnit.MI) t("Miles", "মাইল") else t("Kilometres", "কিলোমিটার")) { sheet = Sheet.DISTANCE }
                    RowDivider()
                    NavRow(Icons.Outlined.LocalGasStation, t("Fuel volume", "জ্বালানির একক"), when (region.volume) {
                        com.garidoctor.core.region.VolumeUnit.LITRE -> t("Litres", "লিটার")
                        com.garidoctor.core.region.VolumeUnit.US_GALLON -> t("US gallons", "ইউএস গ্যালন")
                        com.garidoctor.core.region.VolumeUnit.UK_GALLON -> t("UK gallons", "ইউকে গ্যালন")
                    }) { sheet = Sheet.VOLUME }
                }
            }

            item { GroupTitle(t("Display", "ডিসপ্লে")) }
            item {
                SettingsGroup {
                    NavRow(Icons.Outlined.DarkMode, t("Theme", "থিম"), themeOpts.label(mode)) { sheet = Sheet.THEME }
                    RowDivider()
                    NavRow(Icons.Outlined.Palette, t("Accent colour", "অ্যাকসেন্ট রং"), accentName(currentAccent),
                        trailing = { Box(Modifier.size(20.dp).background(currentAccent.swatch, CircleShape)) }) { sheet = Sheet.ACCENT }
                    RowDivider()
                    NavRow(Icons.Outlined.Style, t("Card style", "কার্ড স্টাইল"), styleOpts.label(style)) { sheet = Sheet.STYLE }
                    RowDivider()
                    NavRow(Icons.Outlined.Speed, t("Animations", "অ্যানিমেশন"), perfOpts.label(perf)) { sheet = Sheet.PERF }
                }
            }

            item { GroupTitle(t("AI reading", "AI দিয়ে পড়া")) }
            item {
                SettingsGroup {
                    val q = quota
                    SwitchRow(Icons.Outlined.AutoAwesome, t("Cloud AI", "ক্লাউড AI"),
                        when {
                            !vm.ai.enabled -> t("Not available right now", "এখন পাওয়া যাচ্ছে না")
                            aiConsent && q != null -> t("${q.remaining} of ${q.limit + q.bonus} reads left today", "আজ ${n(q.limit + q.bonus)}টির মধ্যে ${n(q.remaining)}টি বাকি")
                            else -> t("Only when you tap “Read with AI”", "শুধু “AI দিয়ে পড়ুন” চাপলে")
                        }, aiConsent, enabled = vm.ai.enabled) { vm.setAiConsent(it) }
                    RowDivider()
                    NavRow(Icons.Outlined.Info, t("How AI reading works", "AI কীভাবে পড়ে"), null) { sheet = Sheet.AI_INFO }
                }
            }

            item { GroupTitle(t("Your data", "আপনার তথ্য")) }
            item {
                SettingsGroup {
                    NavRow(Icons.Outlined.Backup, t("Backup & restore", "ব্যাকআপ ও ফেরত"),
                        vm.cloudEmail()?.let { t("Signed in as $it", "$it হিসেবে সাইন ইন") } ?: t("Save to a file or your free cloud account", "ফাইলে বা ফ্রি ক্লাউড অ্যাকাউন্টে সেভ করুন")) { sheet = Sheet.BACKUP }
                    RowDivider()
                    NavRow(Icons.Outlined.PrivacyTip, t("Privacy", "গোপনীয়তা"), t("Your data stays on this phone", "আপনার তথ্য এই ফোনেই থাকে")) { sheet = Sheet.PRIVACY }
                }
            }

            item { GroupTitle(t("About", "সম্পর্কে")) }
            item {
                SettingsGroup {
                    NavRow(Icons.Outlined.Info, "OBD2: Car Doctor AI", t("Version ${BuildConfig.VERSION_NAME}", "সংস্করণ ${BuildConfig.VERSION_NAME}"), chevron = false) {}
                    RowDivider()
                    NavRow(Icons.Outlined.Policy, t("Privacy policy", "গোপনীয়তা নীতি"), null, external = true) { openUrl(ctx, PRIVACY_URL) }
                    RowDivider()
                    NavRow(Icons.Outlined.DeleteForever, t("Delete my data", "আমার তথ্য মুছুন"), t("What's stored and how to delete it", "কী রাখা হয় ও কীভাবে মুছবেন"), external = true) { openUrl(ctx, DELETE_URL) }
                    if (remember { com.garidoctor.app.ads.Ads.privacyOptionsRequired(ctx) }) {
                        RowDivider()
                        NavRow(Icons.Outlined.AdsClick, t("Ad privacy choices", "বিজ্ঞাপন গোপনীয়তা"), t("Change your ad consent", "বিজ্ঞাপনের সম্মতি বদলান")) {
                            ctx.findActivity()?.let { com.garidoctor.app.ads.Ads.showPrivacyOptions(it) }
                        }
                    }
                    RowDivider()
                    NavRow(Icons.Outlined.PhotoLibrary, t("Photo credits", "ছবির কৃতিত্ব"), t("Sample vehicle photos", "নমুনা গাড়ির ছবি")) { sheet = Sheet.CREDITS }
                }
            }
        }
    }

    when (sheet) {
        Sheet.LANGUAGE -> LanguageSheet(vm) { sheet = null }
        Sheet.PRO -> ProDialog(vm, t("Unlock everything once.", "একবারেই সব আনলক করুন।")) { sheet = null }
        Sheet.THEME -> ChoiceDialog(t("Theme", "থিম"), themeOpts, mode, { sheet = null }) {
            if (it != mode) { vm.prefs.setThemeMode(it); GariDoctorApp.applyThemeMode(it) }
        }
        Sheet.STYLE -> ChoiceDialog(t("Card style", "কার্ড স্টাইল"), styleOpts, style, { sheet = null }) { vm.prefs.setUiStyle(it) }
        Sheet.PERF -> ChoiceDialog(t("Animations", "অ্যানিমেশন"), perfOpts, perf, { sheet = null }) { vm.prefs.setPerfMode(it) }
        Sheet.ACCENT -> AccentDialog(currentAccent, accentName, { sheet = null }) { vm.prefs.setAccent(it.name) }
        Sheet.AI_INFO -> InfoDialog(Icons.Outlined.AutoAwesome, t("How AI reading works", "AI কীভাবে পড়ে"),
            t("Papers and bills are read on your phone first, for free and offline.\n\nCloud AI (Google Gemini) is used only when you tap “Read with AI”, and only the photo you chose is sent." +
                if (!pro) "\n\nFree: a few reads a day. Pro: 30 a day. A short ad adds one more (up to 3 a day)." else "",
                "কাগজ ও বিল প্রথমে আপনার ফোনেই পড়া হয়, ফ্রি ও অফলাইনে।\n\nশুধু “AI দিয়ে পড়ুন” চাপলে ক্লাউড AI (গুগল Gemini) ব্যবহার হয়, আর শুধু আপনার বেছে নেওয়া ছবিটি পাঠানো হয়।" +
                if (!pro) "\n\nফ্রি: দিনে কয়েকটি। প্রো: দিনে ৩০টি। ছোট বিজ্ঞাপন দেখলে আরও একটি (দিনে সর্বোচ্চ ৩টি)।" else "")) { sheet = null }
        Sheet.PRIVACY -> InfoDialog(Icons.Outlined.PrivacyTip, t("Privacy", "গোপনীয়তা"),
            t("Your vehicles, logs, photos and saved mechanics stay on this phone. Nothing is uploaded unless you turn on cloud backup or use cloud AI.\n\nWhen you look for places nearby, your approximate location (rounded to about 100 m) is sent to the free OpenStreetMap search service, and nothing else.\n\nDiagnoses and fault-code explanations are possible causes only. Always confirm with a mechanic.",
                "আপনার গাড়ি, লগ, ছবি ও সেভ করা মেকানিক এই ফোনেই থাকে। ক্লাউড ব্যাকআপ বা ক্লাউড AI চালু না করলে কিছুই আপলোড হয় না।\n\nকাছাকাছি স্থান খুঁজলে শুধু আপনার আনুমানিক লোকেশন (প্রায় ১০০ মিটার পর্যন্ত) ফ্রি OpenStreetMap সার্চ সার্ভিসে পাঠানো হয়।\n\nরোগনির্ণয় ও ফল্ট কোডের ব্যাখ্যা শুধু সম্ভাব্য কারণ। সবসময় মেকানিক দিয়ে নিশ্চিত হোন।")) { sheet = null }
        Sheet.BACKUP -> BackupSheet(vm) { sheet = null }
        Sheet.CREDITS -> CreditsDialog { sheet = null }
        Sheet.COUNTRY -> CountrySheet(region.country, vm.prefs.detectedCountry(), lang, { sheet = null }) { vm.prefs.setCountry(it) }
        Sheet.CURRENCY -> CurrencySheet(region.currency, { sheet = null }) { vm.prefs.setCurrency(it) }
        Sheet.DISTANCE -> ChoiceDialog(t("Distance", "দূরত্ব"), listOf(Choice("KM", t("Kilometres (km)", "কিলোমিটার (কিমি)")), Choice("MI", t("Miles (mi)", "মাইল"))),
            region.distance.name, { sheet = null }) { vm.prefs.setDistance(com.garidoctor.core.region.DistanceUnit.valueOf(it)) }
        Sheet.VOLUME -> ChoiceDialog(t("Fuel volume", "জ্বালানির একক"), listOf(Choice("LITRE", t("Litres (L)", "লিটার")),
            Choice("US_GALLON", t("US gallons", "ইউএস গ্যালন"), t("Economy in mpg (US)", "mpg (US)")), Choice("UK_GALLON", t("UK gallons", "ইউকে গ্যালন"), t("Economy in mpg (UK)", "mpg (UK)"))),
            region.volume.name, { sheet = null }) { vm.prefs.setVolume(com.garidoctor.core.region.VolumeUnit.valueOf(it)) }
        null -> Unit
    }
}

const val PRIVACY_URL = "https://suvrakar.github.io/car-doctor/privacy.html"
const val DELETE_URL = "https://suvrakar.github.io/car-doctor/delete-data.html"
private fun openUrl(ctx: android.content.Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private enum class Sheet { LANGUAGE, PRO, THEME, STYLE, PERF, ACCENT, AI_INFO, PRIVACY, BACKUP, CREDITS, COUNTRY, CURRENCY, DISTANCE, VOLUME }

private data class Choice(val key: String, val label: String, val detail: String? = null)
private fun List<Choice>.label(key: String) = firstOrNull { it.key == key }?.label ?: first().label

// ───────────────────────────── Building blocks ─────────────────────────────

@Composable
private fun GroupTitle(text: String) = Text(
    text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = Spacing.l, top = Spacing.xl, bottom = Spacing.s),
)

/** One rounded surface holding a group of rows, like the grouped lists in Android 14+ Settings. */
@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) =
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = Spacing.xs), content = content)
    }

@Composable
private fun RowIcon(icon: ImageVector) = Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))

/** Tap to open: icon, title, current value, and a chevron (or ↗ for screens outside the app). */
@Composable
private fun NavRow(
    icon: ImageVector, title: String, summary: String?, external: Boolean = false, chevron: Boolean = true,
    trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = summary?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
        leadingContent = { RowIcon(icon) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                trailing?.invoke()
                if (chevron) Icon(if (external) Icons.Outlined.OpenInNew else Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(if (external) 18.dp else 24.dp))
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = chevron, onClick = onClick),
    )
}

/** The whole row toggles (not just the switch), so it's an easy target. */
@Composable
private fun SwitchRow(icon: ImageVector, title: String, summary: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(summary, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        leadingContent = { RowIcon(icon) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
    )
}

/** Pro upsell at the top; once bought it shrinks to a quiet confirmation. */
@Composable
private fun ProCard(pro: Boolean, onClick: () -> Unit) {
    if (pro) {
        SettingsGroup {
            ListItem(
                headlineContent = { Text(t("Car Doctor AI Pro", "কার ডক্টর AI প্রো")) },
                supportingContent = { Text(t("Active. Thank you!", "চালু আছে। ধন্যবাদ!")) },
                leadingContent = { Icon(Icons.Outlined.WorkspacePremium, null, tint = MaterialTheme.colorScheme.primary) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
        }
        return
    }
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(Spacing.l), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.WorkspacePremium, null, tint = MaterialTheme.colorScheme.onPrimary)
            }
            Spacer(Modifier.width(Spacing.l))
            Column(Modifier.weight(1f)) {
                Text(t("Get Car Doctor AI Pro", "কার ডক্টর AI প্রো নিন"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(t("Multiple vehicles, live OBD data, no ads", "একাধিক গাড়ি, লাইভ OBD ডেটা, বিজ্ঞাপন নেই"),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

/** Single-choice dialog: radio rows, applies on tap and closes (Material guidance for simple choices). */
@Composable
private fun ChoiceDialog(title: String, options: List<Choice>, selected: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.selectableGroup()) {
                options.forEach { o ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(MaterialTheme.shapes.medium)
                            .selectable(selected = o.key == selected, role = Role.RadioButton) { onPick(o.key); onDismiss() }
                            .padding(horizontal = Spacing.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = o.key == selected, onClick = null)
                        Spacer(Modifier.width(Spacing.l))
                        Column {
                            Text(o.label, style = MaterialTheme.typography.bodyLarge)
                            o.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("Cancel", "বাতিল")) } },
    )
}

@Composable
private fun AccentDialog(current: Accent, name: (Accent) -> String, onDismiss: () -> Unit, onPick: (Accent) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Accent colour", "অ্যাকসেন্ট রং")) },
        text = {
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Accent.entries.forEach { a ->
                    val sel = a == current
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clip(MaterialTheme.shapes.medium)
                            .selectable(sel, role = Role.RadioButton) { onPick(a); onDismiss() }
                            .padding(Spacing.s)
                            .semantics { contentDescription = name(a) }) {
                        Box(
                            Modifier.size(48.dp)
                                .then(if (sel) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                .padding(5.dp).background(a.swatch, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { if (sel) Icon(Icons.Outlined.Check, null, tint = Color.White) }
                        Gap(Spacing.xs)
                        Text(name(a), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("Done", "ঠিক আছে")) } },
    )
}

@Composable
private fun InfoDialog(icon: ImageVector, title: String, body: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, icon = { Icon(icon, null) }, title = { Text(title) }, text = { Text(body) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("OK", "ঠিক আছে")) } },
    )
}


// ───────────────────────────── Backup ─────────────────────────────

/** File backup always works; cloud backup appears when Firebase is configured. */
@Composable
private fun BackupSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = com.garidoctor.app.ui.rememberSafeScope()
    var msg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf<(() -> Unit)?>(null) }
    var signingIn by remember { mutableStateOf(false) }
    var signedIn by remember { mutableStateOf(vm.cloudEmail()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val deletedMsg = t("Account and cloud backup deleted", "অ্যাকাউন্ট ও ক্লাউড ব্যাকআপ মুছে ফেলা হয়েছে")
    val reloginMsg = t("For your security, sign out, sign in again, then delete.", "নিরাপত্তার জন্য সাইন আউট করে আবার সাইন ইন করুন, তারপর মুছুন।")
    val okExport = t("Backup saved", "ব্যাকআপ সেভ হয়েছে")
    val okRestore = t("Restored vehicles: ", "ফেরত আনা গাড়ি: ")
    val failed = t("Failed: ", "ব্যর্থ: ")
    val okSignIn = t("Signed in", "সাইন ইন হয়েছে")
    val okCreated = t("Account created", "অ্যাকাউন্ট খোলা হয়েছে")
    fun launchOp(block: suspend () -> String) {
        busy = true
        scope.launch { msg = runCatching { block() }.getOrElse { failed + (it.message ?: it.javaClass.simpleName) }; busy = false }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) launchOp {
            val text = vm.exportBackup()
            withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) } }
            okExport
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) confirmRestore = {
            launchOp {
                val text = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) } }
                okRestore + vm.restoreBackup(text)
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = Spacing.xl)) {
            Text(t("Backup & restore", "ব্যাকআপ ও ফেরত"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = Spacing.gutter))
            Text(t("Vehicles, logs, papers and settings. Photos stay on this phone.", "গাড়ি, লগ, কাগজ ও সেটিংস। ছবি এই ফোনেই থাকে।"),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.s))
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter))
            msg?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.s)) }

            GroupTitle(t("On this phone", "এই ফোনে"))
            SheetRow(Icons.Outlined.FileUpload, t("Save backup file", "ব্যাকআপ ফাইল সেভ করুন"), t("To Downloads, Drive or anywhere you choose", "ডাউনলোড, ড্রাইভ বা যেকোনো জায়গায়"), !busy) {
                exportLauncher.launch("cardoctor-backup-${today()}.json")
            }
            SheetRow(Icons.Outlined.Restore, t("Restore from file", "ফাইল থেকে ফেরত আনুন"), t("Replaces the data on this phone", "এই ফোনের তথ্য বদলে যাবে"), !busy) {
                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            }

            if (vm.cloudAvailable) {
                GroupTitle(t("Cloud (free)", "ক্লাউড (ফ্রি)"))
                if (signedIn == null) {
                    if (!signingIn) SheetRow(Icons.Outlined.AccountCircle, t("Sign in for cloud backup", "ক্লাউড ব্যাকআপের জন্য সাইন ইন"), t("Email and password", "ইমেইল ও পাসওয়ার্ড"), !busy) { signingIn = true }
                    else {
                        var email by remember { mutableStateOf("") }
                        var password by remember { mutableStateOf("") }
                        val ok = !busy && email.contains('@') && password.length >= 6
                        Column(Modifier.padding(horizontal = Spacing.gutter), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                            OutlinedTextField(email, { email = it.trim() }, label = { Text(t("Email", "ইমেইল")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(password, { password = it }, label = { Text(t("Password (6+ characters)", "পাসওয়ার্ড (৬+ অক্ষর)")) }, singleLine = true,
                                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                                Button(enabled = ok, onClick = { launchOp { vm.cloudSignIn(email, password, false); signedIn = vm.cloudEmail(); okSignIn } }) { Text(t("Sign in", "সাইন ইন")) }
                                OutlinedButton(enabled = ok, onClick = { launchOp { vm.cloudSignIn(email, password, true); signedIn = vm.cloudEmail(); okCreated } }) { Text(t("Create account", "অ্যাকাউন্ট খুলুন")) }
                            }
                        }
                    }
                } else {
                    SheetRow(Icons.Outlined.CloudUpload, t("Back up now", "এখন ব্যাকআপ"), signedIn!!, !busy) { launchOp { vm.cloudUpload(); okExport } }
                    SheetRow(Icons.Outlined.CloudDownload, t("Restore from cloud", "ক্লাউড থেকে ফেরত"), t("Replaces the data on this phone", "এই ফোনের তথ্য বদলে যাবে"), !busy) {
                        confirmRestore = { launchOp { okRestore + vm.cloudRestore() } }
                    }
                    SheetRow(Icons.Outlined.Logout, t("Sign out", "সাইন আউট"), null, !busy) { vm.cloudSignOut(); signedIn = null }
                    SheetRow(Icons.Outlined.DeleteForever, t("Delete account and cloud backup", "অ্যাকাউন্ট ও ক্লাউড ব্যাকআপ মুছুন"), t("Data on this phone stays", "এই ফোনের তথ্য থাকবে"), !busy) { confirmDelete = true }
                }
            }
        }
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        icon = { Icon(Icons.Outlined.DeleteForever, null) },
        title = { Text(t("Delete your account?", "অ্যাকাউন্ট মুছবেন?")) },
        text = { Text(t("This permanently deletes your cloud backup, your sign-in and your AI usage counts. Vehicles and logs on this phone are not touched.",
            "এতে আপনার ক্লাউড ব্যাকআপ, সাইন-ইন ও AI ব্যবহারের হিসাব স্থায়ীভাবে মুছে যাবে। এই ফোনের গাড়ি ও লগ ঠিক থাকবে।")) },
        confirmButton = {
            TextButton(onClick = {
                confirmDelete = false
                busy = true
                scope.launch {
                    msg = try { vm.cloudDeleteAccount(); signedIn = null; deletedMsg }
                    catch (e: com.garidoctor.app.backup.CloudBackup.RecentLoginRequired) { reloginMsg }
                    catch (e: Exception) { failed + (e.message ?: e.javaClass.simpleName) }
                    busy = false
                }
            }) { Text(t("Delete", "মুছুন"), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(t("Cancel", "বাতিল")) } })
    confirmRestore?.let { action ->
        AlertDialog(onDismissRequest = { confirmRestore = null },
            icon = { Icon(Icons.Outlined.Restore, null) },
            title = { Text(t("Replace data on this phone?", "এই ফোনের তথ্য বদলে যাবে?")) },
            text = { Text(t("All vehicles and logs on this phone will be replaced by the backup.", "এই ফোনের সব গাড়ি ও লগ ব্যাকআপ দিয়ে বদলে যাবে।")) },
            confirmButton = { TextButton(onClick = { confirmRestore = null; action() }) { Text(t("Restore", "ফেরত আনুন")) } },
            dismissButton = { TextButton(onClick = { confirmRestore = null }) { Text(t("Cancel", "বাতিল")) } })
    }
}

@Composable
private fun SheetRow(icon: ImageVector, title: String, summary: String?, enabled: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = summary?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        leadingContent = { RowIcon(icon) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick).padding(horizontal = Spacing.s),
    )
}

/** Attribution for the bundled sample photos (Wikimedia Commons, CC0 / CC BY / CC BY-SA; cropped and resized). */
@Composable
private fun CreditsDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val credits = remember { VehiclePhotos.credits(ctx) }
    AlertDialog(
        onDismissRequest = onDismiss, icon = { Icon(Icons.Outlined.PhotoLibrary, null) },
        title = { Text(t("Photo credits", "ছবির কৃতিত্ব")) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                item {
                    Text(t("Sample photos come from Wikimedia Commons. They were cropped and resized. Tap one to see its page and licence.",
                        "নমুনা ছবিগুলো উইকিমিডিয়া কমন্স থেকে নেওয়া, কেটে ও ছোট করা হয়েছে। পাতা ও লাইসেন্স দেখতে ট্যাপ করুন।"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(credits.size) { i ->
                    val c = credits[i]
                    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }.padding(vertical = 4.dp)) {
                        Text(c.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${c.artist} · ${c.license}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("Close", "বন্ধ")) } },
    )
}

/** Searchable list of every country; the detected one is offered first. Picking one resets currency and units. */
@Composable
private fun CountrySheet(current: String, detected: String, lang: com.garidoctor.core.model.Lang, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val display = java.util.Locale(if (lang.code == "bn") "bn" else lang.code)
    val all = remember(display) { java.util.Locale.getISOCountries().map { it to java.util.Locale("", it).getDisplayCountry(display) }.sortedBy { it.second } }
    SearchListSheet(t("Country", "দেশ"), all, current, pinned = detected, onDismiss = onDismiss, onPick = onPick)
}

@Composable
private fun CurrencySheet(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val all = remember { java.util.Currency.getAvailableCurrencies().map { it.currencyCode to "${it.getDisplayName(java.util.Locale.ENGLISH)} · ${it.currencyCode} ${it.getSymbol(java.util.Locale.ENGLISH).takeIf { s -> s != it.currencyCode } ?: ""}".trim() }.sortedBy { it.second } }
    SearchListSheet(t("Currency", "মুদ্রা"), all, current, pinned = null, onDismiss = onDismiss, onPick = onPick)
}

@Composable
private fun SearchListSheet(title: String, items: List<Pair<String, String>>, current: String, pinned: String?, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    val shown = remember(q, items) { items.filter { q.isBlank() || it.second.contains(q, true) || it.first.equals(q, true) } }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = Spacing.gutter))
            OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text(t("Search", "খুঁজুন")) },
                leadingIcon = { Icon(Icons.Outlined.Search, null) }, shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.s))
            LazyColumn {
                val top = pinned?.let { p -> items.firstOrNull { it.first == p } }?.takeIf { q.isBlank() }
                if (top != null) item { PickRow(top.second, t("Detected", "শনাক্ত"), top.first == current) { onPick(top.first); onDismiss() } }
                items(shown.size, key = { shown[it].first }) { i ->
                    val (code, name) = shown[i]
                    PickRow(name, null, code == current) { onPick(code); onDismiss() }
                }
            }
        }
    }
}

@Composable
private fun PickRow(name: String, tag: String?, selected: Boolean, onClick: () -> Unit) = ListItem(
    headlineContent = { Text(name) },
    supportingContent = tag?.let { { Text(it) } },
    trailingContent = if (selected) { { Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary) } } else null,
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = Modifier.clickable(onClick = onClick),
)
