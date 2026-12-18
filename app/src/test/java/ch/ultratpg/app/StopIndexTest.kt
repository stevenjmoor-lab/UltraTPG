package ch.ultratpg.app

import androidx.test.core.app.ApplicationProvider
import ch.ultratpg.app.data.StopIndex
import ch.ultratpg.app.location.LatLon
import ch.ultratpg.app.location.LocationHelper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = TestApp::class)
class StopIndexTest {
    private val index = StopIndex(ApplicationProvider.getApplicationContext())

    @Test fun loadsAllStops() = runBlocking {
        val all = index.all()
        println("${all.size} arrêts embarqués")
        assertTrue(all.size > 700)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        // Tous dans la région genevoise
        assertTrue(all.all { it.lat!! in 46.0..46.5 && it.lon!! in 5.8..6.5 })
    }

    @Test fun nearestIsCorrect() = runBlocking {
        val near = index.nearest(LatLon(46.2044, 6.1432), n = 3)
        println("Proches de Bel-Air : ${near.map { "${it.name} (${it.distanceM} m)" }}")
        assertEquals("8587387", near.first().id)
        assertTrue(index.nearest(LatLon(47.37, 8.54)).isEmpty()) // Zurich : rien
    }

    @Test fun quaysFromOpenStreetMap() = runBlocking {
        val all = index.all()
        val rive = all.first { it.id == "8587061" }
        println("Rive : ${rive.quays.size} quais")
        assertTrue(rive.quays.size >= 8)
        // Chaque quai reste près de son arrêt.
        assertTrue(rive.quays.all { LocationHelper.distanceM(LatLon(rive.lat!!, rive.lon!!), LatLon(it.lat, it.lon)) < 400 })
        assertTrue(all.count { it.quays.isNotEmpty() } > 700)
        // La distance compte jusqu'au quai le plus proche, pas jusqu'au centre de l'arrêt.
        val q = rive.quays.maxBy { LocationHelper.distanceM(LatLon(rive.lat!!, rive.lon!!), LatLon(it.lat, it.lon)) }
        val atQuay = index.nearest(LatLon(q.lat, q.lon), n = 20).first { it.id == rive.id }
        assertTrue("à ${atQuay.distanceM} m", atQuay.distanceM!! <= 2)
    }

    @Test fun quayLettersPointToTheRightQuay() = runBlocking {
        val plainpalais = index.byId("8587907")!!
        // Quai F = tram 1 (PLPA04), quai C = bus 17 (PLPA08) : deux quais différents.
        val f = plainpalais.quayFor("F")!!
        val c = plainpalais.quayFor("C")!!
        assertTrue(f != c)
        assertEquals(46.19, f.lat, 0.02)
        assertEquals(null, plainpalais.quayFor("Z"))
        val withLetters = index.all().sumOf { s -> s.quays.count { it.letters.isNotEmpty() } }
        println("$withLetters quais avec leur lettre")
        assertTrue(withLetters > 1500)
    }

    @Test fun boundsOfCityCenter() = runBlocking {
        val visible = index.inBounds(46.195, 6.130, 46.215, 6.160)
        println("${visible.size} arrêts dans le centre-ville")
        assertTrue(visible.size > 30)
    }

    /** Les ids embarqués doivent être ceux de l'API (départs + coordonnées proches). */
    @Test fun idsMatchLiveApi() = runBlocking {
        assumeTrue(System.getProperty("live") == "true")
        val sample = index.all().shuffled(java.util.Random(42)).take(12)
        var withDepartures = 0
        for (s in sample) {
            val res = AppGraph.repository.searchStations(s.name).firstOrNull { it.id == s.id }
            val deps = runCatching { AppGraph.repository.departures(s.id) }.getOrDefault(emptyList())
            if (deps.isNotEmpty()) withDepartures++
            val d = res?.let { LocationHelper.distanceM(LatLon(it.lat!!, it.lon!!), LatLon(s.lat!!, s.lon!!)).toInt() }
            println("  ${s.id} ${s.name} : ${deps.size} départs, écart API ${d ?: "?"} m")
        }
        assertTrue(withDepartures >= 10)
    }
}
