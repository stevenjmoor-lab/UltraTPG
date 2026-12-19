package ch.ultratpg.app.data

import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

object TimeUtils {
    val ZONE: ZoneId = ZoneId.of("Europe/Zurich")
    private val HHMM = DateTimeFormatter.ofPattern("HH:mm").withZone(ZONE)
    private val NO_COLON_OFFSET = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ")

    /** L'API renvoie "2026-12-18T07:42:00+0100" ou "...+01:00" selon les cas. */
    fun parse(value: String?): Instant? {
        if (value.isNullOrBlank()) return null
        return try {
            OffsetDateTime.parse(value).toInstant()
        } catch (_: DateTimeParseException) {
            try {
                OffsetDateTime.parse(value, NO_COLON_OFFSET).toInstant()
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }

    fun hhmm(instant: Instant): String = HHMM.format(instant)

    fun minutesUntil(instant: Instant, now: Instant = Instant.now()): Long =
        Math.floorDiv(Duration.between(now, instant).seconds + 30, 60)

    /** "0'" (affiché comme une icône de bus), "3'", "12'" puis l'heure au-delà d'une heure. */
    fun countdown(instant: Instant, now: Instant = Instant.now()): String {
        val min = minutesUntil(instant, now)
        return when {
            min <= 0 -> "0'"
            min < 60 -> "$min'"
            else -> hhmm(instant)
        }
    }
}
