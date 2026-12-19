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
    /** true = magasin, musée, école… (un « lieu » de l'API, traité comme une adresse). */
    val isPlace: Boolean = false,
    /** Chaque quai physique (open data TPG). Vide = on n'a que le point central. */
    val quays: List<Quay> = emptyList(),
) {
    /** Où dessiner l'arrêt : chaque quai, ou à défaut le point central. */
    val points: List<Quay>
        get() = quays.ifEmpty { if (lat != null && lon != null) listOf(Quay(lat, lon)) else emptyList() }

    /** Le quai d'où part un départ (« quai E »), s'il est connu. */
    fun quayFor(platform: String?): Quay? = platform?.let { p -> quays.firstOrNull { p in it.letters } }
}

/** Un quai : sa position et les lettres de quai (A, B…) que donne l'horaire pour lui. */
data class Quay(val lat: Double, val lon: Double, val letters: List<String> = emptyList())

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
    /** [toLat]/[toLon] : où mène la marche (l'arrêt ou la destination), si l'API le donne. */
    data class Walk(val minutes: Int, val toName: String?, val toLat: Double? = null, val toLon: Double? = null) : Leg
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
        /** Id de l'arrêt où l'on descend (pour l'alerte de descente). */
        val toStationId: String? = null,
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
    /** La plus longue marche du trajet : avant, entre deux bus ou à l'arrivée. */
    val longestWalkMin: Int get() = legs.filterIsInstance<Leg.Walk>().maxOfOrNull { it.minutes } ?: 0
}

/**
 * « Bernex, Bernex-Mairie » → « Bernex, Mairie » : l'API répète souvent la commune
 * devant le nom de l'arrêt. On garde « Chavannes-des-Bois, Chavannes-des-Bois » tel quel.
 */
fun tidyStopName(name: String): String {
    // L'API écrit parfois « Genève,Conservatoire populaire » sans espace.
    val t = tidyCommune(name.replace(Regex(",(?=\\S)"), ", "))
    // Dans Genève-ville, la commune n'apporte rien (« Genève, Plainpalais » → « Plainpalais »),
    // comme sur les écrans TPG. Les autres communes restent : « Carouge GE, Marché ».
    return if (t.startsWith("Genève, ")) t.removePrefix("Genève, ").replaceFirstChar { it.uppercase() } else t
}

private fun tidyCommune(name: String): String {
    val comma = name.indexOf(", ")
    if (comma <= 0) return name
    val city = name.substring(0, comma)
    val rest = name.substring(comma + 2)
    if (rest.length <= city.length + 1 || !rest.startsWith(city, ignoreCase = true)) return name
    val sep = rest[city.length]
    if (sep != '-' && sep != ' ') return name
    val tail = rest.substring(city.length + 1).trimStart('-', ' ')
    return if (tail.isEmpty()) name else "$city, $tail"
}
