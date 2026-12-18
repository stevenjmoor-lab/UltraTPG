package ch.ultratpg.app.ui.trip

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import ch.ultratpg.app.AppGraph
import ch.ultratpg.app.data.Line
import ch.ultratpg.app.data.Mode
import ch.ultratpg.app.data.TimeUtils
import ch.ultratpg.app.data.TripDetail
import ch.ultratpg.app.data.TripEstimator
import ch.ultratpg.app.data.TripStop
import ch.ultratpg.app.data.VehicleEstimate
import ch.ultratpg.app.ui.TripDest
import ch.ultratpg.app.ui.components.CenteredLoading
import ch.ultratpg.app.ui.components.DelayLabel
import ch.ultratpg.app.ui.components.LineBadge
import ch.ultratpg.app.ui.components.MapLibreView
import ch.ultratpg.app.ui.components.MessageBox
import ch.ultratpg.app.ui.components.dotIcon
import ch.ultratpg.app.ui.components.MapIcons
import ch.ultratpg.app.ui.components.placeMe
import ch.ultratpg.app.ui.components.rememberLiveLocation
import ch.ultratpg.app.ui.components.friendlyError
import ch.ultratpg.app.ui.components.lineColor
import ch.ultratpg.app.ui.components.rememberNow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.maplibre.android.annotations.Marker
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.annotations.PolylineOptions
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import java.time.Instant

data class TripState(val trip: TripDetail? = null, val loading: Boolean = true, val error: String? = null)

class TripViewModel(private val tripId: String, private val date: String?) : ViewModel() {
    private val _state = MutableStateFlow(TripState())
    val state: StateFlow<TripState> = _state

    init {
        viewModelScope.launch {
            while (isActive) {
                load(false)
                delay(30_000)
            }
        }
    }

    fun refresh() = viewModelScope.launch { load(true) }

