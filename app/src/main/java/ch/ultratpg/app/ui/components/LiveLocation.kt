package ch.ultratpg.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import ch.ultratpg.app.location.LatLon
import ch.ultratpg.app.location.LocationHelper
import kotlinx.coroutines.flow.catch
import org.maplibre.android.annotations.Marker
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap

/** Ma position en direct, seulement quand l'écran est visible (GPS coupé sinon). */
@Composable
fun rememberLiveLocation(enabled: Boolean = true): State<LatLon?> {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state = remember { mutableStateOf(LocationHelper.recent()) }
    LaunchedEffect(enabled, lifecycle) {
        if (!enabled || !LocationHelper.hasLocation(ctx)) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            LocationHelper.updates(ctx).catch { }.collect { state.value = it }
        }
    }
    return state
}

/** Place / déplace le marqueur « ma position » sans le recréer à chaque mise à jour. */
fun MapLibreMap.placeMe(ctx: android.content.Context, current: Marker?, me: LatLon?): Marker? {
    if (me == null) return current
    val pos = LatLng(me.lat, me.lon)
    if (current != null && markers.contains(current)) {
        current.position = pos
        updateMarker(current)
        return current
    }
    return addMarker(MarkerOptions().position(pos).title("Ma position").icon(MapIcons.me(ctx)))
}
