package ch.ultratpg.app.ui.nearby

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ch.ultratpg.app.data.Station
import ch.ultratpg.app.location.LatLon
import ch.ultratpg.app.location.LocationHelper
import ch.ultratpg.app.ui.components.MapIcons
import ch.ultratpg.app.ui.components.MapLibreView
import ch.ultratpg.app.ui.components.placeMe
import ch.ultratpg.app.ui.components.rememberLiveLocation
import org.maplibre.android.annotations.Marker
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap

/**
 * Petite carte en haut de l'accueil : ta position en direct et les arrêts proches.
 * Toucher un arrêt ouvre ses départs ; le bouton ouvre la grande carte.
 */
@Composable
fun NearbyMap(
    stations: List<Station>,
    onOpenStation: (String, String) -> Unit,
    onOpenMap: () -> Unit,
    modifier: Modifier = Modifier,
    /** Adresse cherchée : épinglée et la carte se cadre sur elle plutôt que sur toi. */
    target: Station? = null,
    /** Arrêts visibles dans la liste (id → lettres des quais des bus affichés) : mis en avant. */
    highlight: Map<String, Set<String>> = emptyMap(),
) {
    val context = LocalContext.current
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var meMarker by remember { mutableStateOf<Marker?>(null) }
    val stopMarkers = remember { HashMap<Long, Station>() }
    val live by rememberLiveLocation()
    val primary = MaterialTheme.colorScheme.primary.toArgb()
    var framed by remember { mutableStateOf(false) }
    /** Cadrage et épingle refaits seulement quand la liste d'arrêts ou l'adresse change (pas au défilement). */
    var framedFor by remember { mutableStateOf<Any?>(null) }
    var pin by remember { mutableStateOf<Marker?>(null) }
    val targetPos = target?.let { t -> if (t.lat != null && t.lon != null) LatLon(t.lat, t.lon) else null }
    val start = targetPos ?: live ?: LocationHelper.recent() ?: LocationHelper.GENEVA

    Box(modifier.fillMaxWidth().height(210.dp).padding(horizontal = 12.dp).clip(RoundedCornerShape(20.dp))) {
        MapLibreView(Modifier.fillMaxWidth().height(210.dp), LatLng(start.lat, start.lon), 15.5, textureMode = true) { m ->
            m.uiSettings.isTiltGesturesEnabled = false
            m.setOnMarkerClickListener { mk -> stopMarkers[mk.id]?.let { onOpenStation(it.id, it.name); true } ?: true }
            map = m
        }
        SmallFloatingActionButton(
            onClick = onOpenMap,
            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
        ) { Icon(Icons.Filled.OpenInFull, "Grande carte") }
    }

    // Arrêts proches (panneaux bus). Ceux qu'on voit dans la liste sont plus gros et vifs,
    // les autres plus petits et pâles ; les arrêts mis en avant sont dessinés par-dessus.
    LaunchedEffect(map, stations, highlight) {
        val m = map ?: return@LaunchedEffect
        stopMarkers.keys.mapNotNull { id -> m.markers.firstOrNull { it.id == id } }.forEach { m.removeMarker(it) }
        stopMarkers.clear()
        val normal = MapIcons.stop(context, primary)
        val strong = MapIcons.stop(context, primary, sizeDp = 32)
        val faded = MapIcons.stop(context, fade(primary), sizeDp = 18)
        val placed = stations.flatMap { s ->
            val letters = highlight[s.id]
            // Quais des bus affichés ; si on ne sait pas où ils sont, tout l'arrêt.
            val lit = letters?.let { l -> s.points.filter { q -> q.letters.any { it in l } }.ifEmpty { s.points } }.orEmpty()
            s.points.map { q -> Triple(s, q, if (highlight.isEmpty()) normal else if (q in lit) strong else faded) }
        }.sortedBy { if (it.third === strong) 1 else 0 }
        placed.forEach { (s, q, icon) ->
            val mk = m.addMarker(MarkerOptions().position(LatLng(q.lat, q.lon)).title(s.name).icon(icon))
            stopMarkers[mk.id] = s
        }
        if (framedFor == (stations to target)) return@LaunchedEffect
        framedFor = stations to target
        pin?.let { m.removeMarker(it) }
        pin = targetPos?.let { p -> m.addMarker(MarkerOptions().position(LatLng(p.lat, p.lon)).title(target!!.name).icon(MapIcons.pin(context))) }
        frame(m, targetPos ?: live, stations)
        framed = true
    }
    // Ma position en direct.
    LaunchedEffect(map, live) {
        val m = map ?: return@LaunchedEffect
        meMarker = m.placeMe(context, meMarker, live)
        if (!framed && live != null && targetPos == null) frame(m, live, stations)
    }
}

/** Orange TPG pâli (mélangé au blanc) pour les arrêts hors de l'écran. */
private fun fade(c: Int): Int {
    fun mix(v: Int) = v + ((255 - v) * 0.55f).toInt()
    return android.graphics.Color.rgb(mix(android.graphics.Color.red(c)), mix(android.graphics.Color.green(c)), mix(android.graphics.Color.blue(c)))
}

private fun frame(m: MapLibreMap, me: LatLon?, stations: List<Station>) {
    val pts = stations.flatMap { s -> s.points.map { LatLng(it.lat, it.lon) } } +
        listOfNotNull(me?.let { LatLng(it.lat, it.lon) })
    when {
        pts.size >= 2 -> m.moveCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(pts).build(), 70))
        pts.size == 1 -> m.moveCamera(CameraUpdateFactory.newLatLngZoom(pts.first(), 16.0))
    }
}
