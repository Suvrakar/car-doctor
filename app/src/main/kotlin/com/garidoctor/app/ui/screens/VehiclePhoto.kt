package com.garidoctor.app.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.exifinterface.media.ExifInterface
import com.garidoctor.app.data.VehicleEntity
import com.garidoctor.app.ui.MainViewModel
import com.garidoctor.app.ui.t
import com.garidoctor.app.ui.theme.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** The owner's photo of their own vehicle: stored small (≤1600 px JPEG), upright, on the phone only. */
object VehiclePhotos {
    private const val MAX = 1600

    /** Copies [source] into files/photos as an upright, downscaled JPEG. Returns its path. */
    fun save(context: Context, source: Uri): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX) sample *= 2
        var bmp = context.contentResolver.openInputStream(source)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val rotation = context.contentResolver.openInputStream(source)?.use { ExifInterface(it).rotationDegrees } ?: 0
        if (rotation != 0) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
        val scale = MAX.toFloat() / maxOf(bmp.width, bmp.height)
        if (scale < 1f) bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
        val dir = File(context.filesDir, "photos").apply { mkdirs() }
        val out = File(dir, "vehicle_${System.currentTimeMillis()}.jpg")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        out.absolutePath
    }.getOrNull()

    /** Decoded at roughly the size it's shown, so a list of cards stays light on memory. */
    fun load(path: String, targetPx: Int = 1080): ImageBitmap? = runCatching {
        val f = File(path); if (!f.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetPx) sample *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }.getOrNull()

    fun delete(path: String?) { path?.let { runCatching { File(it).delete() } } }

    // ── Sample photos: real, freely licensed photos (assets/vehicles, credited in Settings) ──
    @Volatile private var bundled: Set<String>? = null
    private fun bundled(context: Context): Set<String> = bundled ?: (context.assets.list("vehicles").orEmpty()
        .filter { it.endsWith(".webp") }.map { it.removeSuffix(".webp") }.toSet()).also { bundled = it }

    /** Variants that look the same as another model's photo (CNG/hybrid versions, sister cars). */
    private val SAME_AS = mapOf(
        "toyota_allion" to "toyota_premio", "toyota_premio_allion_cng_converted" to "toyota_premio",
        "toyota_corolla_fielder_hybrid" to "toyota_corolla_fielder", "toyota_corolla_fielder_cng_converted" to "toyota_corolla_fielder",
        "toyota_hiace_cng" to "toyota_hiace", "toyota_hiace_petrol" to "toyota_hiace",
        "toyota_noah_voxy_hybrid" to "toyota_voxy", "toyota_harrier_hybrid" to "toyota_harrier", "toyota_venza_harrier" to "toyota_harrier",
        "toyota_rav4_hybrid" to "toyota_rav4", "toyota_corolla_cross_hybrid" to "toyota_corolla_cross", "toyota_prius_hybrid" to "toyota_prius",
        "honda_cr_v_hybrid" to "honda_crv", "honda_vezel_hybrid" to "honda_vezel", "honda_fit_hybrid" to "honda_fit_jazz",
        "nissan_xtrail" to "nissan_xtrail_suv", "nissan_x_trail_e_power_hybrid" to "nissan_xtrail_suv",
        "toyota_axio_cng" to "car", "toyota_axio" to "car", "toyota_corolla_axio_hybrid" to "car",
    )

    /** The model's own sample photo if there is one (or a look-alike variant's), else its vehicle type's, else null. */
    fun sampleKey(context: Context, v: VehicleEntity): String? {
        val have = bundled(context)
        return listOfNotNull(v.modelPresetId, v.modelPresetId?.let { SAME_AS[it] }, v.templateId, "car".takeIf { v.templateId == "other" })
            .firstOrNull { it in have }
    }

    fun loadSample(context: Context, key: String, targetPx: Int = 1080): ImageBitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.assets.open("vehicles/$key.webp").use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetPx) sample *= 2
        context.assets.open("vehicles/$key.webp").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }?.asImageBitmap()
    }.getOrNull()

    data class Credit(val title: String, val artist: String, val license: String, val page: String)
    fun credits(context: Context): List<Credit> = runCatching {
        val arr = org.json.JSONArray(context.assets.open("vehicles/credits.json").bufferedReader().readText())
        (0 until arr.length()).map { i -> arr.getJSONObject(i).let { Credit(it.getString("title"), it.getString("artist"), it.getString("license"), it.getString("page")) } }
    }.getOrDefault(emptyList())
}