    private suspend fun load(force: Boolean) {
        try {
            val t = AppGraph.repository.trip(tripId, date, force)
            _state.value = if (t == null) TripState(null, false, "Course introuvable (peut-être un bus de remplacement)")
            else TripState(t, false)
        } catch (e: Exception) {
            _state.value = _state.value.copy(loading = false, error = friendlyError(e))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripScreen(dest: TripDest, onBack: () -> Unit, onOpenStation: (String, String) -> Unit) {
    val vm: TripViewModel = viewModel(key = "trip-${dest.tripId}-${dest.date}") { TripViewModel(dest.tripId, dest.date) }
    val state by vm.state.collectAsStateWithLifecycle()
    val now = rememberNow(5_000)
    val trip = state.trip
    val estimate = remember(trip, now) { trip?.let { TripEstimator.estimate(it.stops, now) } }
    val line = trip?.line ?: Line(dest.line, Mode.BUS)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LineBadge(line)
                        Spacer(Modifier.width(10.dp))
                        Text("→ ${trip?.destination ?: dest.destination}", maxLines = 1)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
                actions = { IconButton(onClick = { vm.refresh() }) { Icon(Icons.Filled.Refresh, "Actualiser") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            when {
                state.loading && trip == null -> CenteredLoading()
                trip == null -> MessageBox(state.error ?: "Course introuvable", actionLabel = "Réessayer", onAction = { vm.refresh() })
                else -> {
                    TripMap(trip, estimate, Modifier.fillMaxWidth().height(240.dp))
                    StatusBanner(trip, estimate)
                    Timeline(trip, estimate, dest.highlightStationId, now, onOpenStation)
                }
            }
        }
    }
}

@Composable
private fun StatusBanner(trip: TripDetail, est: VehicleEstimate?) {
    val text = when {
        trip.cancelled -> "❌ Cette course est supprimée"
        est == null -> "Position inconnue"
        est.state == VehicleEstimate.State.NOT_STARTED -> "Pas encore parti de ${trip.stops.first().name}"
        est.state == VehicleEstimate.State.FINISHED -> "Arrivé au terminus"
        est.atStop -> "À l'arrêt ${trip.stops[est.lastStopIndex].name}"
        else -> "Entre ${trip.stops[est.lastStopIndex].name} et ${trip.stops[est.lastStopIndex + 1].name}"
    }
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(text, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(
                "Position estimée d'après les horaires en temps réel",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
            )
        }
    }
}

@Composable
private fun Timeline(
    trip: TripDetail,
    est: VehicleEstimate?,
    highlightId: String?,
    now: Instant,
    onOpenStation: (String, String) -> Unit,
) {
    val listState = rememberLazyListState()
    val color = lineColor(trip.line)
    // Au premier affichage, on centre la liste sur l'arrêt choisi (ou la position du bus).
    LaunchedEffect(trip.stops.size) {
        val target = trip.stops.indexOfFirst { it.stationId == highlightId }.takeIf { it >= 0 } ?: est?.lastStopIndex ?: 0
        listState.scrollToItem((target - 2).coerceAtLeast(0))
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        itemsIndexed(trip.stops) { i, stop ->
            val passed = est != null && (est.state == VehicleEstimate.State.FINISHED ||
                (est.state == VehicleEstimate.State.RUNNING && (i < est.lastStopIndex || (i == est.lastStopIndex && !est.atStop))))
            val here = est != null && est.state == VehicleEstimate.State.RUNNING && est.atStop && i == est.lastStopIndex
            val busAfter = est != null && est.state == VehicleEstimate.State.RUNNING && !est.atStop && i == est.lastStopIndex
            StopRow(
                stop = stop,
                first = i == 0,
                last = i == trip.stops.lastIndex,
                passed = passed,
                vehicleHere = here || (est?.state == VehicleEstimate.State.NOT_STARTED && i == 0),
                vehicleAfter = busAfter,
                highlighted = stop.stationId != null && stop.stationId == highlightId,
                color = color,
                now = now,
                onClick = stop.stationId?.let { id -> { onOpenStation(id, stop.name) } },
                vehicleEmoji = when (trip.line.mode) { Mode.TRAM -> "🚋"; Mode.TRAIN -> "🚆"; Mode.BOAT -> "⛴️"; else -> "🚌" },
            )
        }
    }
}

@Composable
private fun StopRow(
    stop: TripStop,
    first: Boolean,
    last: Boolean,
    passed: Boolean,
    vehicleHere: Boolean,
    vehicleAfter: Boolean,
    highlighted: Boolean,
    color: Color,
    now: Instant,
    onClick: (() -> Unit)?,
    vehicleEmoji: String = "🚌",
) {
    val faded = if (passed) 0.45f else 1f
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val time = if (last) stop.arrival else stop.departure
        Column(Modifier.width(56.dp), horizontalAlignment = Alignment.End) {
            Text(time?.let { TimeUtils.hhmm(it) } ?: "", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = faded))
            val sched = if (last) stop.arrivalScheduled else stop.departureScheduled
            if (sched != null && time != null && sched != time) {
                Text(TimeUtils.hhmm(sched), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Ligne verticale + pastille
        Box(Modifier.width(40.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.width(4.dp).weight(1f).background(if (first) Color.Transparent else color.copy(alpha = faded)))
                Box(Modifier.width(4.dp).weight(1f).background(if (last) Color.Transparent else color.copy(alpha = if (passed && !vehicleAfter) faded else 1f)))
            }
            Box(
                Modifier.size(if (vehicleHere) 20.dp else 12.dp)
                    .background(Color.White, CircleShape)
                    .padding(if (vehicleHere) 3.dp else 2.dp)
                    .background(if (vehicleHere) MaterialTheme.colorScheme.primary else color.copy(alpha = faded), CircleShape),
            )
            if (vehicleAfter) {
                Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                    Text(vehicleEmoji)
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                stop.name,
                fontWeight = if (highlighted || vehicleHere) FontWeight.Bold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = faded),
                maxLines = 1,
            )
            if (!passed) {
                val t = time
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DelayLabel(stop.delayMin)
                    if (t != null && t.isAfter(now)) {
                        Text("dans ${TimeUtils.countdown(t, now)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun TripMap(trip: TripDetail, est: VehicleEstimate?, modifier: Modifier) {
    val context = LocalContext.current
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var busMarker by remember { mutableStateOf<Marker?>(null) }
    var meMarker by remember { mutableStateOf<Marker?>(null) }
    val live by rememberLiveLocation()
    val color = lineColor(trip.line).toArgb()
    val primary = MaterialTheme.colorScheme.primary.toArgb()
    val points = remember(trip) { trip.stops.mapNotNull { s -> if (s.lat != null && s.lon != null) LatLng(s.lat, s.lon) else null } }
    val center = points.getOrNull(points.size / 2) ?: LatLng(46.2044, 6.1432)

    MapLibreView(modifier, center, 13.0) { map = it }

    // Tracé de la ligne + arrêts (une fois)
    LaunchedEffect(map, trip) {
        val m = map ?: return@LaunchedEffect
        m.clear()
        busMarker = null
        meMarker = m.placeMe(context, null, live)
        if (points.size >= 2) {
            m.addPolyline(PolylineOptions().addAll(points).color(color).width(5f))
            val stopIcon = dotIcon(context, color, 12)
            trip.stops.forEach { s ->
                if (s.lat != null && s.lon != null) m.addMarker(MarkerOptions().position(LatLng(s.lat, s.lon)).title(s.name).icon(stopIcon))
            }
            val bounds = LatLngBounds.Builder().includes(points).build()
            m.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, 60))
        }
    }
    // Position estimée du véhicule (mise à jour toutes les 5 s)
    LaunchedEffect(map, est?.lat, est?.lon) {
        val m = map ?: return@LaunchedEffect
        val show = est != null && est.lat != null && est.lon != null && est.state != VehicleEstimate.State.FINISHED
        val current = busMarker?.takeIf { m.markers.contains(it) }
        when {
            !show -> { current?.let { m.removeMarker(it) }; busMarker = null }
            current != null -> { current.position = LatLng(est!!.lat!!, est.lon!!); m.updateMarker(current) }
            else -> busMarker = m.addMarker(
                MarkerOptions().position(LatLng(est!!.lat!!, est.lon!!)).title("Position estimée")
                    .icon(MapIcons.vehicle(context, color, trip.line.mode))
            )
        }
    }
    // Ma position en direct
    LaunchedEffect(map, live) {
        val m = map ?: return@LaunchedEffect
        meMarker = m.placeMe(context, meMarker, live)
    }
}
