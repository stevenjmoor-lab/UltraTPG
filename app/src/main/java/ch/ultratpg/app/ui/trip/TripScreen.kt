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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.Tram
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.MyLocation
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
    val now = rememberNow(1_000) // chaque seconde : le bus avance en continu
    val trip = state.trip
    val estimate = remember(trip, now) { trip?.let { TripEstimator.estimate(it.stops, now) } }
    val line = trip?.line ?: Line(dest.line, Mode.BUS)
    val context = LocalContext.current
    val active by ch.ultratpg.app.journey.JourneyStore.active.collectAsStateWithLifecycle()
    val following = active?.rides?.any { it.tripId == dest.tripId } == true
    val startJourney = ch.ultratpg.app.journey.rememberJourneyStarter()
    var choosingStop by remember { mutableStateOf(false) }
    val me by ch.ultratpg.app.ui.components.rememberLiveLocation(enabled = !following)
    /** Avant d'ouvrir « Où descends-tu ? » : assez près de l'arrêt de départ ou du bus ? */
    fun startProblem(): String? {
        val t = trip ?: return null
        val busAt = when (estimate?.state) {
            VehicleEstimate.State.RUNNING -> estimate.lastStopIndex
            VehicleEstimate.State.FINISHED -> t.stops.lastIndex
            else -> -1
        }
        val board = t.stops.indexOfFirst { it.stationId != null && it.stationId == dest.highlightStationId }
            .takeIf { it > busAt }?.let { t.stops[it] }
        val busPos = estimate?.let { e -> if (e.lat != null && e.lon != null) ch.ultratpg.app.location.LatLon(e.lat, e.lon) else null }
        if (estimate?.state == VehicleEstimate.State.FINISHED) return "Cette course est terminée"
        return ch.ultratpg.app.journey.JourneyLogic.startProblem(
            departure = board?.departure, stopName = board?.name, now = now, me = me,
            stop = board?.let { b -> if (b.lat != null && b.lon != null) ch.ultratpg.app.location.LatLon(b.lat, b.lon) else null },
            bus = busPos,
        )
    }

    if (choosingStop && trip != null) {
        AlightDialog(trip, estimate, dest.highlightStationId, onDismiss = { choosingStop = false }) { board, alight ->
            choosingStop = false
            startJourney(
                ch.ultratpg.app.journey.Journey(
                    listOf(
                        ch.ultratpg.app.journey.JourneyRide(
                            tripId = dest.tripId, tripDate = dest.date, line = trip.line.label, destination = trip.destination,
                            fromStationId = board?.stationId, fromName = board?.name,
                            toStationId = alight.stationId, toName = alight.name, platform = board?.platform,
                            arrivalEpoch = (alight.arrival ?: java.time.Instant.now().plusSeconds(3600)).epochSecond,
                        ),
                    ),
                ),
            )
        }
    }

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
                actions = {
                    // Alerte de descente : choisir son arrêt, ou arrêter le suivi.
                    IconButton(onClick = {
                        if (following) ch.ultratpg.app.journey.JourneyService.stop(context)
                        else startProblem()?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show() }
                            ?: run { choosingStop = true }
                    }, enabled = trip != null) {
                        Icon(
                            if (following) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsNone,
                            if (following) "Arrêter l'alerte" else "Me prévenir avant mon arrêt",
                            tint = if (following) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current,
                        )
                    }
                    IconButton(onClick = { vm.refresh() }) { Icon(Icons.Filled.Refresh, "Actualiser") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            when {
                state.loading && trip == null -> CenteredLoading()
                trip == null -> MessageBox(state.error ?: "Course introuvable", actionLabel = "Réessayer", onAction = { vm.refresh() })
                else -> {
                    TripMap(trip, estimate, Modifier.fillMaxWidth().height(240.dp))
                    if (trip.cancelled) CancelledBanner()
                    Timeline(trip, estimate, dest.highlightStationId, now, onOpenStation)
                }
            }
        }
    }
}

