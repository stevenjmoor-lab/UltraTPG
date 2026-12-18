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
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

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
                map.setStyle(MAP_STYLE_URL) { style -> hideBaseTransitStops(style); onReady(map) }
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

/** Couches du fond de carte OpenFreeMap « liberty » qui dessinent des points d'intérêt. */
private val BASE_POI_LAYERS = listOf("poi_transit", "poi_r1", "poi_r7", "poi_r20")

/**
 * Le fond de carte dessine ses propres arrêts de bus et de tram (icônes bleues) :
 * on les retire pour ne garder que les nôtres, cliquables. Les gares restent.
 */
fun hideBaseTransitStops(style: Style) {
    val notStop = Expression.all(
        Expression.neq(Expression.get("class"), Expression.literal("bus")),
        Expression.neq(Expression.get("subclass"), Expression.literal("tram_stop")),
        Expression.neq(Expression.get("subclass"), Expression.literal("bus_stop")),
    )
    for (id in BASE_POI_LAYERS) {
        val layer = style.getLayerAs<SymbolLayer>(id) ?: continue
        val old = layer.filter
        layer.setFilter(if (old != null) Expression.all(old, notStop) else notStop)
    }
}

private const val STOP_LABELS_SOURCE = "gebus-stops"
private const val STOP_LABELS_LAYER = "gebus-stop-labels"

/**
 * Le nom de nos arrêts sous leur panneau, comme le faisait le fond de carte
 * (seulement de près, pour ne pas surcharger). « Genève, Rive » → « Rive ».
 */
fun Style.showStopLabels(stations: List<ch.ultratpg.app.data.Station>) {
    // Un nom par quai : MapLibre masque ceux qui se chevauchent, il en reste un ou deux par arrêt.
    val features = stations.flatMap { s ->
        s.points.map { q ->
            Feature.fromGeometry(Point.fromLngLat(q.lon, q.lat)).apply {
                addStringProperty("label", s.name.substringAfter(", "))
            }
        }
    }
    val fc = FeatureCollection.fromFeatures(features)
    val src = getSourceAs<GeoJsonSource>(STOP_LABELS_SOURCE)
    if (src != null) { src.setGeoJson(fc); return }
    addSource(GeoJsonSource(STOP_LABELS_SOURCE, fc))
    addLayer(
        SymbolLayer(STOP_LABELS_LAYER, STOP_LABELS_SOURCE).withProperties(
            PropertyFactory.textField(Expression.get("label")),
            PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
            PropertyFactory.textSize(12f),
            PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
            PropertyFactory.textOffset(arrayOf(0f, 1.1f)),
            PropertyFactory.textMaxWidth(8f),
            PropertyFactory.textColor("#2E3A48"),
            PropertyFactory.textHaloColor("#FFFFFF"),
            PropertyFactory.textHaloWidth(1.5f),
            PropertyFactory.textOptional(true),
        ).apply { minZoom = 15.5f }
    )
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
