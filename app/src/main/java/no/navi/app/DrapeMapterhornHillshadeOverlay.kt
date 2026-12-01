package no.navi.app

import android.content.Context
import android.graphics.Color
import android.util.Log
import android.view.Choreographer
import android.view.MotionEvent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import java.io.File
import kotlin.math.abs
import kotlin.math.ln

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
            // Content padding would shift the visual centre vs the drape.
            map.setPadding(0, 0, 0, 0)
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

    // Fallbacks when native backend is briefly null; pan sync reads backend.camera().
    val fallbackLat by rememberUpdatedState(cameraLat)
    val fallbackLon by rememberUpdatedState(cameraLon)
    val fallbackZoom by rememberUpdatedState(cameraZoom)
    val fallbackBearing by rememberUpdatedState(cameraBearing)

    // Follow the drape camera every display frame. A coroutine delay (was 100ms)
    // lagged MapLibre behind CoMaps mid-pan so hillshade slid like floating clouds.
    // Choreographer + native backend.camera() — not Compose cameraLat/Lon (those
    // update on the slower ComapsDrapeMap poll).
    DisposableEffect(styleReady, mapRef) {
        if (!styleReady) {
            return@DisposableEffect onDispose { }
        }
        val map = mapRef ?: return@DisposableEffect onDispose { }
        val choreographer = Choreographer.getInstance()
        val callback =
            object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    syncHillshadeCamera(
                        map = map,
                        fallbackLat = fallbackLat,
                        fallbackLon = fallbackLon,
                        fallbackZoom = fallbackZoom,
                        fallbackBearing = fallbackBearing,
                    )
                    choreographer.postFrameCallback(this)
                }
            }
        choreographer.postFrameCallback(callback)
        onDispose { choreographer.removeFrameCallback(callback) }
    }
}

private const val TAG = "DrapeHillshade"
private const val TILT_SNAP_DEG = 0.25
private const val DIAG_EVERY_FRAMES = 90
private var diagFrameCounter = 0

/**
 * CoMaps [ScreenBase] uses `kPerspectiveAngleFOV = pi/3` (60°). MapLibre's
 * default FOV is ~36.87°. Matching FOV keeps pitched ground registration from
 * sliding even when centre/zoom/tilt already agree.
 */
internal const val COMAPS_MATCH_FOV_DEG = 60.0

/** Zero camera padding — inherited MapLibre padding shifts the visual centre. */
private val ZERO_PADDING = doubleArrayOf(0.0, 0.0, 0.0, 0.0)

/**
 * Push MapLibre to the live drape pose immediately (no ease / no debounce).
 * Returns absolute lat+lon delta vs previous MapLibre target for diagnostics.
 */
