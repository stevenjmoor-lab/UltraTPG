package ch.ultratpg.app.ui.nearby

import android.Manifest
import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AssistChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.style.TextOverflow
import ch.ultratpg.app.data.TimeUtils
import ch.ultratpg.app.data.prefs.Place
import ch.ultratpg.app.ui.TimetableDest
import ch.ultratpg.app.ui.components.DelayLabel
import ch.ultratpg.app.ui.components.LineBadge
import ch.ultratpg.app.ui.components.LiveDot
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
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
import ch.ultratpg.app.ui.components.OfflineBanner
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

data class NearbyStation(
    val station: Station,
    val departures: List<Departure>,
    val error: Boolean = false,
    val offlineSince: java.time.Instant? = null,
)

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
            val here = LocationHelper.current(getApplication(), maxAgeMs = 30_000) ?: run {
                _state.value = _state.value.copy(loading = false, refreshing = false, error = "Position indisponible. Le GPS est-il activé ?")
                return
            }
            val stations = AppGraph.stops.nearest(here, n = 8).ifEmpty {
                AppGraph.repository.stationsNear(here.lat, here.lon).take(8)
            }
            val withDeps = coroutineScope {
                stations.map { st ->
                    async {
                        try {
                            val b = AppGraph.repository.board(st.id, force)
                            NearbyStation(st, b.departures.filter { !it.cancelled }, offlineSince = b.fetchedAt.takeIf { b.offline })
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
fun NearbyScreen(
    onOpenStation: (String, String) -> Unit,
    onOpenTrip: (TripDest) -> Unit,
    onOpenTimetable: (TimetableDest) -> Unit,
    onGoToPlace: (Place) -> Unit,
    onOpenPlaces: () -> Unit,
    onOpenMap: () -> Unit = {},
) {
    val vm: NearbyViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val byLines by AppGraph.store.nearbyByLines.collectAsState(initial = false)
    val places by AppGraph.store.places.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val lineGroups = remember(state.stations) { groupByLine(state.stations) }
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

            // Raccourcis : « Rentrer à la maison » en un tap, et la bascule Arrêts / Lignes.
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SingleChoiceSegmentedButtonRow {
                    SegmentedButton(
                        selected = !byLines,
                        onClick = { scope.launch { AppGraph.store.setNearbyByLines(false) } },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        icon = {},
                    ) { Text("Arrêts") }
                    SegmentedButton(
                        selected = byLines,
                        onClick = { scope.launch { AppGraph.store.setNearbyByLines(true) } },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        icon = {},
                    ) { Text("Lignes") }
                }
                places?.let { list ->
                    if (list.isEmpty()) {
                        AssistChip(onClick = onOpenPlaces, label = { Text("🏠  Définir Maison") })
                    } else {
                        list.sortedBy { if (isHome(it)) 0 else 1 }.forEach { p ->
                            AssistChip(
                                onClick = { onGoToPlace(p) },
                                label = { Text(if (isHome(p)) "${p.emoji}  Rentrer" else "${p.emoji}  ${p.name}", maxLines = 1) },
                            )
                        }
                    }
                }
            }

            // Petite carte : où sont les arrêts autour de toi.
            if (state.hasPermission && state.stations.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                NearbyMap(state.stations.map { it.station }, onOpenStation, onOpenMap)
                Spacer(Modifier.height(4.dp))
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
                        state.stations.mapNotNull { it.offlineSince }.minOrNull()?.let { item { OfflineBanner(it) } }
                        if (state.error == null && state.stations.isEmpty()) {
                            item { MessageBox("Aucun arrêt à proximité", icon = Icons.Filled.Place) }
                        }
                        if (byLines) {
                            items(lineGroups) { g -> LineCard(g, now, onOpenTrip, onOpenTimetable) }
                        } else {
                            items(state.stations) { ns -> StationCard(ns, now, onOpenStation, onOpenTrip) }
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
        ns.departures.take(4).forEachIndexed { i, dep ->
            if (i > 0) HorizontalDivider(Modifier.padding(start = 70.dp))
            DepartureRow(dep, now, onClick = dep.tripId?.let { id ->
                { onOpenTrip(TripDest(id, dep.tripDate, dep.line.label, dep.destination, ns.station.id)) }
            })
        }
    }
}

private fun isHome(p: Place) = p.emoji == "🏠" || p.name.equals("Maison", ignoreCase = true)

@Composable
internal fun LineCard(
    g: LineGroup,
    now: java.time.Instant,
    onOpenTrip: (TripDest) -> Unit,
    onOpenTimetable: (TimetableDest) -> Unit,
) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)) {
        g.directions.forEachIndexed { i, dir ->
            if (i > 0) HorizontalDivider(Modifier.padding(start = 70.dp))
            val first = dir.departures.first()
            Row(
                Modifier.fillMaxWidth()
                    .clickable(enabled = first.tripId != null) {
                        onOpenTrip(TripDest(first.tripId!!, first.tripDate, g.line.label, dir.destination, dir.station.id))
                    }
                    .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(54.dp)) { if (i == 0) LineBadge(g.line, big = true) }
                Column(Modifier.weight(1f)) {
                    Text("→ ${dir.destination}", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        dir.station.name + (dir.station.distanceM?.let { " · $it m" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (first.hasRealtime) LiveDot()
                        Text(
                            TimeUtils.countdown(first.expected, now),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        dir.departures.drop(1).forEach {
                            Text(TimeUtils.countdown(it.expected, now), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        DelayLabel(first.delayMin)
                    }
                }
                IconButton(onClick = {
                    onOpenTimetable(TimetableDest(dir.station.id, dir.station.name, g.line.label, g.line.mode.name, dir.destination))
                }) { Icon(Icons.Filled.Schedule, "Fiche horaire") }
            }
        }
    }
}
