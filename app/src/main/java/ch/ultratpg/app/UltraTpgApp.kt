package ch.ultratpg.app

import android.app.Application
import ch.ultratpg.app.smart.SmartNotifications
import ch.ultratpg.app.smart.SmartTripScheduler
import org.maplibre.android.MapLibre

class UltraTpgApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
        MapLibre.getInstance(this)
        SmartNotifications.createChannel(this)
        SmartTripScheduler.ensureScheduled(this)
    }
}
