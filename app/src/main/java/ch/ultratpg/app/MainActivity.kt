package ch.ultratpg.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import ch.ultratpg.app.ui.UltraTpgNavHost
import ch.ultratpg.app.ui.theme.UltraTpgTheme

class MainActivity : ComponentActivity() {

    /** Onglet demandé par une notification (ex. Favoris). */
    private val requestedTab = mutableStateOf<String?>(null)
    /** Arrêt demandé par le widget (id, nom). */
    private val requestedStation = mutableStateOf<Pair<String, String>?>(null)

    private fun readIntent(intent: Intent?) {
        requestedTab.value = intent?.getStringExtra(EXTRA_TAB)
        val id = intent?.getStringExtra(EXTRA_STATION_ID)
        val name = intent?.getStringExtra(EXTRA_STATION_NAME)
        requestedStation.value = if (id != null && name != null) id to name else null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        readIntent(intent)
        setContent {
            UltraTpgTheme {
                UltraTpgNavHost(
                    requestedTab = requestedTab.value,
                    onTabHandled = { requestedTab.value = null },
                    requestedStation = requestedStation.value,
                    onStationHandled = { requestedStation.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readIntent(intent)
    }

    companion object {
        const val EXTRA_TAB = "tab"
        const val TAB_FAVORITES = "favorites"
        const val EXTRA_STATION_ID = "station_id"
        const val EXTRA_STATION_NAME = "station_name"
    }
}
