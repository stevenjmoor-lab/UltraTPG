package ch.ultratpg.app.ui.nearby

import android.Manifest
import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import ch.ultratpg.app.AppGraph
import ch.ultratpg.app.data.Departure
import ch.ultratpg.app.data.Station
import ch.ultratpg.app.location.LocationHelper
import ch.ultratpg.app.ui.TripDest
import ch.ultratpg.app.ui.components.CenteredLoading
import ch.ultratpg.app.ui.components.DepartureRow
import ch.ultratpg.app.ui.components.MessageBox
import ch.ultratpg.app.ui.components.StationSearchDialog
import ch.ultratpg.app.ui.components.friendlyError
import ch.ultratpg.app.ui.components.rememberNow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class NearbyStation(val station: Station, val departures: List<Departure>, val error: Boolean = false)

data class NearbyState(
    val hasPermission: Boolean = false,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val stations: List<NearbyStation> = emptyList(),
    val error: String? = null,
)

class NearbyViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(NearbyState(hasPermission = LocationHelper.hasLocation(app)))
    val state: StateFlow<NearbyState> = _state
    private var started = false

    fun start() {
        _state.value = _state.value.copy(hasPermission = LocationHelper.hasLocation(getApplication()))
        if (started || !_state.value.hasPermission) {
            if (!_state.value.hasPermission) _state.value = _state.value.copy(loading = false)
            return
        }
        started = true
        viewModelScope.launch {
            while (isActive) {
                load(force = false)
                delay(30_000)
            }
        }
    }

    fun refresh() = viewModelScope.launch {
        _state.value = _state.value.copy(refreshing = true)
        load(force = true)
    }

    private suspend fun load(force: Boolean) {
        try {
            val here = LocationHelper.current(getApplication()) ?: run {
                _state.value = _state.value.copy(loading = false, refreshing = false, error = "Position indisponible. Le GPS est-il activé ?")
                return
            }
            val stations = AppGraph.stops.nearest(here, n = 6).ifEmpty {
                AppGraph.repository.stationsNear(here.lat, here.lon).take(6)
            }
            val withDeps = coroutineScope {
                stations.map { st ->
                    async {
                        try {
                            NearbyStation(st, AppGraph.repository.departures(st.id, force).filter { !it.cancelled }.take(4))
                        } catch (e: Exception) {
                            NearbyStation(st, emptyList(), error = true)
                        }
                    }
                }.awaitAll()
            }.filter { it.departures.isNotEmpty() || it.error }
            _state.value = NearbyState(hasPermission = true, loading = false, stations = withDeps)
        } catch (e: Exception) {
            _state.value = _state.value.copy(loading = false, refreshing = false, error = friendlyError(e))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NearbyScreen(onOpenStation: (String, String) -> Unit, onOpenTrip: (TripDest) -> Unit) {
    val vm: NearbyViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val now = rememberNow()
    var searching by remember { mutableStateOf(false) }
    val context = LocalContext.current

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.start() }
    LaunchedEffect(Unit) {
        if (!LocationHelper.hasLocation(context)) {
            permLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        } else vm.start()
    }

    if (searching) {
        StationSearchDialog(
            title = "Rechercher un arrêt",
            onDismiss = { searching = false },
            onPick = { searching = false; onOpenStation(it.id, it.name) },
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("UltraTPG", fontWeight = FontWeight.Bold) }) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            // Barre de recherche
            Surface(
                onClick = { searching = true },
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Search, null)
                    Spacer(Modifier.width(12.dp))
                    Text("Rechercher un arrêt", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            when {
                !state.hasPermission -> MessageBox(
                    "Active la localisation",
                    "Pour voir les arrêts autour de toi. Tu peux aussi chercher un arrêt ci-dessus.",
                    icon = Icons.Filled.LocationOff,
                    actionLabel = "Autoriser",
                    onAction = {
                        permLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    },
                )
                state.loading -> CenteredLoading()
                else -> PullToRefreshBox(state.refreshing, onRefresh = { vm.refresh() }, Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        state.error?.let { item { MessageBox(it, actionLabel = "Réessayer", onAction = { vm.refresh() }) } }
                        if (state.error == null && state.stations.isEmpty()) {
                            item { MessageBox("Aucun arrêt à proximité", icon = Icons.Filled.Place) }
                        }
                        items(state.stations) { ns ->
                            StationCard(ns, now, onOpenStation, onOpenTrip)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StationCard(
    ns: NearbyStation,
    now: java.time.Instant,
    onOpenStation: (String, String) -> Unit,
    onOpenTrip: (TripDest) -> Unit,
) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { onOpenStation(ns.station.id, ns.station.name) }.padding(16.dp, 12.dp, 8.dp, 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(ns.station.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                ns.station.distanceM?.let {
                    Text("à $it m · ~${(it / 80).coerceAtLeast(1)} min à pied", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Tous les départs")
        }
        if (ns.error) Text("Départs indisponibles", Modifier.padding(16.dp, 0.dp, 16.dp, 12.dp), color = MaterialTheme.colorScheme.error)
        ns.departures.forEachIndexed { i, dep ->
            if (i > 0) HorizontalDivider(Modifier.padding(start = 70.dp))
            DepartureRow(dep, now, onClick = dep.tripId?.let { id ->
                { onOpenTrip(TripDest(id, dep.tripDate, dep.line.label, dep.destination, ns.station.id)) }
            })
        }
    }
}
