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
}
