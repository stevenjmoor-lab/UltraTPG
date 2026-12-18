package ch.ultratpg.app.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import ch.ultratpg.app.MainActivity
import ch.ultratpg.app.ui.board.StationBoardScreen
import ch.ultratpg.app.ui.favorites.FavoritesScreen
import ch.ultratpg.app.ui.map.MapScreen
import ch.ultratpg.app.ui.nearby.NearbyScreen
import ch.ultratpg.app.ui.plan.PlanScreen
import ch.ultratpg.app.ui.smart.PlacesScreen
import ch.ultratpg.app.ui.smart.SmartTripEditScreen
import ch.ultratpg.app.ui.timetable.TimetableScreen
import ch.ultratpg.app.ui.trip.TripScreen
import kotlinx.serialization.Serializable

// ---- Destinations (navigation typée) ---------------------------------------
@Serializable object NearbyDest
@Serializable object MapDest
/** Onglet Ticket : billets par SMS au 788. */
@Serializable data object TicketDest

@Serializable data class PlanDest(
    val fromId: String? = null,
    val fromName: String? = null,
    /** Partir de ma position actuelle. */
    val fromHere: Boolean = false,
    val toName: String? = null,
    val toLat: Double? = null,
    val toLon: Double? = null,
)
@Serializable object FavoritesDest
/** [quays] : lettres de quai choisies sur la carte (« K » ou « K|L ») ; null = tous les quais. */
@Serializable data class BoardDest(val id: String, val name: String, val quays: String? = null)
@Serializable data class TripDest(
    val tripId: String,
    val date: String?,
    val line: String,
    val destination: String,
    val highlightStationId: String? = null,
)
@Serializable data class SmartTripEditDest(val tripId: String? = null)
@Serializable object PlacesDest
@Serializable data class TimetableDest(
    val stationId: String,
    val stationName: String,
    val line: String,
    val mode: String? = null,
    val destination: String? = null,
)

private data class Tab(val label: String, val icon: ImageVector, val route: Any)

private val tabs = listOf(
    Tab("Proches", Icons.Filled.NearMe, NearbyDest),
    Tab("Itinéraire", Icons.Filled.Directions, PlanDest()),
    Tab("Favoris", Icons.Filled.Star, FavoritesDest),
    Tab("Ticket", Icons.Filled.ConfirmationNumber, TicketDest),
)

