package no.navi.app

import android.content.Context
import android.graphics.Color
import android.util.Log
import android.view.MotionEvent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import java.io.File
import kotlin.math.abs

/**
 * Translucent MapLibre hillshade layered over the CoMaps drape when opt-in 3D
 * is on and a local Mapterhorn DEM is present.
 *
 * Product path (`mwmDrapeMap`) has no DEM mesh; MapLibre Native also lacks
 * `setTerrain` mesh. Hillshade is the realistic “landscape 3D” for Mapterhorn.
 * Gestures stay on the drape — see [TouchPassThroughMapView].
 */
@Composable
fun DrapeMapterhornHillshadeOverlay(
    dataDir: File,
    enabled: Boolean,
    cameraLat: Double?,
    cameraLon: Double?,
    cameraZoom: Double?,
    cameraBearing: Double,
    modifier: Modifier = Modifier,
    onMissingDem: () -> Unit = {},
    onAttached: (Boolean) -> Unit = {},
) {
    if (!enabled) {
        LaunchedEffect(Unit) {
            NaviMapTestHooks.lastDrapeHillshadeAttached = false
            onAttached(false)
        }
        return
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var demMissingNotified by remember { mutableStateOf(false) }
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(false) }
    var activeDemPath by remember { mutableStateOf<String?>(null) }

    val mapView =
        remember {
            if (!MapLibre.hasInstance()) {
                MapLibre.getInstance(context.applicationContext)
            }
            val opts =
                MapLibreMapOptions
                    .createFromAttributes(context)
                    .textureMode(true)
                    .translucentTextureSurface(true)
                    .foregroundLoadColor(Color.TRANSPARENT)
                    .attributionEnabled(false)
                    .logoEnabled(false)
                    .compassEnabled(false)
                    .rotateGesturesEnabled(false)
                    .scrollGesturesEnabled(false)
                    .tiltGesturesEnabled(false)
                    .zoomGesturesEnabled(false)
                    .doubleTapGesturesEnabled(false)
                    .quickZoomGesturesEnabled(false)
            // Must subclass: OnTouchListener returning false still reaches
            // MapView.onTouchEvent → MapGestureDetector, which consumes the
            // stream so the CoMaps drape under this overlay never pans.
            TouchPassThroughMapView(context, opts).apply {
                setBackgroundColor(Color.TRANSPARENT)
                isClickable = false
                isLongClickable = false
                isFocusable = false
                isFocusableInTouchMode = false
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                onCreate(null)
            }
        }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer =
            androidx.lifecycle.LifecycleEventObserver { _, event ->
                when (event) {
                    androidx.lifecycle.Lifecycle.Event.ON_START -> mapView.onStart()
                    androidx.lifecycle.Lifecycle.Event.ON_RESUME -> mapView.onResume()
                    androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                    androidx.lifecycle.Lifecycle.Event.ON_STOP -> mapView.onStop()
                    androidx.lifecycle.Lifecycle.Event.ON_DESTROY -> {
                        // DisposableEffect onDispose handles destroy.
                    }
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        mapView.onStart()
        mapView.onResume()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { mapView.onPause() }
            runCatching { mapView.onStop() }
            runCatching { mapView.onDestroy() }
            NaviMapTestHooks.lastDrapeHillshadeAttached = false
            onAttached(false)
        }
    }

    AndroidView(
        factory = { mapView },
        modifier =
            modifier
                .fillMaxSize()
                .testTag("drape_mapterhorn_hillshade"),
        update = { view ->
            view.isClickable = false
            view.isLongClickable = false
            view.isFocusable = false
            view.isFocusableInTouchMode = false
        },
    )

    LaunchedEffect(mapView) {
        mapView.getMapAsync { map ->
            mapRef = map
            map.uiSettings.setAllGesturesEnabled(false)
            map.uiSettings.isAttributionEnabled = false
            map.uiSettings.isLogoEnabled = false
            map.uiSettings.isCompassEnabled = false
            map.setStyle(Style.Builder().fromJson(TRANSPARENT_HILLSHADE_STYLE)) { style ->
                styleReady = true
                attachDemIfPresent(
                    style = style,
                    dataDir = dataDir,
                    lat = cameraLat,
                    lon = cameraLon,
                    onMissing = {
                        if (!demMissingNotified) {
                            demMissingNotified = true
                            onMissingDem()
                        }
                        activeDemPath = null
                        NaviMapTestHooks.lastDrapeHillshadeAttached = false
                        onAttached(false)
                    },
                    onOk = { dem ->
                        activeDemPath = dem.absolutePath
                        NaviMapTestHooks.lastDrapeHillshadeAttached = true
                        NaviMapTestHooks.lastDrapeHillshadeDemPath = dem.absolutePath
                        onAttached(true)
                    },
                )
            }
        }
    }

    // Re-resolve DEM when the camera moves into another archive (rare for one Norway region).
    LaunchedEffect(styleReady, cameraLat, cameraLon, dataDir.absolutePath) {
        if (!styleReady) return@LaunchedEffect
        val map = mapRef ?: return@LaunchedEffect
        map.getStyle { style ->
            attachDemIfPresent(
                style = style,
                dataDir = dataDir,
                lat = cameraLat,
                lon = cameraLon,
                preferPath = activeDemPath,
                onMissing = {
                    if (!demMissingNotified) {
                        demMissingNotified = true
                        onMissingDem()
                    }
                    if (activeDemPath != null) {
                        MapterhornTerrain.detach(style)
                        activeDemPath = null
                    }
                    NaviMapTestHooks.lastDrapeHillshadeAttached = false
                    onAttached(false)
                },
                onOk = { dem ->
                    if (activeDemPath != dem.absolutePath) {
                        activeDemPath = dem.absolutePath
                    }
                    NaviMapTestHooks.lastDrapeHillshadeAttached = true
                    NaviMapTestHooks.lastDrapeHillshadeDemPath = dem.absolutePath
                    onAttached(true)
                },
            )
        }
    }

    // Follow the drape camera (poll Backend for smooth pan; fall back to Compose state).
    // Pitch must match too: CoMaps tilts under FollowRoute / perspective while this
    // overlay historically forced tilt 0, so hillshade floated over the warped drape.
    LaunchedEffect(styleReady, mapRef) {
        if (!styleReady) return@LaunchedEffect
        val map = mapRef ?: return@LaunchedEffect
        while (isActive) {
            val cam = ComapsDrape.backend?.camera()
            val lat = cam?.lat ?: cameraLat
            val lon = cam?.lon ?: cameraLon
            val level = cam?.level ?: cameraZoom
            val bearing = cam?.bearingDeg ?: cameraBearing
            val pitch =
                (cam?.pitchDeg ?: 0.0)
                    .coerceIn(0.0, MapHudPrefs.MAPLIBRE_MAX_TILT_DEG)
            if (lat != null && lon != null && level != null && level > 0) {
                val mlZoom = level + DRAPE_TO_MAPLIBRE_ZOOM_OFFSET
                val cur = map.cameraPosition
                val target = cur.target
                val needs =
                    target == null ||
                        abs(target.latitude - lat) > 1e-6 ||
                        abs(target.longitude - lon) > 1e-6 ||
                        abs(cur.zoom - mlZoom) > 0.02 ||
                        abs(angleDiffDeg(cur.bearing.toDouble(), bearing)) > 0.5 ||
                        abs(cur.tilt - pitch) > 0.5
                if (needs) {
                    map.cameraPosition =
                        CameraPosition
                            .Builder()
                            .target(LatLng(lat, lon))
                            .zoom(mlZoom)
                            .bearing(bearing)
                            .tilt(pitch)
                            .build()
                }
            }
            delay(CAMERA_POLL_MS)
        }
    }
}

