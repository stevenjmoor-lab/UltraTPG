package ch.ultratpg.app

import ch.ultratpg.app.data.TimeUtils
import ch.ultratpg.app.data.TripEstimator
import ch.ultratpg.app.data.TripStop
import ch.ultratpg.app.data.VehicleEstimate
import ch.ultratpg.app.data.prefs.Place
import ch.ultratpg.app.data.prefs.SmartTrip
import ch.ultratpg.app.location.LatLon
import ch.ultratpg.app.smart.SmartTripEngine
import ch.ultratpg.app.smart.SmartTripScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

class LogicTest {

    private val t0 = Instant.parse("2026-12-18T07:00:00Z")
    private fun stop(name: String, lat: Double, arr: Long?, dep: Long?) = TripStop(
        stationId = name, name = name, lat = lat, lon = 6.0,
        arrivalScheduled = arr?.let { t0.plusSeconds(it * 60) }, arrivalExpected = null,
        departureScheduled = dep?.let { t0.plusSeconds(it * 60) }, departureExpected = null,
        delayMin = 0, platform = null,
    )
    // A (dép 0') → B (arr 4', dép 5') → C (arr 10')
    private val stops = listOf(stop("A", 46.0, null, 0), stop("B", 46.1, 4, 5), stop("C", 46.2, 10, null))

    @Test fun estimate_beforeStart() {
        val e = TripEstimator.estimate(stops, t0.minusSeconds(60))!!
        assertEquals(VehicleEstimate.State.NOT_STARTED, e.state)
    }

    @Test fun estimate_betweenStops_interpolates() {
        val e = TripEstimator.estimate(stops, t0.plusSeconds(120))!! // 2' : mi-chemin A→B
        assertEquals(VehicleEstimate.State.RUNNING, e.state)
        assertEquals(0, e.lastStopIndex)
        assertEquals(0.5, e.fraction, 0.01)
        assertEquals(46.05, e.lat!!, 0.001)
    }

    @Test fun estimate_atStop() {
        val e = TripEstimator.estimate(stops, t0.plusSeconds(270))!! // 4'30 : à l'arrêt B
        assertTrue(e.atStop)
        assertEquals(1, e.lastStopIndex)
    }

    @Test fun estimate_finished() {
        val e = TripEstimator.estimate(stops, t0.plusSeconds(11 * 60))!!
        assertEquals(VehicleEstimate.State.FINISHED, e.state)
    }

    @Test fun parse_bothOffsetFormats() {
        assertEquals(TimeUtils.parse("2026-12-18T08:00:00+01:00"), TimeUtils.parse("2026-12-18T08:00:00+0100"))
        assertNull(TimeUtils.parse("n'importe quoi"))
    }

    private val home = Place(id = "home", name = "Maison", lat = 46.2000, lon = 6.1400, radiusM = 300)
    private val work = Place(id = "work", name = "Travail", lat = 46.2300, lon = 6.1100)
    private val morning = SmartTrip(id = "m", fromPlaceId = "home", toPlaceId = "work", startMin = 7 * 60, endMin = 8 * 60 + 30)

    @Test fun trip_activeOnlyInWindowOnWeekdays() {
        val friday = LocalDate.of(2026, 12, 18)
        val saturday = LocalDate.of(2026, 12, 19)
        assertTrue(morning.isActive(friday, LocalTime.of(7, 0)))
        assertTrue(morning.isActive(friday, LocalTime.of(8, 29)))
        assertTrue(!morning.isActive(friday, LocalTime.of(8, 30)))
        assertTrue(!morning.isActive(friday, LocalTime.of(6, 59)))
        assertTrue(!morning.isActive(saturday, LocalTime.of(7, 30)))
        assertTrue(!morning.copy(enabled = false).isActive(friday, LocalTime.of(7, 30)))
    }

    @Test fun location_matching() {
        val places = mapOf("home" to home, "work" to work)
        // À 100 m de la maison → match, position confirmée
        val near = SmartTripEngine.matchLocation(listOf(morning), places, LatLon(46.2009, 6.1400))
        assertEquals(listOf(morning to true), near)
        // Au travail → pas de notif « Maison → Travail »
        assertTrue(SmartTripEngine.matchLocation(listOf(morning), places, LatLon(46.2300, 6.1100)).isEmpty())
        // Position inconnue → on se fie à l'horaire
        assertEquals(listOf(morning to false), SmartTripEngine.matchLocation(listOf(morning), places, null))
        // Vérification désactivée → toujours, même ailleurs
        val noCheck = morning.copy(checkLocation = false)
        assertEquals(listOf(noCheck to false), SmartTripEngine.matchLocation(listOf(noCheck), places, LatLon(46.23, 6.11)))
    }

    @Test fun scheduler_nextStart() {
        val z = TimeUtils.ZONE
        // Vendredi 9h → prochain départ lundi 7h
        val fri9 = ZonedDateTime.of(2026, 12, 18, 9, 0, 0, 0, z)
        assertEquals(ZonedDateTime.of(2026, 12, 21, 7, 0, 0, 0, z), SmartTripScheduler.nextStart(listOf(morning), fri9))
        // Vendredi 6h → aujourd'hui 7h
        val fri6 = ZonedDateTime.of(2026, 12, 18, 6, 0, 0, 0, z)
        assertEquals(ZonedDateTime.of(2026, 12, 18, 7, 0, 0, 0, z), SmartTripScheduler.nextStart(listOf(morning), fri6))
        assertNull(SmartTripScheduler.nextStart(listOf(morning.copy(enabled = false)), fri6))
        assertNotNull(SmartTripScheduler.nextStart(listOf(morning, morning.copy(id = "x", startMin = 17 * 60)), fri9))
    }
}
