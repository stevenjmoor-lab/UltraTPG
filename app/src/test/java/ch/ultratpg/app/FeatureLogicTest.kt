package ch.ultratpg.app

import ch.ultratpg.app.data.Departure
import ch.ultratpg.app.data.Line
import ch.ultratpg.app.data.Mode
import ch.ultratpg.app.data.Station
import ch.ultratpg.app.data.TimeUtils
import ch.ultratpg.app.ui.nearby.NearbyStation
import ch.ultratpg.app.ui.nearby.groupByLine
import ch.ultratpg.app.ui.timetable.groupByHour
import ch.ultratpg.app.widget.WidgetRenderer
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class FeatureLogicTest {
    private val day = LocalDate.of(2026, 12, 18)
    private fun at(h: Int, m: Int, plusDay: Boolean = false) =
        (if (plusDay) day.plusDays(1) else day).atTime(LocalTime.of(h, m)).atZone(TimeUtils.ZONE).toInstant()

    private fun dep(line: String, dest: String, h: Int, m: Int, station: String = "s", plusDay: Boolean = false, mode: Mode = Mode.BUS) =
        Departure(Line(line, mode), dest, at(h, m, plusDay), at(h, m, plusDay), 0, null, false, "t$line$h$m", null, station, station)

    @Test fun linesUseNearestStopPerDirection() {
        val near = Station("a", "Proche", distanceM = 80)
        val far = Station("b", "Loin", distanceM = 400)
        val groups = groupByLine(listOf(
            NearbyStation(far, listOf(dep("12", "Bachet", 8, 1, "b"), dep("12", "Moillesulaz", 8, 2, "b"), dep("5", "Aéroport", 8, 3, "b"))),
            NearbyStation(near, listOf(dep("12", "Bachet", 8, 5, "a"), dep("12", "Bachet", 8, 12, "a"), dep("12", "Bachet", 8, 20, "a"), dep("12", "Bachet", 8, 30, "a"))),
        ))
        assertEquals(listOf("12", "5"), groups.map { it.line.label })
        val l12 = groups.first()
        val bachet = l12.directions.first { it.destination == "Bachet" }
        assertEquals("Proche", bachet.station.name)          // l'arrêt le plus proche gagne
        assertEquals(3, bachet.departures.size)              // 3 prochains passages max
        assertEquals("Loin", l12.directions.first { it.destination == "Moillesulaz" }.station.name)
    }

    @Test fun timetableKeepsAfterMidnightAtTheEnd() {
        val deps = listOf(dep("12", "X", 23, 50), dep("12", "X", 0, 20, plusDay = true), dep("12", "X", 5, 3), dep("12", "Y", 5, 33))
        val rows = groupByHour(deps, mapOf("Y" to "a"))
        assertEquals(listOf(5, 23, 0), rows.map { it.hour })
        assertEquals(listOf(null, "a"), rows.first().items.map { it.second })
    }

    @Test fun widgetRowsFitHeight() {
        assertEquals(1, WidgetRenderer.rowsFor(80))
        assertEquals(3, WidgetRenderer.rowsFor(150))
        assertEquals(5, WidgetRenderer.rowsFor(400))
    }
}
