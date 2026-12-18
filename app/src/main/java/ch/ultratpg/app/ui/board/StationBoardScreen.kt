package ch.ultratpg.app.ui.board

import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.runtime.LaunchedEffect
import ch.ultratpg.app.ui.components.nearestQuay
import ch.ultratpg.app.ui.components.openWalkTo
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import ch.ultratpg.app.AppGraph
import ch.ultratpg.app.data.Departure
import ch.ultratpg.app.data.prefs.FavoriteStation
import ch.ultratpg.app.ui.TimetableDest
import ch.ultratpg.app.ui.TripDest
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import ch.ultratpg.app.ui.components.CenteredLoading
import ch.ultratpg.app.ui.components.DepartureRow
import ch.ultratpg.app.ui.components.LineBadge
import ch.ultratpg.app.ui.components.MessageBox
import ch.ultratpg.app.ui.components.OfflineBanner
import ch.ultratpg.app.ui.components.friendlyError
import ch.ultratpg.app.ui.components.rememberNow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class BoardState(
    val departures: List<Departure> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    /** Données enregistrées (pas de réseau) : heure d'enregistrement. */
    val offlineSince: java.time.Instant? = null,
)

class StationBoardViewModel(private val stationId: String) : ViewModel() {
    private val _state = MutableStateFlow(BoardState())
    val state: StateFlow<BoardState> = _state

    init {
        // Rafraîchissement automatique toutes les 30 s tant que l'écran est ouvert.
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
            val b = AppGraph.repository.board(stationId, force)
            _state.value = BoardState(b.departures, loading = false, offlineSince = b.fetchedAt.takeIf { b.offline })
        } catch (e: Exception) {
            _state.value = _state.value.copy(loading = false, refreshing = false, error = friendlyError(e))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StationBoardScreen(
    stationId: String,
    stationName: String,
    onBack: () -> Unit,
    onOpenTrip: (TripDest) -> Unit,
    onPlanFromHere: () -> Unit,
    onOpenTimetable: (TimetableDest) -> Unit = {},
    /** Quai choisi sur la carte : on n'affiche que ses départs (un seul sens). */
    quays: List<String> = emptyList(),
) {
    val vm: StationBoardViewModel = viewModel(key = "board-$stationId") { StationBoardViewModel(stationId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val favorites by AppGraph.store.favorites.collectAsState(initial = emptyList())
    val isFavorite = favorites.any { it.id == stationId }
    val scope = rememberCoroutineScope()
    val now = rememberNow()
    var lineFilter by remember { mutableStateOf<String?>(null) }
    var quayOnly by remember { mutableStateOf(quays.isNotEmpty()) }
    val context = androidx.compose.ui.platform.LocalContext.current
    // L'arrêt avec ses quais (positions et lettres), pour « Y aller » avec Google Maps.
    var station by remember { mutableStateOf<ch.ultratpg.app.data.Station?>(null) }
    LaunchedEffect(stationId) { station = AppGraph.stops.byId(stationId) }

    val onQuay = if (quayOnly) state.departures.filter { it.platform in quays } else state.departures
    val lines = remember(onQuay) {
        onQuay.map { it.line }.distinctBy { it.label }
            .sortedWith(compareBy({ it.label.toIntOrNull() ?: Int.MAX_VALUE }, { it.label }))
    }
    val shown = onQuay.filter { lineFilter == null || it.line.label == lineFilter }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stationName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
                actions = {
                    station?.let { st ->
                        IconButton(onClick = { nearestQuay(st)?.let { openWalkTo(context, it) } }) {
                            Icon(Icons.AutoMirrored.Filled.DirectionsWalk, "Y aller à pied (Google Maps)")
                        }
                    }
                    IconButton(onClick = onPlanFromHere) { Icon(Icons.Filled.Directions, "Itinéraire depuis ici") }
                    IconButton(onClick = {
                        scope.launch { AppGraph.store.toggleFavorite(FavoriteStation(stationId, stationName)) }
                    }) {
                        Icon(
                            if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                            if (isFavorite) "Retirer des favoris" else "Ajouter aux favoris",
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (lines.size > 1 || quays.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (quays.isNotEmpty()) {
                        // Le quai choisi sur la carte ; le décocher montre tous les quais (les deux sens).
                        FilterChip(
                            selected = quayOnly,
                            onClick = { quayOnly = !quayOnly; lineFilter = null },
                            label = { Text("Quai ${quays.joinToString(" · ")}") },
                        )
                    }
                    FilterChip(selected = lineFilter == null, onClick = { lineFilter = null }, label = { Text("Toutes") })
                    lines.forEach { line ->
                        FilterChip(
                            selected = lineFilter == line.label,
                            onClick = { lineFilter = if (lineFilter == line.label) null else line.label },
                            label = { LineBadge(line) },
                        )
                    }
                }
            }
            lineFilter?.let { lf ->
                val line = lines.firstOrNull { it.label == lf }
                // Destination la plus fréquente parmi les prochains départs = direction par défaut.
                val dest = shown.groupingBy { it.destination }.eachCount().maxByOrNull { it.value }?.key
                TextButton(
                    onClick = { onOpenTimetable(TimetableDest(stationId, stationName, lf, line?.mode?.name, dest)) },
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                    Icon(Icons.Filled.Schedule, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Fiche horaire de la ligne $lf (toute la journée)")
                }
                // Le quai d'où part cette ligne (dans le sens du prochain bus).
                val next = shown.firstOrNull()
                val quay = station?.quayFor(next?.platform)
                if (next != null && quay != null) {
                    TextButton(
                        onClick = { openWalkTo(context, quay) },
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.DirectionsWalk, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Aller au quai ${next.platform} (→ ${next.destination})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize()) {
                when {
                    state.loading -> CenteredLoading()
                    state.error != null && state.departures.isEmpty() ->
                        LazyColumn(Modifier.fillMaxSize()) { item { MessageBox(state.error!!, actionLabel = "Réessayer", onAction = { vm.refresh() }) } }
                    shown.isEmpty() ->
                        LazyColumn(Modifier.fillMaxSize()) { item { MessageBox("Aucun départ prévu", icon = Icons.Filled.EventBusy) } }
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        state.offlineSince?.let { item { OfflineBanner(it) } }
                        state.error?.let { err ->
                            item { Text("⚠ $err — données peut-être pas à jour", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
                        }
                        items(shown) { dep ->
                            DepartureRow(dep, now, onClick = dep.tripId?.let { id ->
                                { onOpenTrip(TripDest(id, dep.tripDate, dep.line.label, dep.destination, stationId)) }
                            })
                            HorizontalDivider(Modifier.padding(start = 70.dp))
                        }
                    }
                }
            }
        }
    }
}
