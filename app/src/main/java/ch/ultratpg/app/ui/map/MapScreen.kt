package ch.ultratpg.app.ui.map

import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.shape.RoundedCornerShape
import ch.ultratpg.app.ui.components.StationSearchDialog
import ch.ultratpg.app.location.LatLon
import org.maplibre.android.geometry.LatLngBounds
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import ch.ultratpg.app.ui.components.nearestQuay
import ch.ultratpg.app.ui.components.openWalkTo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.ultratpg.app.AppGraph
import ch.ultratpg.app.data.Departure
import ch.ultratpg.app.data.Station
import ch.ultratpg.app.location.LocationHelper
import ch.ultratpg.app.ui.components.LineBadge
import ch.ultratpg.app.ui.components.MapLibreView
import ch.ultratpg.app.ui.components.MapIcons
import ch.ultratpg.app.ui.components.showStopLabels
import ch.ultratpg.app.ui.components.placeMe
import ch.ultratpg.app.ui.components.rememberLiveLocation
import ch.ultratpg.app.ui.components.rememberNow
import ch.ultratpg.app.data.TimeUtils
import kotlinx.coroutines.launch
import org.maplibre.android.annotations.Marker
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap

/**
 * Carte des arrêts : en se déplaçant, on charge les arrêts autour du centre.
 * Toucher un arrêt affiche ses prochains départs.
 */
