package ch.ultratpg.app.ui.plan

import androidx.compose.runtime.rememberCoroutineScope
import ch.ultratpg.app.ui.components.nearestQuay
import ch.ultratpg.app.ui.components.openWalkTo
import android.app.Application
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TripOrigin
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import ch.ultratpg.app.AppGraph
import ch.ultratpg.app.data.Connection
import ch.ultratpg.app.data.Leg
import ch.ultratpg.app.data.TimeUtils
import ch.ultratpg.app.data.TransitRepository
import ch.ultratpg.app.location.LocationHelper
import ch.ultratpg.app.ui.PlanDest
import ch.ultratpg.app.ui.TripDest
import ch.ultratpg.app.ui.components.CenteredLoading
import ch.ultratpg.app.ui.components.DelayLabel
import ch.ultratpg.app.ui.components.LineBadge
import ch.ultratpg.app.ui.components.MessageBox
import ch.ultratpg.app.ui.components.StationSearchDialog
import ch.ultratpg.app.ui.components.friendlyError
import ch.ultratpg.app.ui.components.modeIcon
import ch.ultratpg.app.ui.components.rememberNow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZonedDateTime

/** Un point de départ / d'arrivée : arrêt, adresse ou « ma position ». */
data class Endpoint(val label: String, val query: String)

data class PlanState(
    val from: Endpoint? = null,
    val to: Endpoint? = null,
    val time: Instant? = null,          // null = maintenant
    val isArrival: Boolean = false,
    val loading: Boolean = false,
    val results: List<Connection>? = null,
    val error: String? = null,
)

class PlanViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(PlanState())
    val state: StateFlow<PlanState> = _state

    fun setFrom(e: Endpoint?) { _state.value = _state.value.copy(from = e); search() }
    fun setTo(e: Endpoint?) { _state.value = _state.value.copy(to = e); search() }
    fun swap() { val s = _state.value; _state.value = s.copy(from = s.to, to = s.from); search() }
    fun setTime(time: Instant?, isArrival: Boolean) { _state.value = _state.value.copy(time = time, isArrival = isArrival); search() }

    fun useMyLocation(asFrom: Boolean) = viewModelScope.launch {
        // Affiche tout de suite qu'on cherche la position (le GPS peut prendre quelques secondes).
        val pending = Endpoint("Ma position (localisation…)", "")
        _state.value = if (asFrom) _state.value.copy(from = pending, loading = true, error = null)
        else _state.value.copy(to = pending, loading = true, error = null)
        val here = LocationHelper.current(getApplication(), maxAgeMs = 120_000) ?: run {
            _state.value = _state.value.copy(
                loading = false,
                error = "Position indisponible. Le GPS est-il activé ? Tu peux aussi choisir un arrêt.",
            )
            return@launch
        }
        val e = Endpoint("Ma position", TransitRepository.coord(here.lat, here.lon))
        if (asFrom) setFrom(e) else setTo(e)
    }

    fun search(force: Boolean = false) {
        val s = _state.value
        val from = s.from?.takeIf { it.query.isNotBlank() } ?: return
        val to = s.to?.takeIf { it.query.isNotBlank() } ?: return
        _state.value = s.copy(loading = true, error = null)
        viewModelScope.launch {
            try {
                val res = AppGraph.repository.connections(from.query, to.query, s.time, s.isArrival, limit = 8, force = force)
                _state.value = _state.value.copy(loading = false, results = res)
            } catch (e: Exception) {
                _state.value = _state.value.copy(loading = false, error = friendlyError(e))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanScreen(request: PlanDest, onOpenTrip: (TripDest) -> Unit) {
    val vm: PlanViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<String?>(null) } // "from" | "to"
    var timeDialog by remember { mutableStateOf(false) }
    val now = rememberNow()

    LaunchedEffect(request) {
        if (request.fromId != null && request.fromName != null) vm.setFrom(Endpoint(request.fromName, request.fromId))
        if (request.toName != null && request.toLat != null && request.toLon != null) {
            vm.setTo(Endpoint(request.toName, TransitRepository.coord(request.toLat, request.toLon)))
        }
        if (request.fromHere) vm.useMyLocation(asFrom = true)
    }

    picking?.let { which ->
        StationSearchDialog(
            title = if (which == "from") "Départ" else "Destination",
            addresses = true,
            onCurrentLocation = { picking = null; vm.useMyLocation(which == "from") },
            onDismiss = { picking = null },
            onPick = { st ->
                picking = null
                val q = if (st.id.isNotBlank()) st.id
                else if (st.lat != null && st.lon != null) TransitRepository.coord(st.lat, st.lon) else st.name
                val e = Endpoint(st.name, q)
                if (which == "from") vm.setFrom(e) else vm.setTo(e)
            },
        )
    }
    if (timeDialog) {
        TimeDialog(
            initialArrival = state.isArrival,
            onDismiss = { timeDialog = false },
            onNow = { timeDialog = false; vm.setTime(null, false) },
            onConfirm = { t, arr -> timeDialog = false; vm.setTime(t, arr) },
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("Itinéraire") }) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        EndpointRow(Icons.Filled.TripOrigin, state.from?.label, "D'où ?") { picking = "from" }
                        HorizontalDivider(Modifier.padding(start = 48.dp))
                        EndpointRow(Icons.Filled.Place, state.to?.label, "Où vas-tu ?") { picking = "to" }
                    }
                    IconButton(onClick = { vm.swap() }) { Icon(Icons.Filled.SwapVert, "Inverser") }
                }
            }
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = true,
                    onClick = { timeDialog = true },
                    leadingIcon = { Icon(Icons.Filled.Schedule, null, Modifier.size(18.dp)) },
                    label = {
                        Text(
                            when (val t = state.time) {
                                null -> "Partir maintenant"
                                else -> (if (state.isArrival) "Arriver à " else "Partir à ") + TimeUtils.hhmm(t)
                            }
                        )
                    },
                )
            }
            when {
                state.loading -> CenteredLoading()
                state.error != null -> MessageBox(state.error!!, actionLabel = "Réessayer", onAction = {
                    if (state.from?.query.isNullOrBlank() && request.fromHere) vm.useMyLocation(true) else vm.search(true)
                })
                state.from == null || state.to == null -> MessageBox(
                    "Choisis un départ et une destination",
                    "Arrêt, adresse ou ta position actuelle",
                    icon = Icons.Filled.Place,
                )
                state.results.isNullOrEmpty() -> MessageBox("Aucun itinéraire trouvé")
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    val list = state.results!!
                    items(list.size) { i ->
                        // Liste triée du plus court au plus long : on signale le premier.
                        ConnectionCard(list[i], now, onOpenTrip, fastest = i == 0 && list.size > 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun EndpointRow(icon: androidx.compose.ui.graphics.vector.ImageVector, value: String?, placeholder: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Text(
            value ?: placeholder,
            color = if (value == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ConnectionCard(
    c: Connection,
    now: Instant,
    onOpenTrip: (TripDest) -> Unit,
    fastest: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clickable { expanded = !expanded }) {
        Column(Modifier.padding(16.dp)) {
            if (fastest) {
                Text("⚡ LE PLUS COURT", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(2.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${TimeUtils.hhmm(c.departure)} → ${TimeUtils.hhmm(c.arrival)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(
                    "${c.durationMin} min",
                    color = if (fastest) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (fastest) FontWeight.SemiBold else null,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                c.legs.forEachIndexed { i, leg ->
                    if (i > 0) Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    when (leg) {
                        is Leg.Walk -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Filled.DirectionsWalk, null, Modifier.size(18.dp))
                            Text("${leg.minutes}'", style = MaterialTheme.typography.bodySmall)
                        }
                        is Leg.Ride -> LineBadge(leg.line)
                    }
                }
            }
            c.firstRide?.let { r ->
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val leave = TimeUtils.minutesUntil(c.departure, now)
                    Text(
                        if (leave <= 0) "Pars maintenant" else "Départ dans $leave min",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text("· ${r.fromName}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    DelayLabel(r.delayMin)
                }
                // Trouver l'arrêt de départ : Google Maps à pied jusqu'au quai de CE bus.
                r.fromStationId?.let { sid ->
                    TextButton(
                        onClick = {
                            scope.launch {
                                val st = AppGraph.stops.byId(sid)
                                val quay = st?.quayFor(r.platform) ?: st?.let { nearestQuay(it) }
                                if (quay != null) openWalkTo(context, quay)
                            }
                        },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.DirectionsWalk, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Aller à l'arrêt ${r.fromName.substringAfter(", ")}" + (r.platform?.let { " · quai $it" } ?: ""),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            AnimatedVisibility(expanded) {
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    JourneyButton(c)
                    c.legs.forEachIndexed { i, leg -> LegDetail(leg, c.legs.getOrNull(i - 1), c.legs.getOrNull(i + 1), onOpenTrip) }
                }
            }
        }
    }
}

/** « Démarrer ce trajet » : notification en direct + alerte avant chaque arrêt où descendre. */
@Composable
private fun JourneyButton(c: Connection) {
    val journey = remember(c) { ch.ultratpg.app.journey.Journey.from(c) } ?: return
    val active by ch.ultratpg.app.journey.JourneyStore.active.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val start = ch.ultratpg.app.journey.rememberJourneyStarter()
    val running = active?.rides?.firstOrNull()?.tripId == journey.rides.first().tripId
    val ride = c.firstRide
    val me by ch.ultratpg.app.ui.components.rememberLiveLocation(enabled = !running)
    val stop by androidx.compose.runtime.produceState<ch.ultratpg.app.location.LatLon?>(null, ride?.fromStationId) {
        value = ride?.fromStationId?.let { AppGraph.stops.byId(it) }
            ?.let { s -> if (s.lat != null && s.lon != null) ch.ultratpg.app.location.LatLon(s.lat, s.lon) else null }
    }
    val now = rememberNow(5_000)
    val problem = ride?.let {
        ch.ultratpg.app.journey.JourneyLogic.startProblem(it.departure, it.fromName, now, me, stop)
    }
    if (running) {
        androidx.compose.material3.OutlinedButton(onClick = { ch.ultratpg.app.journey.JourneyService.stop(context) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.NotificationsOff, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Arrêter le suivi")
        }
    } else {
        androidx.compose.material3.Button(onClick = { start(journey) }, modifier = Modifier.fillMaxWidth(), enabled = problem == null) {
            Icon(Icons.Filled.NotificationsActive, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Démarrer ce trajet")
        }
        if (problem != null) {
            Text(
                problem, Modifier.fillMaxWidth().padding(top = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun WalkButton(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 28.dp, end = 0.dp, top = 0.dp, bottom = 0.dp)) {
        Icon(Icons.AutoMirrored.Filled.DirectionsWalk, null, Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun LegDetail(leg: Leg, prev: Leg?, next: Leg?, onOpenTrip: (TripDest) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    /** Google Maps à pied jusqu'au quai de ce bus (le bon quai si on le connaît). */
    fun walkToQuay(r: Leg.Ride, fallback: Pair<Double, Double>? = null) {
        scope.launch {
            val st = r.fromStationId?.let { AppGraph.stops.byId(it) }
            val quay = st?.quayFor(r.platform) ?: st?.let { nearestQuay(it) }
            when {
                quay != null -> openWalkTo(context, quay)
                fallback != null -> openWalkTo(context, fallback.first, fallback.second)
            }
        }
    }
    when (leg) {
        is Leg.Walk -> Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.DirectionsWalk, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text("Marche ${leg.minutes} min" + (leg.toName?.let { " jusqu'à $it" } ?: ""), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Les bouts à pied dans Google Maps : jusqu'au quai du bus suivant, ou jusqu'à la destination.
            val point = leg.toLat?.let { la -> leg.toLon?.let { lo -> la to lo } }
            val nextRide = next as? Leg.Ride
            // La 1re marche a déjà son bouton en haut de la carte : pas de doublon.
            if ((nextRide != null && prev != null) || (nextRide == null && point != null)) {
                WalkButton(
                    when {
                        nextRide != null -> "Aller à l'arrêt ${nextRide.fromName.substringAfter(", ")}" + (nextRide.platform?.let { " · quai $it" } ?: "")
                        else -> "Aller à pied jusqu'à l'arrivée"
                    },
                ) { if (nextRide != null) walkToQuay(nextRide, point) else point?.let { openWalkTo(context, it.first, it.second) } }
            }
        }
        is Leg.Ride -> Row(
            Modifier.fillMaxWidth().let { m ->
                if (leg.tripId != null) m.clickable { onOpenTrip(TripDest(leg.tripId, leg.tripDate, leg.line.label, leg.destination, leg.fromStationId)) } else m
            },
            verticalAlignment = Alignment.Top,
        ) {
            Icon(modeIcon(leg.line.mode), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LineBadge(leg.line)
                    Text("→ ${leg.destination}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("${TimeUtils.hhmm(leg.departure)}  ${leg.fromName}" + (leg.platform?.let { " (quai $it)" } ?: ""), fontWeight = FontWeight.Medium)
                // Changement sans marche indiquée (même arrêt, autre quai) : on aide quand même à trouver le quai.
                if (prev is Leg.Ride && leg.platform != null && leg.platform != prev.platform) {
                    WalkButton("Aller au quai ${leg.platform}") { walkToQuay(leg) }
                }
                Text(if (leg.stopCount == 1) "1 arrêt" else "${leg.stopCount} arrêts", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${TimeUtils.hhmm(leg.arrival)}  ${leg.toName}", fontWeight = FontWeight.Medium)
                if (leg.tripId != null) Text("Suivre ce véhicule ›", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(
    initialArrival: Boolean,
    onDismiss: () -> Unit,
    onNow: () -> Unit,
    onConfirm: (Instant, Boolean) -> Unit,
) {
    val nowZ = remember { ZonedDateTime.now(TimeUtils.ZONE) }
    val pickerState = rememberTimePickerState(nowZ.hour, nowZ.minute, is24Hour = true)
    var arrival by remember { mutableStateOf(initialArrival) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                var t = nowZ.withHour(pickerState.hour).withMinute(pickerState.minute).withSecond(0)
                // Une heure déjà passée de plus de 1 h = demain.
                if (t.isBefore(nowZ.minusHours(1))) t = t.plusDays(1)
                onConfirm(t.toInstant(), arrival)
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onNow) { Text("Maintenant") } },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !arrival, onClick = { arrival = false }, label = { Text("Départ") })
                    FilterChip(selected = arrival, onClick = { arrival = true }, label = { Text("Arrivée") })
                }
                Spacer(Modifier.height(12.dp))
                TimePicker(state = pickerState)
            }
        },
    )
}
