package ch.ultratpg.app.ui.theme

/**
 * Couleurs officielles des lignes TPG : fond et texte (0xAARRGGBB).
 * À remplir uniquement avec des valeurs issues d'une source officielle TPG.
 * Une ligne absente garde une couleur de repli (voir lineColor).
 */
object LineColors {
    data class Colors(val bg: Long, val fg: Long)

    val TPG: Map<String, Colors> = mapOf(
        // "12" to Colors(0xFF______, 0xFFFFFFFF),
    )

    fun of(label: String): Colors? = TPG[label]
}
