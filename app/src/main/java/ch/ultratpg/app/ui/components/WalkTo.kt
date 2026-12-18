package ch.ultratpg.app.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import ch.ultratpg.app.data.Quay
import ch.ultratpg.app.data.Station
import ch.ultratpg.app.location.LatLon
import ch.ultratpg.app.location.LocationHelper

/**
 * Ouvre Google Maps en itinéraire À PIED jusqu'au point (le quai).
 * Sans l'app Google Maps, le lien s'ouvre dans le navigateur.
 */
fun openWalkTo(ctx: Context, lat: Double, lon: Double) {
    openMaps(ctx, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$lat,$lon&travelmode=walking"))
}

/**
 * Ouvre le trajet en transports publics dans Google Maps. [origin] null = ma position.
 * Les points sont des « lat,lon » ou des noms d'arrêt.
 */
fun openTransitInMaps(ctx: Context, origin: String?, destination: String) {
    val enc = { v: String -> Uri.encode(v) }
    val url = "https://www.google.com/maps/dir/?api=1" +
        (origin?.let { "&origin=${enc(it)}" } ?: "") +
        "&destination=${enc(destination)}&travelmode=transit"
    openMaps(ctx, Uri.parse(url))
}

private fun openMaps(ctx: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        ctx.startActivity(Intent(intent).setPackage("com.google.android.apps.maps"))
    } catch (e: ActivityNotFoundException) {
        runCatching { ctx.startActivity(intent) }
    }
}

fun openWalkTo(ctx: Context, quay: Quay) = openWalkTo(ctx, quay.lat, quay.lon)

/** Le quai de l'arrêt le plus proche de moi (ou le centre si je ne sais pas où je suis). */
fun nearestQuay(station: Station, me: LatLon? = LocationHelper.recent()): Quay? {
    val pts = station.points
    if (me == null) return pts.firstOrNull()?.let { if (pts.size == 1) it else null }
        ?: station.lat?.let { la -> station.lon?.let { lo -> Quay(la, lo) } }
    return pts.minByOrNull { LocationHelper.distanceM(me, LatLon(it.lat, it.lon)) }
}
