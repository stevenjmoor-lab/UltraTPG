package ch.ultratpg.app.smart

import ch.ultratpg.app.data.Connection
import ch.ultratpg.app.data.TimeUtils
import ch.ultratpg.app.data.TransitRepository
import ch.ultratpg.app.data.prefs.Place
import ch.ultratpg.app.data.prefs.SmartTrip
import ch.ultratpg.app.location.LatLon
import ch.ultratpg.app.location.LocationHelper
import java.time.Instant
import java.time.ZonedDateTime

data class Suggestion(
    val trip: SmartTrip,
    val from: Place,
    val to: Place,
    val connections: List<Connection>,
    /** true si la position a confirmé que tu es au lieu de départ. */
    val locationConfirmed: Boolean,
)

/**
 * La logique des trajets intelligents, partagée par la notification (arrière-plan)
 * et la carte « Suggestion » de l'onglet Favoris.
 */
object SmartTripEngine {

    /** Trajets dont la plage horaire est en cours maintenant. */
    fun activeTrips(trips: List<SmartTrip>, now: ZonedDateTime = ZonedDateTime.now(TimeUtils.ZONE)) =
        trips.filter { it.isActive(now.toLocalDate(), now.toLocalTime()) }

    /**
     * Garde les trajets qui correspondent à ta position.
     * - position connue : il faut être dans le rayon du lieu de départ ;
     * - position inconnue (permission refusée, GPS coupé) : on se fie à l'horaire seul.
     */
    fun matchLocation(trips: List<SmartTrip>, places: Map<String, Place>, here: LatLon?): List<Pair<SmartTrip, Boolean>> =
        trips.mapNotNull { trip ->
            val from = places[trip.fromPlaceId] ?: return@mapNotNull null
            when {
                !trip.checkLocation -> trip to false
                here == null -> trip to false
                LocationHelper.distanceM(here, LatLon(from.lat, from.lon)) <= from.radiusM -> trip to true
                else -> null
            }
        }

    suspend fun buildSuggestion(
        repo: TransitRepository,
        trip: SmartTrip,
        places: Map<String, Place>,
        locationConfirmed: Boolean,
        force: Boolean,
    ): Suggestion? {
        val from = places[trip.fromPlaceId] ?: return null
        val to = places[trip.toPlaceId] ?: return null
        val connections = repo.connections(
            from = TransitRepository.coord(from.lat, from.lon),
            to = TransitRepository.coord(to.lat, to.lon),
            limit = 4,
            force = force,
        ).filter { it.departure.isAfter(Instant.now().minusSeconds(60)) }
        return Suggestion(trip, from, to, connections.take(3), locationConfirmed)
    }
}
