package no.navi.app

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.HillshadeLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.RasterDemSource
import org.maplibre.android.style.sources.TileSet
import java.io.File

/**
 * Mapterhorn DEM hillshade for opt-in “3D” basemap mode.
 *
 * Online: TileJSON at [TILEJSON_URL].
 * Offline: local PMTiles extract next to the Protomaps basemap
 * (`{region_key}_dem.pmtiles`), produced via range-fetch from
 * `https://download.mapterhorn.com/planet.pmtiles` (z≤12).
 *
 * MapLibre Native does **not** ship a usable style `terrain` / `sky` mesh on
 * our SDK path ([#252](https://github.com/maplibre/maplibre-native/issues/252));
 * hillshade is a flat DEM-derived layer over the translucent MapLibre overlay,
 * not a true drape onto CoMaps geometry. Client mitigations below keep it
 * reading as **ground relief** instead of soft floating “clouds”:
 * - **combined** method (slope-weighted — ridges keep shade, gentle floors stay clear)
 * - shadow-only paint (`rgba` alpha; highlight alpha 0 — Native wants
 *   `array<color>` for shadow/highlight, not a bare color expression)
 * - exaggeration fades hard past DEM native maxzoom; layer maxzoom cuts mush
 */
object MapterhornTerrain {
    const val TILEJSON_URL = "https://tiles.mapterhorn.com/tilejson.json"
    const val ONLINE_TILE_TEMPLATE = "https://tiles.mapterhorn.com/{z}/{x}/{y}.webp"
    const val MAPTERHORN_PLANET_URL = "https://download.mapterhorn.com/planet.pmtiles"
    const val TERRAIN_SOURCE_ID = "terrainSource"
    const val HILLSHADE_SOURCE_ID = "hillshadeSource"
    const val HILLS_LAYER_ID = "navi-hills"
    const val DEM_FILE_SUFFIX = "_dem.pmtiles"

    /** Mapterhorn offline extracts / CDN tiles are authored to this zoom. */
    const val DEM_NATIVE_MAX_ZOOM = 12

    /**
     * Hide hillshade past this MapLibre zoom. CoMaps level L maps to roughly
     * L+0.585; keep a faint slope-weighted residue through canyon browse
     * (~z13–14) then cut before street-zoom mush.
     */
    const val HILLSHADE_LAYER_MAX_ZOOM = 14.75f

    const val ATTRIBUTION =
        "<a href=\"https://mapterhorn.com/attribution\">© Mapterhorn</a>"

    const val VIEW_TILT_DEG = 50.0

    private const val TAG = "MapterhornTerrain"

    /**
     * Peak exaggeration at/under [DEM_NATIVE_MAX_ZOOM]. Tests may override with a
     * constant via [NaviMapTestHooks.hillshadeExaggerationOverride] (disables the
     * zoom fade for determinism).
     */
    private const val HILLSHADE_EXAGGERATION_PEAK = 0.48f

    /** Subtle ground shade — high alpha made valley floors look like fog banks. */
    private const val HILLSHADE_SHADOW_COLOR = "rgba(28, 24, 18, 0.34)"

    /**
     * Transparent highlights. Must be passed as `arrayOf(color)` — a bare color
     * Expression is rejected (`Expected array<color>`) and Native then falls
     * back to opaque white, which reintroduces the cloud wash.
     */
    private const val HILLSHADE_HIGHLIGHT_COLOR = "rgba(255, 255, 255, 0)"

    /** Ridge/cliff accent; kept light so CoMaps fills stay dominant. */
    private const val HILLSHADE_ACCENT_COLOR = "rgba(18, 14, 10, 0.22)"

    private const val HILLSHADE_ILLUMINATION_DEG = 315f
    private const val HILLSHADE_ILLUMINATION_ALT_DEG = 45f

    private fun hillshadeExaggerationPeak(): Float = NaviMapTestHooks.hillshadeExaggerationOverride ?: HILLSHADE_EXAGGERATION_PEAK

