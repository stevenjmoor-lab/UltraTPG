package ch.ultratpg.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

private const val MAX_RECENT = 5

/** Adresse / lieu / arrêt choisi dans une recherche (les 5 derniers). */
@Serializable
data class RecentSearch(
    val name: String,
    val lat: Double? = null,
    val lon: Double? = null,
    val id: String = "",
    val isAddress: Boolean = true,
)

@Serializable
data class FavoriteStation(
    val id: String,
    val name: String,
    val lat: Double? = null,
    val lon: Double? = null,
)

@Serializable
data class Place(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val emoji: String = "📍",
    val lat: Double,
    val lon: Double,
    /** Rayon (m) dans lequel on considère que tu es « à cet endroit ». */
    val radiusM: Int = 400,
)

@Serializable
data class SmartTrip(
    val id: String = UUID.randomUUID().toString(),
    val fromPlaceId: String,
    val toPlaceId: String,
    /** Minutes depuis minuit. */
    val startMin: Int,
    val endMin: Int,
    /** 1 = lundi … 7 = dimanche (ISO). */
    val days: List<Int> = listOf(1, 2, 3, 4, 5),
    /** Si vrai : notifie seulement si tu es bien au lieu de départ. */
    val checkLocation: Boolean = true,
    val enabled: Boolean = true,
) {
    fun isActive(date: LocalDate, time: LocalTime): Boolean {
        if (!enabled) return false
        if (date.dayOfWeek.value !in days) return false
        val m = time.hour * 60 + time.minute
        return m in startMin until endMin
    }

    fun dayLabel(): String {
        val sorted = days.sorted()
        return when (sorted) {
            listOf(1, 2, 3, 4, 5) -> "Lun–Ven"
            listOf(6, 7) -> "Week-end"
            (1..7).toList() -> "Tous les jours"
            else -> sorted.joinToString(" ") { DAY_SHORT[DayOfWeek.of(it)] ?: "" }
        }
    }

    companion object {
        val DAY_SHORT = mapOf(
            DayOfWeek.MONDAY to "Lu", DayOfWeek.TUESDAY to "Ma", DayOfWeek.WEDNESDAY to "Me",
            DayOfWeek.THURSDAY to "Je", DayOfWeek.FRIDAY to "Ve", DayOfWeek.SATURDAY to "Sa",
            DayOfWeek.SUNDAY to "Di",
        )
        fun fmt(min: Int): String = "%02d:%02d".format(min / 60, min % 60)
    }
}

private val Context.dataStore by preferencesDataStore(name = "ultratpg")

