package ch.ultratpg.app.smart

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import ch.ultratpg.app.MainActivity
import ch.ultratpg.app.R
import ch.ultratpg.app.data.Connection
import ch.ultratpg.app.data.Leg
import ch.ultratpg.app.data.TimeUtils
import ch.ultratpg.app.data.prefs.SmartTrip
import ch.ultratpg.app.location.LocationHelper
import java.time.ZonedDateTime

object SmartNotifications {
    const val CHANNEL_ID = "smart_trips"

    fun createChannel(ctx: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            ctx.getString(R.string.channel_smart_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = ctx.getString(R.string.channel_smart_desc) }
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun notificationId(tripId: String) = 1000 + (tripId.hashCode() and 0xFFFF)

    /** Résumé d'une connexion : "12 + 18 · pars à 07:36 → arrivée 08:05". */
    fun summary(c: Connection): String {
        val lines = c.rides.joinToString(" + ") { it.line.label }
        val ride = c.firstRide
        val delay = ride?.delayMin?.takeIf { it > 0 }?.let { " (+$it')" } ?: ""
        val start = if (c.walkBeforeMin > 0) "pars à ${TimeUtils.hhmm(c.departure)}" else "départ ${TimeUtils.hhmm(c.departure)}"
        val board = ride?.let { " · ${it.line.label} à ${it.fromName.substringAfter(", ")} ${TimeUtils.hhmm(it.departure)}$delay" } ?: ""
        return "${lines.ifEmpty { "À pied" }} · $start$board → ${TimeUtils.hhmm(c.arrival)}"
    }

    @SuppressLint("MissingPermission")
    fun show(ctx: Context, s: Suggestion) {
        if (!LocationHelper.hasNotifications(ctx)) return
        val id = notificationId(s.trip.id)
        val first = s.connections.firstOrNull()

        val title = if (first == null) {
            "${s.from.emoji} → ${s.to.emoji} ${s.to.name} · aucune connexion trouvée"
        } else {
            val leave = TimeUtils.minutesUntil(first.departure)
            val firstLine = (first.legs.firstOrNull { it is Leg.Ride } as? Leg.Ride)?.line?.label ?: ""
            val whenTxt = if (leave <= 0) "pars maintenant !" else "pars dans $leave min"
            "${s.from.emoji} → ${s.to.emoji} ${s.to.name} · $firstLine $whenTxt"
        }
        val body = s.connections.joinToString("\n") { summary(it) }

        val open = PendingIntent.getActivity(
            ctx, id,
            Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_FAVORITES),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val refresh = PendingIntent.getBroadcast(
            ctx, id + 1,
            Intent(ctx, SmartTripActionReceiver::class.java).setAction(SmartTripActionReceiver.ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismiss = PendingIntent.getBroadcast(
            ctx, id + 2,
            Intent(ctx, SmartTripActionReceiver::class.java)
                .setAction(SmartTripActionReceiver.ACTION_DISMISS_TODAY)
                .putExtra(SmartTripActionReceiver.EXTRA_TRIP_ID, s.trip.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(first?.let { summary(it) } ?: "Touchez pour voir les itinéraires")
            .setStyle(NotificationCompat.BigTextStyle().bigText(body.ifEmpty { "Touchez pour voir les itinéraires" }))
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setColor(0xFFFF5A1F.toInt())
            .addAction(0, "Actualiser", refresh)
            .addAction(0, "Pas aujourd'hui", dismiss)

        // La notif disparaît d'elle-même à la fin de la plage horaire.
        endOfWindowMs(s.trip)?.let { builder.setTimeoutAfter(it) }
        // Le chrono "dans X min" se met à jour tout seul.
        first?.let { builder.setWhen(it.departure.toEpochMilli()).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true) }

        NotificationManagerCompat.from(ctx).notify(id, builder.build())
    }

    fun cancel(ctx: Context, tripId: String) {
        NotificationManagerCompat.from(ctx).cancel(notificationId(tripId))
    }

    private fun endOfWindowMs(trip: SmartTrip): Long? {
        val now = ZonedDateTime.now(TimeUtils.ZONE)
        val end = now.toLocalDate().atStartOfDay(TimeUtils.ZONE).plusMinutes(trip.endMin.toLong())
        val ms = end.toInstant().toEpochMilli() - now.toInstant().toEpochMilli()
        return ms.takeIf { it > 0 }
    }
}
