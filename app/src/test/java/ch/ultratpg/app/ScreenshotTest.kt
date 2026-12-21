package ch.ultratpg.app

import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.flow.first
import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import android.graphics.Canvas
import ch.ultratpg.app.data.Connection
import ch.ultratpg.app.data.TransitRepository
import ch.ultratpg.app.data.prefs.FavoriteStation
import ch.ultratpg.app.data.prefs.Place
import ch.ultratpg.app.data.prefs.SmartTrip
import ch.ultratpg.app.ui.TripDest
import ch.ultratpg.app.ui.board.StationBoardScreen
import ch.ultratpg.app.ui.components.LocalMapsEnabled
import ch.ultratpg.app.ui.components.StationSearchDialog
import ch.ultratpg.app.ui.favorites.FavoritesScreen
import ch.ultratpg.app.ui.plan.ConnectionCard
import ch.ultratpg.app.ui.smart.SmartTripEditScreen
import ch.ultratpg.app.ui.theme.UltraTpgTheme
import ch.ultratpg.app.ui.trip.TripScreen
import ch.ultratpg.app.ui.timetable.TimetableScreen
import ch.ultratpg.app.ui.nearby.LineCard
import ch.ultratpg.app.ui.nearby.NearbyStation
import ch.ultratpg.app.ui.nearby.groupByLine
import ch.ultratpg.app.widget.WidgetContent
import ch.ultratpg.app.widget.WidgetRenderer
import ch.ultratpg.app.widget.WidgetWorker
import ch.ultratpg.app.data.TimeUtils
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Instant

/** Application de test : pas de MapLibre natif ni de WorkManager. */
class TestApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
    }
}

/**
 * Captures d'écran de l'app avec les vraies données TPG.
 * Lancer avec : ./gradlew testDebugUnitTest -Plive --tests '*ScreenshotTest*'
 */
@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = TestApp::class, qualifiers = "w400dp-h860dp-xxhdpi")
class ScreenshotTest {

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val outDir = File(System.getProperty("screenshotDir") ?: "build/screenshots").apply { mkdirs() }
    private val repo get() = AppGraph.repository

    @Before fun onlyWhenLive() = assumeTrue(System.getProperty("live") == "true")

