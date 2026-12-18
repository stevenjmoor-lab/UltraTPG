package ch.ultratpg.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import android.os.Looper
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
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

    /** Dernière position connue de l'app, partagée entre les écrans (évite d'attendre le GPS). */
    @Volatile private var last: Pair<Long, LatLon>? = null
    private var prefs: android.content.SharedPreferences? = null

    /** Charge la dernière position enregistrée (utile au widget « Autour de moi »). */
    fun init(ctx: Context) {
        if (prefs != null) return
        val p = ctx.applicationContext.getSharedPreferences("location", Context.MODE_PRIVATE)
        prefs = p
        if (p.contains("lat")) {
            last = p.getLong("at", 0) to LatLon(p.getFloat("lat", 0f).toDouble(), p.getFloat("lon", 0f).toDouble())
        }
    }

    fun remember(p: LatLon) {
        val now = System.currentTimeMillis()
        last = now to p
        prefs?.edit()?.putLong("at", now)?.putFloat("lat", p.lat.toFloat())?.putFloat("lon", p.lon.toFloat())?.apply()
    }

    /** Dernière position connue, quel que soit son âge, avec sa date (ms). */
    fun lastKnown(): Pair<Long, LatLon>? = last

    /** Position mesurée il y a moins de [maxAgeMs], sinon null. */
    fun recent(maxAgeMs: Long = 120_000): LatLon? =
        last?.takeIf { System.currentTimeMillis() - it.first < maxAgeMs }?.second

    /**
     * Une seule mesure de position (économe en batterie). null si indisponible.
     * Réutilise une position de moins de [maxAgeMs] si on en a une.
     */
    @SuppressLint("MissingPermission")
    suspend fun current(ctx: Context, timeoutMs: Long = 15_000, maxAgeMs: Long = 0): LatLon? {
        if (!hasLocation(ctx)) return null
        if (maxAgeMs > 0) recent(maxAgeMs)?.let { return it }
        val client = LocationServices.getFusedLocationProviderClient(ctx)
        return try {
            val cts = CancellationTokenSource()
            val loc = withTimeoutOrNull(timeoutMs) {
                client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token).await()
            } ?: run {
                cts.cancel()
                client.lastLocation.await()
            }
            loc?.let { LatLon(it.latitude, it.longitude) }?.also(::remember)
        } catch (e: Exception) {
            null
        }
    }

    /** Position en continu (carte) tant que le flux est collecté. */
    @SuppressLint("MissingPermission")
    fun updates(ctx: Context, intervalMs: Long = 3_000): Flow<LatLon> = callbackFlow {
        if (!hasLocation(ctx)) { close(); return@callbackFlow }
        val client = LocationServices.getFusedLocationProviderClient(ctx)
        recent()?.let { trySend(it) }
        val cb = object : LocationCallback() {
            override fun onLocationResult(r: LocationResult) {
                r.lastLocation?.let { val p = LatLon(it.latitude, it.longitude); remember(p); trySend(p) }
            }
        }
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(1_000)
            .build()
        try {
            client.requestLocationUpdates(req, cb, Looper.getMainLooper())
        } catch (e: Exception) {
            close(e)
        }
        awaitClose { client.removeLocationUpdates(cb) }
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