    /**
     * Fade exaggeration past native DEM zoom so upscaled z12 tiles do not paint
     * soft floating blobs at street/valley zooms (z14+).
     */
    private fun hillshadeExaggerationExpression(): Expression {
        val peak = hillshadeExaggerationPeak()
        // MapLibre zoom ≈ CoMaps level + 0.585. Peak near DEM native; fade hard
        // through overzoom so valley mush never dominates street browse.
        return Expression.interpolate(
            Expression.linear(),
            Expression.zoom(),
            Expression.stop(9f, peak * 0.85f),
            Expression.stop(11f, peak),
            Expression.stop(DEM_NATIVE_MAX_ZOOM.toFloat(), peak * 0.9f),
            Expression.stop(13f, peak * 0.35f),
            Expression.stop(14f, peak * 0.1f),
            Expression.stop(HILLSHADE_LAYER_MAX_ZOOM, 0f),
        )
    }

    private fun hillshadeExaggerationJson(): Any {
        val peak = hillshadeExaggerationPeak().toDouble()
        // Constant override (tests): no zoom fade.
        if (NaviMapTestHooks.hillshadeExaggerationOverride != null) {
            return peak
        }
        return JSONArray()
            .put("interpolate")
            .put(JSONArray().put("linear"))
            .put(JSONArray().put("zoom"))
            .put(9)
            .put(peak * 0.85)
            .put(11)
            .put(peak)
            .put(DEM_NATIVE_MAX_ZOOM)
            .put(peak * 0.9)
            .put(13)
            .put(peak * 0.35)
            .put(14)
            .put(peak * 0.1)
            .put(HILLSHADE_LAYER_MAX_ZOOM.toDouble())
            .put(0.0)
    }

    private fun hillshadePaintJson(): JSONObject =
        JSONObject()
            .put("hillshade-exaggeration", hillshadeExaggerationJson())
            .put("hillshade-shadow-color", HILLSHADE_SHADOW_COLOR)
            .put("hillshade-highlight-color", HILLSHADE_HIGHLIGHT_COLOR)
            .put("hillshade-accent-color", HILLSHADE_ACCENT_COLOR)
            .put("hillshade-illumination-direction", HILLSHADE_ILLUMINATION_DEG.toDouble())
            .put("hillshade-illumination-altitude", HILLSHADE_ILLUMINATION_ALT_DEG.toDouble())
            .put("hillshade-illumination-anchor", "map")
            // Combined: intensity scales with slope — steeper relief, clearer floors.
            .put("hillshade-method", "combined")

    /**
     * Local DEM beside a completed **vector** basemap PMTiles path, if present.
     * Returns null when [basemapPmtilesPath] is already a DEM archive so callers
     * never look for a double-suffixed `{name}_dem_dem.pmtiles`.
     */
    fun localDemBesideBasemap(basemapPmtilesPath: String): File? {
        val base = File(basemapPmtilesPath)
        if (!base.isFile) return null
        val name = base.name.lowercase()
        if (name.endsWith(DEM_FILE_SUFFIX) ||
            base.nameWithoutExtension.lowercase().endsWith("_dem")
        ) {
            return null
        }
        val dem = File(base.parentFile, base.nameWithoutExtension + DEM_FILE_SUFFIX)
        return dem.takeIf { it.isFile && it.length() > 1000L }
    }

    /** True when [path] / [regionKey] names a Mapterhorn DEM archive. */
    fun isDemArchive(
        path: String,
        regionKey: String = "",
    ): Boolean {
        val key = regionKey.lowercase()
        if (key.endsWith("_dem")) return true
        val name = File(path).name.lowercase()
        return name.endsWith(DEM_FILE_SUFFIX) || name.contains("_dem.pmtiles")
    }

    /** Largest usable DEM PMTiles under [pmtilesDir] (filesystem only; no FFI). */
    fun findOfflineDemInDir(pmtilesDir: File): File? =
        pmtilesDir
            .listFiles()
            .orEmpty()
            .filter {
                it.isFile &&
                    it.name.lowercase().endsWith(DEM_FILE_SUFFIX) &&
                    it.length() > 1000L
            }.maxByOrNull { it.length() }

