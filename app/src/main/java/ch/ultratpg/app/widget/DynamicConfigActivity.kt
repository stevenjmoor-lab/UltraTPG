package ch.ultratpg.app.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ch.ultratpg.app.AppGraph
import ch.ultratpg.app.data.prefs.SmartTrip
import ch.ultratpg.app.location.LatLon
import ch.ultratpg.app.ui.smart.TimePickDialog
import ch.ultratpg.app.ui.theme.UltraTpgTheme

class DynamicConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppGraph.init(this)
        val id = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(Activity.RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val initial = DynamicConfig.load(this, id)
        setContent {
            UltraTpgTheme {
                DynamicConfigScreen(initial) { cfg ->
                    DynamicConfig.save(this, id, cfg)
                    WidgetWorker.schedulePeriodic(this)
                    WidgetWorker.refreshNow(this)
                    setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                    finish()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DynamicConfigScreen(initial: DynamicConfig?, onSave: (DynamicConfig) -> Unit) {
    val morning = remember { PickerState(initial?.morning) }
    val evening = remember { PickerState(initial?.evening) }
    var switchMin by remember { mutableIntStateOf(initial?.switchMin ?: 12 * 60) }
    var tab by remember { mutableIntStateOf(0) }
    var pickTime by remember { mutableStateOf(false) }

    // Pré-remplit avec l'arrêt le plus proche de « Maison » (matin) et de « Travail » (soir).
    LaunchedEffect(Unit) {
        if (morning.station != null && evening.station != null) return@LaunchedEffect
        val places = AppGraph.store.snapshotPlaces()
        val home = places.firstOrNull { it.emoji == "🏠" || it.name.equals("Maison", true) }
        val work = places.firstOrNull { it.emoji == "💼" || it.name.equals("Travail", true) }
        if (morning.station == null && home != null) {
            AppGraph.stops.nearest(LatLon(home.lat, home.lon), n = 1).firstOrNull()?.let { morning.select(it.id, it.name) }
        }
        if (evening.station == null && work != null) {
            AppGraph.stops.nearest(LatLon(work.lat, work.lon), n = 1).firstOrNull()?.let { evening.select(it.id, it.name) }
        }
    }

    if (pickTime) {
        TimePickDialog(switchMin, onDismiss = { pickTime = false }) { switchMin = it; pickTime = false }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Widget Trajet du jour") }) },
        bottomBar = {
            Button(
                onClick = {
                    val m = morning.toConfig(); val e = evening.toConfig()
                    if (m != null && e != null) onSave(DynamicConfig(m, e, switchMin))
                },
                enabled = morning.station != null && evening.station != null,
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
            ) {
                Text(
                    when {
                        morning.station == null -> "Choisis l'arrêt du matin"
                        evening.station == null -> "Choisis l'arrêt du soir"
                        else -> "Enregistrer"
                    }
                )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Bascule matin → soir à ", style = MaterialTheme.typography.bodyMedium)
                AssistChip(
                    onClick = { pickTime = true },
                    leadingIcon = { Icon(Icons.Filled.Schedule, null) },
                    label = { Text(SmartTrip.fmt(switchMin)) },
                )
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                SegmentedButton(tab == 0, { tab = 0 }, SegmentedButtonDefaults.itemShape(0, 2), icon = {}) {
                    Text("☀️ Matin" + (morning.station?.let { " ✓" } ?: ""))
                }
                SegmentedButton(tab == 1, { tab = 1 }, SegmentedButtonDefaults.itemShape(1, 2), icon = {}) {
                    Text("🌙 Soir" + (evening.station?.let { " ✓" } ?: ""))
                }
            }
            Text(
                if (tab == 0) "Avant ${SmartTrip.fmt(switchMin)} : en général l'arrêt près de chez toi, direction le travail."
                else "Dès ${SmartTrip.fmt(switchMin)} : en général l'arrêt près du travail, direction la maison.",
                Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            key(tab) { StopDirectionsPicker(if (tab == 0) morning else evening, Modifier.fillMaxSize()) }
        }
    }
}
