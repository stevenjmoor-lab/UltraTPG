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
            Json.parseToJsonElement(text).jsonArray.map { e ->
                val a = e as JsonArray
                Station(
                    id = a[0].jsonPrimitive.content,
                    name = tidyStopName(a[1].jsonPrimitive.content),
                    lat = a[2].jsonPrimitive.double,
                    lon = a[3].jsonPrimitive.double,
                )
            }
        }.also { stops = it }
    }

    suspend fun inBounds(south: Double, west: Double, north: Double, east: Double): List<Station> =
        all().filter { s -> s.lat!! in south..north && s.lon!! in west..east }

    /** Les [n] arrêts les plus proches, à moins de [maxM] mètres. */
    suspend fun nearest(here: LatLon, n: Int = 8, maxM: Int = 1500): List<Station> =
        all().asSequence()
            .map { s -> s to LocationHelper.distanceM(here, LatLon(s.lat!!, s.lon!!)) }
            .filter { it.second <= maxM }
            .sortedBy { it.second }
            .take(n)
            .map { (s, d) -> s.copy(distanceM = d.toInt()) }
            .toList()
}
