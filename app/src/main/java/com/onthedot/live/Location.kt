package com.onthedot.live

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.onthedot.domain.LatLon
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

internal fun Location.toLatLon() = LatLon(latitude, longitude)

internal fun LocationManager.bestProviders(): List<String> =
    if (Build.VERSION.SDK_INT >= 31 && hasProvider(LocationManager.FUSED_PROVIDER)) {
        listOf(LocationManager.FUSED_PROVIDER)
    } else {
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter(::isProviderEnabled)
    }

/** The latest known fix if it is under [maxAgeMs] old. */
@SuppressLint("MissingPermission")
internal fun LocationManager.recentFix(maxAgeMs: Long): LatLon? =
    bestProviders().mapNotNull { getLastKnownLocation(it) }
        .filter { System.currentTimeMillis() - it.time < maxAgeMs }
        .maxByOrNull { it.time }?.toLatLon()

/** A recent fix if there is one, then a single fresh one. Nothing without permission. */
@SuppressLint("MissingPermission")
fun currentLocation(context: Context): Flow<LatLon> = callbackFlow {
    val lm = context.getSystemService(LocationManager::class.java)
    if (lm == null || !LiveService.hasLocationPermission(context)) {
        close()
        return@callbackFlow
    }
    val cancel = CancellationSignal()
    try {
        lm.recentFix(maxAgeMs = 10 * 60_000)?.let { trySend(it) }
        lm.bestProviders().forEach { provider ->
            LocationManagerCompat.getCurrentLocation(lm, provider, cancel, ContextCompat.getMainExecutor(context)) { fix ->
                if (fix != null) trySend(fix.toLatLon())
            }
        }
    } catch (e: SecurityException) {
        // Permission was withdrawn meanwhile.
    }
    awaitClose { cancel.cancel() }
}
