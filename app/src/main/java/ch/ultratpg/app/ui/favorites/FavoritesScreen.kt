package ch.ultratpg.app.ui.favorites

import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.compose.material.icons.filled.Widgets
import ch.ultratpg.app.widget.DeparturesWidget
import android.Manifest
import android.app.Application
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import ch.ultratpg.app.data.TimeUtils
import ch.ultratpg.app.data.prefs.SmartTrip
import ch.ultratpg.app.location.LocationHelper
import ch.ultratpg.app.smart.SmartTripEngine
import ch.ultratpg.app.smart.SmartTripScheduler
import ch.ultratpg.app.smart.Suggestion
import ch.ultratpg.app.ui.TripDest
import ch.ultratpg.app.ui.components.DepartureRow
import ch.ultratpg.app.ui.components.MessageBox
import ch.ultratpg.app.ui.components.rememberNow
import ch.ultratpg.app.ui.plan.ConnectionCard
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

data class FavoritesState(
    val suggestions: List<Suggestion> = emptyList(),
    val boards: Map<String, List<Departure>> = emptyMap(),
)

class FavoritesViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(FavoritesState())
    val state: StateFlow<FavoritesState> = _state

    init {
        viewModelScope.launch {
            while (isActive) {
                load()
                delay(30_000)
            }
        }
    }

    fun reload() = viewModelScope.launch { load() }

    private suspend fun load() = coroutineScope {
        val store = AppGraph.store
        val repo = AppGraph.repository
        val sugg = async {
            runCatching {
                val trips = store.snapshotTrips()
                val places = store.snapshotPlaces().associateBy { it.id }
                val active = SmartTripEngine.activeTrips(trips, ZonedDateTime.now(TimeUtils.ZONE))
                if (active.isEmpty()) return@runCatching emptyList<Suggestion>()
                val here = if (active.any { it.checkLocation }) LocationHelper.current(getApplication()) else null
                SmartTripEngine.matchLocation(active, places, here).mapNotNull { (trip, ok) ->
                    SmartTripEngine.buildSuggestion(repo, trip, places, ok, force = false)
                }
            }.getOrDefault(emptyList())
        }
        val boards = async {
            store.favorites.first().map { f ->
                async { f.id to runCatching { repo.departures(f.id).filter { !it.cancelled }.take(3) }.getOrDefault(emptyList()) }
            }.awaitAll().toMap()
        }
        _state.value = FavoritesState(sugg.await(), boards.await())
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    onOpenStation: (String, String) -> Unit,
    onOpenTrip: (TripDest) -> Unit,
    onEditTrip: (String?) -> Unit,
    onOpenPlaces: () -> Unit,
) {
    val vm: FavoritesViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val favorites by AppGraph.store.favorites.collectAsState(initial = emptyList())
    val trips by AppGraph.store.smartTrips.collectAsState(initial = emptyList())
    val places by AppGraph.store.places.collectAsState(initial = emptyList())
    val placeMap = places.associateBy { it.id }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val now = rememberNow()

    // Recharge quand les favoris / trajets changent.
    LaunchedEffect(favorites.size, trips) { vm.reload() }

    // Permissions nécessaires aux notifications intelligentes
    var permTick by remember { mutableIntStateOf(0) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permTick++ }
    val fgLocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permTick++ }
    val bgLocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permTick++; SmartTripScheduler.refreshNow(context) }
    val needNotif = remember(permTick, trips) { trips.isNotEmpty() && !LocationHelper.hasNotifications(context) }
    val needFgLoc = remember(permTick, trips) { trips.any { it.checkLocation } && !LocationHelper.hasLocation(context) }
    val needBgLoc = remember(permTick, trips) { trips.any { it.checkLocation } && LocationHelper.hasLocation(context) && !LocationHelper.hasBackgroundLocation(context) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Favoris") },
                actions = {
                    val ctx = LocalContext.current
                    val wm = remember { AppWidgetManager.getInstance(ctx) }
                    if (wm.isRequestPinAppWidgetSupported) {
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.Widgets, "Ajouter un widget à l'écran d'accueil") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Widget Départs (un arrêt)") },
                                    onClick = { menu = false; wm.requestPinAppWidget(ComponentName(ctx, DeparturesWidget::class.java), null, null) },
                                )
                                DropdownMenuItem(
                                    text = { Text("Widget Trajet du jour (matin / soir)") },
                                    onClick = { menu = false; wm.requestPinAppWidget(ComponentName(ctx, ch.ultratpg.app.widget.DynamicWidget::class.java), null, null) },
                                )
                                DropdownMenuItem(
                                    text = { Text("Widget Autour de moi (arrêt le plus proche)") },
                                    onClick = { menu = false; wm.requestPinAppWidget(ComponentName(ctx, ch.ultratpg.app.widget.NearbyWidget::class.java), null, null) },
                                )
                            }
                        }
                    }
                    TextButton(onClick = onOpenPlaces) { Icon(Icons.Filled.Home, null); Spacer(Modifier.width(6.dp)); Text("Mes lieux") }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {

            // ---- Suggestion du moment --------------------------------------
            items(state.suggestions, key = { "s" + it.trip.id }) { s ->
                Card(
                    Modifier.fillMaxWidth().padding(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Column(Modifier.padding(top = 14.dp, bottom = 6.dp)) {
                        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("${s.from.emoji} ${s.from.name} → ${s.to.emoji} ${s.to.name}", fontWeight = FontWeight.Bold)
                        }
                        Text(
                            if (s.locationConfirmed) "Tu es à ${s.from.name}, voici tes prochains départs" else "D'après ton horaire habituel",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        if (s.connections.isEmpty()) Text("Aucune connexion trouvée", Modifier.padding(16.dp))
                        s.connections.take(2).forEachIndexed { i, c -> ConnectionCard(c, now, onOpenTrip, fastest = i == 0 && s.connections.size > 1) }
                    }
                }
            }

            // ---- Trajets intelligents --------------------------------------
            item { SectionTitle("Trajets intelligents") }
            if (needNotif || needFgLoc || needBgLoc) {
                item {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.NotificationsActive, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text("Autorisations à donner", fontWeight = FontWeight.Bold)
                            }
                            if (needNotif && Build.VERSION.SDK_INT >= 33) {
                                Text("Les notifications, pour recevoir tes prochains départs.")
                                OutlinedButton(onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Autoriser les notifications") }
                            }
                            if (needFgLoc) {
                                Text("La localisation, pour savoir si tu es à la maison ou au travail.")
                                OutlinedButton(onClick = {
                                    fgLocLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                                }) { Text("Autoriser la localisation") }
                            } else if (needBgLoc && Build.VERSION.SDK_INT >= 29) {
                                Text("Choisis « Toujours autoriser » pour que l'app vérifie où tu es au début de la plage horaire, même fermée. Sinon les notifs se basent sur l'heure seule.")
                                OutlinedButton(onClick = { bgLocLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }) { Text("Toujours autoriser") }
                            }
                        }
                    }
                }
            }
            items(trips, key = { "t" + it.id }) { trip ->
                SmartTripRow(
                    trip = trip,
                    fromLabel = placeMap[trip.fromPlaceId]?.let { "${it.emoji} ${it.name}" } ?: "?",
                    toLabel = placeMap[trip.toPlaceId]?.let { "${it.emoji} ${it.name}" } ?: "?",
                    onToggle = { enabled ->
                        scope.launch {
                            AppGraph.store.saveTrip(trip.copy(enabled = enabled))
                            SmartTripScheduler.scheduleNextStart(context, AppGraph.store.snapshotTrips())
                            SmartTripScheduler.refreshNow(context)
                        }
                    },
                    onClick = { onEditTrip(trip.id) },
                )
            }
            item {
                OutlinedButton(onClick = { onEditTrip(null) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp))
                    Text(if (trips.isEmpty()) "Créer un trajet (ex. Maison → Travail)" else "Ajouter un trajet")
                }
            }

            // ---- Arrêts favoris ---------------------------------------------
            item { SectionTitle("Mes arrêts") }
            if (favorites.isEmpty()) {
                item {
                    MessageBox(
                        "Pas encore d'arrêt favori",
                        "Ouvre un arrêt et touche l'étoile pour l'ajouter ici",
                        icon = Icons.Filled.StarBorder,
                    )
                }
            }
            items(favorites, key = { "f" + it.id }) { fav ->
                Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenStation(fav.id, fav.name) }.padding(16.dp, 12.dp, 8.dp, 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(fav.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onOpenStation(fav.id, fav.name) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Ouvrir") }
                    }
                    val deps = state.boards[fav.id]
                    when {
                        deps == null -> Text("Chargement…", Modifier.padding(16.dp, 0.dp, 16.dp, 12.dp))
                        deps.isEmpty() -> Text("Aucun départ prévu", Modifier.padding(16.dp, 0.dp, 16.dp, 12.dp))
                        else -> deps.forEachIndexed { i, d ->
                            if (i > 0) HorizontalDivider(Modifier.padding(start = 70.dp))
                            DepartureRow(d, now, onClick = d.tripId?.let { id ->
                                { onOpenTrip(TripDest(id, d.tripDate, d.line.label, d.destination, fav.id)) }
                            })
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 6.dp),
    )
}

@Composable
private fun SmartTripRow(trip: SmartTrip, fromLabel: String, toLabel: String, onToggle: (Boolean) -> Unit, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable(onClick = onClick)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("$fromLabel → $toLabel", fontWeight = FontWeight.SemiBold)
                Text(
                    "${trip.dayLabel()} · ${SmartTrip.fmt(trip.startMin)}–${SmartTrip.fmt(trip.endMin)}" +
                        if (trip.checkLocation) " · 📍" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = trip.enabled, onCheckedChange = onToggle)
        }
    }
}
