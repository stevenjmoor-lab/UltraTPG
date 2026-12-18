package ch.ultratpg.app.data

import android.content.Context
import ch.ultratpg.app.location.LatLon
import ch.ultratpg.app.location.LocationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Tous les arrêts du réseau TPG, embarqués dans l'app (assets/tpg_stops.json,
 * généré depuis l'open data TPG par tools/build_stops.py).
 * → la carte affiche TOUS les arrêts, instantanément et sans réseau.
 */
class StopIndex(private val context: Context) {
    private var stops: List<Station>? = null
    private val mutex = Mutex()

    suspend fun all(): List<Station> = mutex.withLock {
        stops ?: withContext(Dispatchers.IO) {
            val text = context.assets.open("tpg_stops.json").bufferedReader().use { it.readText() }
            val quays = loadQuays()
            Json.parseToJsonElement(text).jsonArray.map { e ->
                val a = e as JsonArray
                val id = a[0].jsonPrimitive.content
                Station(
                    id = id,
                    name = tidyStopName(a[1].jsonPrimitive.content),
                    lat = a[2].jsonPrimitive.double,
                    lon = a[3].jsonPrimitive.double,
                    quays = quays[id].orEmpty(),
                )
            }
        }.also { stops = it }
    }

    /** assets/tpg_quays.json (tools/build_quays.py) : les quais de chaque arrêt et leurs lettres. */
    private fun loadQuays(): Map<String, List<Quay>> = runCatching {
        val text = context.assets.open("tpg_quays.json").bufferedReader().use { it.readText() }
        Json.parseToJsonElement(text).jsonObject.mapValues { (_, v) ->
            v.jsonArray.map { p ->
                val a = p.jsonArray
                val letters = a.getOrNull(2)?.jsonPrimitive?.content.orEmpty().split('|').filter { it.isNotBlank() }
                Quay(a[0].jsonPrimitive.double, a[1].jsonPrimitive.double, letters)
            }
        }
    }.getOrDefault(emptyMap())

    /** Arrêts dont au moins un quai est dans le rectangle. */
    suspend fun inBounds(south: Double, west: Double, north: Double, east: Double): List<Station> =
        all().filter { s -> s.points.any { it.lat in south..north && it.lon in west..east } }

    /** Les [n] arrêts les plus proches, à moins de [maxM] mètres (jusqu'à leur quai le plus proche). */
    suspend fun nearest(here: LatLon, n: Int = 8, maxM: Int = 1500): List<Station> =
        all().asSequence()
            .map { s -> s to distanceTo(here, s) }
            .filter { it.second <= maxM }
            .sortedBy { it.second }
            .take(n)
            .map { (s, d) -> s.copy(distanceM = d.toInt()) }
            .toList()

    suspend fun byId(id: String): Station? = all().firstOrNull { it.id == id }

    companion object {
        fun distanceTo(here: LatLon, s: Station): Double =
            s.points.minOfOrNull { LocationHelper.distanceM(here, LatLon(it.lat, it.lon)) } ?: Double.MAX_VALUE
    }
}
