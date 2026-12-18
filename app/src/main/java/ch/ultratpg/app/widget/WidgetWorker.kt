package ch.ultratpg.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ch.ultratpg.app.AppGraph
import ch.ultratpg.app.data.TimeUtils
import ch.ultratpg.app.location.LocationHelper
import ch.ultratpg.app.smart.SmartTripEngine
import ch.ultratpg.app.ui.components.friendlyError
import java.time.Instant
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** Met à jour tous les widgets : au besoin (tap, favoris modifiés) et toutes les 15 min. */
class WidgetWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val ids = DeparturesWidget.widgetIds(ctx)
        val dynIds = DynamicWidget.widgetIds(ctx)
        val nearIds = NearbyWidget.widgetIds(ctx)
        if (ids.isEmpty() && dynIds.isEmpty() && nearIds.isEmpty()) return Result.success()
        AppGraph.init(ctx)
        val manager = AppWidgetManager.getInstance(ctx)
        val updated = TimeUtils.hhmm(Instant.now())

        // 1. Un trajet intelligent en cours ? Il passe avant les favoris.
        val suggestion = if (ids.isEmpty()) null else runCatching { activeSuggestion(ctx) }.getOrNull()
        val favorites = AppGraph.store.snapshotFavorites()

        var offline = false
        var nextGone: Instant? = null
        fun shown(c: WidgetContent): WidgetContent = c.withoutGone(Instant.now()).also { k ->
            k.firstDeparture()?.let { if (nextGone == null || it.isBefore(nextGone)) nextGone = it }
        }
        fun stamp(b: ch.ultratpg.app.data.Board) =
            if (b.offline) "hors ligne · données de ${TimeUtils.hhmm(b.fetchedAt)}" else updated

        for (id in ids) {
            val content = try {
                when {
                    suggestion != null -> WidgetContent.forSuggestion(suggestion, updated)
                    WidgetConfig.load(ctx, id) != null -> {
                        val cfg = WidgetConfig.load(ctx, id)!!
                        val b = AppGraph.repository.board(cfg.stationId, force = false)
                        if (b.offline) offline = true
                        val deps = b.departures.filter { it.expected.isAfter(Instant.now()) && cfg.accepts(it) }
                        WidgetContent.forStation(cfg.stationName, cfg.stationId, deps, 0, 1, stamp(b),
                            filtered = cfg.directions.isNotEmpty())
                    }
                    favorites.isEmpty() -> WidgetContent.NO_FAVORITES
                    else -> {
                        val idx = DeparturesWidget.favoriteIndex(ctx, id).mod(favorites.size)
                        val fav = favorites[idx]
                        val b = AppGraph.repository.board(fav.id, force = false)
                        if (b.offline) offline = true
                        val deps = b.departures.filter { it.expected.isAfter(Instant.now()) }
                        WidgetContent.forStation(fav.name, fav.id, deps, idx, favorites.size, stamp(b))
                    }
                }
            } catch (e: Exception) {
                offline = true
                WidgetContent(title = "Gebus", subtitle = "màj impossible · $updated", empty = friendlyError(e) + " — touche ↻ pour réessayer")
            }
            val h = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180)
            manager.updateAppWidget(id, WidgetRenderer.render(ctx, id, shown(content), WidgetRenderer.rowsFor(h)))
        }
        // Widget « Trajet du jour » : arrêt du matin ou du soir selon l'heure.
        val nowZ = ZonedDateTime.now(TimeUtils.ZONE)
        var nextSwitch: ZonedDateTime? = null
        for (id in dynIds) {
            val dyn = DynamicConfig.load(ctx, id)
            val content = try {
                if (dyn == null) {
                    WidgetContent(title = "Trajet du jour", subtitle = "", empty = "Touche ici pour choisir tes arrêts du matin et du soir.")
                } else {
                    val morning = dyn.isMorning(nowZ)
                    val cfg = if (morning) dyn.morning else dyn.evening
                    val b = AppGraph.repository.board(cfg.stationId, force = false)
                    if (b.offline) offline = true
                    val deps = b.departures.filter { it.expected.isAfter(Instant.now()) && cfg.accepts(it) }
                    val n = dyn.nextSwitch(nowZ)
                    if (nextSwitch == null || n.isBefore(nextSwitch)) nextSwitch = n
                    WidgetContent.forStation(cfg.stationName, cfg.stationId, deps, 0, 1, stamp(b), filtered = cfg.directions.isNotEmpty())
                        .let { it.copy(title = (if (morning) "☀️ " else "🌙 ") + it.title) }
                }
            } catch (e: Exception) {
                offline = true
                WidgetContent(title = "Trajet du jour", subtitle = "màj impossible · $updated", empty = friendlyError(e) + " — touche ↻ pour réessayer")
            }
            val h = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180)
            manager.updateAppWidget(id, WidgetRenderer.render(ctx, id, shown(content), WidgetRenderer.rowsFor(h), DynamicConfigActivity::class.java))
        }
        nextSwitch?.let { scheduleAt(ctx, it) }

        // Widget « Autour de moi » : arrêt le plus proche de la position actuelle.
        if (nearIds.isNotEmpty()) {
            val content = try { nearbyContent(ctx, updated) { offline = true } } catch (e: Exception) {
                offline = true
                WidgetContent(title = "📍 Autour de moi", subtitle = "màj impossible · $updated", empty = friendlyError(e) + " — touche ↻ pour réessayer")
            }
            for (id in nearIds) {
                val h = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180)
                manager.updateAppWidget(id, WidgetRenderer.render(ctx, id, shown(content), WidgetRenderer.rowsFor(h), NearbyConfigActivity::class.java))
            }
        }

        // Redessine dès que le premier bus affiché est parti (sans attendre les 15 min).
        nextGone?.let { scheduleTick(ctx, it) }

        // Pas de réseau : nouvel essai dès que la connexion revient (au plus tôt dans 2 min).
        if (offline) retryWhenOnline(ctx)
        return Result.success()
    }

    private suspend fun activeSuggestion(ctx: Context) = run {
        val store = AppGraph.store
        val now = ZonedDateTime.now(TimeUtils.ZONE)
        val active = SmartTripEngine.activeTrips(store.snapshotTrips(), now)
            .filterNot { store.isDismissedToday(it.id, now.toLocalDate()) }
        if (active.isEmpty()) return@run null
        val places = store.snapshotPlaces().associateBy { it.id }
        val here = if (active.any { it.checkLocation } && LocationHelper.hasBackgroundLocation(ctx)) LocationHelper.current(ctx) else null
        val (trip, confirmed) = SmartTripEngine.matchLocation(active, places, here).firstOrNull() ?: return@run null
        SmartTripEngine.buildSuggestion(AppGraph.repository, trip, places, confirmed, force = false)
    }

    companion object {
        internal suspend fun nearbyContent(ctx: Context, updated: String, onOffline: () -> Unit): WidgetContent {
            // Position fraîche si on a le droit en arrière-plan, sinon la dernière connue de l'app.
            val fresh = if (LocationHelper.hasBackgroundLocation(ctx)) LocationHelper.current(ctx, maxAgeMs = 60_000) else null
            val known = LocationHelper.lastKnown()
            val here = fresh ?: known?.second
                ?: return WidgetContent(title = "📍 Autour de moi", subtitle = "", empty = "Position inconnue : ouvre l'app une fois, ou touche ici pour autoriser la localisation.")
            val posNote = if (fresh != null) "" else known?.let { "position de ${TimeUtils.hhmm(Instant.ofEpochMilli(it.first))} · " } ?: ""
            val stops = AppGraph.stops.nearest(here, n = 3, maxM = 2_000)
            if (stops.isEmpty()) return WidgetContent(title = "📍 Autour de moi", subtitle = posNote + "màj $updated", empty = "Aucun arrêt TPG à moins de 2 km.")
            // Le plus proche qui a des départs (un arrêt peut être desservi seulement en heures de pointe).
            var lastError: Exception? = null
            for (st in stops) {
                val b = try { AppGraph.repository.board(st.id) } catch (e: Exception) { lastError = e; continue }
                val deps = b.departures.filter { !it.cancelled && it.expected.isAfter(Instant.now()) }
                if (deps.isEmpty()) continue
                if (b.offline) onOffline()
                val stamp = if (b.offline) "hors ligne · données de ${TimeUtils.hhmm(b.fetchedAt)}" else "màj $updated"
                return WidgetContent.forStation(st.name, st.id, deps, 0, 1, updated).copy(
                    title = "📍 ${st.name}",
                    subtitle = (st.distanceM?.let { "à $it m · " } ?: "") + posNote + stamp,
                )
            }
            lastError?.let { throw it }
            return WidgetContent(title = "📍 ${stops.first().name}", subtitle = posNote + "màj $updated", empty = "Aucun départ prévu", stationId = stops.first().id, stationName = stops.first().name)
        }

        private const val PERIODIC = "widget_periodic"
        private const val NOW = "widget_now"

        fun refreshNow(ctx: Context) {
            // Pas de travail « expedited » : avant Android 12 il exigerait une notif de service.
            val req = OneTimeWorkRequestBuilder<WidgetWorker>().build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, req)
        }

        private const val RETRY = "widget_retry"
        private const val SWITCH = "widget_switch"

        /** Rafraîchit pile à l'heure de bascule matin/soir. */
        fun scheduleAt(ctx: Context, at: ZonedDateTime) {
            val delay = (at.toInstant().toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(0) + 5_000
            val req = OneTimeWorkRequestBuilder<WidgetWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(SWITCH, ExistingWorkPolicy.REPLACE, req)
        }

        private const val TICK = "widget_tick"

        /**
         * Mise à jour juste après le départ [at] : le bus parti disparaît et les
         * horaires sont rafraîchis. Hors ligne, on redessine depuis le cache.
         * Android peut retarder un peu ce réveil quand le téléphone dort, mais
         * il passe dès que l'écran se rallume.
         */
        fun scheduleTick(ctx: Context, at: Instant) {
            val delay = (at.toEpochMilli() - System.currentTimeMillis() + 5_000).coerceIn(60_000, 15 * 60_000L)
            val req = OneTimeWorkRequestBuilder<WidgetWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(TICK, ExistingWorkPolicy.REPLACE, req)
        }

        fun retryWhenOnline(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<WidgetWorker>()
                .setInitialDelay(2, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(RETRY, ExistingWorkPolicy.KEEP, req)
        }

        fun schedulePeriodic(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<WidgetWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun cancel(ctx: Context) {
            WorkManager.getInstance(ctx).cancelUniqueWork(PERIODIC)
            WorkManager.getInstance(ctx).cancelUniqueWork(TICK)
        }

        /** Appelé au démarrage de l'app : relance le rafraîchissement si des widgets existent. */
        fun ensureScheduled(ctx: Context) {
            if (DeparturesWidget.widgetIds(ctx).isNotEmpty() || DynamicWidget.widgetIds(ctx).isNotEmpty() || NearbyWidget.widgetIds(ctx).isNotEmpty()) {
                schedulePeriodic(ctx)
                refreshNow(ctx)
            }
        }
    }
}