    private fun show(content: @Composable () -> Unit) {
        // Horloge pilotée à la main : les écrans ont des minuteurs infinis (rafraîchissement auto).
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalMapsEnabled provides false) { UltraTpgTheme(content) }
        }
    }

    /** Fait avancer l'app (frames + messages Android) jusqu'à ce que [cond] soit vrai. */
    private fun waitFor(timeoutMs: Long, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            rule.mainClock.advanceTimeBy(50)
            shadowOf(Looper.getMainLooper()).idle()
            if (cond()) {
                repeat(20) { rule.mainClock.advanceTimeBy(50); shadowOf(Looper.getMainLooper()).idle() }
                return
            }
            Thread.sleep(50)
        }
        error("Timeout")
    }

    private fun has(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun topRootView(): android.view.View? = runCatching {
        val cls = Class.forName("android.view.WindowManagerGlobal")
        val wmg = cls.getMethod("getInstance").invoke(null)
        val f = cls.getDeclaredField("mViews").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (f.get(wmg) as List<android.view.View>).lastOrNull { it.isShown && it.width > 0 }
    }.getOrNull()

    private fun save(name: String) {
        repeat(10) { rule.mainClock.advanceTimeBy(50); shadowOf(Looper.getMainLooper()).idle() }
        // La fenêtre du dessus : un dialogue plein écran s'il y en a un, sinon l'activité.
        val view = topRootView() ?: rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        File(outDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("Capture : ${File(outDir, "$name.png")}")
    }

    @Test fun board() {
        show { StationBoardScreen("8587387", "Genève, Bel-Air", {}, {}, {}) }
        waitFor(20_000) { has("Toutes") }
        save("1-departs")
    }

    @Test fun trip() {
        val dep = runBlocking { repo.departures("8587387").first { it.tripId != null && it.hasRealtime } }
        show { TripScreen(TripDest(dep.tripId!!, dep.tripDate, dep.line.label, dep.destination, "8587387"), {}, { _, _ -> }) }
        waitFor(20_000) { has(dep.destination.substringAfter(", ")) && has(":") }
        save("2-suivi-course")
    }

    @Test fun plan() {
        val conns: List<Connection> = runBlocking {
            repo.connections(TransitRepository.coord(46.1983, 6.1423), TransitRepository.coord(46.2232, 6.1197))
        }
        show {
            Scaffold(topBar = { TopAppBar(title = { Text("Itinéraire") }) }) { p ->
                LazyColumn(Modifier.padding(p).fillMaxSize()) {
                    item { Text("  Plainpalais → Grand-Saconnex", Modifier.padding(8.dp)) }
                    items(conns.size) { i -> ConnectionCard(conns[i], Instant.now(), {}, fastest = i == 0) }
                }
            }
        }
        waitFor(5_000) { has("Itinéraire") }
        save("3-itineraire")
        // Trajet ouvert : les bouts à pied ont leur lien Google Maps.
        rule.onAllNodes(hasText("min", substring = true)).onFirst().performClick()
        waitFor(3_000) { has("Marche") }
        save("3b-itineraire-detail")
    }

    @Test fun favorites() {
        runBlocking {
            val store = AppGraph.store
            val home = Place(id = "home", name = "Maison", emoji = "🏠", lat = 46.1983, lon = 6.1423)
            val work = Place(id = "work", name = "Travail", emoji = "💼", lat = 46.2232, lon = 6.1197)
            store.savePlace(home); store.savePlace(work)
            // Plage qui couvre « maintenant » pour voir la suggestion
            store.saveTrip(SmartTrip(id = "t1", fromPlaceId = "home", toPlaceId = "work", startMin = 0, endMin = 24 * 60 - 1, days = (1..7).toList(), checkLocation = false))
            store.saveTrip(SmartTrip(id = "t2", fromPlaceId = "work", toPlaceId = "home", startMin = 17 * 60, endMin = 19 * 60))
            store.toggleFavorite(FavoriteStation("8587387", "Genève, Bel-Air"))
        }
        show { FavoritesScreen({ _, _ -> }, {}, {}, {}) }
        waitFor(25_000) { has("D'après ton horaire") }
        save("4-favoris")
    }

    /** Régression : taper une adresse faisait planter l'app (clés en double dans la liste). */
    @Test fun searchAddress() {
        var picked: String? = null
        show { StationSearchDialog(title = "Adresse ou lieu", addresses = true, onDismiss = {}, onPick = { picked = it.name }) }
        waitFor(5_000) { has("Adresse ou lieu") }
        rule.onNode(hasSetTextAction()).performTextInput("plainpalais")
        waitFor(20_000) { has("Plainpalais") && has("Arrêt") && has("Adresse") }
        save("6-recherche-adresse")
        rule.onAllNodes(hasText("Rond-Point de Plainpalais", substring = true)).onFirst().performClick()
        waitFor(2_000) { picked != null }
    }

    @Test fun smartEdit() {
        runBlocking {
            AppGraph.store.savePlace(Place(id = "home", name = "Maison", emoji = "🏠", lat = 46.1983, lon = 6.1423))
            AppGraph.store.savePlace(Place(id = "work", name = "Travail", emoji = "💼", lat = 46.2232, lon = 6.1197))
        }
        show { SmartTripEditScreen(null, {}, {}) }
        waitFor(5_000) { has("Travail") }
        save("5-trajet-intelligent")
    }

    @Test fun nearbyLines() {
        val here = ch.ultratpg.app.location.LatLon(46.1983, 6.1423) // Plainpalais
        val groups = runBlocking {
            val stations = AppGraph.stops.nearest(here, n = 8).map { st ->
                NearbyStation(st, runCatching { repo.departures(st.id) }.getOrDefault(emptyList()))
            }
            groupByLine(stations)
        }
        show {
            Scaffold(topBar = { TopAppBar(title = { Text("Lignes proches") }) }) { p ->
                LazyColumn(Modifier.padding(p).fillMaxSize()) {
                    items(groups) { LineCard(it, Instant.now(), {}, {}) }
                }
            }
        }
        waitFor(5_000) { has("Lignes proches") }
        save("7-lignes-proches")
    }

    @Test fun timetable() {
        show { TimetableScreen("8587387", "Genève, Bel-Air", "12", "TRAM", null, {}) }
        waitFor(60_000) { has("Toutes") }
        save("8-fiche-horaire")
    }

    @Test fun widget() {
        val deps = runBlocking { repo.departures("8587387") }
        val content = WidgetContent.forStation("Genève, Bel-Air", "8587387", deps, 0, 3, TimeUtils.hhmm(Instant.now()))
        show { Text("") }
        waitFor(2_000) { true }
        val act = rule.activity
        val dm = act.resources.displayMetrics.density
        val frame = android.widget.FrameLayout(act)
        rule.runOnUiThread {
            val v = WidgetRenderer.render(act, 1, content, WidgetRenderer.rowsFor(200)).apply(act, frame)
            frame.addView(v)
            val w = (360 * dm).toInt(); val h = (200 * dm).toInt()
            frame.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
            frame.layout(0, 0, w, h)
            val pad = (16 * dm).toInt()
            val bmp = Bitmap.createBitmap(w + 2 * pad, h + 2 * pad, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(0xFF3B5B7A.toInt()) // « fond d'écran »
            c.translate(pad.toFloat(), pad.toFloat())
            frame.draw(c)
            File(outDir, "9-widget.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** « Rentrer » : les trajets doivent s'afficher dès la première ouverture. */
    @Test fun goHomeShowsTripsDirectly() {
        org.robolectric.Shadows.shadowOf(rule.activity.application).grantPermissions(
            android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        // Position que l'onglet Proches vient de mesurer (Plainpalais).
        ch.ultratpg.app.location.LocationHelper.remember(ch.ultratpg.app.location.LatLon(46.1983, 6.1423))
        show {
            ch.ultratpg.app.ui.plan.PlanScreen(
                ch.ultratpg.app.ui.PlanDest(fromHere = true, toName = "🏠 Maison", toLat = 46.2232, toLon = 6.1197),
            ) {}
        }
        waitFor(30_000) { has("Départ dans") || has("Pars maintenant") }
        save("10-rentrer")
    }

    @Test fun mapIcons() {
        show { Text("") }
        waitFor(1_000) { true }
        val act = rule.activity
        val icons = listOf(
            ch.ultratpg.app.ui.components.MapIcons.stop(act, 0xFFFF5A1F.toInt()),
            ch.ultratpg.app.ui.components.MapIcons.vehicle(act, 0xFFF5A300.toInt(), ch.ultratpg.app.data.Mode.TRAM),
            ch.ultratpg.app.ui.components.MapIcons.vehicle(act, 0xFF006E3D.toInt(), ch.ultratpg.app.data.Mode.BUS),
            ch.ultratpg.app.ui.components.MapIcons.me(act),
        ).map { it.bitmap }
        val w = icons.sumOf { it.width } + 40 * icons.size
        val h = icons.maxOf { it.height }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out); c.drawColor(0xFFE8E4DC.toInt())
        var x = 20f
        icons.forEach { c.drawBitmap(it, x, 0f, null); x += it.width + 40 }
        File(outDir, "icones-carte.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun widgetConfig() {
        runBlocking { AppGraph.store.toggleFavorite(FavoriteStation("8587387", "Genève, Bel-Air")) }
        val deps = runBlocking { repo.departures("8587387") }
        val pick = deps.first { it.line.label == "12" }
        val cfg = ch.ultratpg.app.widget.WidgetConfig("8587387", "Genève, Bel-Air", listOf(ch.ultratpg.app.widget.WidgetConfig.key(pick)))
        show { ch.ultratpg.app.widget.WidgetConfigScreen(cfg) {} }
        waitFor(20_000) { has("direction(s) choisie") && !has("Chargement des lignes") && has("→") }
        save("11-reglages-widget")
        // Le filtre ne garde que la direction choisie.
        val kept = deps.filter(cfg::accepts)
        org.junit.Assert.assertTrue(kept.isNotEmpty() && kept.all { it.line.label == "12" && it.destination == pick.destination })
    }

    @Test fun dynamicWidget() {
        runBlocking {
            AppGraph.store.savePlace(Place(id = "home", name = "Maison", emoji = "🏠", lat = 46.1983, lon = 6.1423))
            AppGraph.store.savePlace(Place(id = "work", name = "Travail", emoji = "💼", lat = 46.2232, lon = 6.1197))
        }
        show { ch.ultratpg.app.widget.DynamicConfigScreen(null) {} }
        // L'arrêt le plus proche de « Maison » est proposé d'office pour le matin.
        waitFor(20_000) { has("Matin ✓") && has("Soir ✓") && has("direction") && !has("Chargement des lignes") }
        save("12-trajet-du-jour")
    }

    @Test fun nearbyWidget() {
        val act = run { show { Text("") }; waitFor(1_000) { true }; rule.activity }
        ch.ultratpg.app.location.LocationHelper.init(act)
        ch.ultratpg.app.location.LocationHelper.remember(ch.ultratpg.app.location.LatLon(46.1983, 6.1423)) // Plainpalais
        val content = runBlocking { WidgetWorker.nearbyContent(act, TimeUtils.hhmm(Instant.now())) {} }
        println("Widget Autour de moi : ${content.title} / ${content.subtitle} / ${content.rows.size} départs")
        org.junit.Assert.assertTrue(content.title.contains("Plainpalais") && content.rows.isNotEmpty())
        org.junit.Assert.assertTrue("sans permission arrière-plan : dernière position connue", content.subtitle.contains("position de"))
        val dm = act.resources.displayMetrics.density
        val frame = android.widget.FrameLayout(act)
        rule.runOnUiThread {
            frame.addView(WidgetRenderer.render(act, 3, content, WidgetRenderer.rowsFor(200)).apply(act, frame))
            val w = (360 * dm).toInt(); val h = (200 * dm).toInt()
            frame.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
            frame.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            frame.draw(Canvas(bmp))
            File(outDir, "13-widget-autour-de-moi.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun home() {
        org.robolectric.Shadows.shadowOf(rule.activity.application).grantPermissions(
            android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        ch.ultratpg.app.location.LocationHelper.remember(ch.ultratpg.app.location.LatLon(46.1983, 6.1423))
        runBlocking { AppGraph.store.savePlace(Place(id = "home", name = "Maison", emoji = "🏠", lat = 46.2232, lon = 6.1197)) }
        show { ch.ultratpg.app.ui.nearby.NearbyScreen({ _, _ -> }, {}, {}, {}, {}) }
        waitFor(30_000) { has("Plainpalais") && has("Carte") }
        save("0-accueil")
    }

    @Test fun homeAddressSearch() {
        org.robolectric.Shadows.shadowOf(rule.activity.application).grantPermissions(
            android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        ch.ultratpg.app.location.LocationHelper.remember(ch.ultratpg.app.location.LatLon(46.1983, 6.1423))
        var planned: String? = null
        show { ch.ultratpg.app.ui.nearby.NearbyScreen({ _, _ -> }, {}, {}, {}, {}, onPlanTo = { planned = it.name }) }
        waitFor(30_000) { has("Plainpalais") }
        rule.onAllNodes(hasText("Où vas-tu", substring = true)).onFirst().performClick()
        waitFor(5_000) { has("Adresse, lieu ou arrêt") }
        rule.onNode(hasSetTextAction()).performTextInput("rue de lausanne 107")
        waitFor(20_000) { has("Rue de Lausanne 107") }
        rule.onAllNodes(hasText("Rue de Lausanne 107", substring = true)).onFirst().performClick()
        // Directement l'itinéraire de ma position jusqu'à l'adresse.
        waitFor(5_000) { planned != null }
        org.junit.Assert.assertTrue(planned!!.contains("Rue de Lausanne 107"))
    }

    @Test fun placeSearch() {
        // « manor » doit trouver le magasin à Genève, pas Saint-Gall ou Ascona.
        val r = runBlocking { repo.searchAnyLocation("manor") }
        println("MANOR " + r.take(5).map { "${it.name} place=${it.isPlace}" })
        org.junit.Assert.assertTrue(r.first().isPlace && r.any { it.isPlace && it.name == "Manor, Genève" })
        var picked: String? = null
        show { ch.ultratpg.app.ui.components.StationSearchDialog(title = "Où vas-tu ?", addresses = true, onDismiss = {}, onPick = { picked = it.name }) }
        rule.onNode(hasSetTextAction()).performTextInput("manor")
        waitFor(20_000) { has("Lieu") }
        save("17-recherche-lieu")
    }

    @Test fun journeyNotification() {
        val app = rule.activity.application
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        // Un vrai bus qui part bientôt de Plainpalais ; on descend 3 arrêts plus loin.
        val dep = runBlocking { repo.departures("8587387").first { it.tripId != null } }
        val trip = runBlocking { repo.trip(dep.tripId!!, dep.tripDate) }!!
        val board = trip.stops.indexOfFirst { it.stationId == "8587387" }
        val alight = trip.stops[(board + 3).coerceAtMost(trip.stops.lastIndex)]
        val j = ch.ultratpg.app.journey.Journey(listOf(ch.ultratpg.app.journey.JourneyRide(
            dep.tripId!!, dep.tripDate, trip.line.label, trip.destination, "8587387", trip.stops[board].name,
            alight.stationId, alight.name, trip.stops[board].platform, (alight.arrival ?: java.time.Instant.now()).epochSecond,
        )))
        ch.ultratpg.app.journey.JourneyService.createChannels(app)
        ch.ultratpg.app.journey.JourneyStore.save(app, j)
        val ctl = org.robolectric.Robolectric.buildService(ch.ultratpg.app.journey.JourneyService::class.java).create()
        ctl.startCommand(0, 1)
        val nm = org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        var title: String? = null
        val end = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < end) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            title = nm.allNotifications.lastOrNull()?.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
            if (title != null && title != "Trajet suivi") break
            Thread.sleep(200)
        }
        println("Notification trajet : $title / " + nm.allNotifications.lastOrNull()?.extras?.getCharSequence(android.app.Notification.EXTRA_TEXT))
        org.junit.Assert.assertTrue(title!!.contains(trip.line.label) || title.contains("Descends") || title.startsWith("Prochain arrêt"))
        ch.ultratpg.app.journey.JourneyService.stop(app)
        ctl.destroy()
    }

    @Test fun boardOneQuay() {
        // Jean-Jacques, quai K choisi sur la carte : un seul sens.
        show { ch.ultratpg.app.ui.board.StationBoardScreen("8592844", "Genève, Jean-Jacques", {}, {}, {}, quays = listOf("K")) }
        waitFor(20_000) { has("quai K") }
        save("16-departs-un-quai")
        org.junit.Assert.assertFalse(has("quai L"))
        rule.onAllNodes(hasText("Quai K")).onFirst().performClick()
        waitFor(5_000) { has("quai L") }
    }

    @Test fun recentSearches() {
        runBlocking {
            AppGraph.store.clearRecentSearches()
            listOf("Genève, Rue de Lausanne 107", "Genève, Rue du Rhône 10", "Carouge, Place du Marché",
                "Genève, Gare Cornavin", "Genève, Rue de Carouge 50", "Genève, Rue du Rhône 10").forEach {
                AppGraph.store.addRecentSearch(ch.ultratpg.app.data.prefs.RecentSearch(it, 46.2, 6.14))
            }
            val names = AppGraph.store.recentSearches.first().map { it.name }
            org.junit.Assert.assertEquals(5, names.size)
            org.junit.Assert.assertEquals("Genève, Rue du Rhône 10", names.first())
            org.junit.Assert.assertEquals(1, names.count { it == "Genève, Rue du Rhône 10" })
        }
        show { StationSearchDialog(title = "Adresse, lieu ou arrêt", addresses = true, onDismiss = {}, onPick = {}) }
        waitFor(5_000) { has("Recherches récentes") && has("Gare Cornavin") }
        save("0c-recherches-recentes")
    }

    /** L'icône de l'app telle qu'un lanceur la dessine (adaptative, en rond). */
    @Test fun appIcon() {
        val ctx = rule.activity
        val d = ctx.getDrawable(ch.ultratpg.app.R.mipmap.ic_launcher)!!
        org.junit.Assert.assertTrue(d is android.graphics.drawable.AdaptiveIconDrawable)
        show {
            androidx.compose.foundation.layout.Row(Modifier.padding(24.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(24.dp)) {
                listOf(96, 48).forEach { sz ->
                    androidx.compose.foundation.Image(
                        androidx.compose.ui.graphics.painter.BitmapPainter(
                            android.graphics.Bitmap.createBitmap(288, 288, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
                                d.setBounds(0, 0, 288, 288); d.draw(android.graphics.Canvas(b))
                            }.asImageBitmap()
                        ),
                        null, Modifier.size(sz.dp).clip(androidx.compose.foundation.shape.CircleShape),
                    )
                }
            }
        }
        waitFor(2_000) { true }
        save("icone-app")
    }

    @Test fun ticket() {
        show { ch.ultratpg.app.ui.ticket.TicketScreen() }
        waitFor(5_000) { has("Carte journalière") }
        save("14-ticket")
        // Toucher un billet demande confirmation, puis ouvre les SMS : jamais d'envoi direct.
        rule.onAllNodes(hasText("Plein tarif")).onFirst().performClick()
        waitFor(2_000) { has("Ouvrir les SMS") }
        save("14b-ticket-confirmation")
        rule.onAllNodes(hasText("Ouvrir les SMS")).onFirst().performClick()
        val sent = org.robolectric.Shadows.shadowOf(rule.activity.application).nextStartedActivity
        org.junit.Assert.assertEquals(android.content.Intent.ACTION_SENDTO, sent.action)
        org.junit.Assert.assertEquals("smsto:788", sent.dataString)
        org.junit.Assert.assertEquals("tpg1", sent.getStringExtra("sms_body"))
    }

    @Test fun mapSearchAddress() {
        var planned: String? = null
        show { ch.ultratpg.app.ui.map.MapScreen({ _, _ -> }, {}, onPlanTo = { planned = it.name }) }
        waitFor(5_000) { has("Où vas-tu") }
        rule.onAllNodes(hasText("Où vas-tu", substring = true)).onFirst().performClick()
        waitFor(5_000) { has("Adresse, lieu ou arrêt") }
        rule.onNode(hasSetTextAction()).performTextInput("rue de lausanne 107")
        waitFor(20_000) { has("Rue de Lausanne 107") }
        rule.onAllNodes(hasText("Rue de Lausanne 107", substring = true)).onFirst().performClick()
        waitFor(30_000) { has("Arrêts proches de") && has("min à pied") }
        save("15-carte-adresse")
        rule.onAllNodes(hasText("Y aller")).onFirst().performClick()
        waitFor(2_000) { planned != null }
        org.junit.Assert.assertTrue(planned!!.contains("Lausanne"))
    }
}
