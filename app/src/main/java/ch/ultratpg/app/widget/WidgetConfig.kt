package ch.ultratpg.app.widget

import android.content.Context
import ch.ultratpg.app.data.Departure
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Réglage d'un widget : son arrêt et les directions à montrer.
 * [directions] = clés "ligne|destination" ; vide = tout afficher.
 */
@Serializable
data class WidgetConfig(
    val stationId: String,
    val stationName: String,
    val directions: List<String> = emptyList(),
) {
    fun accepts(d: Departure) = directions.isEmpty() || key(d) in directions

    companion object {
        fun key(d: Departure) = "${d.line.label}|${d.destination}"

        private val json = Json { ignoreUnknownKeys = true }
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("widgets", Context.MODE_PRIVATE)
        private fun k(id: Int) = "config_$id"

        fun load(ctx: Context, id: Int): WidgetConfig? =
            prefs(ctx).getString(k(id), null)?.let { runCatching { json.decodeFromString<WidgetConfig>(it) }.getOrNull() }

        fun save(ctx: Context, id: Int, c: WidgetConfig) {
            prefs(ctx).edit().putString(k(id), json.encodeToString(c)).apply()
        }

        fun delete(ctx: Context, id: Int) {
            prefs(ctx).edit().remove(k(id)).apply()
        }
    }
}
