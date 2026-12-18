package ch.ultratpg.app.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import ch.ultratpg.app.MainActivity
import ch.ultratpg.app.R
import ch.ultratpg.app.data.Line
import ch.ultratpg.app.data.Mode
import ch.ultratpg.app.ui.components.lineColor
import ch.ultratpg.app.ui.components.lineTextColor

object WidgetRenderer {

    private val ROW_IDS = listOf(R.id.row0, R.id.row1, R.id.row2, R.id.row3, R.id.row4)
    private val BADGE_IDS = listOf(R.id.badge0, R.id.badge1, R.id.badge2, R.id.badge3, R.id.badge4)
    private val TEXT_IDS = listOf(R.id.text0, R.id.text1, R.id.text2, R.id.text3, R.id.text4)
    private val DELAY_IDS = listOf(R.id.delay0, R.id.delay1, R.id.delay2, R.id.delay3, R.id.delay4)
    private val TIME_IDS = listOf(R.id.time0, R.id.time1, R.id.time2, R.id.time3, R.id.time4)
    const val MAX_ROWS = 5

    /** Nombre de lignes qui tiennent dans la hauteur du widget (en dp). */
    // En-tête ≈ 70 dp (marges comprises), une ligne ≈ 33 dp (avec la taille de police système).
    fun rowsFor(heightDp: Int): Int = ((heightDp - 70) / 33).coerceIn(1, MAX_ROWS)

    fun render(
        ctx: Context,
        widgetId: Int,
        c: WidgetContent,
        maxRows: Int = MAX_ROWS,
        configActivity: Class<*> = WidgetConfigActivity::class.java,
    ): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_departures)
        v.setTextViewText(R.id.title, c.title)
        v.setTextViewText(R.id.subtitle, c.subtitle)
        v.setViewVisibility(R.id.subtitle, if (c.subtitle.isBlank()) View.GONE else View.VISIBLE)

        v.setViewVisibility(R.id.empty, if (c.empty != null) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.empty, c.empty ?: "")

        val late = ContextCompat.getColor(ctx, R.color.widget_late)
        val onTime = ContextCompat.getColor(ctx, R.color.widget_ontime)
        ROW_IDS.forEachIndexed { i, rowId ->
            val row = c.rows.getOrNull(i)?.takeIf { i < maxRows }
            v.setViewVisibility(rowId, if (row != null) View.VISIBLE else View.GONE)
            if (row == null) return@forEachIndexed
            if (row.line != null) {
                v.setImageViewBitmap(BADGE_IDS[i], badge(ctx, row.line))
                v.setViewVisibility(BADGE_IDS[i], View.VISIBLE)
            } else v.setViewVisibility(BADGE_IDS[i], View.INVISIBLE)
            v.setTextViewText(TEXT_IDS[i], row.text)
            v.setTextViewText(TIME_IDS[i], row.time)
            val d = row.delayMin
            v.setTextViewText(DELAY_IDS[i], when { d == null -> ""; d > 0 -> "+$d'"; d < 0 -> "$d'"; else -> "" })
            v.setTextColor(DELAY_IDS[i], if ((d ?: 0) > 0) late else onTime)
        }

        // Toucher les départs → tableau de l'arrêt dans l'app.
        val open = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (c.stationId != null && c.stationName != null) {
                putExtra(MainActivity.EXTRA_STATION_ID, c.stationId)
                putExtra(MainActivity.EXTRA_STATION_NAME, c.stationName)
            }
        }
        v.setOnClickPendingIntent(
            R.id.rows,
            PendingIntent.getActivity(ctx, widgetId * 10 + 1, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
        v.setOnClickPendingIntent(R.id.refresh, DeparturesWidget.actionIntent(ctx, DeparturesWidget.ACTION_REFRESH, widgetId))
        // Toucher le nom de l'arrêt → réglages du widget (arrêt et directions).
        val configure = Intent(ctx, configActivity).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            data = android.net.Uri.parse("ultratpg://widget/${configActivity.simpleName}/$widgetId") // un PendingIntent distinct par widget
        }
        v.setOnClickPendingIntent(
            R.id.header,
            PendingIntent.getActivity(ctx, widgetId * 10 + 2, configure, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
        return v
    }

    /** Pastille de ligne dessinée en bitmap (les RemoteViews ne savent pas teinter un fond arrondi avant Android 12). */
    fun badge(ctx: Context, line: Line): Bitmap {
        val dm = ctx.resources.displayMetrics.density
        val h = (22 * dm).toInt()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineTextColor(line).toArgb()
            textSize = 13 * dm
            typeface = Typeface.DEFAULT_BOLD
        }
        val textW = paint.measureText(line.label)
        val w = maxOf((40 * dm).toInt(), (textW + 14 * dm).toInt())
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lineColor(line).toArgb() }
        val r = if (line.mode == Mode.TRAM || line.mode == Mode.TRAIN) 4 * dm else h / 2f
        canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, bg)
        val y = h / 2f - (paint.descent() + paint.ascent()) / 2
        canvas.drawText(line.label, (w - textW) / 2, y, paint)
        return bmp
    }
}
