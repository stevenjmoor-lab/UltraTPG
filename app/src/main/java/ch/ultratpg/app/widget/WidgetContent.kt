package ch.ultratpg.app.widget

import ch.ultratpg.app.data.Departure
import ch.ultratpg.app.data.Line
import ch.ultratpg.app.data.TimeUtils
import ch.ultratpg.app.smart.Suggestion

/** [at] = heure de départ réelle : la ligne disparaît du widget une fois passée. */
data class WidgetRow(val line: Line?, val text: String, val delayMin: Int?, val time: String, val at: java.time.Instant? = null)

/** Ce qu'affiche le widget, indépendamment d'Android (testable). */
data class WidgetContent(
    val title: String,
    val subtitle: String,
    val rows: List<WidgetRow> = emptyList(),
    val empty: String? = null,
    /** Arrêt ouvert quand on touche les départs. */
    val stationId: String? = null,
    val stationName: String? = null,
    val canCycle: Boolean = false,
) {
    /** Sans les départs déjà partis à [now]. */
    fun withoutGone(now: java.time.Instant): WidgetContent {
        val kept = rows.filter { it.at == null || it.at.isAfter(now) }
        if (kept.size == rows.size) return this
        return copy(rows = kept, empty = empty ?: if (kept.isEmpty()) "Plus de départ affiché, touche ↻" else null)
    }

    /** Heure du premier départ affiché : c'est là qu'il faudra redessiner le widget. */
    fun firstDeparture(): java.time.Instant? = rows.mapNotNull { it.at }.minOrNull()

    companion object {
        fun forStation(
            name: String,
            id: String,
            departures: List<Departure>,
            index: Int,
            count: Int,
            updated: String,
            filtered: Boolean = false,
        ) = WidgetContent(
            title = ch.ultratpg.app.data.tidyStopName(name),
            subtitle = (if (count > 1) "⭐ ${index + 1}/$count · " else "") +
                (if (filtered) "directions choisies · " else "") +
                (if (updated.startsWith("hors ligne")) updated else "màj $updated"),
            rows = departures.filter { !it.cancelled }.map {
                WidgetRow(it.line, it.destination, it.delayMin, TimeUtils.hhmm(it.expected), it.expected)
            },
            empty = if (departures.isEmpty()) (if (filtered) "Aucun départ prévu dans ces directions" else "Aucun départ prévu") else null,
            stationId = id,
            stationName = name,
            canCycle = count > 1,
        )

        fun forSuggestion(s: Suggestion, updated: String) = WidgetContent(
            title = "${s.from.emoji} → ${s.to.emoji} ${s.to.name}",
            subtitle = "Trajet intelligent · màj $updated",
            rows = s.connections.map { c ->
                val r = c.firstRide
                WidgetRow(
                    line = r?.line,
                    text = (r?.fromName ?: "À pied") + " · arr. ${TimeUtils.hhmm(c.arrival)}",
                    delayMin = r?.delayMin,
                    time = TimeUtils.hhmm(r?.departure ?: c.departure),
                    at = r?.departure ?: c.departure,
                )
            },
            empty = if (s.connections.isEmpty()) "Aucune connexion trouvée" else null,
            stationId = s.connections.firstOrNull()?.firstRide?.fromStationId,
            stationName = s.connections.firstOrNull()?.firstRide?.fromName,
        )

        val NO_FAVORITES = WidgetContent(
            title = "Gebus",
            subtitle = "",
            empty = "Ajoute un arrêt en favori ⭐ dans l'app pour voir ses départs ici.",
        )
    }
}
