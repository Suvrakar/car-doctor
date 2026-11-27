package com.garidoctor.app.util

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.widget.Toast

/** Phone, map and location helpers for the mechanic directory. All fail soft: no crash if an app is missing. */
object Places {
    /** Freshest cached fix from any provider; null without permission or a fix. Never turns on GPS. */
    @SuppressLint("MissingPermission")
    fun lastLocation(context: Context): Location? = try {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    } catch (_: SecurityException) { null }

    fun call(context: Context, phone: String) = start(context, Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))

    fun directions(context: Context, lat: Double, lng: Double, label: String) =
        start(context, Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(label)})")))

    private fun start(context: Context, intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No app found to open this", Toast.LENGTH_SHORT).show()
        }
    }
}
