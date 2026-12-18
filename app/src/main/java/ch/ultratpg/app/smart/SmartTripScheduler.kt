package ch.ultratpg.app.smart

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import ch.ultratpg.app.data.TimeUtils
import ch.ultratpg.app.data.prefs.SmartTrip
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

object SmartTripScheduler {
    private const val PERIODIC = "smart_periodic"
    private const val NEXT_START = "smart_next_start"
    private const val NOW = "smart_now"

    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Vérification toutes les 15 min (minimum imposé par Android). */
    fun ensureScheduled(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<SmartTripWorker>(15, TimeUnit.MINUTES)
            .setConstraints(network)
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Lance une vérification tout de suite (bouton « Actualiser », trajet modifié…). */
    fun refreshNow(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<SmartTripWorker>().setConstraints(network).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, req)
    }

    /** Programme un réveil pile au début de la prochaine plage horaire. */
    fun scheduleNextStart(ctx: Context, trips: List<SmartTrip>) {
        val next = nextStart(trips, ZonedDateTime.now(TimeUtils.ZONE)) ?: run {
            WorkManager.getInstance(ctx).cancelUniqueWork(NEXT_START)
            return
        }
        val delay = Duration.between(ZonedDateTime.now(TimeUtils.ZONE), next).toMillis().coerceAtLeast(0)
        val req = OneTimeWorkRequestBuilder<SmartTripWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setConstraints(network)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(NEXT_START, ExistingWorkPolicy.REPLACE, req)
    }

    fun nextStart(trips: List<SmartTrip>, now: ZonedDateTime): ZonedDateTime? =
        trips.filter { it.enabled && it.days.isNotEmpty() }.mapNotNull { trip ->
            (0..7).asSequence().map { d ->
                now.toLocalDate().plusDays(d.toLong()).atStartOfDay(TimeUtils.ZONE).plusMinutes(trip.startMin.toLong())
            }.firstOrNull { it.isAfter(now) && it.dayOfWeek.value in trip.days }
        }.minOrNull()
}
