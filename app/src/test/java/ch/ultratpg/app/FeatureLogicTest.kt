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

    @Test fun widgetDropsGoneDepartures() {
        val t = java.time.Instant.parse("2026-12-18T15:17:00Z")
        fun row(min: Long) = ch.ultratpg.app.widget.WidgetRow(null, "Vernier", 0, "", t.plusSeconds(min * 60))
        val c = ch.ultratpg.app.widget.WidgetContent("Champel", "", rows = listOf(row(-11), row(-2), row(6), row(13)))
        val shown = c.withoutGone(t)
        assertEquals(2, shown.rows.size)
        assertEquals(t.plusSeconds(360), shown.firstDeparture())
        // Tout est parti : un message plutôt qu'un widget vide.
        val none = c.withoutGone(t.plusSeconds(3600))
        assertEquals(0, none.rows.size)
        org.junit.Assert.assertNotNull(none.empty)
    }

    @Test fun widgetRowsFitHeight() {
        assertEquals(1, WidgetRenderer.rowsFor(80))
        assertEquals(2, WidgetRenderer.rowsFor(150))
        assertEquals(4, WidgetRenderer.rowsFor(210))
        assertEquals(5, WidgetRenderer.rowsFor(400))
    }
}

class LineColorsTest {
    @Test fun officialTpgColors() {
        val c12 = ch.ultratpg.app.ui.components.lineColors(Line("12", Mode.TRAM))
        assertEquals(0xFFF5A300, c12.bg); assertEquals(0xFF000000, c12.fg)   // tram 12 orange, texte noir
        assertEquals(0xFF5A1E82, ch.ultratpg.app.ui.components.lineColors(Line("14", Mode.TRAM)).bg)
        assertEquals(ch.ultratpg.app.ui.theme.LineColors.TPG_ORANGE, ch.ultratpg.app.ui.components.lineColors(Line("999", Mode.BUS)))
        assertEquals(ch.ultratpg.app.ui.theme.LineColors.OTHER, ch.ultratpg.app.ui.components.lineColors(Line("L2", Mode.TRAIN)))
    }
}

class DynamicWidgetTest {
    private val m = ch.ultratpg.app.widget.WidgetConfig("a", "Maison")
    private val e = ch.ultratpg.app.widget.WidgetConfig("b", "Travail")
    private fun at(h: Int, min: Int) = java.time.ZonedDateTime.of(2026, 12, 18, h, min, 0, 0, TimeUtils.ZONE)

    @Test fun switchesAtChosenTime() {
        val c = ch.ultratpg.app.widget.DynamicConfig(m, e, switchMin = 12 * 60)
        assertEquals(true, c.isMorning(at(7, 30)))
        assertEquals(true, c.isMorning(at(11, 59)))
        assertEquals(false, c.isMorning(at(12, 0)))
        assertEquals(false, c.isMorning(at(23, 30)))
        assertEquals(at(12, 0), c.nextSwitch(at(7, 30)))
        assertEquals(at(0, 0).plusDays(1), c.nextSwitch(at(17, 0)))   // retour au matin à minuit
    }

    @Test fun farStopsRemovedUnlessOnlyWay() {
        val t0 = java.time.Instant.parse("2026-12-18T17:00:00Z")
        val line = ch.ultratpg.app.data.Line("22", ch.ultratpg.app.data.Mode.BUS)
        fun c(walk: Int) = ch.ultratpg.app.data.Connection(
            t0, t0.plusSeconds(1500),
            listOf(
                ch.ultratpg.app.data.Leg.Walk(walk, "Les Ouches"),
                ch.ultratpg.app.data.Leg.Ride(line, "Nations", "Les Ouches", "1", t0, t0, "Nations", t0.plusSeconds(1200), 0, "A", null, null, 5),
            ),
        )
        val shortWalk = ch.ultratpg.app.data.shortWalkFirst(listOf(c(10), c(4), c(9), c(12)))
        org.junit.Assert.assertEquals(listOf(4, 9), shortWalk.map { it.walkBeforeMin })
        // Que des arrêts loin : c'est le seul moyen, on garde tout.
        org.junit.Assert.assertEquals(2, ch.ultratpg.app.data.shortWalkFirst(listOf(c(10), c(15))).size)
        // Même bus, mais descendre tôt et marcher 18 min à l'arrivée : retiré.
        val ride = ch.ultratpg.app.data.Leg.Ride(line, "Nations", "Les Ouches", "1", t0, t0, "Nations", t0.plusSeconds(1200), 0, "A", null, null, 5)
        val farEnd = ch.ultratpg.app.data.Connection(t0, t0.plusSeconds(1380), listOf(ch.ultratpg.app.data.Leg.Walk(3, "A"), ride, ch.ultratpg.app.data.Leg.Walk(18, null)))
        val nearEnd = ch.ultratpg.app.data.Connection(t0, t0.plusSeconds(1560), listOf(ch.ultratpg.app.data.Leg.Walk(3, "A"), ride, ch.ultratpg.app.data.Leg.Walk(3, null)))
        org.junit.Assert.assertEquals(listOf(nearEnd), ch.ultratpg.app.data.shortWalkFirst(listOf(farEnd, nearEnd)))
    }

