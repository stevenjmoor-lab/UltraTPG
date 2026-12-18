package ch.ultratpg.app

import ch.ultratpg.app.data.TransitRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Appelle la vraie API transport.opendata.ch. Lancer avec : ./gradlew test -Plive */
class LiveApiTest {
    private val repo = TransitRepository()

    @Before fun onlyWhenLive() = assumeTrue(System.getProperty("live") == "true")

    @Test fun genevaFlow() = runBlocking {
        val stations = repo.searchStations("Genève, Bel-Air")
        println("Recherche : ${stations.take(3)}")
        val belAir = stations.first()

        val deps = repo.departures(belAir.id)
        println("Départs de ${belAir.name} : ${deps.size}")
        deps.take(8).forEach { println("  ${it.line.label} (${it.line.mode}) → ${it.destination}  ${it.scheduled} prévu ${it.expected} retard=${it.delayMin} trip=${it.tripId}") }
        assertTrue(deps.isNotEmpty())

        val withTrip = deps.first { it.tripId != null }
        val trip = repo.trip(withTrip.tripId!!, withTrip.tripDate)
        println("Course ${trip?.line} → ${trip?.destination} : ${trip?.stops?.size} arrêts")
        trip?.stops?.take(4)?.forEach { println("  ${it.name} ${it.lat},${it.lon} arr=${it.arrival} dép=${it.departure} retard=${it.delayMin}") }
        assertTrue((trip?.stops?.size ?: 0) >= 2)

        val near = repo.stationsNear(46.2044, 6.1432)
        println("Proches : ${near.take(4)}")
        assertTrue(near.isNotEmpty())

        val conns = repo.connections(TransitRepository.coord(46.1983, 6.1423), TransitRepository.coord(46.2232, 6.1197))
        println("Itinéraires : ${conns.size}")
        conns.take(3).forEach { c -> println("  ${c.departure} → ${c.arrival} (${c.durationMin} min) ${c.legs}") }
        assertTrue(conns.isNotEmpty())
    }

    @Test fun addressSearch() = runBlocking {
        for (q in listOf("rue de lausanne 107", "plainpalais", "chemin des crêts")) {
            val res = repo.searchAnyLocation(q)
            println("« $q » → ${res.take(5).map { (if (it.isAddress) "📍" else "🚏") + it.name }}")
            assertTrue(res.isNotEmpty())
            // Le premier résultat doit être à Genève, et en français
            assertTrue(res.first().lat!! in 46.10..46.33)
            assertTrue(res.none { it.name.startsWith("Genf") })
        }
        // La vraie adresse doit passer devant les arrêts sans rapport
        assertTrue(repo.searchAnyLocation("chemin des crêts").first().name.contains("Crêts"))
        run {
        }
    }

    /** Fiche horaire : toute la journée, plusieurs appels enchaînés (Bel-Air = arrêt très chargé). */
    @Test fun timetableCoversWholeDay() = runBlocking {
        val date = java.time.LocalDate.now(ch.ultratpg.app.data.TimeUtils.ZONE).plusDays(1)
        val t0 = System.currentTimeMillis()
        val deps = repo.timetable("8587387", "12", date)
        val hours = deps.map { it.scheduled.atZone(ch.ultratpg.app.data.TimeUtils.ZONE).hour }
        println("Tram 12 à Bel-Air le $date : ${deps.size} passages en ${System.currentTimeMillis() - t0} ms, " +
            "premier ${deps.firstOrNull()?.scheduled}, dernier ${deps.lastOrNull()?.scheduled}, destinations ${deps.map { it.destination }.toSet()}")
        assertTrue("assez de passages", deps.size > 100)
        assertTrue("que la ligne 12", deps.all { it.line.label == "12" })
        assertTrue("tôt le matin", hours.contains(6))
        assertTrue("tard le soir", hours.contains(23) || hours.contains(0))
        assertTrue("pas de doublons", deps.distinctBy { it.destination to it.scheduled }.size == deps.size)
    }

    /** Le filtre de champs doit garder tout ce qu'on utilise (course, ligne, mode, temps réel). */
    @Test fun lightStationboardKeepsFields() = runBlocking {
        val deps = repo.departures("8587387")
        assertTrue(deps.isNotEmpty())
        assertTrue("trip id", deps.count { it.tripId != null } > deps.size / 2)
        assertTrue("mode", deps.any { it.line.mode == ch.ultratpg.app.data.Mode.TRAM })
        assertTrue("destination", deps.all { it.destination.isNotBlank() })
        println("Temps réel sur ${deps.count { it.hasRealtime }}/${deps.size} départs")
    }

    /** Sans réseau : les derniers départs et fiches horaires enregistrés restent disponibles. */
    @Test fun offlineFallback() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("offline").toFile()
        val online = TransitRepository(disk = ch.ultratpg.app.data.DiskCache(dir))
        val fresh = online.board("8587387")
        val date = java.time.LocalDate.now(ch.ultratpg.app.data.TimeUtils.ZONE).plusDays(1)
        val tt = online.timetable("8587907", "12", date) // Plainpalais
        assertTrue(!fresh.offline && fresh.departures.isNotEmpty() && tt.isNotEmpty())

        val noNet = object : ch.ultratpg.app.data.api.TransportApi {
            private fun fail(): Nothing = throw java.net.UnknownHostException("transport.opendata.ch")
            override suspend fun locationsByQuery(query: String, type: String) = fail()
            override suspend fun locationsNear(lat: Double, lon: Double, type: String) = fail()
            override suspend fun stationboard(id: String, limit: Int, showCancelled: Int, datetime: String?, fields: List<String>) = fail()
            override suspend fun trip(id: String, date: String?) = fail()
            override suspend fun connections(from: String, to: String, limit: Int, date: String?, time: String?, isArrivalTime: Int) = fail()
        }
        val offline = TransitRepository(noNet, ch.ultratpg.app.data.DiskCache(dir))
        val b = offline.board("8587387")
        println("Hors ligne : ${b.departures.size} départs enregistrés à ${b.fetchedAt}")
        assertTrue(b.offline && b.departures.isNotEmpty())
        assertTrue(offline.timetable("8587907", "12", date).size == tt.size)
        // Arrêt jamais consulté : l'erreur remonte normalement.
        assertTrue(runCatching { offline.board("8587057") }.isFailure)
    }
}
