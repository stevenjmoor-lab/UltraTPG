package ch.ultratpg.app.ui.theme

/**
 * Couleurs officielles des lignes TPG : fond et texte (0xAARRGGBB).
 *
 * Source : tpg.ch (liste des lignes et badge de chaque page de ligne), relevé du
 * 2026-09-27 repris du projet public github.com/Kaichitv/tpg-go
 * (lib/lineColors.overrides.ts, prioritaire, et lib/lineColors.fallback.json).
 * Texte « blanc » ou « noir » tel que publié par tpg.ch (calculé seulement s'il manque). À revérifier au changement d'horaire de décembre.
 */
object LineColors {
    data class Colors(val bg: Long, val fg: Long)

    /** Orange TPG, pour une ligne TPG sans couleur publiée. */
    val TPG_ORANGE = Colors(0xFFF59700, 0xFF000000)
    /** Trains et lignes hors TPG (Léman Express, CFF…). */
    val OTHER = Colors(0xFF546E7A, 0xFFFFFFFF)

    val TPG: Map<String, Colors> = mapOf(
        "1" to Colors(0xFF5A1E82, 0xFFFFFFFF),
        "2" to Colors(0xFFD2DB4A, 0xFF000000),
        "3" to Colors(0xFFB82F89, 0xFFFFFFFF),
        "5" to Colors(0xFF00ACE7, 0xFF000000),
        "6" to Colors(0xFF008CBE, 0xFFFFFFFF),
        "7" to Colors(0xFF00A828, 0xFFFFFFFF),
        "8" to Colors(0xFF84471C, 0xFFFFFFFF),
        "9" to Colors(0xFFE2001D, 0xFFFFFFFF),
        "10" to Colors(0xFF006E3D, 0xFFFFFFFF),
        "11" to Colors(0xFF82419E, 0xFFFFFFFF),
        "12" to Colors(0xFFF5A300, 0xFF000000),
        "14" to Colors(0xFF5A1E82, 0xFFFFFFFF),
        "15" to Colors(0xFF84471C, 0xFFFFFFFF),
        "17" to Colors(0xFF00ACE7, 0xFF000000),
        "18" to Colors(0xFFB82F89, 0xFFFFFFFF),
        "19" to Colors(0xFFA05909, 0xFFFFFFFF),
        "20" to Colors(0xFF00A828, 0xFFFFFFFF),
        "21" to Colors(0xFF78003C, 0xFFFFFFFF),
        "22" to Colors(0xFF5A1E82, 0xFFFFFFFF),
        "23" to Colors(0xFFB82F89, 0xFFFFFFFF),
        "25" to Colors(0xFFA05909, 0xFFFFFFFF),
        "28" to Colors(0xFF82419E, 0xFFFFFFFF),
        "29" to Colors(0xFFE91E77, 0xFFFFFFFF),
        "31" to Colors(0xFF00B0A4, 0xFFFFFFFF),
        "32" to Colors(0xFF89CBBE, 0xFF000000),
        "33" to Colors(0xFF00B0A4, 0xFFFFFFFF),
        "34" to Colors(0xFF89CBBE, 0xFF000000),
        "37" to Colors(0xFF005F61, 0xFFFFFFFF),
        "38" to Colors(0xFF005F61, 0xFFFFFFFF),
        "39" to Colors(0xFF00B0A4, 0xFFFFFFFF),
        "40" to Colors(0xFF89CBBE, 0xFF000000),
        "41" to Colors(0xFF00B0A4, 0xFFFFFFFF),
        "42" to Colors(0xFF00B0A4, 0xFFFFFFFF),
        "43" to Colors(0xFF89CBBE, 0xFF000000),
        "44" to Colors(0xFF00B0A4, 0xFFFFFFFF),
        "45" to Colors(0xFF89CBBE, 0xFF000000),
        "46" to Colors(0xFF00B0A4, 0xFFFFFFFF),
        "47" to Colors(0xFF00B0A4, 0xFFFFFFFF),
        "48" to Colors(0xFF89CBBE, 0xFF000000),
        "50" to Colors(0xFF00B0A4, 0xFFFFFFFF),
        "51" to Colors(0xFF00B0A4, 0xFFFFFFFF),
        "52" to Colors(0xFF89CBBE, 0xFF000000),
        "53" to Colors(0xFF89CBBE, 0xFF000000),
        "54" to Colors(0xFF89CBBE, 0xFF000000),
        "55" to Colors(0xFF005F61, 0xFFFFFFFF),
        "57" to Colors(0xFF89CBBE, 0xFF000000),
        "58" to Colors(0xFF00B0A4, 0xFFFFFFFF),
        "59" to Colors(0xFF005F61, 0xFFFFFFFF),
        "60" to Colors(0xFFEC619F, 0xFFFFFFFF),
        "61" to Colors(0xFFF5B5D2, 0xFF000000),
        "64" to Colors(0xFFEC619F, 0xFFFFFFFF),
        "66" to Colors(0xFFF5B5D2, 0xFF000000),
        "67" to Colors(0xFFF5B5D2, 0xFF000000),
        "68" to Colors(0xFFEC619F, 0xFFFFFFFF),
        "69" to Colors(0xFFF5B5D2, 0xFF000000),
        "70" to Colors(0xFF00B0A4, 0xFFFFFFFF),
        "71" to Colors(0xFF005F61, 0xFFFFFFFF),
        "72" to Colors(0xFF89CBBE, 0xFF000000),
        "73" to Colors(0xFF005F61, 0xFFFFFFFF),
        "74" to Colors(0xFF89CBBE, 0xFF000000),
        "75" to Colors(0xFF005F61, 0xFFFFFFFF),
        "78" to Colors(0xFF005F61, 0xFFFFFFFF),
        "80" to Colors(0xFFF5B5D2, 0xFF000000),
        "82" to Colors(0xFFEC619F, 0xFFFFFFFF),
        "83" to Colors(0xFFEC619F, 0xFFFFFFFF),
        "84" to Colors(0xFFF5B5D2, 0xFF000000),
        "91" to Colors(0xFF005F61, 0xFFFFFFFF),
        "92" to Colors(0xFF89CBBE, 0xFF000000),
        "271" to Colors(0xFFFFDC00, 0xFF000000),
        "272" to Colors(0xFF00B0A4, 0xFFFFFFFF),
        "274" to Colors(0xFFEC619F, 0xFFFFFFFF),
        "A" to Colors(0xFFFF7E00, 0xFFFFFFFF),
        "C1" to Colors(0xFF000000, 0xFFFFFFFF),
        "C3" to Colors(0xFF000000, 0xFFFFFFFF),
        "C4" to Colors(0xFF000000, 0xFFFFFFFF),
        "C5" to Colors(0xFF000000, 0xFFFFFFFF),
        "C6" to Colors(0xFF000000, 0xFFFFFFFF),
        "C7" to Colors(0xFF000000, 0xFFFFFFFF),
        "C8" to Colors(0xFF000000, 0xFFFFFFFF),
        "C9" to Colors(0xFF000000, 0xFFFFFFFF),
        "E" to Colors(0xFFFF7E00, 0xFFFFFFFF),
        "E+" to Colors(0xFF000000, 0xFFFFFFFF),
        "G" to Colors(0xFFFF9BAA, 0xFF000000),
        "G+" to Colors(0xFF000000, 0xFFFFFFFF),
        "L" to Colors(0xFFFF7E00, 0xFFFFFFFF),
        "M" to Colors(0xFF00A828, 0xFF000000),
        "N" to Colors(0xFF008CBE, 0xFFFFFFFF),
    )

    fun of(label: String): Colors? = TPG[label.trim()]
}