    @Test fun changeMustSaveFiveMinutes() {
        val t0 = java.time.Instant.parse("2026-12-18T17:00:00Z")
        fun ride(n: String) = ch.ultratpg.app.data.Leg.Ride(
            ch.ultratpg.app.data.Line(n, ch.ultratpg.app.data.Mode.BUS), "X", "A", "1", t0, t0, "B", t0, 0, null, null, null, 3,
        )
        fun c(arrMin: Long, vararg lines: String) =
            ch.ultratpg.app.data.Connection(t0, t0.plusSeconds(arrMin * 60), lines.map { ride(it) })
        val direct = c(30, "22")
        val change3 = c(27, "18", "10")   // 3 min de gagnées : inutile
        val change8 = c(22, "15", "14")   // 8 min de gagnées : on garde
        val kept = ch.ultratpg.app.data.noUselessChanges(listOf(direct, change3, change8))
        org.junit.Assert.assertEquals(listOf(direct, change8), kept)
        // Pas de trajet direct : les changements restent.
        org.junit.Assert.assertEquals(2, ch.ultratpg.app.data.noUselessChanges(listOf(change3, change8)).size)
    }

    @Test fun connectionsShortestFirst() {
        val t0 = java.time.Instant.parse("2026-12-18T07:00:00Z")
        fun c(depMin: Long, durMin: Long) = ch.ultratpg.app.data.Connection(
            t0.plusSeconds(depMin * 60), t0.plusSeconds((depMin + durMin) * 60), emptyList(),
        )
        val sorted = ch.ultratpg.app.data.shortestFirst(listOf(c(0, 30), c(5, 18), c(10, 18), c(2, 25)))
        org.junit.Assert.assertEquals(listOf(18L, 18L, 25L, 30L), sorted.map { it.durationMin })
        org.junit.Assert.assertEquals(t0.plusSeconds(300), sorted.first().departure)
    }

    @Test fun stopNamesWithoutRepeatedCity() {
        val t: (String) -> String = { ch.ultratpg.app.data.tidyStopName(it) }
        org.junit.Assert.assertEquals("Champel-Gare/Hôpital", t("Genève, Genève-Champel-Gare/Hôpital"))
        org.junit.Assert.assertEquals("Bernex, P+R", t("Bernex, Bernex-P+R"))
        org.junit.Assert.assertEquals("Carouge, Marché", t("Carouge, Carouge-Marché"))
        org.junit.Assert.assertEquals("Plainpalais", t("Genève, Plainpalais"))
        org.junit.Assert.assertEquals("Genève", t("Genève"))
        org.junit.Assert.assertEquals("Conservatoire populaire", t("Genève,Conservatoire populaire"))
        org.junit.Assert.assertEquals("Carouge GE, Marché", t("Carouge GE, Marché"))
        org.junit.Assert.assertEquals("Chavannes-des-Bois, Chavannes-des-Bois", t("Chavannes-des-Bois, Chavannes-des-Bois"))
        // Le nom commence comme la commune sans la répéter : seul « Genève, » tombe.
        org.junit.Assert.assertEquals("Genèvrier", t("Genève, Genèvrier"))
        org.junit.Assert.assertEquals("Cornavin", t("Cornavin"))
    }

