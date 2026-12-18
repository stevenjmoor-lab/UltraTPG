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
    /** Course demandée par la notification du trajet en cours. */
    private val requestedTrip = mutableStateOf<ch.ultratpg.app.ui.TripDest?>(null)

    private fun readIntent(intent: Intent?) {
        requestedTab.value = intent?.getStringExtra(EXTRA_TAB)
        val id = intent?.getStringExtra(EXTRA_STATION_ID)
        val name = intent?.getStringExtra(EXTRA_STATION_NAME)
        requestedStation.value = if (id != null && name != null) id to name else null
        requestedTrip.value = intent?.getStringExtra(EXTRA_TRIP_ID)?.let { tid ->
            ch.ultratpg.app.ui.TripDest(
                tid, intent.getStringExtra(EXTRA_TRIP_DATE), intent.getStringExtra(EXTRA_TRIP_LINE) ?: "",
                intent.getStringExtra(EXTRA_TRIP_DEST) ?: "", intent.getStringExtra(EXTRA_TRIP_STOP),
            )
        }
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
                    requestedTrip = requestedTrip.value,
                    onTripHandled = { requestedTrip.value = null },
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
        const val EXTRA_TRIP_ID = "trip_id"
        const val EXTRA_TRIP_DATE = "trip_date"
        const val EXTRA_TRIP_LINE = "trip_line"
        const val EXTRA_TRIP_DEST = "trip_dest"
        const val EXTRA_TRIP_STOP = "trip_stop"
    }
}