@Composable
fun MapScreen(onOpenStation: (String, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var stations by remember { mutableStateOf<List<Station>>(emptyList()) }
    var selected by remember { mutableStateOf<Station?>(null) }
    var selectedDeps by remember { mutableStateOf<List<Departure>?>(null) }
    var zoomHint by remember { mutableStateOf(false) }
    var meMarker by remember { mutableStateOf<Marker?>(null) }
    val markerToStation = remember { HashMap<Long, Station>() }
    val markerToQuay = remember { HashMap<Long, ch.ultratpg.app.data.Quay>() }
    /** Quai touché : on ne montre que les bus qui en partent (sauf si on demande tous les quais). */
    var selectedQuay by remember { mutableStateOf<ch.ultratpg.app.data.Quay?>(null) }
    var allQuays by remember { mutableStateOf(false) }
    val primary = MaterialTheme.colorScheme.primary.toArgb()
    val now = rememberNow()

    val live by rememberLiveLocation()
    var searching by remember { mutableStateOf(false) }
    var pinMarker by remember { mutableStateOf<Marker?>(null) }
    val sheetPx = with(androidx.compose.ui.platform.LocalDensity.current) { 330.dp.roundToPx() }
    val edgePx = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.roundToPx() }

    /** Cadre la carte sur ces points, au-dessus de la fiche de l'arrêt. */
    fun frame(m: MapLibreMap, pts: List<LatLng>) {
        if (pts.isEmpty()) return
        val b = LatLngBounds.Builder().includes(pts + pts.first()).build()
        // Arrêt compact (quais à quelques mètres) : un zoom fixe, sinon on zoomerait trop.
        if (pts.size == 1 || b.northEast.distanceTo(b.southWest) < 80) {
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(b.center, 17.5))
        } else {
            m.animateCamera(CameraUpdateFactory.newLatLngBounds(b, edgePx, edgePx * 2, edgePx, sheetPx))
        }
    }

    /**
     * « Où vas-tu ? » : un arrêt → on y va et on ouvre ses départs ;
     * une adresse → épingle rouge, et on se centre sur l'arrêt le plus proche.
     */
    fun focusOn(place: Station) = scope.launch {
        val m = map ?: return@launch
        pinMarker?.let { m.removeMarker(it) }
        pinMarker = null
        val stop = if (!place.isAddress && place.id.isNotEmpty()) AppGraph.stops.byId(place.id) ?: place
        else if (place.lat != null && place.lon != null) AppGraph.stops.nearest(LatLon(place.lat, place.lon), n = 1, maxM = 1500).firstOrNull()
        else null
        val pts = mutableListOf<LatLng>()
        if (place.isAddress && place.lat != null && place.lon != null) {
            val p = LatLng(place.lat, place.lon)
            pinMarker = m.addMarker(MarkerOptions().position(p).title(place.name).icon(MapIcons.pin(context)))
            pts += p
        }
        if (stop != null) {
            stations = (stations + stop).distinctBy { it.id }
            selectedQuay = null
            allQuays = false
            selected = stop
            pts += stop.points.map { LatLng(it.lat, it.lon) }
        }
        frame(m, pts)
    }

    if (searching) {
        StationSearchDialog(
            title = "Adresse, lieu ou arrêt",
            addresses = true,
            onDismiss = { searching = false },
            onPick = { searching = false; focusOn(it) },
        )
    }

    fun centerOnMe(animate: Boolean) = scope.launch {
        val me = live ?: LocationHelper.current(context, maxAgeMs = 60_000) ?: return@launch
        val m = map ?: return@launch
        meMarker = m.placeMe(context, meMarker, me)
        val update = CameraUpdateFactory.newLatLngZoom(LatLng(me.lat, me.lon), 16.0)
        if (animate) m.animateCamera(update) else m.moveCamera(update)
    }

    Box(Modifier.fillMaxSize()) {
        MapLibreView(Modifier.fillMaxSize(), LatLng(LocationHelper.GENEVA.lat, LocationHelper.GENEVA.lon), 14.0) { m ->
            map = m
            m.addOnCameraIdleListener {
                val pos = m.cameraPosition
                zoomHint = pos.zoom < 13.5
                if (pos.zoom < 13.5) return@addOnCameraIdleListener
                val b = m.projection.visibleRegion.latLngBounds
                scope.launch {
                    // Tous les arrêts TPG visibles à l'écran (liste embarquée, sans réseau).
                    val visible = AppGraph.stops.inBounds(b.latitudeSouth, b.longitudeWest, b.latitudeNorth, b.longitudeEast)
                    stations = (stations + visible).distinctBy { it.id }
                }
            }
            m.setOnMarkerClickListener { marker ->
                markerToStation[marker.id]?.let {
                    selectedQuay = markerToQuay[marker.id]
                    allQuays = false
                    selected = it
                    true
                } ?: false
            }
            if (LocationHelper.hasLocation(context)) centerOnMe(animate = false)
        }

        // Point GPS en direct
        LaunchedEffect(map, live) {
            val m = map ?: return@LaunchedEffect
            meMarker = m.placeMe(context, meMarker, live)
        }

        // Ajoute les marqueurs des nouveaux arrêts (panneau avec un bus)
        LaunchedEffect(map, stations) {
            val m = map ?: return@LaunchedEffect
            val icon = MapIcons.stop(context, primary)
            val known = markerToStation.values.map { it.id }.toSet()
            // Un panneau par quai (positions OpenStreetMap), tous ouvrent le même arrêt.
            stations.filter { it.id !in known }.forEach { s ->
                s.points.forEach { q ->
                    val mk = m.addMarker(MarkerOptions().position(LatLng(q.lat, q.lon)).title(s.name).icon(icon))
                    markerToStation[mk.id] = s
                    markerToQuay[mk.id] = q
                }
            }
            m.style?.showStopLabels(stations)
        }
        // Charge les départs de l'arrêt sélectionné
        LaunchedEffect(selected, selectedQuay) {
            selectedDeps = null
            val s = selected ?: return@LaunchedEffect
            selectedDeps = runCatching { AppGraph.repository.departures(s.id).filter { !it.cancelled } }.getOrDefault(emptyList())
        }

        // « Où vas-tu ? » en haut de la carte
        Surface(
            onClick = { searching = true },
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 6.dp,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Search, null)
                Spacer(Modifier.width(12.dp))
                Text("Où vas-tu ?", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (zoomHint) {
            Surface(
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 84.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.inverseSurface,
            ) {
                Text("Zoome pour voir les arrêts", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.inverseOnSurface)
            }
        }

        FloatingActionButton(
            onClick = { centerOnMe(animate = true) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).padding(bottom = if (selected != null) 260.dp else 0.dp),
        ) { Icon(Icons.Filled.MyLocation, "Ma position") }

        selected?.let { s ->
            Card(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(s.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { selected = null }) { Icon(Icons.Filled.Close, "Fermer") }
                    }
                    val q = selectedQuay
                    val letters = q?.letters.orEmpty()
                    val byQuay = letters.isNotEmpty() && !allQuays
                    if (letters.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (byQuay) "Quai ${letters.joinToString(" · ")}" else "Tous les quais",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { allQuays = !allQuays }) { Text(if (byQuay) "Tous les quais" else "Ce quai seulement") }
                        }
                    }
                    val deps = selectedDeps?.let { all -> (if (byQuay) all.filter { it.platform in letters } else all).take(5) }
                    when {
                        deps == null -> Text("Chargement…")
                        deps.isEmpty() -> Text(if (byQuay) "Aucun départ prévu depuis ce quai" else "Aucun départ prévu")
                        else -> deps.forEach { d ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LineBadge(d.line)
                                Text(d.destination, Modifier.weight(1f), maxLines = 1)
                                if (!byQuay) d.platform?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                Text(TimeUtils.countdown(d.expected, now), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Google Maps à pied jusqu'au quai touché (ou le plus proche de moi).
                        OutlinedButton(
                            onClick = { (q ?: nearestQuay(s, live))?.let { openWalkTo(context, it) } },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.DirectionsWalk, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Y aller")
                        }
                        Button(onClick = { onOpenStation(s.id, s.name) }, modifier = Modifier.weight(1f)) { Text("Tous les départs") }
                    }
                }
            }
        }
    }
}
