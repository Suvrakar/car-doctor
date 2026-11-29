package com.garidoctor.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.garidoctor.app.ui.LocalLang
import com.garidoctor.app.ui.Screen
import com.garidoctor.app.ui.t
import com.garidoctor.app.ui.theme.Spacing
import com.garidoctor.app.util.Nearby
import com.garidoctor.app.util.Places
import com.garidoctor.app.util.currentLocation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.TilesOverlay

/**
 * Pick an exact location: drag the map under the fixed pin, then "Use this location". Used by Home and
 * Nearby instead of GPS until the user switches back to "Use my GPS". OpenStreetMap tiles (free, no key).
 */
@Composable
fun LocationPickerScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = com.garidoctor.app.ui.rememberSafeScope()
    val english = LocalLang.current.code != "bn"
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val pinned = remember { Nearby.pinned(ctx) }
    val start = remember {
        pinned ?: Places.lastLocation(ctx)?.let { it.latitude to it.longitude } ?: Nearby.lastPosition(ctx) ?: (23.8103 to 90.4125)
    }
    var center by remember { mutableStateOf(start) }
    var area by remember { mutableStateOf<String?>(null) }
    var locating by remember { mutableStateOf(false) }
    var map by remember { mutableStateOf<MapView?>(null) }
    fun granted() = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun goToGps() = scope.launch {
        locating = true
        currentLocation(ctx)?.let { l -> map?.controller?.animateTo(GeoPoint(l.latitude, l.longitude), 17.0, 600L) }
        locating = false
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (granted()) goToGps() }

    // Name of the spot under the pin, once the map has stopped moving.
    LaunchedEffect(center) {
        delay(600)
        area = Nearby.place(center.first, center.second, english)?.area
    }

    // osmdroid needs an identifying user agent (OpenStreetMap tile policy) and its own cache folder.
    remember {
        Configuration.getInstance().apply {
            userAgentValue = ctx.packageName
            osmdroidBasePath = ctx.cacheDir.resolve("osmdroid")
            osmdroidTileCache = ctx.cacheDir.resolve("osmdroid/tiles")
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Keyed on the lifecycle only: keying on `map` would run onDispose (and detach the map) the moment
    // the MapView is first stored.
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> when (e) { Lifecycle.Event.ON_RESUME -> map?.onResume(); Lifecycle.Event.ON_PAUSE -> map?.onPause(); else -> {} } }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); map?.onDetach() }
    }

    Screen(t("Choose location", "লোকেশন বেছে নিন"), onBack) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c ->
                    MapView(c).apply {
                        setTileSource(TileSourceFactory.MAPNIK)
                        setMultiTouchControls(true)
                        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                        isTilesScaledToDpi = true
                        if (dark) overlayManager.tilesOverlay.setColorFilter(TilesOverlay.INVERT_COLORS)
                        controller.setZoom(if (pinned != null) 17.0 else 16.0)
                        controller.setCenter(GeoPoint(start.first, start.second))
                        addMapListener(object : MapListener {
                            override fun onScroll(event: ScrollEvent?): Boolean { mapCenter.let { center = it.latitude to it.longitude }; return false }
                            override fun onZoom(event: ZoomEvent?): Boolean = false
                        })
                        map = this
                    }
                },
            )
            // The pin stays in the middle; its tip marks the chosen point.
            Icon(Icons.Default.LocationOn, null, tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.align(Alignment.Center).size(48.dp).offset(y = (-24).dp))
            SmallFloatingActionButton(
                onClick = { if (granted()) goToGps() else perm.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) },
                modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.l),
            ) { if (locating) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Default.GpsFixed, t("My location", "আমার লোকেশন")) }

            Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = androidx.compose.foundation.shape.CornerSize(0.dp), bottomEnd = androidx.compose.foundation.shape.CornerSize(0.dp)),
                tonalElevation = 3.dp, shadowElevation = 8.dp) {
                Column(Modifier.padding(Spacing.l).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    Text(t("Move the map to put the pin on your exact spot", "পিনটি আপনার সঠিক জায়গায় আনতে ম্যাপ সরান"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(area ?: "%.5f, %.5f".format(java.util.Locale.US, center.first, center.second),
                        style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Button(onClick = { Nearby.setPinned(ctx, center.first, center.second); onBack() }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text(t("Use this location", "এই লোকেশন ব্যবহার করুন"))
                    }
                    if (pinned != null) OutlinedButton(onClick = { Nearby.clearPinned(ctx); onBack() }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.GpsFixed, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(t("Use my GPS automatically", "স্বয়ংক্রিয়ভাবে GPS ব্যবহার করুন"))
                    }
                    // Attribution required by the OpenStreetMap tile licence (the map's own overlay sits under this panel).
                    Text("Map © OpenStreetMap contributors", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
                }
            }
        }
    }
}
