package ch.ultratpg.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import ch.ultratpg.app.R

/**
 * Widget « Départs » : arrêt favori (on passe au suivant en touchant le nom),
 * ou le trajet intelligent en cours s'il y en a un.
 */
class DeparturesWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetWorker.refreshNow(context)
    }

    override fun onEnabled(context: Context) {
        WidgetWorker.schedulePeriodic(context)
    }

    override fun onDisabled(context: Context) {
        WidgetWorker.cancel(context)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        val p = prefs(context).edit()
        ids.forEach { p.remove(key(it)) }
        p.apply()
        ids.forEach { WidgetConfig.delete(context, it) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) {
        WidgetWorker.refreshNow(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        when (intent.action) {
            ACTION_NEXT -> {
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    prefs(context).edit().putInt(key(id), favoriteIndex(context, id) + 1).apply()
                }
                showRefreshing(context, id)
                WidgetWorker.refreshNow(context)
            }
            ACTION_REFRESH -> {
                showRefreshing(context, id)
                WidgetWorker.refreshNow(context)
            }
        }
    }

    private fun showRefreshing(context: Context, id: Int) {
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
        val v = RemoteViews(context.packageName, R.layout.widget_departures)
        v.setTextViewText(R.id.subtitle, "Actualisation…")
        AppWidgetManager.getInstance(context).partiallyUpdateAppWidget(id, v)
    }

    companion object {
        const val ACTION_NEXT = "ch.ultratpg.app.widget.NEXT"
        const val ACTION_REFRESH = "ch.ultratpg.app.widget.REFRESH"

        private fun prefs(ctx: Context) = ctx.getSharedPreferences("widgets", Context.MODE_PRIVATE)
        private fun key(id: Int) = "fav_index_$id"

        fun favoriteIndex(ctx: Context, id: Int): Int = prefs(ctx).getInt(key(id), 0)

        fun widgetIds(ctx: Context): IntArray =
            AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, DeparturesWidget::class.java))

        fun actionIntent(ctx: Context, action: String, id: Int): PendingIntent {
            val i = Intent(ctx, DeparturesWidget::class.java).apply {
                this.action = action
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            }
            val code = id * 10 + if (action == ACTION_NEXT) 3 else 4
            return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }
}
