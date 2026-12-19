package ch.ultratpg.app.data

import ch.ultratpg.app.data.api.ConnectionDto
import ch.ultratpg.app.data.api.JourneyDto
import ch.ultratpg.app.data.api.LocationDto
import ch.ultratpg.app.data.api.StopDto
import ch.ultratpg.app.data.api.TransportApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ch.ultratpg.app.data.api.StationboardResponse
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Départs d'un arrêt ; [offline] = réseau indisponible, données enregistrées à [fetchedAt]. */
data class Board(val departures: List<Departure>, val fetchedAt: Instant, val offline: Boolean)

@Serializable
private data class TimetableEntry(
    val line: String,
    val mode: String,
    val destination: String,
    val scheduled: Long,
    val tripId: String? = null,
    val tripDate: String? = null,
)

class TransitRepository(
    private val api: TransportApi = TransportApi.create(),
    private val disk: DiskCache = DiskCache(null),
) {

    // Petit cache mémoire : l'API est partagée par des milliers d'apps,
    // le temps réel ne change que toutes les 30 s.
    private data class Entry(val at: Long, val value: Any)
    private val cache = HashMap<String, Entry>()
    private val mutex = Mutex()

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cached(key: String, ttlMs: Long, force: Boolean, load: suspend () -> T): T {
        val now = System.currentTimeMillis()
        if (!force) {
            mutex.withLock { cache[key] }?.let { if (now - it.at < ttlMs) return it.value as T }
        }
        val value = load()
        mutex.withLock { cache[key] = Entry(now, value) }
        return value
    }

    suspend fun searchStations(query: String): List<Station> =
        cached("q:${query.lowercase(Locale.ROOT)}", 10 * 60_000L, false) {
            api.locationsByQuery(query).stations.mapNotNull { it.toStation() }
        }

    /**
     * Adresses + lieux (magasins, musées…) + arrêts, pour l'itinéraire et pour définir Maison / Travail.
     * Recherches en parallèle, fusionnées, Genève d'abord. Pour les lieux on cherche aussi
     * « … Genève », sinon « Manor » renvoie Saint-Gall, Thoune…
     */
    suspend fun searchAnyLocation(query: String): List<Station> =
        cached("a:${query.lowercase(Locale.ROOT)}", 10 * 60_000L, false) {
            coroutineScope {
                val addr = async { runCatching { api.locationsByQuery(query, type = "address").stations }.getOrNull() }
                val stop = async { runCatching { api.locationsByQuery(query, type = "station").stations }.getOrNull() }
                val poiGe = async {
                    if (normalize(query).contains("gen")) null
                    else runCatching { api.locationsByQuery("$query Genève", type = "poi").stations }.getOrNull()
                }
                val poi = async { runCatching { api.locationsByQuery(query, type = "poi").stations }.getOrNull() }
                val a = addr.await()
                val st = stop.await()
                val places = (poiGe.await().orEmpty() + poi.await().orEmpty())
                    .mapNotNull { it.toPlace(isAddress = true)?.copy(isPlace = true) }
                    .sortedByDescending { nearGeneva(it) }.distinctBy { it.name }
                    .take(5) // sinon les lieux noient les arrêts et les adresses
                if (a == null && st == null) {
                    // Les deux ont échoué : on relance une fois pour remonter la vraie erreur.
                    api.locationsByQuery(query, type = "address")
                }
                val addresses = a.orEmpty().mapNotNull { it.toPlace(isAddress = true) }
                val stations = st.orEmpty().mapNotNull { it.toPlace(isAddress = false) }
                // Un numéro dans la recherche = on cherche plutôt une adresse.
                val merged = if (query.any { it.isDigit() }) addresses + places + stations
                else places + stations + addresses
                // Genève d'abord, puis les noms qui contiennent le plus de mots recherchés.
                val words = normalize(query).split(' ').filter { it.length >= 2 }
                merged.sortedWith(
                    compareByDescending<Station> { nearGeneva(it) }
                        .thenByDescending { st -> val n = normalize(st.name); words.count { it in n } }
                ).distinctBy { "${it.name}|${"%.4f".format(Locale.ROOT, it.lat ?: 0.0)}|${"%.4f".format(Locale.ROOT, it.lon ?: 0.0)}" }
                    .take(20)
            }
        }

    private fun LocationDto.toPlace(isAddress: Boolean): Station? {
        val n = name ?: return null
        val c = coordinate ?: return null
        val lat = c.x ?: return null
        val lon = c.y ?: return null
        return Station(id = if (isAddress) "" else (id ?: ""), name = if (isAddress) frenchName(n) else tidyStopName(frenchName(n)), lat = lat, lon = lon, isAddress = isAddress)
    }

    /** L'API renvoie parfois les noms en allemand ("Genf, Rue de Lausanne 107"). */
    private fun frenchName(n: String) = n.replace(Regex("\\bGenf\\b"), "Genève")

    private fun normalize(t: String): String =
        java.text.Normalizer.normalize(t.lowercase(Locale.ROOT), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9 ]"), " ")

    private fun nearGeneva(s: Station): Boolean {
        val lat = s.lat ?: return false
        val lon = s.lon ?: return false
        // ~ canton de Genève et France voisine
        return lat in 46.10..46.33 && lon in 5.93..6.32
    }

    suspend fun stationsNear(lat: Double, lon: Double): List<Station> {
        // Arrondi ~100 m pour profiter du cache quand on bouge peu.
        val key = "n:%.3f,%.3f".format(Locale.ROOT, lat, lon)
        return cached(key, 5 * 60_000L, false) {
            api.locationsNear(lat, lon).stations.mapNotNull { it.toStation() }
        }
    }

    suspend fun departures(stationId: String, force: Boolean = false): List<Departure> =
        board(stationId, force).departures

    /**
     * Départs d'un arrêt. Sans réseau, reprend les derniers départs enregistrés sur le
     * téléphone (ceux qui ne sont pas encore passés) plutôt que d'échouer.
     */
    suspend fun board(stationId: String, force: Boolean = false): Board =
        cached("sb:$stationId", 30_000L, force) {
            val name = "sb_$stationId"
            try {
                val res = api.stationboard(stationId, limit = 50)
                disk.write(name, TransportApi.json.encodeToString(StationboardResponse.serializer(), res))
                Board(res.toDepartures(stationId), Instant.now(), offline = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val (at, text) = disk.read(name) ?: throw e
                val res = runCatching { TransportApi.json.decodeFromString(StationboardResponse.serializer(), text) }
                    .getOrNull() ?: throw e
                val left = res.toDepartures(stationId).filter { it.expected.isAfter(Instant.now().minusSeconds(30)) }
                if (left.isEmpty()) throw e
                Board(left, at, offline = true)
            }
        }

    private fun StationboardResponse.toDepartures(stationId: String): List<Departure> {
        val stationName = tidyStopName(station?.name ?: "")
        return stationboard.mapNotNull { it.toDeparture(stationId, stationName) }.sortedBy { it.expected }
    }

    /**
     * Fiche horaire : tous les passages d'une ligne à un arrêt pour une journée
     * (de 4 h au lendemain 3 h). L'API ne renvoie qu'environ 400 départs par appel
     * (≈ 3 h à Bel-Air) : on enchaîne les appels jusqu'à couvrir la journée.
     */
    suspend fun timetable(stationId: String, line: String, date: LocalDate, force: Boolean = false): List<Departure> =
        cached("tt:$stationId:$line:$date", 60 * 60_000L, force) {
            val name = "tt_${stationId}_${line}_$date"
            try {
                fetchTimetable(stationId, line, date).also { list ->
                    val entries = list.map { TimetableEntry(it.line.label, it.line.mode.name, it.destination, it.scheduled.epochSecond, it.tripId, it.tripDate) }
                    disk.write(name, TransportApi.json.encodeToString(ListSerializer(TimetableEntry.serializer()), entries))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Fiche déjà ouverte une fois : les horaires théoriques ne changent pas.
                val (_, text) = disk.read(name) ?: throw e
                runCatching { TransportApi.json.decodeFromString(ListSerializer(TimetableEntry.serializer()), text) }
                    .getOrNull()?.map {
                        val t = Instant.ofEpochSecond(it.scheduled)
                        Departure(Line(it.line, runCatching { Mode.valueOf(it.mode) }.getOrDefault(Mode.BUS)), it.destination,
                            t, t, null, null, false, it.tripId, it.tripDate, stationId, "")
                    } ?: throw e
            }
        }

    private suspend fun fetchTimetable(stationId: String, line: String, date: LocalDate): List<Departure> =
        run {
            val zone = TimeUtils.ZONE
            val end = date.plusDays(1).atTime(3, 0).atZone(zone).toInstant()
            var from = date.atTime(4, 0).atZone(zone).toInstant()
            val seen = HashSet<String>()
            val out = ArrayList<Departure>()
            repeat(12) {
                if (from >= end) return@repeat
                val dt = DATETIME.format(from.atZone(zone))
                val res = api.stationboard(stationId, limit = 400, showCancelled = 0, datetime = dt)
                val name = tidyStopName(res.station?.name ?: "")
                val all = res.stationboard.mapNotNull { it.toDeparture(stationId, name) }
                if (all.isEmpty()) return@run out.sortedBy { it.scheduled }
                all.filter { it.line.label == line && it.scheduled < end }
                    .forEach { if (seen.add("${it.destination}|${it.scheduled}")) out += it }
                val last = all.maxOf { it.scheduled }
                // Plus d'avancée possible (arrêt sans départ après) : on s'arrête.
                if (last <= from) return@run out.sortedBy { it.scheduled }
                from = last
            }
            out.sortedBy { it.scheduled }
        }

    suspend fun trip(tripId: String, date: String?, force: Boolean = false): TripDetail? =
        cached("trip:$tripId:$date", 30_000L, force) {
            val j = api.trip(tripId, date).trips.firstOrNull() ?: return@cached NoTrip
            TripDetail(
                line = j.line(),
                destination = tidyStopName(j.to ?: ""),
                stops = j.passList.map { it.toTripStop() },
                cancelled = j.cancelled == true,
            )
        }.let { it as? TripDetail }

    /**
     * [from] / [to] : nom ou id d'arrêt, adresse, ou "lat,lon".
     */
    suspend fun connections(
        from: String,
        to: String,
        at: Instant? = null,
        isArrival: Boolean = false,
        limit: Int = 5,
        force: Boolean = false,
    ): List<Connection> {
        val date = at?.let { DATE.format(it.atZone(TimeUtils.ZONE).toLocalDate()) }
        val time = at?.let { TIME.format(it.atZone(TimeUtils.ZONE).toLocalTime()) }
        return cached("c:$from>$to@$date $time/$isArrival", 30_000L, force) {
            api.connections(from, to, limit, date, time, if (isArrival) 1 else 0)
                .connections.mapNotNull { it.toConnection() }
                .let(::shortestFirst)
                .let(::shortWalkFirst)
                .let(::noUselessChanges)
        }
    }

    // ---- conversions -------------------------------------------------------

    private object NoTrip

    private fun LocationDto.toStation(): Station? {
        val id = id ?: return null
        val name = name ?: return null
        return Station(id, tidyStopName(name), coordinate?.x, coordinate?.y, distance?.toInt())
    }

    private fun JourneyDto.line(): Line {
        val mode = Mode.from(categoryCode, category)
        val label = number?.takeIf { it.isNotBlank() }
            ?: name?.removePrefix(category ?: "")?.trim()?.takeIf { it.isNotBlank() }
            ?: category ?: "?"
        return Line(label, mode)
    }

    private fun JourneyDto.toDeparture(stationId: String, stationName: String): Departure? {
        val s = stop ?: return null
        val scheduled = s.departureTimestamp?.let { Instant.ofEpochSecond(it) }
            ?: TimeUtils.parse(s.departure) ?: return null
        val expected = TimeUtils.parse(s.prognosis?.departure)
        val delay = when {
            expected != null -> ((expected.epochSecond - scheduled.epochSecond) / 60).toInt()
            else -> s.delay
        }
        return Departure(
            line = line(),
            destination = tidyStopName(to ?: ""),
            scheduled = scheduled,
            expected = expected ?: scheduled.plusSeconds(((s.delay ?: 0) * 60).toLong()),
            delayMin = delay,
            platform = s.prognosis?.platform ?: s.platform?.takeIf { it.isNotBlank() },
            cancelled = cancelled == true,
            tripId = trip?.id,
            tripDate = trip?.date,
            stationId = s.station?.id ?: stationId,
            stationName = s.station?.name?.let(::tidyStopName) ?: stationName,
        )
    }

    private fun StopDto.toTripStop(): TripStop {
        val arrS = arrivalTimestamp?.let { Instant.ofEpochSecond(it) } ?: TimeUtils.parse(arrival)
        val depS = departureTimestamp?.let { Instant.ofEpochSecond(it) } ?: TimeUtils.parse(departure)
        var arrE = TimeUtils.parse(prognosis?.arrival)
        var depE = TimeUtils.parse(prognosis?.departure)
        // Si seul "delay" est fourni, on l'applique aux horaires théoriques.
        if (arrE == null && depE == null && delay != null) {
            arrE = arrS?.plusSeconds(delay * 60L)
            depE = depS?.plusSeconds(delay * 60L)
        }
        val d = delay ?: depE?.let { e -> depS?.let { ((e.epochSecond - it.epochSecond) / 60).toInt() } }
            ?: arrE?.let { e -> arrS?.let { ((e.epochSecond - it.epochSecond) / 60).toInt() } }
        return TripStop(
            stationId = station?.id,
            name = station?.name?.let(::tidyStopName) ?: "?",
            lat = station?.coordinate?.x,
            lon = station?.coordinate?.y,
            arrivalScheduled = arrS,
            arrivalExpected = arrE,
            departureScheduled = depS,
            departureExpected = depE,
            delayMin = d,
            platform = prognosis?.platform ?: platform?.takeIf { it.isNotBlank() },
        )
    }

    private fun ConnectionDto.toConnection(): Connection? {
        val legs = sections.mapNotNull { sec ->
            val j = sec.journey
            if (j == null) {
                val minutes = ((sec.walk?.duration ?: 0) + 59) / 60
                // Une "marche" de 0 min entre deux quais n'apporte rien.
                if (minutes <= 0) null else Leg.Walk(
                    minutes,
                    sec.arrival?.station?.name?.let(::cleanName)?.let(::tidyStopName),
                    sec.arrival?.station?.coordinate?.x,
                    sec.arrival?.station?.coordinate?.y,
                )
            } else {
                val dep = sec.departure ?: return@mapNotNull null
                val arr = sec.arrival ?: return@mapNotNull null
                val depS = dep.departureTimestamp?.let { Instant.ofEpochSecond(it) }
                    ?: TimeUtils.parse(dep.departure) ?: return@mapNotNull null
                val depE = TimeUtils.parse(dep.prognosis?.departure)
                val arrS = arr.arrivalTimestamp?.let { Instant.ofEpochSecond(it) }
                    ?: TimeUtils.parse(arr.arrival) ?: return@mapNotNull null
                val arrE = TimeUtils.parse(arr.prognosis?.arrival)
                val delay = depE?.let { ((it.epochSecond - depS.epochSecond) / 60).toInt() } ?: dep.delay
                Leg.Ride(
                    line = j.line(),
                    destination = tidyStopName(j.to ?: ""),
                    fromName = tidyStopName(dep.station?.name ?: ""),
                    fromStationId = dep.station?.id,
                    departure = depE ?: depS.plusSeconds((dep.delay ?: 0) * 60L),
                    departureScheduled = depS,
                    toName = tidyStopName(arr.station?.name ?: ""),
                    arrival = arrE ?: arrS.plusSeconds((arr.delay ?: 0) * 60L),
                    delayMin = delay,
                    platform = dep.prognosis?.platform ?: dep.platform?.takeIf { it.isNotBlank() },
                    tripId = j.trip?.id,
                    tripDate = j.trip?.date,
                    stopCount = (j.passList.size - 1).coerceAtLeast(1),
                    toStationId = arr.station?.id,
                )
            }
        }
        val fromS = from?.departureTimestamp?.let { Instant.ofEpochSecond(it) } ?: TimeUtils.parse(from?.departure)
        val toS = to?.arrivalTimestamp?.let { Instant.ofEpochSecond(it) } ?: TimeUtils.parse(to?.arrival)
        val depart = TimeUtils.parse(from?.prognosis?.departure) ?: fromS ?: return null
        val arrive = TimeUtils.parse(to?.prognosis?.arrival) ?: toS ?: return null
        return Connection(depart, arrive, legs)
    }

    /** "Parc des Mayens 1b, 1209;1215;1216 Le Grand-Saconnex" → "Parc des Mayens 1b". */
    private fun cleanName(name: String): String =
        if (';' in name) name.substringBefore(',').trim() else name

    companion object {
        private val DATE: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
        private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        private val DATETIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

        fun coord(lat: Double, lon: Double): String = "%.6f,%.6f".format(Locale.ROOT, lat, lon)
    }
}

/** Marche maximale à chaque bout du trajet ou entre deux bus (minutes). */
const val MAX_WALK_TO_STOP_MIN = 9

/**
 * Sans les trajets qui ont une marche de plus de [maxMin] min (vers le premier arrêt, entre deux bus
 * ou à l'arrivée)… sauf si c'est le seul moyen : alors on les garde tous.
 */
internal fun shortWalkFirst(list: List<Connection>, maxMin: Int = MAX_WALK_TO_STOP_MIN): List<Connection> =
    list.filter { it.longestWalkMin <= maxMin }.ifEmpty { list }

/** Un changement de bus doit faire arriver au moins autant de minutes plus tôt. */
const val MIN_GAIN_PER_CHANGE_MIN = 5

/**
 * Sans les changements inutiles : un trajet avec plus de changements n'est gardé
 * que s'il fait arriver au moins [minGainMin] min plus tôt que TOUS les trajets
 * qui ont moins de changements.
 */
internal fun noUselessChanges(list: List<Connection>, minGainMin: Int = MIN_GAIN_PER_CHANGE_MIN): List<Connection> =
    list.filter { c ->
        list.none { o ->
            o.rides.isNotEmpty() && o.rides.size < c.rides.size &&
                o.arrival.epochSecond - c.arrival.epochSecond < minGainMin * 60L
        }
    }

/** Le trajet le plus court d'abord ; à durée égale, celui qui part le plus tôt. */
internal fun shortestFirst(list: List<Connection>): List<Connection> =
    list.sortedWith(compareBy<Connection> { it.durationMin }.thenBy { it.departure })
