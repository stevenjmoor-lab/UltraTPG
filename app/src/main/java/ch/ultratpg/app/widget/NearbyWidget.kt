package ch.ultratpg.app.widget

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.ultratpg.app.AppGraph
import ch.ultratpg.app.location.LocationHelper
import ch.ultratpg.app.ui.theme.UltraTpgTheme

/** Widget « Autour de moi » : les départs de l'arrêt le plus proche de ta position. */
class NearbyWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = WidgetWorker.refreshNow(context)
    override fun onEnabled(context: Context) = WidgetWorker.schedulePeriodic(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) =
        WidgetWorker.refreshNow(context)

    companion object {
        fun widgetIds(ctx: Context): IntArray =
            AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, NearbyWidget::class.java))
    }
}

/** Écran d'ajout : explique et demande l'autorisation de localisation « Toujours ». */
class NearbyConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppGraph.init(this)
        val id = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(Activity.RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        setContent {
            UltraTpgTheme {
                NearbyConfigScreen {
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
fun NearbyConfigScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) } // recompose après une réponse de permission
    val fg = remember(tick) { LocationHelper.hasLocation(ctx) }
    val bg = remember(tick) { LocationHelper.hasBackgroundLocation(ctx) }
    val fgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Widget Autour de moi") }) },
        bottomBar = {
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                Text(if (bg) "Ajouter le widget" else "Ajouter quand même")
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Le widget affiche les départs de l'arrêt le plus proche de toi. " +
                    "Il se met à jour toutes les 15 min environ, ou quand tu touches ↻.",
            )
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Localisation", fontWeight = FontWeight.Bold)
                    when {
                        bg -> Text("✅ Autorisée « Toujours » : le widget suit tes déplacements, même app fermée.")
                        fg -> {
                            Text(
                                "⚠️ Autorisée seulement quand l'app est ouverte. Le widget utilisera alors " +
                                    "la dernière position connue, celle de ta dernière ouverture de l'app.",
                            )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                OutlinedButton(onClick = { bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }) {
                                    Text("Autoriser « Toujours »")
                                }
                                Text(
                                    "Android ouvre ses réglages : choisis « Toujours autoriser ».",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        else -> {
                            Text("❌ Pas encore autorisée.")
                            OutlinedButton(onClick = {
                                fgLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                            }) { Text("Autoriser la localisation") }
                        }
                    }
                }
            }
        }
    }
}
