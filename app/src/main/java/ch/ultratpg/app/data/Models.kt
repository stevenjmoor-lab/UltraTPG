package ch.ultratpg.app.data

import java.time.Instant

data class Station(
    val id: String,
    val name: String,
    val lat: Double? = null,
    val lon: Double? = null,
    val distanceM: Int? = null,
    /** true = adresse ou lieu (pas d'id d'arrêt). */
    val isAddress: Boolean = false,
)

/** Type de véhicule, déduit du categoryCode de l'API. */
enum class Mode { BUS, TRAM, TRAIN, BOAT, CABLEWAY, OTHER;
    companion object {
        fun from(code: Int?, category: String?): Mode = when (code) {
            6 -> BUS
            9 -> TRAM
            0, 1, 2, 3, 5, 8 -> TRAIN
            4 -> BOAT
            7 -> CABLEWAY
            else -> when (category?.uppercase()) {
                "B", "BUS", "NFB", "EXB" -> BUS
                "T", "TRAM", "NFT" -> TRAM
                "BAT", "BAT_" -> BOAT
                "S", "SN", "R", "RE", "IR", "IC", "EC", "ICE", "TGV" -> TRAIN
                else -> OTHER
            }
        }
    }
}

data class Line(val label: String, val mode: Mode)

data class Departure(
    val line: Line,
    val destination: String,
    val scheduled: Instant,
    val expected: Instant,
    val delayMin: Int?,          // null = pas de temps réel pour ce départ
    val platform: String?,
    val cancelled: Boolean,
    val tripId: String?,
    val tripDate: String?,
    val stationId: String,
    val stationName: String,
) {
    val hasRealtime: Boolean get() = delayMin != null
}

data class TripStop(
    val stationId: String?,
    val name: String,
    val lat: Double?,
    val lon: Double?,
    val arrivalScheduled: Instant?,
    val arrivalExpected: Instant?,
    val departureScheduled: Instant?,
    val departureExpected: Instant?,
    val delayMin: Int?,
    val platform: String?,
) {
    /** Heure à laquelle le véhicule arrive à l'arrêt (prévision si dispo). */
    val arrival: Instant? get() = arrivalExpected ?: arrivalScheduled ?: departure
    /** Heure à laquelle le véhicule repart de l'arrêt (prévision si dispo). */
    val departure: Instant? get() = departureExpected ?: departureScheduled ?: arrivalExpected ?: arrivalScheduled
}

data class TripDetail(
    val line: Line,
    val destination: String,
    val stops: List<TripStop>,
    val cancelled: Boolean,
)

/**
 * Position estimée d'un véhicule sur sa course.
 * [lastStopIndex] = dernier arrêt atteint ; [fraction] = progression (0..1) vers l'arrêt suivant.
 */
data class VehicleEstimate(
    val lat: Double?,
    val lon: Double?,
    val lastStopIndex: Int,
    val fraction: Double,
    val atStop: Boolean,
    val state: State,
) {
    enum class State { NOT_STARTED, RUNNING, FINISHED }
}

sealed interface Leg {
    data class Walk(val minutes: Int, val toName: String?) : Leg
    data class Ride(
        val line: Line,
        val destination: String,
        val fromName: String,
        val fromStationId: String?,
        val departure: Instant,
        val departureScheduled: Instant,
        val toName: String,
        val arrival: Instant,
        val delayMin: Int?,
        val platform: String?,
        val tripId: String?,
        val tripDate: String?,
        val stopCount: Int,
    ) : Leg
}

data class Connection(
    val departure: Instant,
    val arrival: Instant,
    val legs: List<Leg>,
) {
    val durationMin: Long get() = (arrival.epochSecond - departure.epochSecond) / 60
    val rides: List<Leg.Ride> get() = legs.filterIsInstance<Leg.Ride>()
    val firstRide: Leg.Ride? get() = rides.firstOrNull()
    /** Minutes de marche avant de monter dans le premier véhicule. */
    val walkBeforeMin: Int get() = (legs.firstOrNull() as? Leg.Walk)?.minutes ?: 0
}
