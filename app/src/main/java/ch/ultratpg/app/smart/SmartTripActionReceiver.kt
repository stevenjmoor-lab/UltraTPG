package ch.ultratpg.app.smart

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ch.ultratpg.app.AppGraph
import ch.ultratpg.app.data.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Boutons de la notification : « Actualiser » et « Pas aujourd'hui ». */
class SmartTripActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH -> SmartTripScheduler.refreshNow(context)
            ACTION_DISMISS_TODAY -> {
                val tripId = intent.getStringExtra(EXTRA_TRIP_ID) ?: return
                SmartNotifications.cancel(context, tripId)
                val pending = goAsync()
                AppGraph.init(context)
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        AppGraph.store.dismissToday(tripId, LocalDate.now(TimeUtils.ZONE))
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "ch.ultratpg.app.SMART_REFRESH"
        const val ACTION_DISMISS_TODAY = "ch.ultratpg.app.SMART_DISMISS"
        const val EXTRA_TRIP_ID = "trip_id"
    }
}
