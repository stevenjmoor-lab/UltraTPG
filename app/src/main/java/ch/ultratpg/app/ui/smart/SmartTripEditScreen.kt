package ch.ultratpg.app.ui.smart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.ultratpg.app.AppGraph
import ch.ultratpg.app.data.prefs.Place
import ch.ultratpg.app.data.prefs.SmartTrip
import ch.ultratpg.app.smart.SmartTripScheduler
import kotlinx.coroutines.launch
import java.time.DayOfWeek

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SmartTripEditScreen(tripId: String?, onBack: () -> Unit, onOpenPlaces: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val places by AppGraph.store.places.collectAsState(initial = emptyList())
    val trips by AppGraph.store.smartTrips.collectAsState(initial = null)
    val existing = trips?.firstOrNull { it.id == tripId }

    var fromId by remember { mutableStateOf<String?>(null) }
    var toId by remember { mutableStateOf<String?>(null) }
    var start by remember { mutableStateOf(7 * 60) }
    var end by remember { mutableStateOf(8 * 60 + 30) }
    var days by remember { mutableStateOf(listOf(1, 2, 3, 4, 5)) }
    var checkLocation by remember { mutableStateOf(true) }
    var createReturn by remember { mutableStateOf(tripId == null) }
    var retStart by remember { mutableStateOf(17 * 60) }
    var retEnd by remember { mutableStateOf(19 * 60) }
    var editingTime by remember { mutableStateOf<String?>(null) }
    var initialized by remember { mutableStateOf(false) }

    // Pré-remplissage : trajet existant, ou Maison → Travail si ces lieux existent.
    LaunchedEffect(existing, places, trips) {
        if (initialized || trips == null) return@LaunchedEffect
        if (existing != null) {
            fromId = existing.fromPlaceId; toId = existing.toPlaceId
            start = existing.startMin; end = existing.endMin
            days = existing.days; checkLocation = existing.checkLocation
            initialized = true
        } else if (places.size >= 2) {
            fromId = places[0].id; toId = places[1].id
            initialized = true
        }
    }

    editingTime?.let { which ->
        val initial = when (which) { "start" -> start; "end" -> end; "rs" -> retStart; else -> retEnd }
        TimePickDialog(initial, onDismiss = { editingTime = null }) { m ->
            when (which) { "start" -> start = m; "end" -> end = m; "rs" -> retStart = m; else -> retEnd = m }
            editingTime = null
        }
    }

    val valid = fromId != null && toId != null && fromId != toId && days.isNotEmpty() && end > start &&
        (!createReturn || retEnd > retStart)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (tripId == null) "Nouveau trajet" else "Modifier le trajet") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
                actions = {
                    if (tripId != null) IconButton(onClick = {
                        scope.launch {
                            AppGraph.store.deleteTrip(tripId)
                            SmartTripScheduler.refreshNow(context)
                            onBack()
                        }
                    }) { Icon(Icons.Filled.Delete, "Supprimer") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (places.size < 2) {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Commence par enregistrer tes lieux", fontWeight = FontWeight.Bold)
                        Text("Par exemple 🏠 Maison et 💼 Travail. Il en faut au moins deux.")
                        Button(onClick = onOpenPlaces) { Icon(Icons.Filled.Home, null); Spacer(Modifier.padding(3.dp)); Text("Mes lieux") }
                    }
                }
            }

            Label("Départ")
            PlaceChips(places, fromId) { fromId = it }
            Label("Destination")
            PlaceChips(places, toId) { toId = it }
            if (places.isNotEmpty()) TextButton(onClick = onOpenPlaces) { Text("+ Gérer mes lieux") }

            Label("Quand ?")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Entre")
                OutlinedButton(onClick = { editingTime = "start" }) { Text(SmartTrip.fmt(start)) }
                Text("et")
                OutlinedButton(onClick = { editingTime = "end" }) { Text(SmartTrip.fmt(end)) }
            }
            if (end <= start) Text("L'heure de fin doit être après l'heure de début", color = MaterialTheme.colorScheme.error)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..7).forEach { d ->
                    FilterChip(
                        selected = d in days,
                        onClick = { days = if (d in days) days - d else (days + d).sorted() },
                        label = { Text(SmartTrip.DAY_SHORT[DayOfWeek.of(d)] ?: "") },
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Seulement si je suis au départ", fontWeight = FontWeight.Medium)
                    Text(
                        "L'app vérifie ta position une fois au début de la plage. Désactivé : notif à l'heure, où que tu sois.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = checkLocation, onCheckedChange = { checkLocation = it })
            }

            if (tripId == null) {
                Card {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = createReturn, onCheckedChange = { createReturn = it })
                            Text("Créer aussi le trajet retour", fontWeight = FontWeight.Medium)
                        }
                        if (createReturn) {
                            Row(Modifier.padding(start = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Entre")
                                OutlinedButton(onClick = { editingTime = "rs" }) { Text(SmartTrip.fmt(retStart)) }
                                Text("et")
                                OutlinedButton(onClick = { editingTime = "re" }) { Text(SmartTrip.fmt(retEnd)) }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Button(
                enabled = valid,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    scope.launch {
                        val f = fromId!!; val t = toId!!
                        val trip = (existing ?: SmartTrip(fromPlaceId = f, toPlaceId = t, startMin = start, endMin = end))
                            .copy(fromPlaceId = f, toPlaceId = t, startMin = start, endMin = end, days = days, checkLocation = checkLocation)
                        AppGraph.store.saveTrip(trip)
                        if (tripId == null && createReturn) {
                            AppGraph.store.saveTrip(
                                SmartTrip(fromPlaceId = t, toPlaceId = f, startMin = retStart, endMin = retEnd, days = days, checkLocation = checkLocation)
                            )
                        }
                        SmartTripScheduler.scheduleNextStart(context, AppGraph.store.snapshotTrips())
                        SmartTripScheduler.refreshNow(context)
                        onBack()
                    }
                },
            ) { Text("Enregistrer") }
        }
    }
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaceChips(places: List<Place>, selected: String?, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        places.forEach { p ->
            FilterChip(selected = p.id == selected, onClick = { onSelect(p.id) }, label = { Text("${p.emoji} ${p.name}") })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickDialog(initialMin: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val state = rememberTimePickerState(initialMin / 60, initialMin % 60, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(state.hour * 60 + state.minute) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
        text = { TimePicker(state = state) },
    )
}
