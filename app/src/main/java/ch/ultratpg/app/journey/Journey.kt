package ch.ultratpg.app.journey

import android.content.Context
import ch.ultratpg.app.data.Connection
import ch.ultratpg.app.data.TripStop
import ch.ultratpg.app.data.TripEstimator
import ch.ultratpg.app.data.VehicleEstimate
import ch.ultratpg.app.data.tidyStopName
import ch.ultratpg.app.location.LatLon
import ch.ultratpg.app.location.LocationHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import kotlin.math.floor

/** Un bus (ou tram) du trajet suivi : où on monte, où on descend. */
@Serializable
data class JourneyRide(
    val tripId: String,
    val tripDate: String?,
    val line: String,
    val destination: String,
    /** null = on est déjà dedans. */
    val fromStationId: String?,
    val fromName: String?,
    val toStationId: String?,
    val toName: String,
    val platform: String?,
    /** Arrivée prévue à l'arrêt de descente (s), pour savoir quand abandonner. */
    val arrivalEpoch: Long,
)

/** Le trajet suivi en notification, avec l'alerte de descente. */
@Serializable
data class Journey(val rides: List<JourneyRide>) {
    companion object {
        fun from(c: Connection): Journey? {
            val rides = c.rides.mapNotNull { r ->
                val id = r.tripId ?: return@mapNotNull null
                JourneyRide(
                    tripId = id, tripDate = r.tripDate, line = r.line.label, destination = r.destination,
                    fromStationId = r.fromStationId, fromName = r.fromName,
                    toStationId = r.toStationId, toName = r.toName,
                    platform = r.platform, arrivalEpoch = r.arrival.epochSecond,
                )
            }
            return if (rides.isEmpty()) null else Journey(rides)
        }
    }
}

/** Le trajet en cours, gardé sur le téléphone : il survit si Android relance le service. */
object JourneyStore {
    private val json = Json { ignoreUnknownKeys = true }
    private val _active = MutableStateFlow<Journey?>(null)
    val active: StateFlow<Journey?> = _active
    private var loaded = false

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("journey", Context.MODE_PRIVATE)

    fun load(ctx: Context): Journey? {
        if (!loaded) {
            loaded = true
            _active.value = prefs(ctx).getString("active", null)?.let { runCatching { json.decodeFromString<Journey>(it) }.getOrNull() }
        }
        return _active.value
    }

    fun save(ctx: Context, j: Journey?) {
        loaded = true
        _active.value = j
        prefs(ctx).edit().apply { if (j == null) remove("active") else putString("active", json.encodeToString(Journey.serializer(), j)) }.apply()
    }
}

/** Où en est-on sur un bus du trajet. */
sealed interface RideStatus {
    /** Le bus n'est pas encore passé à mon arrêt. */
    data class Waiting(val departure: Instant?, val atStopNow: Boolean, val platform: String?, val delayMin: Int?) : RideStatus
    /** Je suis dedans : [stopsLeft] arrêts avant de descendre (1 = c'est le prochain). */
    data class OnBoard(val stopsLeft: Int, val arrival: Instant?, val alert: Boolean) : RideStatus
    data object Arrived : RideStatus
}

object JourneyLogic {
    /** Distance à l'arrêt de descente sous laquelle on prévient, même si l'horaire dit autre chose. */
    const val ALERT_DISTANCE_M = 350.0

    fun indexOf(stops: List<TripStop>, id: String?, name: String?): Int? {
        if (id != null) stops.indexOfFirst { it.stationId == id }.takeIf { it >= 0 }?.let { return it }
        if (name != null) {
            val n = tidyStopName(name)
            stops.indexOfFirst { tidyStopName(it.name) == n }.takeIf { it >= 0 }?.let { return it }
        }
        return null
    }

    /**
     * L'état d'un bus du trajet, d'après sa position estimée (horaires en temps réel) et,
     * si on l'a, ma position GPS près de l'arrêt de descente.
     */
    fun status(stops: List<TripStop>, boardIdx: Int?, alightIdx: Int, now: Instant, me: LatLon? = null): RideStatus {
        val est = TripEstimator.estimate(stops, now) ?: return RideStatus.Waiting(null, false, null, null)
        // Position du bus le long de la course, en « arrêts » (2.4 = entre le 3e et le 4e arrêt).
        val pos = when (est.state) {
            VehicleEstimate.State.NOT_STARTED -> -0.5
            VehicleEstimate.State.FINISHED -> stops.lastIndex.toDouble()
            VehicleEstimate.State.RUNNING -> est.lastStopIndex + if (est.atStop) 0.0 else est.fraction.coerceAtLeast(0.01)
        }
        if (boardIdx != null && pos <= boardIdx) {
            val atStop = est.state == VehicleEstimate.State.RUNNING && est.atStop && est.lastStopIndex == boardIdx ||
                (est.state == VehicleEstimate.State.NOT_STARTED && boardIdx == 0 && stops[0].departure?.let { it.epochSecond - now.epochSecond < 60 } == true)
            val s = stops[boardIdx]
            return RideStatus.Waiting(s.departure, atStop, s.platform, s.delayMin)
        }
        if (pos >= alightIdx) return RideStatus.Arrived
        val next = floor(pos).toInt() + 1
        val stopsLeft = (alightIdx - next + 1).coerceAtLeast(1)
        val alightStop = stops[alightIdx]
        val near = me != null && alightStop.lat != null && alightStop.lon != null &&
            LocationHelper.distanceM(me, LatLon(alightStop.lat, alightStop.lon)) < ALERT_DISTANCE_M
        return RideStatus.OnBoard(stopsLeft, alightStop.arrival, alert = stopsLeft <= 1 || near)
    }
}