internal fun syncHillshadeCamera(
    map: MapLibreMap,
    fallbackLat: Double?,
    fallbackLon: Double?,
    fallbackZoom: Double?,
    fallbackBearing: Double,
): Double {
    val backend = ComapsDrape.backend
    val cam = backend?.camera()
    val orgLat = cam?.lat ?: fallbackLat
    val orgLon = cam?.lon ?: fallbackLon
    val level = cam?.level ?: fallbackZoom
    val bearing = cam?.bearingDeg ?: fallbackBearing
    val pitchRaw =
        (cam?.pitchDeg ?: 0.0)
            .coerceIn(0.0, MapHudPrefs.MAPLIBRE_MAX_TILT_DEG)
    // Keep MapLibre truly flat when the drape reports a near-zero pitch;
    // sub-degree residual tilt shifts the ground plane enough to look offset.
    val pitch = if (pitchRaw < TILT_SNAP_DEG) 0.0 else pitchRaw
    if (orgLat == null || orgLon == null || level == null || level <= 0) return 0.0

    // Prefer the lat/lon under the drape's visual centre (matches MapLibre
    // camera target). Fall back to GetOrg() when screen projection fails.
    val midX = if (cam != null) (cam.widthPx * 0.5).toFloat() else 0f
    val midY = if (cam != null) (cam.heightPx * 0.5).toFloat() else 0f
    val center =
        if (backend != null &&
            cam != null &&
            cam.widthPx > 1.0 &&
            cam.heightPx > 1.0
        ) {
            backend.screenToLatLon(midX, midY)
        } else {
            null
        }
    val lat = center?.first ?: orgLat
    val lon = center?.second ?: orgLon

    // Phase 6a SM-P613 seed is the scale anchor. Span correction only applies a
    // small bounded nudge — unbounded correction previously ran away to z~1.
    val seedZoom = level + DRAPE_TO_MAPLIBRE_ZOOM_OFFSET
    val edgeLeft: Pair<Double, Double>?
    val edgeRight: Pair<Double, Double>?
    if (backend != null && cam != null && cam.widthPx > 2.0 && cam.heightPx > 1.0) {
        edgeLeft = backend.screenToLatLon(0f, midY)
        edgeRight = backend.screenToLatLon(cam.widthPx.toFloat(), midY)
    } else {
        edgeLeft = null
        edgeRight = null
    }

    val cur = map.cameraPosition
    val target = cur.target
    val latDelta = if (target != null) abs(target.latitude - lat) else 0.0
    val lonDelta = if (target != null) abs(target.longitude - lon) else 0.0
    val pad = cur.padding
    val padDirty =
        pad == null ||
            pad.size < 4 ||
            abs(pad[0]) > 0.5 ||
            abs(pad[1]) > 0.5 ||
            abs(pad[2]) > 0.5 ||
            abs(pad[3]) > 0.5
    // Re-anchor to seed when zoom drifted (runaway span corr) or pose moved.
    val zoomDrift = abs(cur.zoom - seedZoom) > 0.5
    val poseNeeds =
        target == null ||
            latDelta > 1e-7 ||
            lonDelta > 1e-7 ||
            zoomDrift ||
            abs(angleDiffDeg(cur.bearing.toDouble(), bearing)) > 0.05 ||
            abs(cur.tilt - pitch) > TILT_SNAP_DEG ||
            padDirty
    if (poseNeeds) {
        runCatching { map.cancelTransitions() }
        val next =
            CameraPosition
                .Builder(cur)
                .target(LatLng(lat, lon))
                .zoom(seedZoom)
                .bearing(bearing)
                .tilt(pitch)
                .roll(0.0)
                .fov(COMAPS_MATCH_FOV_DEG)
                .centerAltitude(0.0)
                .padding(ZERO_PADDING)
                .build()
        // moveCamera applies immediately; assignment alone can still ease on some builds.
        map.moveCamera(CameraUpdateFactory.newCameraPosition(next))
    }

    // Small span nudge around the seed (rejects wild projection samples).
    val mlZoom =
        correctZoomToDrapeSpan(
            map = map,
            edgeLeft = edgeLeft,
            edgeRight = edgeRight,
            seedZoom = seedZoom,
            lat = lat,
            lon = lon,
            bearing = bearing,
            pitch = pitch,
            drapeWidthPx = cam?.widthPx ?: 0.0,
        )

    NaviMapTestHooks.lastHillshadeSyncLatDelta = latDelta
    NaviMapTestHooks.lastHillshadeSyncLonDelta = lonDelta
    NaviMapTestHooks.lastHillshadeSyncZoom = mlZoom
    val sum = latDelta + lonDelta
    if (sum > NaviMapTestHooks.peakHillshadeSyncDelta) {
        NaviMapTestHooks.peakHillshadeSyncDelta = sum
    }
    // Multi-frame backlog only (fast pan is ~0.002–0.005°/frame at z12).
    // Skip the cold first jump from MapLibre's default (0,0) target.
    if (poseNeeds && sum > 0.015 && sum < 5.0) {
        Log.w(TAG, "sync lag dlat=%.6f dlon=%.6f".format(latDelta, lonDelta))
    }
    diagFrameCounter += 1
    if (diagFrameCounter >= DIAG_EVERY_FRAMES) {
        diagFrameCounter = 0
        val orgDelta =
            abs(orgLat - lat) + abs(orgLon - lon)
        Log.i(
            TAG,
            "reg z=%.3f (seed=%.3f) edgeScale=%.4f dZ=%.4f fov=%.1f pitch=%.2f orgVsCtr=%.6f view=%.0fx%.0f mlW=%.0f".format(
                mlZoom,
                seedZoom,
                NaviMapTestHooks.lastHillshadeEdgeScale,
                NaviMapTestHooks.lastHillshadeEdgeZoomDelta,
                map.cameraPosition.fov,
                pitch,
                orgDelta,
                cam?.widthPx ?: 0.0,
                cam?.heightPx ?: 0.0,
                map.width.toDouble(),
            ),
        )
    }
    return latDelta + lonDelta
}