    /**
     * Offline Mapterhorn DEM for the drape hillshade overlay (and similar).
     * Prefers a completed DEM job covering [lat]/[lon] when given, else any
     * completed DEM job, else a scan of `dataDir/pmtiles/` for DEM archives.
     * Does **not** require a sibling vector Protomaps archive (MWM-only installs).
     */
    fun findOfflineDem(
        dataDir: File,
        lat: Double? = null,
        lon: Double? = null,
    ): File? {
        if (lat != null && lon != null) {
            val covering =
                runCatching {
                    uniffi.navi.pmtilesListCovering(dataDir.absolutePath, lat, lon)
                }.getOrDefault(emptyList())
            covering
                .firstOrNull { isDemArchive(it.localPath, it.regionKey) }
                ?.let { File(it.localPath).takeIf { f -> f.isFile && f.length() > 1000L } }
                ?.let { return it }
        }
        val jobs =
            runCatching {
                uniffi.navi.pmtilesListJobs(dataDir.absolutePath)
            }.getOrDefault(emptyList())
        jobs
            .asSequence()
            .filter {
                it.status.equals("completed", ignoreCase = true) &&
                    isDemArchive(it.localPath, it.regionKey)
            }.mapNotNull { File(it.localPath).takeIf { f -> f.isFile && f.length() > 1000L } }
            .maxByOrNull { it.length() }
            ?.let { return it }
        return findOfflineDemInDir(File(dataDir, "pmtiles"))
    }

    fun demPmtilesUri(demFile: File): String = "pmtiles://file://${demFile.absolutePath}"

    /**
     * Start loopback DEM tiles and return the local TileJSON URL (matches online Mapterhorn).
     */
    fun ensureLocalDemTileJsonUrl(demFile: File): String {
        LocalDemTileServer.ensureServing(demFile)
        return LocalDemTileServer.tileJsonUrl()
            ?: error("LocalDemTileServer not bound for ${demFile.absolutePath}")
    }

    /**
     * Serve [demFile] over loopback HTTP as Mapbox Terrain-RGB PNG tiles
     * (terrarium decoded from PMTiles, re-encoded for MapLibre `encoding: mapbox`).
     */
    fun ensureLocalDemTilesUrl(demFile: File): String = ensureLocalDemTileJsonUrl(demFile)

