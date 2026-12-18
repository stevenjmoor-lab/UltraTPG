package ch.ultratpg.app.ui.map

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
    val primary = MaterialTheme.colorScheme.primary.toArgb()
    val now = rememberNow()

    val live by rememberLiveLocation()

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
                markerToStation[marker.id]?.let { selected = it; true } ?: false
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
                }
            }
            m.style?.showStopLabels(stations)
        }
        // Charge les départs de l'arrêt sélectionné
        LaunchedEffect(selected) {
            selectedDeps = null
            val s = selected ?: return@LaunchedEffect
            selectedDeps = runCatching { AppGraph.repository.departures(s.id).filter { !it.cancelled }.take(5) }.getOrDefault(emptyList())
        }

        if (zoomHint) {
            Surface(
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 12.dp),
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
                    val deps = selectedDeps
                    when {
                        deps == null -> Text("Chargement…")
                        deps.isEmpty() -> Text("Aucun départ prévu")
                        else -> deps.forEach { d ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LineBadge(d.line)
                                Text(d.destination, Modifier.weight(1f), maxLines = 1)
                                Text(TimeUtils.countdown(d.expected, now), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Button(onClick = { onOpenStation(s.id, s.name) }, modifier = Modifier.fillMaxWidth()) { Text("Tous les départs") }
                }
            }
        }
    }
}