class UserStore(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val FAVORITES = stringPreferencesKey("favorites")
    private val PLACES = stringPreferencesKey("places")
    private val TRIPS = stringPreferencesKey("smart_trips")
    private val DISMISSED = stringPreferencesKey("dismissed")
    private val NEARBY_LINES = booleanPreferencesKey("nearby_lines")
    private val RECENT = stringPreferencesKey("recent_searches")

    private inline fun <reified T> Preferences.read(key: Preferences.Key<String>, default: T): T =
        this[key]?.let { runCatching { json.decodeFromString<T>(it) }.getOrNull() } ?: default

    val favorites: Flow<List<FavoriteStation>> =
        context.dataStore.data.map { p ->
            // Favoris enregistrés avant le nettoyage des noms : on les affiche propres aussi.
            p.read<List<FavoriteStation>>(FAVORITES, emptyList()).map { it.copy(name = ch.ultratpg.app.data.tidyStopName(it.name)) }
        }
    val places: Flow<List<Place>> =
        context.dataStore.data.map { it.read(PLACES, emptyList()) }
    val smartTrips: Flow<List<SmartTrip>> =
        context.dataStore.data.map { it.read(TRIPS, emptyList()) }

    val recentSearches: Flow<List<RecentSearch>> =
        context.dataStore.data.map { it.read(RECENT, emptyList()) }

    /** Garde les 5 dernières recherches, la plus récente en tête, sans doublon. */
    suspend fun addRecentSearch(r: RecentSearch) {
        context.dataStore.edit { p ->
            val list = p.read<List<RecentSearch>>(RECENT, emptyList())
            p[RECENT] = json.encodeToString((listOf(r) + list.filterNot { it.name == r.name }).take(MAX_RECENT))
        }
    }

    suspend fun clearRecentSearches() {
        context.dataStore.edit { it.remove(RECENT) }
    }

    /** Onglet Proches : vue par lignes (true) ou par arrêts (false). */
    val nearbyByLines: Flow<Boolean> = context.dataStore.data.map { it[NEARBY_LINES] ?: false }

    suspend fun setNearbyByLines(v: Boolean) {
        context.dataStore.edit { it[NEARBY_LINES] = v }
    }

    suspend fun toggleFavorite(station: FavoriteStation) {
        context.dataStore.edit { p ->
            val list = p.read<List<FavoriteStation>>(FAVORITES, emptyList())
            val next = if (list.any { it.id == station.id }) list.filterNot { it.id == station.id } else list + station
            p[FAVORITES] = json.encodeToString(next)
        }
    }

    suspend fun moveFavorite(id: String, up: Boolean) {
        context.dataStore.edit { p ->
            val list = p.read<List<FavoriteStation>>(FAVORITES, emptyList()).toMutableList()
            val i = list.indexOfFirst { it.id == id }
            val j = if (up) i - 1 else i + 1
            if (i >= 0 && j in list.indices) {
                list[i] = list[j].also { list[j] = list[i] }
                p[FAVORITES] = json.encodeToString(list.toList())
            }
        }
    }

    suspend fun savePlace(place: Place) {
        context.dataStore.edit { p ->
            val list = p.read<List<Place>>(PLACES, emptyList())
            val next = if (list.any { it.id == place.id }) list.map { if (it.id == place.id) place else it } else list + place
            p[PLACES] = json.encodeToString(next)
        }
    }

    suspend fun deletePlace(id: String) {
        context.dataStore.edit { p ->
            p[PLACES] = json.encodeToString(p.read<List<Place>>(PLACES, emptyList()).filterNot { it.id == id })
            // Supprime aussi les trajets qui utilisaient ce lieu.
            p[TRIPS] = json.encodeToString(
                p.read<List<SmartTrip>>(TRIPS, emptyList()).filterNot { it.fromPlaceId == id || it.toPlaceId == id }
            )
        }
    }

    suspend fun saveTrip(trip: SmartTrip) {
        context.dataStore.edit { p ->
            val list = p.read<List<SmartTrip>>(TRIPS, emptyList())
            val next = if (list.any { it.id == trip.id }) list.map { if (it.id == trip.id) trip else it } else list + trip
            p[TRIPS] = json.encodeToString(next)
        }
    }

    suspend fun deleteTrip(id: String) {
        context.dataStore.edit { p ->
            p[TRIPS] = json.encodeToString(p.read<List<SmartTrip>>(TRIPS, emptyList()).filterNot { it.id == id })
        }
    }

    /** « Pas aujourd'hui » : plus de notif pour ce trajet jusqu'à demain. */
    suspend fun dismissToday(tripId: String, today: LocalDate) {
        context.dataStore.edit { p ->
            val map = p.read<Map<String, String>>(DISMISSED, emptyMap())
            p[DISMISSED] = json.encodeToString(map + (tripId to today.toString()))
        }
    }

    suspend fun isDismissedToday(tripId: String, today: LocalDate): Boolean {
        val map = context.dataStore.data.first().read<Map<String, String>>(DISMISSED, emptyMap())
        return map[tripId] == today.toString()
    }

    suspend fun snapshotTrips(): List<SmartTrip> = smartTrips.first()
    suspend fun snapshotPlaces(): List<Place> = places.first()
    suspend fun snapshotFavorites(): List<FavoriteStation> = favorites.first()
}
