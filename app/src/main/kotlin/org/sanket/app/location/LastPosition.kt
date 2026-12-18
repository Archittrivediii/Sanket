package org.sanket.app.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.sanket.core.Fix

/**
 * Keeps the phone's latest position, saved so that it survives Location being turned off or the
 * phone restarting. It uses Android's own location service: GPS works with no signal or internet,
 * and no Google services are needed. Nothing here ever holds up an SOS: sending uses whatever is
 * saved at that moment.
 */
class LastPosition(private val context: Context) {
    private val saved = context.getSharedPreferences("position", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(LocationManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var listening = false
    private var asking: CancellationSignal? = null

    private val _fix = MutableStateFlow(load())
    val fix: StateFlow<Fix?> = _fix.asStateFlow()

    val isAllowed
        get() = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    val isLocationOn get() = manager?.isLocationEnabled == true

    /** Takes fixes that other apps ask for. It turns on no GPS of its own, so it costs almost no battery. */
    private val passive = LocationListener { keep(it) }

    /** Reads what the phone already knows, then asks GPS for a fresh fix for up to a minute. */
    fun refresh() {
        if (!isAllowed || manager == null) return
        try {
            for (provider in manager.allProviders) manager.getLastKnownLocation(provider)?.let(::keep)
            if (!listening) {
                manager.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 60_000L, 0f, passive, Looper.getMainLooper())
                listening = true
            }
            if (asking == null && isLocationOn) {
                val provider = listOf(LocationManager.GPS_PROVIDER, LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER)
                    .firstOrNull { it in manager.allProviders && manager.isProviderEnabled(it) } ?: return
                val signal = CancellationSignal()
                asking = signal
                main.postDelayed({ signal.cancel(); asking = null }, 60_000L)
                manager.getCurrentLocation(provider, signal, context.mainExecutor) { location ->
                    asking = null
                    location?.let(::keep)
                }
            }
        } catch (e: SecurityException) {
            Log.w("Sanket", "Location permission was withdrawn", e)
        }
    }

    /** Keeps [location] if it is newer than the saved one. */
    private fun keep(location: Location) {
        // The phone's uptime clock says how old the fix is even if the wall clock is wrong.
        val ageMs = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000
        val fix = Fix(
            location.latitude,
            location.longitude,
            if (location.hasAccuracy()) location.accuracy.toDouble() else null,
            System.currentTimeMillis() - ageMs.coerceAtLeast(0),
        )
        val current = _fix.value
        if (current != null && current.timeMillis >= fix.timeMillis) return
        if (fix.location(fix.timeMillis) == null) return // a position no phone could be at
        _fix.value = fix
        saved.edit()
            .putLong("lat", fix.latitude.toRawBits())
            .putLong("lon", fix.longitude.toRawBits())
            .putFloat("accuracy", fix.accuracyMetres?.toFloat() ?: -1f)
            .putLong("time", fix.timeMillis)
            .apply()
    }

    private fun load(): Fix? {
        if (!saved.contains("time")) return null
        return Fix(
            Double.fromBits(saved.getLong("lat", 0)),
            Double.fromBits(saved.getLong("lon", 0)),
            saved.getFloat("accuracy", -1f).takeIf { it >= 0 }?.toDouble(),
            saved.getLong("time", 0),
        )
    }

    companion object {
        val PERMISSIONS = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}