/** « Où descends-tu ? » : les arrêts encore à venir sur cette course. */
@Composable
private fun AlightDialog(
    trip: TripDetail,
    est: VehicleEstimate?,
    boardId: String?,
    onDismiss: () -> Unit,
    onPick: (board: TripStop?, alight: TripStop) -> Unit,
) {
    val busAt = when (est?.state) {
        VehicleEstimate.State.RUNNING -> est.lastStopIndex
        VehicleEstimate.State.FINISHED -> trip.stops.lastIndex
        else -> -1
    }
    // Si je suis à un arrêt que le bus n'a pas encore atteint, j'y monte ; sinon je suis déjà dedans.
    val boardIdx = trip.stops.indexOfFirst { it.stationId != null && it.stationId == boardId }.takeIf { it > busAt }
    val from = (boardIdx ?: busAt) + 1
    val choices = trip.stops.withIndex().drop(from.coerceAtLeast(1))
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Où descends-tu ?") },
        text = {
            if (choices.isEmpty()) Text("Plus d'arrêt à venir sur cette course.")
            else androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(choices.size) { k ->
                    val (_, stop) = choices[k]
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(boardIdx?.let { trip.stops[it] }, stop) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stop.arrival?.let { TimeUtils.hhmm(it) } ?: "", Modifier.width(56.dp), fontWeight = FontWeight.SemiBold)
                        Text(stop.name, maxLines = 1)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Seule info gardée sous la carte : une course supprimée (la position se voit sur la carte). */
@Composable
private fun CancelledBanner() {
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Text(
            "❌ Cette course est supprimée",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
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
            // Le bus glisse d'un arrêt au suivant : dans la 1re moitié il est sous l'arrêt i, ensuite au-dessus de i+1.
            val moving = est != null && est.state == VehicleEstimate.State.RUNNING && !est.atStop
            val busOffset: Float? = when {
                !moving -> null
                i == est!!.lastStopIndex && est.fraction < 0.5 -> est.fraction.toFloat()
                i == est!!.lastStopIndex + 1 && est.fraction >= 0.5 -> (est.fraction - 1).toFloat()
                else -> null
            }
            StopRow(
                stop = stop,
                first = i == 0,
                last = i == trip.stops.lastIndex,
                passed = passed,
                vehicleHere = here || (est?.state == VehicleEstimate.State.NOT_STARTED && i == 0),
                vehicleAfter = busAfter,
                vehicleOffset = busOffset,
                highlighted = stop.stationId != null && stop.stationId == highlightId,
                color = color,
                now = now,
                onClick = stop.stationId?.let { id -> { onOpenStation(id, stop.name) } },
                vehicleIcon = when (trip.line.mode) { Mode.TRAM -> Icons.Filled.Tram; Mode.TRAIN -> Icons.Filled.Train; Mode.BOAT -> Icons.Filled.DirectionsBoat; else -> Icons.Filled.DirectionsBus },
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
    /** Position du bus en mouvement, en hauteurs de ligne depuis le centre de cet arrêt (-0.5..0.5). */
    vehicleOffset: Float?,
    highlighted: Boolean,
    color: Color,
    now: Instant,
    onClick: (() -> Unit)?,
    vehicleIcon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Filled.DirectionsBus,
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
            if (vehicleOffset != null) {
                // Glissement fluide entre deux mises à jour (chaque seconde).
                val off by androidx.compose.animation.core.animateFloatAsState(
                    vehicleOffset,
                    androidx.compose.animation.core.tween(1_000, easing = androidx.compose.animation.core.LinearEasing),
                    label = "bus",
                )
                Box(
                    Modifier.offset(y = 56.dp * off).size(26.dp)
                        .background(Color.White, CircleShape).padding(2.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(vehicleIcon, null, Modifier.size(16.dp), tint = Color.White) }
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
                    if (t != null && TimeUtils.minutesUntil(t, now) > 0) {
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

    // On suit le bus, zoomé dessus, tant qu'on ne déplace pas la carte soi-même.
    var follow by remember { mutableStateOf(true) }
    var framed by remember { mutableStateOf(false) }

    Box(modifier) {
        MapLibreView(Modifier.fillMaxSize(), center, 13.0) { m ->
            map = m
            m.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) follow = false
            }
        }
        if (!follow) {
            androidx.compose.material3.SmallFloatingActionButton(
                onClick = { follow = true; framed = false },
                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
            ) { Icon(Icons.Filled.MyLocation, "Suivre le bus") }
        }
    }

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
            if (!framed) {
                val bounds = LatLngBounds.Builder().includes(points).build()
                m.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, 60))
            }
        }
    }
    // Position estimée du véhicule : glisse en continu (mise à jour chaque seconde, animée).
    LaunchedEffect(map, est?.lat, est?.lon, follow) {
        val m = map ?: return@LaunchedEffect
        val show = est != null && est.lat != null && est.lon != null && est.state != VehicleEstimate.State.FINISHED
        val current = busMarker?.takeIf { m.markers.contains(it) }
        if (!show) {
            current?.let { m.removeMarker(it) }
            busMarker = null
            return@LaunchedEffect
        }
        val target = LatLng(est!!.lat!!, est.lon!!)
        if (current == null) {
            busMarker = m.addMarker(
                MarkerOptions().position(target).title("Position estimée")
                    .icon(MapIcons.vehicle(context, color, trip.line.mode))
            )
        } else {
            val from = current.position
            val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).setDuration(1_000)
            anim.interpolator = android.view.animation.LinearInterpolator()
            anim.addUpdateListener { a ->
                val f = a.animatedValue as Float
                current.position = LatLng(from.latitude + (target.latitude - from.latitude) * f, from.longitude + (target.longitude - from.longitude) * f)
                m.updateMarker(current)
            }
            anim.start()
        }
        if (follow) {
            if (!framed) {
                // Premier cadrage : zoomé sur le bus pour bien voir où il est.
                m.animateCamera(CameraUpdateFactory.newLatLngZoom(target, 15.0), 600)
                framed = true
            } else {
                m.easeCamera(CameraUpdateFactory.newLatLng(target), 1_000)
            }
        }
    }
    // Ma position en direct
    LaunchedEffect(map, live) {
        val m = map ?: return@LaunchedEffect
        meMarker = m.placeMe(context, meMarker, live)
    }
}
