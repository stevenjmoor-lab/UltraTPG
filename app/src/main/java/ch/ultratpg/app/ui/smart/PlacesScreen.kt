package ch.ultratpg.app.ui.smart

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import ch.ultratpg.app.location.LocationHelper
import ch.ultratpg.app.ui.components.MessageBox
import ch.ultratpg.app.ui.components.StationSearchDialog
import kotlinx.coroutines.launch

private val EMOJIS = listOf("🏠", "💼", "🎓", "🏋️", "❤️", "🛒", "⚽", "📍")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacesScreen(onBack: () -> Unit) {
    val places by AppGraph.store.places.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Place?>(null) }
    var creating by remember { mutableStateOf<Pair<String, String>?>(null) } // nom, emoji pré-remplis

    if (creating != null || editing != null) {
        PlaceDialog(
            initial = editing,
            presetName = creating?.first ?: "",
            presetEmoji = creating?.second ?: "📍",
            onDismiss = { editing = null; creating = null },
            onSave = { p -> scope.launch { AppGraph.store.savePlace(p) }; editing = null; creating = null },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Mes lieux") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { creating = "" to "📍" }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Ajouter") })
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            if (places.isEmpty()) {
                item {
                    MessageBox("Aucun lieu enregistré", "Ajoute ta maison et ton travail pour créer des trajets intelligents.")
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
                        OutlinedButton(onClick = { creating = "Maison" to "🏠" }) { Text("🏠 Maison") }
                        OutlinedButton(onClick = { creating = "Travail" to "💼" }) { Text("💼 Travail") }
                    }
                }
            }
            items(places, key = { it.id }) { p ->
                Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable { editing = p }) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.emoji, style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, fontWeight = FontWeight.SemiBold)
                            Text("Rayon ${p.radiusM} m", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { scope.launch { AppGraph.store.deletePlace(p.id) } }) { Icon(Icons.Filled.Delete, "Supprimer") }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaceDialog(
    initial: Place?,
    presetName: String,
    presetEmoji: String,
    onDismiss: () -> Unit,
    onSave: (Place) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial?.name ?: presetName) }
    var emoji by remember { mutableStateOf(initial?.emoji ?: presetEmoji) }
    var lat by remember { mutableStateOf(initial?.lat) }
    var lon by remember { mutableStateOf(initial?.lon) }
    var where by remember { mutableStateOf(if (initial != null) "Position enregistrée" else null) }
    var radius by remember { mutableStateOf((initial?.radiusM ?: 400).toFloat()) }
    var searching by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }

    if (searching) {
        StationSearchDialog(
            title = "Adresse ou lieu",
            addresses = true,
            onDismiss = { searching = false },
            onPick = { s ->
                searching = false
                if (s.lat != null && s.lon != null) { lat = s.lat; lon = s.lon; where = s.name }
            },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Nouveau lieu" else "Modifier le lieu") },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && lat != null && lon != null,
                onClick = {
                    val base = initial ?: Place(name = name.trim(), emoji = emoji, lat = lat!!, lon = lon!!)
                    onSave(base.copy(name = name.trim(), emoji = emoji, lat = lat!!, lon = lon!!, radiusM = radius.toInt()))
                },
            ) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nom") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    EMOJIS.forEach { e -> FilterChip(selected = e == emoji, onClick = { emoji = e }, label = { Text(e) }) }
                }
                Text(where ?: "Où se trouve ce lieu ?", fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        locating = true
                        scope.launch {
                            val here = LocationHelper.current(context)
                            locating = false
                            if (here != null) { lat = here.lat; lon = here.lon; where = "Ma position actuelle" }
                            else where = "Position indisponible (autorise la localisation)"
                        }
                    }) { Icon(Icons.Filled.MyLocation, null); Spacer(Modifier.width(4.dp)); Text(if (locating) "…" else "Ici") }
                    OutlinedButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, null); Spacer(Modifier.width(4.dp)); Text("Adresse") }
                }
                Text("Rayon : ${radius.toInt()} m", style = MaterialTheme.typography.bodySmall)
                Slider(value = radius, onValueChange = { radius = it }, valueRange = 150f..1000f, steps = 16)
            }
        },
    )
}
