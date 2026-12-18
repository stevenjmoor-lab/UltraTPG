package ch.ultratpg.app.ui.nearby

import ch.ultratpg.app.data.Departure
import ch.ultratpg.app.data.Line
import ch.ultratpg.app.data.Station

/** Une direction d'une ligne, servie depuis l'arrêt le plus proche. */
data class LineDirection(val destination: String, val station: Station, val departures: List<Departure>)

data class LineGroup(val line: Line, val directions: List<LineDirection>) {
    val distanceM: Int get() = directions.minOf { it.station.distanceM ?: Int.MAX_VALUE }
}

/**
 * Vue « Lignes proches » : pour chaque ligne et direction, l'arrêt le plus proche qui la dessert
 * et ses prochains passages. Lignes triées par distance puis par numéro.
 */
fun groupByLine(stations: List<NearbyStation>, perDirection: Int = 3): List<LineGroup> {
    val claimed = LinkedHashMap<Pair<String, String>, LineDirection>()
    stations.sortedBy { it.station.distanceM ?: Int.MAX_VALUE }.forEach { ns ->
        ns.departures.filter { !it.cancelled }
            .groupBy { it.line.label to it.destination }
            .forEach { (key, deps) ->
                if (key !in claimed) {
                    claimed[key] = LineDirection(key.second, ns.station, deps.sortedBy { it.expected }.take(perDirection))
                }
            }
    }
    val lineOf = stations.flatMap { it.departures }.associate { it.line.label to it.line }
    return claimed.entries.groupBy({ it.key.first }, { it.value })
        .map { (label, dirs) ->
            LineGroup(lineOf.getValue(label), dirs.sortedBy { it.departures.first().expected })
        }
        .sortedWith(
            compareBy<LineGroup> { it.distanceM / 150 } // ~même coin de rue = même groupe
                .thenBy { it.line.label.toIntOrNull() ?: Int.MAX_VALUE }
                .thenBy { it.line.label }
        )
}
