package ch.ultratpg.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.content.ContextCompat
import ch.ultratpg.app.R
import ch.ultratpg.app.data.Mode
import org.maplibre.android.annotations.Icon
import org.maplibre.android.annotations.IconFactory

/**
 * Icônes de la carte. MapLibre accroche une icône par son bas : on dessine le symbole
 * dans la moitié haute d'une image deux fois plus haute pour que son centre tombe sur la coordonnée.
 */
object MapIcons {
    private val cache = HashMap<String, Icon>()

    private fun glyph(mode: Mode) = if (mode == Mode.TRAM) R.drawable.ic_map_tram else R.drawable.ic_map_bus

    private fun build(ctx: Context, key: String, sizeDp: Int, draw: (Canvas, Float, Float) -> Unit): Icon =
        cache.getOrPut(key) {
            val d = ctx.resources.displayMetrics.density
            val px = (sizeDp * d).toInt()
            val bmp = Bitmap.createBitmap(px, px * 2, Bitmap.Config.ARGB_8888)
            draw(Canvas(bmp), px.toFloat(), d)
            IconFactory.getInstance(ctx).fromBitmap(bmp)
        }

    private fun drawGlyph(ctx: Context, c: Canvas, mode: Mode, left: Float, top: Float, size: Float) {
        val dr = ContextCompat.getDrawable(ctx, glyph(mode))!!.mutate()
        dr.setBounds(left.toInt(), top.toInt(), (left + size).toInt(), (top + size).toInt())
        dr.draw(c)
    }

    /** Arrêt : panneau carré arrondi orange TPG avec un bus blanc. */
    fun stop(ctx: Context, color: Int, mode: Mode = Mode.BUS, sizeDp: Int = 22): Icon =
        build(ctx, "stop-$color-$mode-$sizeDp", sizeDp) { c, px, d ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val r = 5 * d
            p.color = android.graphics.Color.WHITE
            c.drawRoundRect(RectF(0f, 0f, px, px), r, r, p)
            p.color = color
            val b = 1.5f * d
            c.drawRoundRect(RectF(b, b, px - b, px - b), r - b, r - b, p)
            val g = px * 0.66f
            drawGlyph(ctx, c, mode, (px - g) / 2, (px - g) / 2, g)
        }

    /** Véhicule suivi : rond à la couleur de la ligne, avec le pictogramme bus ou tram. */
    fun vehicle(ctx: Context, color: Int, mode: Mode, sizeDp: Int = 34): Icon =
        build(ctx, "veh-$color-$mode-$sizeDp", sizeDp) { c, px, d ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = 0x40000000
            c.drawCircle(px / 2, px / 2 + d, px / 2 - d, p) // ombre
            p.color = android.graphics.Color.WHITE
            c.drawCircle(px / 2, px / 2, px / 2 - d, p)
            p.color = color
            c.drawCircle(px / 2, px / 2, px / 2 - 3.5f * d, p)
            val g = px * 0.56f
            drawGlyph(ctx, c, mode, (px - g) / 2, (px - g) / 2, g)
        }

    /** Ma position : point bleu cerclé de blanc, avec un halo. */
    fun me(ctx: Context, sizeDp: Int = 30): Icon =
        build(ctx, "me-$sizeDp", sizeDp) { c, px, d ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = 0x331E88E5
            c.drawCircle(px / 2, px / 2, px / 2, p)
            p.color = android.graphics.Color.WHITE
            c.drawCircle(px / 2, px / 2, 8 * d, p)
            p.color = 0xFF1E88E5.toInt()
            c.drawCircle(px / 2, px / 2, 5.5f * d, p)
        }

    /** Adresse cherchée : épingle rouge, la pointe sur la coordonnée. */
    fun pin(ctx: Context, sizeDp: Int = 34): Icon =
        build(ctx, "pin-$sizeDp", sizeDp) { c, px, d ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val r = px * 0.34f
            val cx = px / 2
            val cy = r + 1.5f * d
            val path = android.graphics.Path().apply {
                moveTo(cx, px) // pointe = centre de l'image = coordonnée
                lineTo(cx - r * 0.8f, cy + r * 0.6f)
                lineTo(cx + r * 0.8f, cy + r * 0.6f)
                close()
            }
            p.color = android.graphics.Color.WHITE
            c.drawCircle(cx, cy, r + 1.5f * d, p)
            c.drawPath(path, p)
            p.color = 0xFFD32F2F.toInt()
            c.drawCircle(cx, cy, r, p)
            c.save(); c.scale(0.85f, 0.85f, cx, px - 2 * d); c.drawPath(path, p); c.restore()
            p.color = android.graphics.Color.WHITE
            c.drawCircle(cx, cy, r * 0.38f, p)
        }
}
