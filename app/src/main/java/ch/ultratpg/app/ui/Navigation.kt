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
import ch.ultratpg.app.ui.trip.TripScreen
import kotlinx.serialization.Serializable

// ---- Destinations (navigation typée) ---------------------------------------
@Serializable object NearbyDest
@Serializable object MapDest
@Serializable data class PlanDest(val fromId: String? = null, val fromName: String? = null)
@Serializable object FavoritesDest
@Serializable data class BoardDest(val id: String, val name: String)
@Serializable data class TripDest(
    val tripId: String,
    val date: String?,
    val line: String,
    val destination: String,
    val highlightStationId: String? = null,
)
@Serializable data class SmartTripEditDest(val tripId: String? = null)
@Serializable object PlacesDest

private data class Tab(val label: String, val icon: ImageVector, val route: Any)

private val tabs = listOf(
    Tab("Proches", Icons.Filled.NearMe, NearbyDest),
    Tab("Carte", Icons.Filled.Map, MapDest),
    Tab("Itinéraire", Icons.Filled.Directions, PlanDest()),
    Tab("Favoris", Icons.Filled.Star, FavoritesDest),
)

@Composable
fun UltraTpgNavHost(requestedTab: String?, onTabHandled: () -> Unit) {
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
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = NearbyDest, modifier = Modifier.padding(bottom = padding.calculateBottomPadding())) {
            composable<NearbyDest> {
                NearbyScreen(
                    onOpenStation = { id, name -> nav.navigate(BoardDest(id, name)) },
                    onOpenTrip = { nav.navigate(it) },
                )
            }
            composable<MapDest> {
                MapScreen(onOpenStation = { id, name -> nav.navigate(BoardDest(id, name)) })
            }
            composable<PlanDest> { entry ->
                val r = entry.toRoute<PlanDest>()
                PlanScreen(initialFromId = r.fromId, initialFromName = r.fromName, onOpenTrip = { nav.navigate(it) })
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
                    onBack = { nav.popBackStack() },
                    onOpenTrip = { nav.navigate(it) },
                    onPlanFromHere = {
                        nav.navigate(PlanDest(r.id, r.name)) {
                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                        }
                    },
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
            composable<PlacesDest> {
                PlacesScreen(onBack = { nav.popBackStack() })
            }
        }
    }
}