/** What the card shows: the owner's photo, else a sample photo of the model or type. */
class VehicleImage(val bitmap: ImageBitmap, val own: Boolean)

@Composable
fun rememberVehicleImage(v: VehicleEntity, targetPx: Int = 1080): VehicleImage? {
    val ctx = LocalContext.current
    val state = produceState<VehicleImage?>(null, v.photoPath, v.modelPresetId, v.templateId, targetPx) {
        value = withContext(Dispatchers.IO) {
            v.photoPath?.let { VehiclePhotos.load(it, targetPx) }?.let { VehicleImage(it, own = true) }
                ?: VehiclePhotos.sampleKey(ctx, v)?.let { VehiclePhotos.loadSample(ctx, it, targetPx) }?.let { VehicleImage(it, own = false) }
        }
    }
    return state.value
}

/** Loads a vehicle photo off the main thread; null while loading or if there's none. */
@Composable
fun rememberVehiclePhoto(path: String?): ImageBitmap? {
    val state = produceState<ImageBitmap?>(null, path) { value = path?.let { withContext(Dispatchers.IO) { VehiclePhotos.load(it) } } }
    return state.value
}

/**
 * Returns a function that opens the "Vehicle photo" sheet for [v]: take a photo, choose one
 * (system photo picker, no storage permission), or remove the current one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberVehiclePhotoEditor(vm: MainViewModel, v: VehicleEntity): () -> Unit {
    val ctx = LocalContext.current
    val scope = com.garidoctor.app.ui.rememberSafeScope()
    var open by remember { mutableStateOf(false) }
    var pendingCamera by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    fun apply(source: Uri, cleanup: String? = null) = scope.launch {
        val path = withContext(Dispatchers.IO) { VehiclePhotos.save(ctx, source) }
        cleanup?.let { File(it).delete() }
        if (path != null) { VehiclePhotos.delete(v.photoPath); vm.updateVehicle(v.copy(photoPath = path)) }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val p = pendingCamera; pendingCamera = null
        if (ok && p != null) apply(p.first, cleanup = p.second) else p?.second?.let { File(it).delete() }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) apply(uri) }

    if (open) ModalBottomSheet(onDismissRequest = { open = false }) {
        Column(Modifier.fillMaxWidth().padding(bottom = Spacing.xl)) {
            Text(t("Vehicle photo", "গাড়ির ছবি"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = Spacing.gutter))
            Text(t("A photo of your own vehicle. It stays on this phone.", "আপনার নিজের গাড়ির ছবি। এটি এই ফোনেই থাকে।"),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.s))
            val itemColors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent)
            ListItem(headlineContent = { Text(t("Take a photo", "ছবি তুলুন")) }, leadingContent = { Icon(Icons.Outlined.PhotoCamera, null) }, colors = itemColors,
                modifier = Modifier.clickableRow {
                    open = false
                    val target = Photos.newPhoto(ctx, "cam"); pendingCamera = target
                    runCatching { camera.launch(target.first) }
                })
            ListItem(headlineContent = { Text(t("Choose from gallery", "গ্যালারি থেকে বাছুন")) }, leadingContent = { Icon(Icons.Outlined.PhotoLibrary, null) }, colors = itemColors,
                modifier = Modifier.clickableRow {
                    open = false
                    gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                })
            if (v.photoPath != null) ListItem(headlineContent = { Text(t("Remove photo", "ছবি সরান")) }, leadingContent = { Icon(Icons.Outlined.Delete, null) }, colors = itemColors,
                modifier = Modifier.clickableRow {
                    open = false
                    VehiclePhotos.delete(v.photoPath); vm.updateVehicle(v.copy(photoPath = null))
                })
        }
    }
    return { open = true }
}

private fun Modifier.clickableRow(onClick: () -> Unit) = this.clickable(onClick = onClick)