private const val TAG = "DrapeHillshade"
private const val CAMERA_POLL_MS = 100L

/**
 * Phase 6a SM-P613 calibration: MapLibre zoom ≈ CoMaps scale level + 0.585
 * when the drape is master and MapLibre follows.
 */
internal const val DRAPE_TO_MAPLIBRE_ZOOM_OFFSET = 0.585

private val TRANSPARENT_HILLSHADE_STYLE: String =
    JSONObject()
        .put("version", 8)
        .put("name", "navi-drape-hillshade")
        .put("sources", JSONObject())
        .put(
            "layers",
            JSONArray().put(
                JSONObject()
                    .put("id", "background")
                    .put("type", "background")
                    .put(
                        "paint",
                        JSONObject().put("background-color", "rgba(0,0,0,0)"),
                    ),
            ),
        ).toString()

private fun attachDemIfPresent(
    style: Style,
    dataDir: File,
    lat: Double?,
    lon: Double?,
    preferPath: String? = null,
    onMissing: () -> Unit,
    onOk: (File) -> Unit,
) {
    val preferred =
        preferPath
            ?.let { File(it) }
            ?.takeIf { it.isFile && it.length() > 1000L }
    val dem = preferred ?: MapterhornTerrain.findOfflineDem(dataDir, lat, lon)
    if (dem == null) {
        Log.i(TAG, "no offline DEM under ${dataDir.absolutePath}")
        onMissing()
        return
    }
    if (preferPath == dem.absolutePath && MapterhornTerrain.isAttached(style)) {
        onOk(dem)
        return
    }
    val uri =
        runCatching { MapterhornTerrain.ensureLocalDemTileJsonUrl(dem) }
            .getOrElse { e ->
                Log.e(TAG, "LocalDemTileServer failed for ${dem.absolutePath}", e)
                onMissing()
                return
            }
    val ok = MapterhornTerrain.attach(style, uri)
    if (ok) {
        Log.i(TAG, "hillshade attached dem=${dem.absolutePath}")
        onOk(dem)
    } else {
        Log.w(TAG, "hillshade attach failed dem=${dem.absolutePath}")
        onMissing()
    }
}

private fun angleDiffDeg(
    a: Double,
    b: Double,
): Double {
    var d = (b - a) % 360.0
    if (d > 180.0) d -= 360.0
    if (d < -180.0) d += 360.0
    return abs(d)
}

/**
 * Visual-only MapLibre host: never claims the pointer stream.
 *
 * Returning false from [OnTouchListener] is not enough — [MapView.onTouchEvent]
 * still runs [MapGestureDetector] and returns true, so Compose never delivers
 * the gesture to [ComapsDrapeMap] underneath. Short-circuit dispatch instead.
 */
private class TouchPassThroughMapView(
    context: Context,
    options: MapLibreMapOptions,
) : MapView(context, options) {
    override fun dispatchTouchEvent(event: MotionEvent?): Boolean = false

    override fun onInterceptTouchEvent(event: MotionEvent?): Boolean = false

    override fun onTouchEvent(event: MotionEvent?): Boolean = false
}
