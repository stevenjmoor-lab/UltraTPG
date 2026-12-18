package ch.ultratpg.app.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ch.ultratpg.app.AppGraph
import ch.ultratpg.app.data.Departure
import ch.ultratpg.app.data.Line
import ch.ultratpg.app.ui.components.LineBadge
import ch.ultratpg.app.ui.components.StationSearchDialog
import ch.ultratpg.app.ui.components.friendlyError
import ch.ultratpg.app.ui.theme.UltraTpgTheme

/** Réglage du widget : quel arrêt, et quelles directions afficher. */
class WidgetConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppGraph.init(this)
        val id = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Si on quitte sans enregistrer lors de l'ajout, Android n'ajoute pas le widget.
        setResult(Activity.RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val initial = WidgetConfig.load(this, id)
        setContent {
            UltraTpgTheme {
                WidgetConfigScreen(initial) { cfg ->
                    WidgetConfig.save(this, id, cfg)
                    WidgetWorker.schedulePeriodic(this)
                    WidgetWorker.refreshNow(this)
                    setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                    finish()
                }
            }
        }
    }
}

data class Direction(val line: Line, val destination: String) {
    val key get() = "${line.label}|$destination"
}

/** État du choix « arrêt + directions », partagé par les deux widgets. */
class PickerState(initial: WidgetConfig?) {
    var station by mutableStateOf(initial?.let { it.stationId to it.stationName })
    val checked = mutableStateListOf<String>().apply { addAll(initial?.directions.orEmpty()) }
    fun select(id: String, name: String) {
        if (station?.first != id) { checked.clear(); station = id to name }
    }
    fun toConfig(): WidgetConfig? = station?.let { (id, name) -> WidgetConfig(id, name, checked.toList()) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetConfigScreen(initial: WidgetConfig?, onSave: (WidgetConfig) -> Unit) {
    val state = remember { PickerState(initial) }
    val favorites by AppGraph.store.favorites.collectAsState(initial = null)
    // Par défaut : le premier favori.
    LaunchedEffect(favorites) {
        if (state.station == null) favorites?.firstOrNull()?.let { state.select(it.id, it.name) }
    }
    Scaffold(
        topBar = { TopAppBar(title = { Text("Réglages du widget") }) },
        bottomBar = {
            Button(
                onClick = { state.toConfig()?.let(onSave) },
                enabled = state.station != null,
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
            ) { Text("Enregistrer") }
        },
    ) { padding ->
        StopDirectionsPicker(state, Modifier.padding(padding).fillMaxSize())
    }
}

/** Liste : choix de l'arrêt (favoris ou recherche), puis des directions à afficher. */
@Composable
fun StopDirectionsPicker(state: PickerState, modifier: Modifier = Modifier, header: (@Composable () -> Unit)? = null) {
    val favorites by AppGraph.store.favorites.collectAsState(initial = null)
    var searching by remember { mutableStateOf(false) }
    var directions by remember(state) { mutableStateOf<List<Direction>?>(null) }
    var error by remember(state) { mutableStateOf<String?>(null) }
    val station = state.station
    val checked = state.checked

    LaunchedEffect(state, station) {
        val (sid, _) = station ?: return@LaunchedEffect
        directions = null; error = null
        try {
            val deps: List<Departure> = AppGraph.repository.departures(sid)
            directions = deps.filter { !it.cancelled }
                .map { Direction(it.line, it.destination) }
                .distinctBy { it.key }
                .sortedWith(compareBy({ it.line.label.toIntOrNull() ?: Int.MAX_VALUE }, { it.line.label }, { it.destination }))
        } catch (e: Exception) {
            error = friendlyError(e)
        }
    }

    if (searching) {
        StationSearchDialog(title = "Choisir un arrêt", onDismiss = { searching = false }, onPick = {
            searching = false; state.select(it.id, it.name)
        })
    }

    LazyColumn(modifier) {
        header?.let { h -> item { h() } }
        item { Section("Arrêt") }
        items(favorites.orEmpty()) { f ->
            Row(
                Modifier.fillMaxWidth().clickable { state.select(f.id, f.name) }.padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = station?.first == f.id, onClick = null, modifier = Modifier.padding(12.dp))
                Text("⭐ ${f.name}", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        station?.takeIf { s -> favorites.orEmpty().none { it.id == s.first } }?.let { (_, name) ->
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = true, onClick = null, modifier = Modifier.padding(12.dp))
                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        item {
            OutlinedButton(onClick = { searching = true }, modifier = Modifier.padding(16.dp, 4.dp)) {
                Icon(Icons.Filled.Search, null); Spacer(Modifier.width(8.dp)); Text("Autre arrêt…")
            }
        }

        item {
            Section("Directions")
            Text(
                if (checked.isEmpty()) "Rien de coché : toutes les directions sont affichées."
                else "${checked.size} direction(s) choisie(s).",
                Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when {
            station == null -> item { Text("Choisis d'abord un arrêt.", Modifier.padding(16.dp)) }
            error != null -> item { Text(error!!, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            directions == null -> item { Text("Chargement des lignes…", Modifier.padding(16.dp)) }
            else -> {
                // Choix déjà enregistrés mais sans passage en ce moment : on les garde visibles.
                val absent = checked.filter { k -> directions!!.none { it.key == k } }
                items(directions!!) { d ->
                    DirectionRow(d.line, d.destination, d.key in checked) { on -> if (on) checked.add(d.key) else checked.remove(d.key) }
                }
                items(absent) { k ->
                    val (label, dest) = k.split('|', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                    DirectionRow(Line(label, ch.ultratpg.app.data.Mode.BUS), "$dest (pas de passage en ce moment)", true) { on ->
                        if (!on) checked.remove(k)
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Column {
        HorizontalDivider(Modifier.padding(top = 8.dp))
        Text(title, Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun DirectionRow(line: Line, destination: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(12.dp))
        LineBadge(line)
        Spacer(Modifier.width(10.dp))
        Text("→ $destination", maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