/**
 * Nudge MapLibre zoom so drape L/R mid-edge lat/lons sit near the MapLibre
 * view edges. Only accepts sane samples (scale in [SPAN_SCALE_MIN]..[SPAN_SCALE_MAX])
 * and clamps |Δz| to [SPAN_ZOOM_DELTA_MAX] so a bad projection cannot runaway.
 */
internal fun correctZoomToDrapeSpan(
    map: MapLibreMap,
    edgeLeft: Pair<Double, Double>?,
    edgeRight: Pair<Double, Double>?,
    seedZoom: Double,
    lat: Double,
    lon: Double,
    bearing: Double,
    pitch: Double,
    drapeWidthPx: Double,
): Double {
    if (edgeLeft == null || edgeRight == null) return seedZoom
    val projection = runCatching { map.projection }.getOrNull() ?: return seedZoom
    val pL =
        runCatching {
            projection.toScreenLocation(LatLng(edgeLeft.first, edgeLeft.second))
        }.getOrNull() ?: return seedZoom
    val pR =
        runCatching {
            projection.toScreenLocation(LatLng(edgeRight.first, edgeRight.second))
        }.getOrNull() ?: return seedZoom
    val spanPx = abs(pR.x - pL.x).toDouble()
    if (spanPx < 8.0) return seedZoom

    val mlWidth =
        when {
            map.width > 1f -> map.width.toDouble()
            drapeWidthPx > 1.0 -> drapeWidthPx
            else -> return seedZoom
        }

    val scale = spanPx / mlWidth
    if (scale <= 0.0 || !scale.isFinite()) return seedZoom
    val zoomDelta = -log2(scale)
    NaviMapTestHooks.lastHillshadeEdgeScale = scale
    NaviMapTestHooks.lastHillshadeEdgeZoomDelta = zoomDelta
    // Reject wild samples (stale projection / mercator wrap) — keep the seed.
    if (scale < SPAN_SCALE_MIN || scale > SPAN_SCALE_MAX) {
        return seedZoom
    }
    if (abs(zoomDelta) < 0.004) return seedZoom
    val clampedDelta = zoomDelta.coerceIn(-SPAN_ZOOM_DELTA_MAX, SPAN_ZOOM_DELTA_MAX)
    val corrected = (seedZoom + clampedDelta).coerceIn(1.0, 22.0)
    if (abs(map.cameraPosition.zoom - corrected) < 0.004) return corrected
    runCatching { map.cancelTransitions() }
    val next =
        CameraPosition
            .Builder(map.cameraPosition)
            .target(LatLng(lat, lon))
            .zoom(corrected)
            .bearing(bearing)
            .tilt(pitch)
            .roll(0.0)
            .fov(COMAPS_MATCH_FOV_DEG)
            .centerAltitude(0.0)
            .padding(ZERO_PADDING)
            .build()
    map.moveCamera(CameraUpdateFactory.newCameraPosition(next))
    if (abs(clampedDelta) > 0.02) {
        Log.i(
            TAG,
            "span zoom corr dz=%.4f (raw=%.4f) scale=%.4f seed=%.3f -> %.3f".format(
                clampedDelta,
                zoomDelta,
                scale,
                seedZoom,
                corrected,
            ),
        )
    }
    return corrected
}

/** Accept span samples only in this band (1.0 = perfect scale match). */
private const val SPAN_SCALE_MIN = 0.4

private const val SPAN_SCALE_MAX = 3.0

/** Max |Δzoom| applied from a single span sample (keeps seed as anchor). */
private const val SPAN_ZOOM_DELTA_MAX = 0.35

/** Safe log2 for positive finite values. */
private fun log2(x: Double): Double = ln(x) / LN2

private val LN2 = ln(2.0)

/**
 * SM-P613 drape-master calibration (hillshade overlay).
 *
 * Phase 6a used +0.585 when MapLibre was camera master and the drape followed.
 * With the drape as master, live edge-span samples on this tablet measure
 * edgeScale≈2.25 at +0.585 (MapLibre over-zoomed by ~1.17). Seed is therefore
 * level − 0.585; [correctZoomToDrapeSpan] nudges residual error.
 */
internal const val DRAPE_TO_MAPLIBRE_ZOOM_OFFSET = -0.585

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
