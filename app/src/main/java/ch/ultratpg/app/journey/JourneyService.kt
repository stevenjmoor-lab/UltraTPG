package ch.ultratpg.app.journey

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import ch.ultratpg.app.AppGraph
import ch.ultratpg.app.MainActivity
import ch.ultratpg.app.R
import ch.ultratpg.app.data.TimeUtils
import ch.ultratpg.app.location.LatLon
import ch.ultratpg.app.location.LocationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Suit le trajet choisi : une notification fixe (« 7 dans 4 min · quai L », puis
 * « Descends à Jean-Jacques dans 2 arrêts ») et une alerte qui vibre juste avant l'arrêt.
 */
class JourneyService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private var gps: Job? = null
    @Volatile private var me: LatLon? = null
    /** Bus pour lesquels l'alerte de descente a déjà sonné. */
    private val alerted = mutableSetOf<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            finish()
            return START_NOT_STICKY
        }
        val journey = JourneyStore.load(this) ?: run { finish(); return START_NOT_STICKY }
        createChannels(this)
        val type = if (LocationHelper.hasLocation(this) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTIF_ID, build(journey.rides.first(), "Trajet suivi", "Calcul en cours…", null), type)
        alerted.clear()
        loop?.cancel()
        loop = scope.launch { run(journey) }
        if (gps == null && LocationHelper.hasLocation(this)) {
            gps = scope.launch { runCatching { LocationHelper.updates(this@JourneyService, 10_000).collect { me = it } } }
        }
        return START_REDELIVER_INTENT
    }

    private suspend fun run(journey: Journey) {
        var index = 0
        while (scope.isActive) {
            val ride = journey.rides[index]
            val now = Instant.now()
            // Trop tard (bus raté, oubli) : on arrête tout seul 20 min après l'arrivée prévue.
            if (now.epochSecond > journey.rides.last().arrivalEpoch + 20 * 60) { finish(); return }
            val trip = runCatching { AppGraph.repository.trip(ride.tripId, ride.tripDate) }.getOrNull()
            val stops = trip?.stops.orEmpty()
            val alightIdx = JourneyLogic.indexOf(stops, ride.toStationId, ride.toName)
            if (alightIdx == null) {
                show(ride, "${ride.line} → ${ride.destination}", "Descendre à ${ride.toName}", null)
                delay(15_000); continue
            }
            val boardIdx = ride.fromStationId?.let { JourneyLogic.indexOf(stops, it, ride.fromName) }?.takeIf { it < alightIdx }
            val next = journey.rides.getOrNull(index + 1)
            when (val st = JourneyLogic.status(stops, boardIdx, alightIdx, now, me)) {
                is RideStatus.Waiting -> {
                    val delay = st.delayMin?.takeIf { it > 0 }?.let { " (+$it')" } ?: ""
                    val at = ride.fromName?.substringAfter(", ") ?: ""
                    val quay = st.platform?.let { " · quai $it" } ?: ""
                    val title = if (st.atStopNow) "🚌 Ton ${ride.line} est là !" else
                        "🚌 ${ride.line} → ${ride.destination.substringAfter(", ")} · ${st.departure?.let { TimeUtils.hhmm(it) } ?: ""}$delay"
                    show(ride, title, "Monte à $at$quay · descends à ${ride.toName.substringAfter(", ")}", st.departure)
                }
                is RideStatus.OnBoard -> {
                    val stop = ride.toName.substringAfter(", ")
                    val left = if (st.stopsLeft <= 1) "c'est le prochain arrêt" else "dans ${st.stopsLeft} arrêts"
                    val then = next?.let { " · puis ${it.line} à ${it.fromName?.substringAfter(", ") ?: ""}" } ?: ""
                    show(ride, "Descends à $stop", "$left · ${st.arrival?.let { TimeUtils.hhmm(it) } ?: ""}$then", st.arrival)
                    if (st.alert && alerted.add(ride.tripId)) alert(ride, next)
                }
                RideStatus.Arrived -> {
                    if (next != null) { index++; continue }
                    arrived(ride)
                    delay(60_000)
                    finish(); return
                }
            }
            delay(10_000)
        }
    }

    @SuppressLint("MissingPermission")
    private fun show(ride: JourneyRide, title: String, text: String, countdownTo: Instant?) {
        if (!LocationHelper.hasNotifications(this)) return
        runCatching { NotificationManagerCompat.from(this).notify(NOTIF_ID, build(ride, title, text, countdownTo)) }
    }

    private fun build(ride: JourneyRide, title: String, text: String, countdownTo: Instant?): Notification =
        NotificationCompat.Builder(this, CHANNEL_LIVE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openTrip(ride))
            .addAction(0, "Arrêter", stopIntent(this))
            .apply {
                // Compte à rebours en direct dans la notification.
                if (countdownTo != null && countdownTo.isAfter(Instant.now())) {
                    setWhen(countdownTo.toEpochMilli()).setUsesChronometer(true).setChronometerCountDown(true).setShowWhen(true)
                } else setShowWhen(false)
            }
            .build()

    @SuppressLint("MissingPermission")
    private fun alert(ride: JourneyRide, next: JourneyRide?) {
        if (!LocationHelper.hasNotifications(this)) return
        val stop = ride.toName.substringAfter(", ")
        val n = NotificationCompat.Builder(this, CHANNEL_ALERT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("🔔 Prochain arrêt : $stop")
            .setContentText(next?.let { "Descends ici, puis prends le ${it.line}" + (it.platform?.let { p -> " au quai $p" } ?: "") } ?: "Prépare-toi à descendre")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVibrate(VIBRATION)
            .setAutoCancel(true)
            .setContentIntent(openTrip(ride))
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(ALERT_ID, n) }
    }

    @SuppressLint("MissingPermission")
    private fun arrived(ride: JourneyRide) {
        if (!LocationHelper.hasNotifications(this)) return
        val n = NotificationCompat.Builder(this, CHANNEL_LIVE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Arrivé à ${ride.toName.substringAfter(", ")} 👋")
            .setContentText("Bonne journée !")
            .setSilent(true)
            .setTimeoutAfter(60_000)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(NOTIF_ID, n) }
    }

    private fun openTrip(ride: JourneyRide): PendingIntent = PendingIntent.getActivity(
        this, ride.tripId.hashCode(),
        Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_TRIP_ID, ride.tripId)
            .putExtra(MainActivity.EXTRA_TRIP_DATE, ride.tripDate)
            .putExtra(MainActivity.EXTRA_TRIP_LINE, ride.line)
            .putExtra(MainActivity.EXTRA_TRIP_DEST, ride.destination)
            .putExtra(MainActivity.EXTRA_TRIP_STOP, ride.toStationId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun finish() {
        JourneyStore.save(this, null)
        loop?.cancel(); gps?.cancel(); gps = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_LIVE = "journey_live"
        const val CHANNEL_ALERT = "journey_alert"
        private const val NOTIF_ID = 4242
        private const val ALERT_ID = 4243
        private const val ACTION_STOP = "ch.ultratpg.app.journey.STOP"
        private val VIBRATION = longArrayOf(0, 600, 250, 600, 250, 900)

        fun createChannels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_LIVE, "Trajet en cours", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Le bus à prendre et les arrêts restants, mis à jour en direct" },
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ALERT, "Alerte de descente", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Vibre juste avant ton arrêt"
                    enableVibration(true)
                    vibrationPattern = VIBRATION
                },
            )
        }

        fun start(ctx: Context, journey: Journey) {
            JourneyStore.save(ctx, journey)
            ContextCompat.startForegroundService(ctx, Intent(ctx, JourneyService::class.java))
        }

        fun stop(ctx: Context) {
            JourneyStore.save(ctx, null)
            ctx.startService(Intent(ctx, JourneyService::class.java).setAction(ACTION_STOP))
        }

        private fun stopIntent(ctx: Context): PendingIntent = PendingIntent.getService(
            ctx, 1, Intent(ctx, JourneyService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
