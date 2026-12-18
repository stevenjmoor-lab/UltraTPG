package ch.ultratpg.app.data

import java.time.Instant

/**
 * Les positions GPS des véhicules ne sont pas publiques en Suisse.
 * On estime donc la position à partir des horaires en temps réel de chaque arrêt :
 * entre le départ de l'arrêt A et l'arrivée à l'arrêt B, on interpole linéairement.
 */
object TripEstimator {

    fun estimate(stops: List<TripStop>, now: Instant = Instant.now()): VehicleEstimate? {
        if (stops.isEmpty()) return null
        val first = stops.first()
        val firstDep = first.departure ?: return null
        if (now.isBefore(firstDep)) {
            return VehicleEstimate(first.lat, first.lon, 0, 0.0, atStop = true, state = VehicleEstimate.State.NOT_STARTED)
        }
        val last = stops.last()
        val lastArr = last.arrival
        if (lastArr != null && !now.isBefore(lastArr)) {
            return VehicleEstimate(last.lat, last.lon, stops.lastIndex, 0.0, atStop = true, state = VehicleEstimate.State.FINISHED)
        }
        for (i in stops.indices) {
            val stop = stops[i]
            val arr = stop.arrival
            val dep = stop.departure
            // À l'arrêt i (entre son arrivée et son départ)
            if (arr != null && dep != null && !now.isBefore(arr) && now.isBefore(dep)) {
                return VehicleEstimate(stop.lat, stop.lon, i, 0.0, atStop = true, state = VehicleEstimate.State.RUNNING)
            }
            // Entre l'arrêt i et l'arrêt i+1
            if (i < stops.lastIndex && dep != null) {
                val next = stops[i + 1]
                val nextArr = next.arrival ?: continue
                if (!now.isBefore(dep) && now.isBefore(nextArr)) {
                    val total = (nextArr.toEpochMilli() - dep.toEpochMilli()).coerceAtLeast(1)
                    val f = ((now.toEpochMilli() - dep.toEpochMilli()).toDouble() / total).coerceIn(0.0, 1.0)
                    val lat = interp(stop.lat, next.lat, f)
                    val lon = interp(stop.lon, next.lon, f)
                    return VehicleEstimate(lat, lon, i, f, atStop = false, state = VehicleEstimate.State.RUNNING)
                }
            }
        }
        return null
    }

    private fun interp(a: Double?, b: Double?, f: Double): Double? =
        if (a == null || b == null) a ?: b else a + (b - a) * f
}
