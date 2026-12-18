package ch.ultratpg.app.smart

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import ch.ultratpg.app.AppGraph
import ch.ultratpg.app.data.TimeUtils
import ch.ultratpg.app.location.LocationHelper
import java.time.ZonedDateTime

/**
 * Tourne au début de chaque plage horaire puis toutes les ~15 min :
 * 1. quels trajets sont actifs maintenant ?
 * 2. (si demandé) suis-je bien au lieu de départ ? → une seule mesure de position
 * 3. récupère les prochaines connexions et met à jour la notification.
 */
class SmartTripWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        AppGraph.init(applicationContext)
        val store = AppGraph.store
        val repo = AppGraph.repository
        val ctx = applicationContext

        val trips = store.snapshotTrips()
        val places = store.snapshotPlaces().associateBy { it.id }
        val now = ZonedDateTime.now(TimeUtils.ZONE)
        val today = now.toLocalDate()

        val active = SmartTripEngine.activeTrips(trips, now)
            .filterNot { store.isDismissedToday(it.id, today) }

        // Retire les notifs des trajets qui ne sont plus d'actualité.
        trips.filter { t -> active.none { it.id == t.id } }.forEach { SmartNotifications.cancel(ctx, it.id) }

        var failed = false
        if (active.isNotEmpty()) {
            val needLocation = active.any { it.checkLocation }
            val here = if (needLocation && LocationHelper.hasBackgroundLocation(ctx)) LocationHelper.current(ctx) else null
            val matched = SmartTripEngine.matchLocation(active, places, here)
            active.filter { t -> matched.none { it.first.id == t.id } }.forEach { SmartNotifications.cancel(ctx, it.id) }

            for ((trip, confirmed) in matched) {
                try {
                    SmartTripEngine.buildSuggestion(repo, trip, places, confirmed, force = true)
                        ?.let { SmartNotifications.show(ctx, it) }
                } catch (e: Exception) {
                    failed = true
                }
            }
        }

        SmartTripScheduler.scheduleNextStart(ctx, trips)
        return if (failed && runAttemptCount < 2) Result.retry() else Result.success()
    }
}
