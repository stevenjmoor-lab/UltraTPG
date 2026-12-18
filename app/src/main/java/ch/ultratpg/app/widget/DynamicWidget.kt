package ch.ultratpg.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.ZonedDateTime

/**
 * Widget « Trajet du jour » : le matin les départs de l'arrêt de la maison,
 * à partir de l'heure de bascule ceux de l'arrêt du travail.
 */
class DynamicWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = WidgetWorker.refreshNow(context)
    override fun onEnabled(context: Context) = WidgetWorker.schedulePeriodic(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) =
        WidgetWorker.refreshNow(context)
    override fun onDeleted(context: Context, ids: IntArray) = ids.forEach { DynamicConfig.delete(context, it) }

    companion object {
        fun widgetIds(ctx: Context): IntArray =
            AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, DynamicWidget::class.java))
    }
}

@Serializable
data class DynamicConfig(
    val morning: WidgetConfig,
    val evening: WidgetConfig,
    /** Heure de bascule matin → soir, en minutes depuis minuit. */
    val switchMin: Int = 12 * 60,
) {
    fun isMorning(now: ZonedDateTime): Boolean = now.hour * 60 + now.minute < switchMin

    /** Prochaine bascule (pour rafraîchir le widget pile à ce moment). */
    fun nextSwitch(now: ZonedDateTime): ZonedDateTime {
        val today = now.toLocalDate().atStartOfDay(now.zone).plusMinutes(switchMin.toLong())
        val midnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
        return when {
            now.isBefore(today) -> today
            else -> midnight // retour au matin
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("widgets", Context.MODE_PRIVATE)
        private fun k(id: Int) = "dynamic_$id"

        fun load(ctx: Context, id: Int): DynamicConfig? =
            prefs(ctx).getString(k(id), null)?.let { runCatching { json.decodeFromString<DynamicConfig>(it) }.getOrNull() }

        fun save(ctx: Context, id: Int, c: DynamicConfig) = prefs(ctx).edit().putString(k(id), json.encodeToString(c)).apply()
        fun delete(ctx: Context, id: Int) = prefs(ctx).edit().remove(k(id)).apply()
    }
}
