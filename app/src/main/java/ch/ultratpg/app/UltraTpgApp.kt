package ch.ultratpg.app

import android.app.Application
import ch.ultratpg.app.smart.SmartNotifications
import ch.ultratpg.app.smart.SmartTripScheduler
import ch.ultratpg.app.widget.DeparturesWidget
import ch.ultratpg.app.widget.WidgetWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre

class UltraTpgApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
        MapLibre.getInstance(this)
        SmartNotifications.createChannel(this)
        ch.ultratpg.app.journey.JourneyService.createChannels(this)
        SmartTripScheduler.ensureScheduled(this)
        WidgetWorker.ensureScheduled(this)
        // Favoris ou trajets modifiés dans l'app → le widget suit tout de suite.
        appScope.launch {
            merge(
                AppGraph.store.favorites.distinctUntilChanged().drop(1),
                AppGraph.store.smartTrips.distinctUntilChanged().drop(1),
            ).collect {
                if (DeparturesWidget.widgetIds(this@UltraTpgApp).isNotEmpty()) WidgetWorker.refreshNow(this@UltraTpgApp)
            }
        }
    }
}