@Composable
fun UltraTpgNavHost(
    requestedTab: String?,
    onTabHandled: () -> Unit,
    requestedStation: Pair<String, String>? = null,
    onStationHandled: () -> Unit = {},
    requestedTrip: TripDest? = null,
    onTripHandled: () -> Unit = {},
) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination

    fun selectTab(route: Any) {
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(requestedTab) {
        if (requestedTab == MainActivity.TAB_FAVORITES) {
            selectTab(FavoritesDest)
            onTabHandled()
        }
    }

    // Ouverture depuis le widget : directement le tableau de l'arrêt.
    LaunchedEffect(requestedStation) {
        requestedStation?.let { (id, name) ->
            nav.navigate(BoardDest(id, name)) { launchSingleTop = true }
            onStationHandled()
        }
    }

    // Depuis la notification du trajet en cours : le suivi du bus.
    LaunchedEffect(requestedTrip) {
        requestedTrip?.let {
            nav.navigate(it) { launchSingleTop = true }
            onTripHandled()
        }
    }

    fun planTo(dest: PlanDest) = nav.navigate(dest) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
    }

    val isTabRoot = tabs.any { t -> current?.hierarchy?.any { it.hasRoute(t.route::class) } == true }

    Scaffold(
        // Les écrans gèrent eux-mêmes la barre d'état ; ici on ne réserve que la barre d'onglets.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (isTabRoot) {
                NavigationBar {
                    tabs.forEach { tab ->
                        val selected = current?.hierarchy?.any { it.hasRoute(tab.route::class) } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = { selectTab(tab.route) },
                            icon = { Icon(tab.icon, null) },
                            // Une seule ligne, même avec une grande police.
                            label = { Text(tab.label, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            nav, startDestination = NearbyDest, modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
            // Pas de fondu entre les écrans : on passe directement de l'un à l'autre.
            enterTransition = { androidx.compose.animation.EnterTransition.None },
            exitTransition = { androidx.compose.animation.ExitTransition.None },
            popEnterTransition = { androidx.compose.animation.EnterTransition.None },
            popExitTransition = { androidx.compose.animation.ExitTransition.None },
        ) {
            composable<NearbyDest> {
                NearbyScreen(
                    onOpenStation = { id, name -> nav.navigate(BoardDest(id, name)) },
                    onOpenTrip = { nav.navigate(it) },
                    onOpenTimetable = { nav.navigate(it) },
                    onGoToPlace = { p -> planTo(PlanDest(fromHere = true, toName = "${p.emoji} ${p.name}", toLat = p.lat, toLon = p.lon)) },
                    onOpenPlaces = { nav.navigate(PlacesDest) },
                    // Plus d'onglet Carte : la mini-carte de l'accueil ouvre la carte en plein écran.
                    onOpenMap = { nav.navigate(MapDest) { launchSingleTop = true } },
                    onPlanTo = { t -> planTo(PlanDest(fromHere = true, toName = t.name, toLat = t.lat, toLon = t.lon)) },
                )
            }
            composable<TicketDest> { ch.ultratpg.app.ui.ticket.TicketScreen() }
            composable<MapDest> {
                MapScreen(
                    onOpenStation = { id, name -> nav.navigate(BoardDest(id, name)) },
                    onOpenQuay = { id, name, letters -> nav.navigate(BoardDest(id, name, letters.joinToString("|"))) },
                    onOpenTrip = { nav.navigate(it) },
                    onPlanTo = { t -> planTo(PlanDest(fromHere = true, toName = t.name, toLat = t.lat, toLon = t.lon)) },
                )
            }
            composable<PlanDest> { entry ->
                val r = entry.toRoute<PlanDest>()
                PlanScreen(request = r, onOpenTrip = { nav.navigate(it) })
            }
            composable<FavoritesDest> {
                FavoritesScreen(
                    onOpenStation = { id, name -> nav.navigate(BoardDest(id, name)) },
                    onOpenTrip = { nav.navigate(it) },
                    onEditTrip = { nav.navigate(SmartTripEditDest(it)) },
                    onOpenPlaces = { nav.navigate(PlacesDest) },
                )
            }
            composable<BoardDest> { entry ->
                val r = entry.toRoute<BoardDest>()
                StationBoardScreen(
                    stationId = r.id,
                    stationName = r.name,
                    quays = r.quays?.split("|")?.filter { it.isNotBlank() }.orEmpty(),
                    onBack = { nav.popBackStack() },
                    onOpenTrip = { nav.navigate(it) },
                    onPlanFromHere = { planTo(PlanDest(r.id, r.name)) },
                    onOpenTimetable = { nav.navigate(it) },
                )
            }
            composable<TripDest> { entry ->
                TripScreen(dest = entry.toRoute(), onBack = { nav.popBackStack() }, onOpenStation = { id, name ->
                    nav.navigate(BoardDest(id, name))
                })
            }
            composable<SmartTripEditDest> { entry ->
                SmartTripEditScreen(
                    tripId = entry.toRoute<SmartTripEditDest>().tripId,
                    onBack = { nav.popBackStack() },
                    onOpenPlaces = { nav.navigate(PlacesDest) },
                )
            }
            composable<TimetableDest> { entry ->
                val r = entry.toRoute<TimetableDest>()
                TimetableScreen(r.stationId, r.stationName, r.line, r.mode, r.destination, onBack = { nav.popBackStack() })
            }
            composable<PlacesDest> {
                PlacesScreen(onBack = { nav.popBackStack() })
            }
        }
    }
}