    /**
     * Inject DEM sources + hillshade. [demSourceUri] is the online TileJSON URL,
     * a loopback Mapbox `{z}/{x}/{y}.png` template, or (legacy) `pmtiles://`.
     */
    fun attach(
        style: Style,
        demSourceUri: String = TILEJSON_URL,
    ): Boolean =
        try {
            detach(style)
            when {
                demSourceUri.startsWith("pmtiles://") -> {
                    addLocalDemSource(style, HILLSHADE_SOURCE_ID, demSourceUri)
                }
                demSourceUri.contains("tilejson") || demSourceUri == TILEJSON_URL -> {
                    if (demSourceUri.contains("127.0.0.1")) {
                        addLocalTileJsonDemSource(style, HILLSHADE_SOURCE_ID, demSourceUri)
                    } else {
                        addOnlineDemSource(style, HILLSHADE_SOURCE_ID)
                    }
                }
                else -> {
                    // Loopback Mapbox Terrain-RGB PNG template (legacy baked styles).
                    addHttpDemSource(style, HILLSHADE_SOURCE_ID, demSourceUri)
                }
            }
            val exaggerationProp =
                if (NaviMapTestHooks.hillshadeExaggerationOverride != null) {
                    PropertyFactory.hillshadeExaggeration(hillshadeExaggerationPeak())
                } else {
                    PropertyFactory.hillshadeExaggeration(hillshadeExaggerationExpression())
                }
            val hills =
                HillshadeLayer(HILLS_LAYER_ID, HILLSHADE_SOURCE_ID)
                    .withProperties(
                        exaggerationProp,
                        // arrayOf(...) — Native 13.7 hillshade colors are array<color>.
                        PropertyFactory.hillshadeShadowColor(arrayOf(HILLSHADE_SHADOW_COLOR)),
                        PropertyFactory.hillshadeHighlightColor(arrayOf(HILLSHADE_HIGHLIGHT_COLOR)),
                        PropertyFactory.hillshadeAccentColor(HILLSHADE_ACCENT_COLOR),
                        PropertyFactory.hillshadeIlluminationDirection(arrayOf(HILLSHADE_ILLUMINATION_DEG)),
                        PropertyFactory.hillshadeIlluminationAltitude(arrayOf(HILLSHADE_ILLUMINATION_ALT_DEG)),
                        PropertyFactory.hillshadeIlluminationAnchor(
                            Property.HILLSHADE_ILLUMINATION_ANCHOR_MAP,
                        ),
                        // Combined: intensity scales with slope — ridges/cliffs keep
                        // shade; gentle valley floors stay clear of fog banks.
                        PropertyFactory.hillshadeMethod(Property.HILLSHADE_METHOD_COMBINED),
                    )
            // Cut before DEM overzoom mush reads as floating clouds (MapLibre zoom).
            hills.setMaxZoom(HILLSHADE_LAYER_MAX_ZOOM)
            // Insert under the first hydro fill/line so hillshade does not
            // darken water fill when 3D is on (keeps DEM shading under water).
            // Fall back to under labels if the style has no water layers yet.
            val belowId =
                firstHydroLayerId(style) ?: style.layers.firstOrNull { it is SymbolLayer }?.id
            if (belowId != null) {
                style.addLayerBelow(hills, belowId)
            } else {
                style.addLayer(hills)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to attach Mapterhorn hillshade ($demSourceUri)", e)
            runCatching { detach(style) }
            false
        }

    private fun addOnlineDemSource(
        style: Style,
        id: String,
    ) {
        try {
            val tileSet = TileSet("3.0.0", "https://tiles.mapterhorn.com/{z}/{x}/{y}.webp")
            tileSet.encoding = "terrarium"
            tileSet.attribution = ATTRIBUTION
            // Pin to authored DEM zoom so MapLibre overzooms z12 instead of
            // requesting missing z13+ tiles.
            tileSet.maxZoom = DEM_NATIVE_MAX_ZOOM.toFloat()
            style.addSource(RasterDemSource(id, tileSet, 512))
        } catch (e: Exception) {
            Log.w(TAG, "TileSet online dem attach failed, retrying TileJSON url", e)
            style.addSource(RasterDemSource(id, TILEJSON_URL))
        }
    }

    private fun addLocalDemSource(
        style: Style,
        id: String,
        pmtilesUri: String,
    ) {
        try {
            val tileSet = TileSet("3.0.0", pmtilesUri)
            tileSet.encoding = "terrarium"
            tileSet.attribution = ATTRIBUTION
            tileSet.maxZoom = DEM_NATIVE_MAX_ZOOM.toFloat()
            style.addSource(RasterDemSource(id, tileSet, 512))
        } catch (e: Exception) {
            Log.w(TAG, "TileSet dem attach failed, retrying url form", e)
            style.addSource(RasterDemSource(id, pmtilesUri))
        }
    }

    private fun addTileJsonDemSource(
        style: Style,
        id: String,
        tilejsonUri: String,
    ) {
        style.addSource(RasterDemSource(id, tilejsonUri, 512))
    }

    /** Loopback TileJSON with style-level mapbox encoding override (#3570). */
    private fun addLocalTileJsonDemSource(
        style: Style,
        id: String,
        tilejsonUri: String,
    ) {
        val template = LocalDemTileServer.activeTileTemplate()
        if (template != null) {
            addHttpDemSource(style, id, template)
            return
        }
        try {
            addTileJsonDemSource(style, id, tilejsonUri)
        } catch (e: Exception) {
            Log.w(TAG, "TileJSON local dem attach failed, retrying explicit tiles", e)
            val port =
                Regex("""127\.0\.0\.1:(\d+)""")
                    .find(tilejsonUri)
                    ?.groupValues
                    ?.get(1)
                    ?: throw e
            val fallback = "http://127.0.0.1:$port/{z}/{x}/{y}.png"
            addHttpDemSource(style, id, fallback)
        }
    }

    /** Local loopback DEM: raw terrarium WebP (same encoding as online Mapterhorn). */
    private fun addHttpDemSource(
        style: Style,
        id: String,
        tileTemplate: String,
    ) {
        val tileSet = TileSet("3.0.0", tileTemplate)
        tileSet.encoding = "terrarium"
        tileSet.attribution = ATTRIBUTION
        tileSet.maxZoom = DEM_NATIVE_MAX_ZOOM.toFloat()
        style.addSource(RasterDemSource(id, tileSet, 512))
    }

    fun detach(style: Style) {
        runCatching { style.removeLayer(HILLS_LAYER_ID) }
        runCatching { style.removeSource(HILLSHADE_SOURCE_ID) }
        runCatching { style.removeSource(TERRAIN_SOURCE_ID) }
    }

    fun isAttached(style: Style): Boolean =
        style.getLayer(HILLS_LAYER_ID) != null &&
            style.getSource(HILLSHADE_SOURCE_ID) != null

    /** Offline 3D: DEM hillshade baked in style JSON; loopback URI for diagnostics. */
    fun usesBakedOfflineHillshade(resolved: BasemapStyleResolver.ResolvedStyle): Boolean =
        !resolved.attachMapterhornTerrain &&
            resolved.demSourceUri?.startsWith("http://127.0.0.1") == true

    fun wantHillshadeAttached(resolved: BasemapStyleResolver.ResolvedStyle): Boolean = resolved.attachMapterhornTerrain || usesBakedOfflineHillshade(resolved)

    fun augmentStyleJson(
        style: JSONObject,
        demSourceUri: String = TILEJSON_URL,
    ): JSONObject {
        val sources = style.getJSONObject("sources")
        // Prefer `tiles` + `encoding` over `url`. MapLibre Native historically
        // ignored style-level encoding when only a TileJSON/PMTiles `url` was set
        // (maplibre-native#3564); explicit tiles keep terrarium decoding correct.
        val dem =
            JSONObject()
                .put("type", "raster-dem")
                .put("attribution", ATTRIBUTION)
                .put("tileSize", 512)
                .put("maxzoom", 12)
        if (demSourceUri.startsWith("pmtiles://")) {
            dem.put("encoding", "terrarium")
            dem.put("url", demSourceUri)
        } else if (demSourceUri.contains("127.0.0.1") && demSourceUri.contains("tilejson")) {
            dem.put("url", demSourceUri)
            dem.put("encoding", "terrarium")
            LocalDemTileServer.activeTileTemplate()?.let { template ->
                dem.put("tiles", JSONArray().put(template))
            }
        } else if (demSourceUri.contains("tilejson") || demSourceUri == TILEJSON_URL) {
            dem.put("url", demSourceUri)
        } else if (demSourceUri.contains("127.0.0.1")) {
            dem.put("encoding", "terrarium")
            dem.put("tiles", JSONArray().put(demSourceUri))
        } else {
            dem.put("encoding", "terrarium")
            dem.put("tiles", JSONArray().put(demSourceUri))
        }
        if (!sources.has(HILLSHADE_SOURCE_ID)) {
            sources.put(HILLSHADE_SOURCE_ID, dem)
        }

        val layers = style.getJSONArray("layers")
        var hasHills = false
        for (i in 0 until layers.length()) {
            if (layers.getJSONObject(i).optString("id") == HILLS_LAYER_ID) {
                hasHills = true
                break
            }
        }
        if (!hasHills) {
            val hills =
                JSONObject()
                    .put("id", HILLS_LAYER_ID)
                    .put("type", "hillshade")
                    .put("source", HILLSHADE_SOURCE_ID)
                    .put("maxzoom", HILLSHADE_LAYER_MAX_ZOOM.toDouble())
                    .put("paint", hillshadePaintJson())
            val insertAt =
                firstHydroLayerIndex(layers).takeIf { it >= 0 }
                    ?: firstSymbolLayerIndex(layers)
            val rewritten = JSONArray()
            for (i in 0 until layers.length()) {
                if (i == insertAt) rewritten.put(hills)
                rewritten.put(layers.getJSONObject(i))
            }
            if (insertAt >= layers.length()) rewritten.put(hills)
            style.put("layers", rewritten)
        }
        return style
    }

    /** First water fill / waterway line id, if present. */
    internal fun firstHydroLayerId(style: Style): String? = style.layers.firstOrNull { isHydroLayerId(it.id) }?.id

    internal fun isHydroLayerId(id: String): Boolean {
        val lower = id.lowercase()
        return lower == "water" ||
            lower.startsWith("water_") ||
            lower.startsWith("waterway") ||
            lower.contains("waterway")
    }

    private fun firstHydroLayerIndex(layers: JSONArray): Int {
        for (i in 0 until layers.length()) {
            if (isHydroLayerId(layers.getJSONObject(i).optString("id"))) return i
        }
        return -1
    }

    private fun firstSymbolLayerIndex(layers: JSONArray): Int {
        for (i in 0 until layers.length()) {
            if (layers.getJSONObject(i).optString("type") == "symbol") return i
        }
        return layers.length()
    }
}