    @Test fun alightAlertOneStopBefore() {
        val t0 = java.time.Instant.parse("2026-12-18T20:00:00Z")
        // 5 arrêts, 2 min entre chaque, 30 s d'arrêt.
        val stops = (0..4).map { i ->
            val arr = t0.plusSeconds(i * 120L)
            ch.ultratpg.app.data.TripStop("s$i", "Genève, Arrêt $i", 46.2 + i * 0.002, 6.14, arr, null, arr.plusSeconds(30), null, 0, "A")
        }
        fun at(sec: Long) = ch.ultratpg.app.journey.JourneyLogic.status(stops, 1, 4, t0.plusSeconds(sec))
        // Avant que le bus arrive à mon arrêt (n° 1) : j'attends.
        org.junit.Assert.assertTrue(at(60) is ch.ultratpg.app.journey.RideStatus.Waiting)
        // Entre l'arrêt 1 et 2 : 3 arrêts restants, pas d'alerte.
        val mid = at(200) as ch.ultratpg.app.journey.RideStatus.OnBoard
        org.junit.Assert.assertEquals(3, mid.stopsLeft)
        org.junit.Assert.assertFalse(mid.alert)
        // Parti de l'arrêt 3 : le prochain, c'est le mien → alerte.
        val soon = at(400) as ch.ultratpg.app.journey.RideStatus.OnBoard
        org.junit.Assert.assertEquals(1, soon.stopsLeft)
        org.junit.Assert.assertTrue(soon.alert)
        // Arrivé.
        org.junit.Assert.assertEquals(ch.ultratpg.app.journey.RideStatus.Arrived, at(490))
        // GPS à côté de l'arrêt de descente : alerte même si l'horaire dit 3 arrêts.
        val near = ch.ultratpg.app.journey.JourneyLogic.status(stops, 1, 4, t0.plusSeconds(200), ch.ultratpg.app.location.LatLon(46.208, 6.14))
        org.junit.Assert.assertTrue((near as ch.ultratpg.app.journey.RideStatus.OnBoard).alert)
    }

    @Test fun startOnlyNearTheStopOrTheBus() {
        val L = ch.ultratpg.app.journey.JourneyLogic
        val now = java.time.Instant.parse("2026-12-21T08:00:00Z")
        val stop = ch.ultratpg.app.location.LatLon(46.2100, 6.1400)
        val near = ch.ultratpg.app.location.LatLon(46.2130, 6.1400)   // ~330 m
        val far = ch.ultratpg.app.location.LatLon(46.2500, 6.1400)    // ~4.4 km
        // Bus déjà parti : bloqué, même sans GPS.
        org.junit.Assert.assertNotNull(L.startProblem(now.minusSeconds(180), "Lyon", now, null, stop))
        // Près de l'arrêt, bus dans 8 min : OK.
        org.junit.Assert.assertNull(L.startProblem(now.plusSeconds(480), "Lyon", now, near, stop))
        // À l'autre bout de la carte : bloqué.
        org.junit.Assert.assertTrue(L.startProblem(now.plusSeconds(480), "Lyon", now, far, stop)!!.contains("trop loin"))
        // Déjà dans le bus (le bus est à côté de moi) : OK.
        org.junit.Assert.assertNull(L.startProblem(null, null, now, far, null, bus = far))
        // 330 m (~4 min) avec le bus dans 2 min : ça passe en pressant le pas. 890 m en 1 min : non.
        val k = ch.ultratpg.app.location.LatLon(46.2130, 6.1400)
        org.junit.Assert.assertNull(L.startProblem(now.plusSeconds(120), "Lyon", now, k, stop))
        val k2 = ch.ultratpg.app.location.LatLon(46.2180, 6.1400)   // ~890 m, ~11 min
        org.junit.Assert.assertNotNull(L.startProblem(now.plusSeconds(60), "Lyon", now, k2, stop))
        // Pas de GPS : on ne bloque pas un bus à venir.
        org.junit.Assert.assertNull(L.startProblem(now.plusSeconds(600), "Lyon", now, null, stop))
    }
}
