package ch.ultratpg.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.maplibre.android.annotations.Icon
import org.maplibre.android.annotations.IconFactory
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView

/** Fond de carte OpenStreetMap gratuit et sans clé (openfreemap.org). */
const val MAP_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

/** Permet de désactiver la carte native (tests / captures d'écran sur JVM). */
val LocalMapsEnabled = staticCompositionLocalOf { true }

/**
 * Carte MapLibre intégrée à Compose. [onReady] est appelé une fois la carte et son style chargés.
 */
@Composable
fun MapLibreView(
    modifier: Modifier,
    center: LatLng,
    zoom: Double,
    /** true = rendu dans une TextureView (permet les coins arrondis / le découpage). */
    textureMode: Boolean = false,
    onReady: (MapLibreMap) -> Unit,
) {
    if (!LocalMapsEnabled.current) {
        Box(modifier.background(Color(0xFFE8E4DC)), contentAlignment = Alignment.Center) { Text("🗺️ Carte") }
        return
    }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        val view = if (textureMode) {
            MapView(context, org.maplibre.android.maps.MapLibreMapOptions.createFromAttributes(context).textureMode(true))
        } else MapView(context)
        view.apply {
            onCreate(null)
            getMapAsync { map ->
                map.cameraPosition = CameraPosition.Builder().target(center).zoom(zoom).build()
                map.uiSettings.isRotateGesturesEnabled = false
                map.uiSettings.isAttributionEnabled = true
                map.uiSettings.isLogoEnabled = false
                map.setStyle(MAP_STYLE_URL) { onReady(map) }
            }
        }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        // Rattrape l'état courant si on arrive après ON_START / ON_RESUME.
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStart()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }
    AndroidView(factory = { mapView }, modifier = modifier)
}

/**
 * Pastille ronde colorée (arrêt, véhicule, position…).
 * MapLibre accroche les icônes de marqueur par leur bas (comme une punaise) :
 * on dessine donc le rond dans la moitié haute d'une image deux fois plus haute,
 * pour que son CENTRE tombe exactement sur la coordonnée.
 */
fun dotIcon(context: android.content.Context, color: Int, sizeDp: Int = 16, ring: Boolean = true): Icon {
    val density = context.resources.displayMetrics.density
    val px = (sizeDp * density).toInt().coerceAtLeast(8)
    val bmp = Bitmap.createBitmap(px, px * 2, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = px / 2f
    val cy = px / 2f
    if (ring) {
        p.color = android.graphics.Color.WHITE
        c.drawCircle(cx, cy, px / 2f, p)
    }
    p.color = color
    c.drawCircle(cx, cy, px / 2f - (if (ring) 2.5f * density else 0f), p)
    return IconFactory.getInstance(context).fromBitmap(bmp)
}
