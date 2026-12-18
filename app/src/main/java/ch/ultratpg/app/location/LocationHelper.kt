package ch.ultratpg.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLon(val lat: Double, val lon: Double)

object LocationHelper {

    /** Centre de Genève (Bel-Air), utilisé quand on n'a pas la position. */
    val GENEVA = LatLon(46.2044, 6.1432)

    fun hasLocation(ctx: Context): Boolean =
        granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ||
            granted(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)

    fun hasBackgroundLocation(ctx: Context): Boolean =
        hasLocation(ctx) && (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            granted(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION))

    fun hasNotifications(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            granted(ctx, Manifest.permission.POST_NOTIFICATIONS)

    private fun granted(ctx: Context, perm: String) =
        ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

    /** Une seule mesure de position (économe en batterie). null si indisponible. */
    @SuppressLint("MissingPermission")
    suspend fun current(ctx: Context, timeoutMs: Long = 15_000): LatLon? {
        if (!hasLocation(ctx)) return null
        val client = LocationServices.getFusedLocationProviderClient(ctx)
        return try {
            val cts = CancellationTokenSource()
            val loc = withTimeoutOrNull(timeoutMs) {
                client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token).await()
            } ?: run {
                cts.cancel()
                client.lastLocation.await()
            }
            loc?.let { LatLon(it.latitude, it.longitude) }
        } catch (e: Exception) {
            null
        }
    }

    /** Distance en mètres (formule de haversine). */
    fun distanceM(a: LatLon, b: LatLon): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(h), sqrt(1 - h))
    }
}
