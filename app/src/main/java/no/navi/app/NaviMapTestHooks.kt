package no.navi.app

/** One moving-icon / APRS-style tracked station for map overlay. */
data class TrackMarker(
    val id: String,
    val lat: Double,
    val lon: Double,
    val symbolKey: String,
    val label: String = id,
)

/** Hooks so instrumented tests can push a computed route / camera / tracks onto the live map UI. */
object NaviMapTestHooks {
    /** Optional instrumented-test override for hillshade-exaggeration. */
    @Volatile
    var hillshadeExaggerationOverride: Float? = null

    /**
     * When true, [LocalDemTileServer] re-encodes terrarium as Mapbox Terrain-RGB PNG
     * (legacy path). Default offline serving is raw terrarium WebP.
     */
    @Volatile
    var localDemMapboxConversion: Boolean = false

    /** @deprecated use [localDemMapboxConversion] inverted */
    @Deprecated("Use localDemMapboxConversion", ReplaceWith("!localDemMapboxConversion"))
    var localDemRawTerrarium: Boolean
        get() = !localDemMapboxConversion
        set(value) {
            localDemMapboxConversion = !value
        }

    /**
     * When true, MainActivity bumps `planKick` once (instrumented tests that
     * cannot rely on Compose `btn_plan_route` alone after a long MWM wait).
     */
    @Volatile
    var requestPlanKick: Boolean = false

    @Volatile
    var pendingRoute: uniffi.navi.CorridorRouteResult? = null

    /**
     * Direct apply callback registered by the live MainActivity composition.
     * Instrumented tests should prefer this over [pendingRoute] when a system
     * permission dialog has paused the activity (pendingRoute only consumes while
     * RESUMED).
     */
    @Volatile
    var applyRouteHandler: ((uniffi.navi.CorridorRouteResult) -> Unit)? = null

    @Volatile
    var pendingIconPng: ByteArray = ByteArray(0)

    @Volatile
    var lastReportedLayerCount: Int = 0

    /** Loopback DEM tile fetches (mirrored from [LocalDemTileServer] for instrumented tests). */
    @Volatile
    var localDemHitsOk: Long = 0

    @Volatile
    var localDemHitsMiss: Long = 0

    /** [ComapsDrape.State] name, mirrored for instrumented tests / logs. */
    @Volatile
    var drapeState: String = "IDLE"

    @Volatile
    var drapeError: String? = null

    /** True while the drape surface is the live map. */
    @Volatile
    var drapeBasemapVisible: Boolean = false

    /** CoMaps my-position mode of the drape camera (3 = follow, 4 = heading up, 2 = free). */
    @Volatile
    var drapeMode: Int = -1

    /** Test override for the drape day/night appearance (null = follow the system). */
    @Volatile
    var drapeNightOverride: Boolean? = null

    /** Test override of the drape graphics API: `Vulkan`, `OpenGLES3` or null (pref / CoMaps default). */
    @Volatile
    var drapeGraphicsApi: String? = null

    /** Test switch: never use drape even when it is ready (MapLibre-only comparison shots). */
    @Volatile
    var drapeDisabled: Boolean = false

    /** When true, [BasemapStyleResolver.resolve] skips local PMTiles (Liberty online). */
    @Volatile
    var forceOnlineBasemap: Boolean = false

    /** Optional absolute PMTiles path that overrides covering selection. */
    @Volatile
    var forceBasemapSource: String? = null

    fun forcedBasemapSettingsCleared(): Boolean =
        !forceOnlineBasemap &&
            forceBasemapSource == null &&
            !Fu49MapDiag.forceOffline &&
            !Fu49MapDiag.simpleMount

    fun clearForcedBasemapSettings() {
        forceOnlineBasemap = false
        forceBasemapSource = null
        Fu49MapDiag.forceOffline = false
        Fu49MapDiag.simpleMount = false
        Fu49MapDiag.enableOverview = false
        Fu49MapDiag.enableSecondRegional = false
        Fu49MapDiag.enableOnline = false
        Fu49MapDiag.bypassStyleQueue = false
        Fu49MapDiag.disableKeepPrevious = false
        Fu49MapDiag.forceSetStyle = false
    }

    /** Triple of lat, lon, zoom. Consumed by MainActivity. */
    @Volatile
    var pendingCamera: Triple<Double, Double, Double>? = null

    /** Debug overlay: apply this polyline without planning. */
    @Volatile
    var pendingOverlayPolyline: String? = null

    /**
     * Cold-start / adb trip seed for standalone long-trip runs (not under
     * instrumentation). Consumed once by [MainActivity] / NaviMapScreen.
     * Extended fields are filled only by debug trip hooks on debuggable builds.
     */
    data class PendingTripPlan(
        val fromName: String,
        val fromLat: Double,
        val fromLon: Double,
        val toName: String,
        val toLat: Double,
        val toLon: Double,
        val enableLongTrip: Boolean = true,
        val autoPlan: Boolean = true,
        val profile: uniffi.navi.TravelProfile? = null,
        val bikeCapability: String? = null,
        val vias: List<Waypoint> = emptyList(),
        val forceLocalPbf: Boolean = false,
        val avoidFerries: Boolean? = null,
        /** When non-null, force Stay in Country for this seeded trip. */
        val stayInCountry: Boolean? = null,
        /** When non-null, force eco on/off for this seeded trip (UI + UniFFI rest). */
        val ecoModeEnabled: Boolean? = null,
        /**
         * When non-null, force wild-camping plugin on/off for this seeded trip.
         * Default debug seed turns camping off so matrix runs stay deterministic;
         * long-trip campaigns pass true via `navi_camping`.
         */
        val campingPluginEnabled: Boolean? = null,
        /** When non-null, force Nearby attractions (POI look-ahead) on/off. */
        val poiLookaheadEnabled: Boolean? = null,
        /** Debug-intent only drive-settings overlays (null = leave Compose defaults). */
        val avoidMotorways: Boolean? = null,
        val avoidTunnels: Boolean? = null,
        val avoidTolls: Boolean? = null,
        val restoreSettingsAfter: Boolean = true,
        /**
         * When true (default for debug trip hooks), pin the GPS mark at
         * [fromLat]/[fromLon] and ignore live LocationManager fixes so the
         * emulator's real fix cannot trigger off-route recalculation.
         */
        val injectGpsAtFrom: Boolean = true,
    )

    @Volatile
    var pendingTripPlan: PendingTripPlan? = null

    /**
     * Debug/adb: when true, MainActivity enables the CAT plugin (if needed) and
     * opens [CatStatusSheet] once, then clears the flag.
     */
    @Volatile
    var pendingOpenCatSheet: Boolean = false

    /**
     * Debug/adb: force backend=Benshi, select VR-N76 address if set, connect
     * RFCOMM once (never Hamlib/TS-2000). Cleared after the connect attempt.
     */
    @Volatile
    var pendingConnectBenshi: Boolean = false

    /** Optional MAC for [pendingConnectBenshi] (e.g. `38:D2:00:01:4B:E7`). */
    @Volatile
    var pendingBenshiAddress: String? = null

    /** Optional follow network id applied after a successful Benshi connect. */
    @Volatile
    var pendingCatNetworkChoice: String? = null

    /**
     * When true, the next plan uses pack_dir [DebugTripHooks.FORCE_PBF_PACK_DIR]
     * so indexed packs are skipped (local-PBF graph build).
     */
    @Volatile
    var forceLocalPbf: Boolean = false

    /** One-shot eco-mode injection (same path as the UI eco toggle). */
    @Volatile
    var requestEcoMode: Boolean? = null

    /** One-shot avoid-ferries injection (same path as the UI toggle). */
    @Volatile
    var requestAvoidFerries: Boolean? = null

    /** One-shot bike capability id (`road` / `trekking` / `mountain`). */
    @Volatile
    var requestBikeCapability: String? = null

    /**
     * After a debug-intent plan, restore in-memory avoid-ferries to this value
     * (cabins/bike capability are restored via UniFFI in debug trip hooks).
     */
    @Volatile
    var restoreAvoidFerriesAfterPlan: Boolean? = null

    /** Reload cabin / bike Compose state from UniFFI after debug-intent restore. */
    @Volatile
    var requestReloadCabinSettings: Boolean = false

    /**
     * When true, live GPS never enables follow mode or retargets the map camera
     * (instrumented screenshots at a fixed [pendingCamera]).
     */
    @Volatile
    var disableGpsFollow: Boolean = false

    /** When true, MainActivity hides chrome so basemap/POI screenshots are unobstructed. */
    @Volatile
    var hideUiChrome: Boolean = false

    /**
     * When true, [ComapsDrapeMap] skips `addSubroute` for the active corridor polyline.
     * Long via campaigns (Bevensen→Ottadal→Luster) otherwise SIGABRT in organicmaps
     * `GenerateJoinNormals` / `std::length_error` while building the drape route line.
     * Plan stats, polyline persistence, GPS replay, and CAT sampling still run.
     */
    @Volatile
    var skipComapsRouteRender: Boolean = false

    /**
     * When true (and hideUiChrome is false), hide the search / tools panels but keep
     * the top and bottom drive HUDs visible for HUD-focused tests.
     */
    @Volatile
    var hideSearchChrome: Boolean = false

    /** When true, MainActivity closes tools / route panels (test injection). */
    @Volatile
    var requestCloseTools: Boolean = false

    /** When true, MainActivity opens the Tools panel (test injection). */
    @Volatile
    var requestOpenTools: Boolean = false

    /** Mirrored from MainActivity: Tools sheet currently visible. */
    @Volatile
    var toolsOpen: Boolean = false

    /**
     * Style-load generation mirrored from MapLibre apply in MainActivity.
     *
     * [beginStyleApply] advances the in-flight id; [completeStyleApply] marks ready
     * only when [applyGen] is still current. Late callbacks for older generations
     * must not flip ready; a successful apply for the current generation always does.
     *
     * Tests that need a hard clear before activity launch should call
     * [resetStyleLoadState]. Assigning `styleReady = false` is soft: it will not
     * drop an already-completed signal for the active generation (the classic
     * reset-after-callback race).
     */
    private val styleLoadGen =
        java.util.concurrent.atomic
            .AtomicInteger(0)
    private val styleReadyGen =
        java.util.concurrent.atomic
            .AtomicInteger(0)

    /** In-flight / last-started style apply id (0 = none since reset). */
    fun styleLoadGeneration(): Int = styleLoadGen.get()

    /** Apply id that last completed successfully (0 = never / after reset). */
    fun styleReadyGeneration(): Int = styleReadyGen.get()

    /** Hard-clear style readiness. Call before activity launch / between activities. */
    fun resetStyleLoadState() {
        styleLoadGen.set(0)
        styleReadyGen.set(0)
    }

    /** Start a style apply; invalidates readiness until [completeStyleApply] for [applyGen]. */
    fun beginStyleApply(applyGen: Int) {
        if (applyGen <= 0) return
        styleLoadGen.set(applyGen)
    }

    /** Mark style ready when [applyGen] is still the current load id. */
    fun completeStyleApply(applyGen: Int) {
        if (applyGen <= 0) return
        if (applyGen == styleLoadGen.get()) {
            styleReadyGen.set(applyGen)
        }
    }

    /** True after the current MapLibre style apply finished (basemap ready for overlays). */
    var styleReady: Boolean
        get() {
            val load = styleLoadGen.get()
            return load != 0 && styleReadyGen.get() == load
        }
        set(value) {
            if (value) {
                val load = styleLoadGen.get()
                if (load != 0) {
                    styleReadyGen.set(load)
                }
            } else if (styleLoadGen.get() == 0) {
                // Already reset; keep ready gen cleared.
                styleReadyGen.set(0)
            }
            // Soft no-op when a load is active or already completed: clearing here
            // after the style callback is what left instrumented tests stuck on
            // "MapLibre style not ready". Use resetStyleLoadState() before launch.
        }

    /**
     * When true, [CorridorMapView] pauses/stops the MapView but skips `onDestroy`
     * and retains the instance. Instrumented suites on the AAOS emulator otherwise
     * SIGSEGV in `AndroidVulkanRendererBackend::~` on the FinalizerDaemon when
     * ActivityTestRule tears down activities (MapLibre 11.8.8 Vulkan).
     */
    @Volatile
    var deferMapViewDestroy: Boolean = false

    /** Strong refs so deferred MapViews are not GC-finalized mid-suite. */
    val retainedMapViews: MutableList<Any> =
        java.util.Collections.synchronizedList(mutableListOf())

    /** Last basemap kind from [BasemapStyleResolver] (OnlineLiberty / Online3d / OfflineProtomaps). */
    @Volatile
    var lastBasemapKind: String = ""

    /** Rendered basemap features in the viewport (excludes the route overlay). */
    @Volatile
    var lastVisibleBasemapFeatures: Int = 0

    /**
     * Share of the map framebuffer that is the style background cream (#f8f4f0),
     * in percent. Replaces a feature count for "is the view drawn".
     */
    @Volatile
    var lastBlankSharePct: Double = Double.NaN

    /** Last 8x16 renderer feature grid (`c,r,r=,w=,l=,b=;...`). */
    @Volatile
    var lastFeatureGridJson: String = ""

    /** Style background cream used by the offline Protomaps template. */
    const val BLANK_BG_R = 248
    const val BLANK_BG_G = 244
    const val BLANK_BG_B = 240

    fun isBlankBackgroundPixel(
        r: Int,
        g: Int,
        b: Int,
    ): Boolean {
        val cream =
            kotlin.math.abs(r - BLANK_BG_R) <= 6 &&
                kotlin.math.abs(g - BLANK_BG_G) <= 6 &&
                kotlin.math.abs(b - BLANK_BG_B) <= 6
        val mx = maxOf(r, g, b)
        val mn = minOf(r, g, b)
        val emptyGray = mx >= 215 && mx - mn <= 16
        // Unloaded offline tiles screenshot as ~218,214,211, not style cream.
        val cutoff =
            kotlin.math.abs(r - 218) <= 8 &&
                kotlin.math.abs(g - 214) <= 8 &&
                kotlin.math.abs(b - 211) <= 8
        return cream || emptyGray || cutoff
    }

    /**
     * Share of the map that is a solid blank background, in percent.
     * Uses a coarse grid so a half-screen cutoff counts and a drawn city
     * (roads and water cutting the cream) does not.
     */
    fun blankSharePercent(bmp: android.graphics.Bitmap): Double {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return 100.0
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        val cols = 8
        val rows = 16
        val top = (h * 0.0375).toInt().coerceAtLeast(1)
        val bot = (h * 0.02).toInt().coerceAtLeast(1)
        val y0 = top
        val y1 = (h - bot).coerceAtLeast(y0 + 1)
        val cw = w / cols
        val ch = (y1 - y0) / rows
        if (cw <= 0 || ch <= 0) return 100.0
        var blankCells = 0
        val total = cols * rows
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val x0 = col * cw
                val yy0 = y0 + row * ch
                var empty = 0
                val n = cw * ch
                for (yy in yy0 until yy0 + ch) {
                    val rowOff = yy * w
                    for (xx in x0 until x0 + cw) {
                        val c = pixels[rowOff + xx]
                        val r = (c shr 16) and 0xff
                        val g = (c shr 8) and 0xff
                        val b = c and 0xff
                        if (isBlankBackgroundPixel(r, g, b)) empty++
                    }
                }
                if (n > 0 && empty.toDouble() / n >= 0.92) blankCells++
            }
        }
        return 100.0 * blankCells / total
    }

    /** Last MapLibre style load failure message, if any. */
    @Volatile
    var lastStyleLoadError: String? = null

    /** True when Mapterhorn hillshade attach succeeded for the current style. */
    @Volatile
    var lastTerrainAttached: Boolean = false

    /** True when the drape-path Mapterhorn hillshade overlay attached successfully. */
    @Volatile
    var lastDrapeHillshadeAttached: Boolean = false

    /** Absolute path of the DEM used by the drape hillshade overlay, if any. */
    @Volatile
    var lastDrapeHillshadeDemPath: String? = null

    /**
     * Last |drape−MapLibre| latitude delta applied by hillshade camera sync
     * (degrees). Large values mid-pan indicate lag; every-frame sync keeps this
     * near one frame of motion.
     */
    @Volatile
    var lastHillshadeSyncLatDelta: Double = 0.0

    @Volatile
    var lastHillshadeSyncLonDelta: Double = 0.0

    /** Peak |lat|+|lon| sync delta since last clear (pan-desync harness). */
    @Volatile
    var peakHillshadeSyncDelta: Double = 0.0

    /** Last MapLibre zoom applied by hillshade sync (after span correction). */
    @Volatile
    var lastHillshadeSyncZoom: Double = 0.0

    /**
     * MapLibre pixel-span of the drape's L/R mid-edge lat/lons, divided by the
     * MapLibre view width. 1.0 = perfect scale; >1 means MapLibre was zoomed in.
     */
    @Volatile
    var lastHillshadeEdgeScale: Double = 1.0

    /** log2 correction applied to seed zoom from [lastHillshadeEdgeScale]. */
    @Volatile
    var lastHillshadeEdgeZoomDelta: Double = 0.0

    /** True when Mapterhorn DEM contour attach succeeded for the current style. */
    @Volatile
    var lastContoursAttached: Boolean = false

    /** True when index-contour elevation label layer is on the style. */
    @Volatile
    var lastContourLabelsAttached: Boolean = false

    /** Contour DEM grid cache hits (decoded terrarium tiles). */
    @Volatile
    var contourDemCacheHits: Long = 0

    @Volatile
    var contourDemCacheMiss: Long = 0

    /** Contour marching-squares cache hits (per DEM tile + map zoom). */
    @Volatile
    var contourGenCacheHits: Long = 0

    @Volatile
    var contourGenCacheMiss: Long = 0

    /** Last MapLibre camera pitch/tilt (degrees); viewing aid with hillshade 3D. */
    @Volatile
    var lastCameraPitch: Double = 0.0

    /** When set, Tools uses this Geofabrik path on the next composition pass. */
    @Volatile
    var pendingGeofabrikPath: String? = null

    /** Mirrors Tools selected Geofabrik path for instrumented assertions. */
    @Volatile
    var lastSelectedGeofabrikPath: String = ""

    /** Last missing-coverage prompt Geofabrik path (instrumented tests). */
    @Volatile
    var lastMissingCoveragePath: String = ""

    /** Last missing-coverage dialog body (instrumented tests). */
    @Volatile
    var lastMissingCoverageMessage: String = ""

    /** Whether the missing-coverage download dialog is visible. */
    @Volatile
    var missingCoveragePromptVisible: Boolean = false
    var absurdDetourPromptVisible: Boolean = false
    var lastAbsurdDetourMessage: String = ""

    /**
     * When true, Plan route (Hiking) may load a host-staged polyline + breaks
     * (+ optional `skolla_rondvassbu.sim_samples.json` for debug simulation)
     * from `/data/local/tmp/navi_fixtures/skolla_rondvassbu.*` so instrumented
     * tests exercise search/keyboard without rebuilding the Ostlandet foot graph.
     */
    @Volatile
    var preferStagedHikingRoute: Boolean = false

    /**
     * Optional start / via / end labels for map SymbolLayer.
     * Fallback only when the corresponding live waypoint name is blank
     * (instrumented tests). [MainActivity.applyPlannedRoute] prefers
     * `fromPoint` / `toPoint` / vias over these hooks so a stale Plan-time
     * value cannot mask a live reroute start name.
     */
    @Volatile
    var routeStartLabel: String = ""

    @Volatile
    var routeViaLabel: String = ""

    @Volatile
    var routeEndLabel: String = ""

    /** Last start label actually applied to the map (after plan or reroute). */
    @Volatile
    var lastAppliedRouteStartLabel: String = ""

    /**
     * Synthetic magnetic heading (degrees clockwise from north). Used when rotation
     * mode is Compass. Null = leave bearing unchanged from this source.
     */
    @Volatile
    var magneticHeadingDeg: Double? = null

    /**
     * Synthetic GPS course / direction-of-travel bearing (degrees). Used when
     * rotation mode is DirectionOfTravel.
     */
    @Volatile
    var gpsBearingDeg: Double? = null

    /**
     * Synthetic GPS altitude in meters (WGS84). When non-null, overrides the
     * live LocationManager fix for the top HUD altitude readout.
     */
    @Volatile
    var gpsAltitudeM: Double? = null

    /** Last altitude shown on the top HUD (for test assertions). */
    @Volatile
    var lastHudAltitudeM: Double? = null

    /** Last camera bearing applied to the map (for test assertions). */
    @Volatile
    var lastCameraBearing: Double = 0.0

    /** Last camera zoom applied to the map (for test assertions). */
    @Volatile
    var lastCameraZoom: Double = 12.0

    /** Last camera target latitude (updated on camera idle). */
    @Volatile
    var lastCameraLat: Double = 0.0

    /** Last camera target longitude (updated on camera idle). */
    @Volatile
    var lastCameraLon: Double = 0.0

    /**
     * Whether the map camera is following live GPS (true) or the user has
     * manually panned away (false). Mirrored from MainActivity for tests.
     */
    @Volatile
    var followGps: Boolean = true

    /** One-shot: re-enable GPS follow and recenter the camera (test helper). */
    @Volatile
    var requestRecenterGps: Boolean = false

    /** Last rotation mode selected in the HUD. */
    @Volatile
    var lastRotationMode: MapRotationMode = MapRotationMode.NorthUp

    /** Persisted "Snap rotation back to mode" preference (mirrored for tests). */
    @Volatile
    var lastSnapRotationBack: Boolean = true

    /**
     * True while a manual rotate is sticky (snap-back off) or during the brief
     * pause before snap-back reasserts the mode bearing.
     */
    @Volatile
    var manualRotationOverrideActive: Boolean = false

    /**
     * One-shot: simulate end of a user rotate gesture at this bearing (degrees).
     * MainActivity applies it to MapLibre without updating mode state, then runs
     * the same override / snap-back path as a real rotate gesture.
     */
    @Volatile
    var requestSimulateManualRotateDeg: Double? = null

    /** Count of rotate-gesture begins. */
    @Volatile
    var mapGestureRotates: Int = 0

    /** Completed 4 s map long-press events (map-mark menu). */
    @Volatile
    var mapLongPressCount: Int = 0

    @Volatile
    var lastMapLongPressLat: Double = Double.NaN

    @Volatile
    var lastMapLongPressLon: Double = Double.NaN

    /** One-shot: set snap-rotation-back preference from tests. */
    @Volatile
    var requestSnapRotationBack: Boolean? = null

    @Volatile
    var lastRoutePolylineChars: Int = 0

    /** Last successful plan report text (vehicle-limits avoidance lines, etc.). */
    @Volatile
    var lastPlanReport: String = ""

    @Volatile
    var lastPlanDistanceKm: Double = 0.0

    /** Last planned maneuvers JSON (same payload as UniFFI `maneuversJson`). */
    @Volatile
    var lastManeuversJson: String = "[]"

    /** Last planned simulation samples JSON (street labels along the corridor). */
    @Volatile
    var lastSimSamplesJson: String = "[]"

    /** Full overlay polyline from the last planned / injected route. */
    @Volatile
    var lastRoutePolyline: String = ""

    @Volatile
    var lastBreakPoiCount: Int = 0

    /** Last plan enumerations JSON (tunnels, ferries, rest, attractions, wild camp). */
    @Volatile
    var lastRoutePlanStatsJson: String = "{}"

    /**
     * Epoch from [MwmProductionPlanner] after async look-ahead seed finishes.
     * Campaigns waiting on [lastRoutePlanStatsJson] attraction_count should also
     * wait until this advances past the plan's seed start when enrich is async.
     */
    @Volatile
    var lookAheadSeedCompletedEpoch: Long = 0L

    /**
     * Accepted wild-camping sites from the latest suggestAlongRoute (0 until the
     * camping LaunchedEffect finishes). Campaigns waiting only on attractions
     * must also wait until this is > 0 when the camping plugin is on.
     */
    @Volatile
    var lastWildCampingSiteCount: Int = 0

    /** Last planned soft-break / overnight POIs JSON (chunk finalize or in-leg). */
    @Volatile
    var lastBreakPoisJson: String = "[]"

    /** Last planned multi-day cards JSON. */
    @Volatile
    var lastDaysJson: String = "[]"

    @Volatile
    var lastSearchHitCount: Int = 0

    @Volatile
    var lastSearchQuery: String = ""

    /** Debug intent: text for the search field, and whether to submit it (online allowed). */
    @Volatile
    var pendingSearchUiQuery: Pair<String, Boolean>? = null

    @Volatile
    var lastSearchHitNames: List<String> = emptyList()

    /** Non-empty when place search showed the building-index hint. */
    @Volatile
    var lastSearchIndexBuildingHint: String = ""

    /** Count of online place-search HTTP calls this process (request log). */
    @Volatile
    var lastOnlinePlaceSearchCount: Int = 0

    @Volatile
    var lastOnlinePlaceSearchUrls: List<String> = emptyList()

    @Volatile
    var lastOnlinePlaceSearchUserAgent: String = ""

    /** Immediate coord label from the last Use GPS tap (before roadLabelNear). */
    @Volatile
    var lastGpsImmediateCoord: String = ""

    /** Last place hit applied via search / GPS / map-mark (instrumented asserts). */
    @Volatile
    var lastAppliedHitName: String = ""

    @Volatile
    var lastAppliedHitLat: Double = Double.NaN

    @Volatile
    var lastAppliedHitLon: Double = Double.NaN

    /** When true, MainActivity clears the search query field (test helper). */
    @Volatile
    var requestClearSearch: Boolean = false

    /** When set, MainActivity applies this place hit as From/To/Via (test helper). */
    @Volatile
    var pendingApplyHit: uniffi.navi.PlaceHit? = null

    /** When set, MainActivity assigns the search query and runs search (test helper). */
    @Volatile
    var requestSearchQuery: String? = null

    /** When true, MainActivity opens the drive settings sheet (test injection). */
    @Volatile
    var requestOpenDriveSettings: Boolean = false

    /** Whether the drive settings sheet is currently open. */
    @Volatile
    var driveSettingsOpen: Boolean = false

    /** When true, MainActivity opens the map / display settings sheet. */
    @Volatile
    var requestOpenMapSettings: Boolean = false

    /** Whether the map settings sheet is currently open. */
    @Volatile
    var mapSettingsOpen: Boolean = false

    /** Optional test injection for 3D hillshade (null = no request). */
    @Volatile
    var requestOptIn3d: Boolean? = null

    /** Optional test injection for camera tilt degrees (null = no request). */
    @Volatile
    var requestCameraTiltDeg: Double? = null

    /** Optional test injection for the contour-lines toggle (null = no request). */
    @Volatile
    var requestContoursEnabled: Boolean? = null

    /** Optional test injection for Trip ETA toggle (null = no request). */
    @Volatile
    var requestShowTripEta: Boolean? = null

    /** Optional test injection for break-reminder toggle (null = no request). */
    @Volatile
    var requestBreakReminders: Boolean? = null

    /** Mirror of HUD break-reminder toggle (for test assertions). */
    @Volatile
    var lastBreakRemindersEnabled: Boolean = true

    /** Mirror of Trip ETA toggle. */
    @Volatile
    var lastShowTripEta: Boolean = false

    /** Mirror of minutes-to-break shown on the bottom HUD. */
    @Volatile
    var lastMinutesToBreak: Double? = null

    /** Last integrated planned driving hours since route start (break countdown input). */
    @Volatile
    var lastElapsedDrivingHours: Double? = null

    /** True when the bottom HUD currently renders a break-info line. */
    @Volatile
    var lastBreakHudVisible: Boolean = false

    /** When true, clear the active corridor polyline and break countdown. */
    @Volatile
    var requestClearRoute: Boolean = false

    /** When set, MainActivity switches travel profile (test injection). */
    @Volatile
    var requestTravelProfile: uniffi.navi.TravelProfile? = null

    /** Optional: set break display mode (null = no request). */
    @Volatile
    var requestBreakAsDistance: Boolean? = null

    /**
     * Full replacement snapshot of moving icons (upsert semantics applied in the test /
     * TrackStore before posting). Same source id updates in place on the map.
     */
    @Volatile
    var pendingTracks: List<TrackMarker>? = null

    /** Incremented when tracks are applied to Compose state; tests can wait on this. */
    @Volatile
    var tracksEpoch: Int = 0

    /** Updated when tracks have been written into the live MapLibre style. */
    @Volatile
    var tracksAppliedEpoch: Int = 0

    /** Last applied track ids (for asserting no duplicates). */
    @Volatile
    var lastTrackIds: List<String> = emptyList()

    /** When true, CorridorMapView pauses the MapLibre GL surface (safer screenshots). */
    @Volatile
    var pauseMapForScreenshot: Boolean = false

    /**
     * When false, heading hooks update [lastCameraBearing] / mode only and do not
     * call MapLibre moveCamera. Kept for optional hook-only assertions; with the
     * Vulkan MapLibre SDK, non-zero bearings are safe to apply on this AVD.
     */
    @Volatile
    var applyBearingToMap: Boolean = true

    /** One-shot camera bearing degrees (applied by MainActivity poll). */
    @Volatile
    var pendingBearing: Double? = null

    /** One-shot rotation mode request (applied by MainActivity poll). */
    @Volatile
    var requestRotationMode: MapRotationMode? = null

    /** Optional pause/resume callback registered by CorridorMapView. */
    @Volatile
    var mapPauseHandler: ((Boolean) -> Unit)? = null

    /** Bump to request a MapLibre GL framebuffer snapshot (not UiAutomation). */
    @Volatile
    var snapshotRequestId: Int = 0

    /** Last completed snapshotRequestId. */
    @Volatile
    var lastSnapshotId: Int = 0

    /** PNG bytes from the last MapLibre map.snapshot(). */
    @Volatile
    var lastSnapshotPng: ByteArray? = null

    /**
     * Bump to wait until MapLibre reports a fully rendered frame **and** becomes
     * idle. Instrumented screenshot helpers must wait on [lastRenderSettleId]
     * before UiAutomation / shell `screencap` — capturing on a fixed sleep after
     * [styleReady] alone can freeze a mid-composite hydro soft edge that is not
     * visible during live interactive use.
     */
    @Volatile
    var renderSettleRequestId: Int = 0

    /** Last completed [renderSettleRequestId]. */
    @Volatile
    var lastRenderSettleId: Int = 0

    /** How many track features were last written into tracks-src. */
    @Volatile
    var lastTrackFeatureCount: Int = 0

    /** How many track icon bitmaps were present/registered on last apply. */
    @Volatile
    var lastTrackImagesReady: Int = 0

    /** Screen-space Compose overlay mark count (visible moving icons). */
    @Volatile
    var lastTrackOverlayCount: Int = 0

    /** Last GPX fit box sent to the drape (minLat, minLon, maxLat, maxLon). */
    @Volatile
    var lastGpxFit: DoubleArray? = null

    /** Last puck state sent to the drape: 0 GPS, 1 estimated, 2 lost. */
    @Volatile
    var lastPuckState: Int = 0

    /**
     * Sorted "id:x:y" fingerprint of screen-space overlay marks (coords rounded
     * to int). Instrumented tests wait for this to change after a track push so
     * UiAutomation screencap does not race Compose redraw.
     */
    @Volatile
    var lastOverlayScreenFingerprint: String = ""

    /** Count of MapLibre move-gesture begins (pan). */
    @Volatile
    var mapGestureMoves: Int = 0

    /** Count of MapLibre scale-gesture begins (pinch). */
    @Volatile
    var mapGestureScales: Int = 0

    /** Dispatches a MotionEvent to the live MapView (UI thread). */
    @Volatile
    var mapViewTouch: ((android.view.MotionEvent) -> Boolean)? = null

    /**
     * Injected approach / next-maneuver guidance (shared publisher for UI + voice).
     * Null = leave current Compose state unchanged.
     */
    @Volatile
    var pendingApproachGuidance: ApproachGuidanceState? = null

    /** Last approach phase applied (for assertions). */
    @Volatile
    var lastApproachPhase: ApproachUiPhase = ApproachUiPhase.Hidden

    /** Request start of debug route simulation (consumed by MainActivity). */
    @Volatile
    var requestStartRouteSimulation: Boolean = false

    /** Request stop of debug route simulation. */
    @Volatile
    var requestStopRouteSimulation: Boolean = false

    /** Rebuild progress tracker and ensure a simulator instance exists (no auto-start). */
    @Volatile
    var requestPrepareRouteSimulation: Boolean = false

    /** Optional From / Via / To injection before [pendingRoute] (test helper). */
    @Volatile
    var pendingFromPoint: Waypoint? = null

    /**
     * When set with [pendingFromPoint], applied as the From GPS-follow flag.
     * Null = leave [lastFromFollowsGps] / live state unchanged.
     */
    @Volatile
    var pendingFromFollowsGps: Boolean? = null

    /** Live mirror of MainActivity fromFollowsGps (for instrumented asserts). */
    @Volatile
    var lastFromFollowsGps: Boolean = true

    /** Live mirror of MainActivity fromPoint?.name. */
    @Volatile
    var lastFromName: String = ""

    @Volatile
    var pendingViaPoints: List<Waypoint>? = null

    @Volatile
    var pendingToPoint: Waypoint? = null

    /**
     * Wall-clock compression for simulation (1.0 = realtime). Speeds still follow
     * maxspeed / highway fallback; only wait times shrink. Used by instrumented tests.
     */
    @Volatile
    var simulationTimeScale: Double = 1.0

    /** When set, simulator seeks to this cumulative metres then continues. */
    @Volatile
    var requestSimSeekCumM: Double? = null

    /**
     * One-shot GPS-style fix for instrumented tests (lat, lon). Consumed by
     * MainActivity → [applyFix]. Used to probe off-route behaviour — the
     * built-in simulator has no deviation-injection mode.
     */
    @Volatile
    var pendingInjectFixLatLon: Pair<Double, Double>? = null

    /**
     * After [MainActivity.applyPlannedRoute], re-queue [pendingInjectFixLatLon]
     * at these coords so the progress tracker sees an on-route fix (debug trip
     * seed). Cleared when re-queued (one-shot); never a permanent pin.
     */
    @Volatile
    var pinGpsAfterPlanLatLon: Pair<Double, Double>? = null

    /**
     * When true, the next consumed [pendingInjectFixLatLon] clears
     * [ignoreLiveGpsFixes] after apply so adb geo-fix / sim drives can move.
     * Set by debug-trip post-plan re-pin only.
     */
    @Volatile
    var releaseIgnoreLiveGpsAfterNextInject: Boolean = false

    /**
     * When true, ignore LocationManager / other non-test providers so a real
     * device GPS fix cannot overwrite [pendingInjectFixLatLon] / sim positions
     * during off-route instrumented tests.
     */
    @Volatile
    var ignoreLiveGpsFixes: Boolean = false

    /**
     * Replay controls (live-fix ignore, sensor injection, mock routes) run
     * only in debug and in the local `releasetest` build type (device
     * measurements with release-optimised native code, see
     * docs/mwm-releasetest-build.md). The shipped `release` keeps the fields,
     * and every effect stays off.
     */
    fun replayHooksEnabled(): Boolean = BuildConfig.DEBUG || BuildConfig.BUILD_TYPE == "releasetest"

    /** Live GPS is dropped only while replay hooks are enabled and the flag is set. */
    fun shouldIgnoreLiveGpsFixes(): Boolean = replayHooksEnabled() && ignoreLiveGpsFixes

    /** Last map GPS mark (after applyFix); for off-route assertions. */
    @Volatile
    var lastGpsLat: Double = Double.NaN

    @Volatile
    var lastGpsLon: Double = Double.NaN

    @Volatile
    var lastOffRoute: Boolean = false

    @Volatile
    var lastCrossTrackM: Double = 0.0

    @Volatile
    var reroutingActive: Boolean = false

    @Volatile
    var hikingReroutePromptVisible: Boolean = false

    /** Override debounce (ms) for instrumented tests; null = production default. */
    @Volatile
    var offRouteConfirmMsOverride: Long? = null

    /** Optional forced PBF path for [RouteReplan]. */
    @Volatile
    var forcePlanPbfPath: String? = null

    /** When set, [RouteReplan] returns this instead of calling native plan. */
    @Volatile
    var rerouteResultOverride: uniffi.navi.CorridorRouteResult? = null

    /** true = accept hiking prompt; false = decline; null = no request. */
    @Volatile
    var requestHikingRerouteAnswer: Boolean? = null

    @Volatile
    var autoRerouteTriggeredCount: Int = 0

    /** MWM DATEX Block avoidance changed the CoMaps geometry (plan-time). */
    @Volatile
    var datexMwmRerouteApplied: Boolean = false

    @Volatile
    var datexMwmRerouteBeforeKm: Double = 0.0

    @Volatile
    var datexMwmRerouteAfterKm: Double = 0.0

    @Volatile
    var datexMwmRerouteBeforePoly: String = ""

    @Volatile
    var datexMwmRerouteAfterPoly: String = ""

    /** Instrumented: bump MainActivity DATEX refresh (clears 300s wait). */
    @Volatile
    var requestDatexRefresh: Boolean = false

    /** Live count of DATEX drape bookmark pins (ComapsDrapeMap). */
    @Volatile
    var lastDatexDrapeMarkCount: Int = 0

    /** Live count of DATEX Compose screen circles (ComapsDrapeMap). */
    @Volatile
    var lastDatexComposeMarkCount: Int = 0

    /** Live count of weather Meteocons drawn on the drape Compose overlay. */
    @Volatile
    var lastWeatherComposeMarkCount: Int = 0

    /** Instrumented: force [startRerouteFromCurrent] from current GPS/sim position. */
    @Volatile
    var requestRerouteFromCurrent: Boolean = false

    /** Ids of DATEX Blocks that already triggered an auto-reroute this session. */
    @Volatile
    var datexAutoRerouteBlockIds: String = ""

    @Volatile
    var simulatingActive: Boolean = false

    @Volatile
    var lastSimSpeedKmh: Double? = null

    @Volatile
    var lastSimHighway: String? = null

    @Volatile
    var lastSimMaxspeedPosted: Boolean = false

    /** Last bottom-HUD current-street label (name/ref/class). */
    @Volatile
    var lastCurrentStreet: String? = null

    /** Last GPS / sim speed pushed into HUD (km/h). */
    @Volatile
    var lastGpsSpeedKmh: Double? = null

    /** Last LocationManager provider that fed applyFix (gps/network/passive/sim). */
    @Volatile
    var lastGpsProvider: String = ""

    /** Dead-reckoning mode name (Gps / Estimating / PositionLost). */
    @Volatile
    var lastDrMode: String = "Gps"

    /** Last tunnel-exit / GPS hand-back position error (metres), if any. */
    @Volatile
    var lastDrExitErrorM: Double? = null

    /** Map mark is IMU/route estimated (amber). */
    @Volatile
    var gpsEstimated: Boolean = false

    /** DR give-up — position lost. */
    @Volatile
    var positionLost: Boolean = false

    /**
     * Inject a sensor frame into the live [DeadReckoningController] (instrumented
     * tunnel tests). Null when the map activity is not running.
     */
    @Volatile
    var deadReckoningInject: ((SensorFrame) -> DrOutput)? = null

    /** Signal GNSS loss to the live dead-reckoning engine (instrumented tests). */
    @Volatile
    var deadReckoningNotifyLost: (() -> DrOutput)? = null

    /** Feed a GNSS sample into the live dead-reckoning engine (instrumented tests). */
    @Volatile
    var deadReckoningInjectGps: ((GpsSample) -> DrOutput)? = null

    /** Clear engine state between instrumented replays. Null when the activity is down. */
    @Volatile
    var deadReckoningReset: (() -> Unit)? = null

    /**
     * Stop live sensor ticks for the duration of an injected replay.
     * A wall-clock tick between synthetic samples rewinds the engine clock.
     */
    @Volatile
    var deadReckoningSuspendHardware: ((Boolean) -> Unit)? = null

    /** Last resolved applicable speed limit (km/h). */
    @Volatile
    var lastCurrentSpeedLimitKmh: Double? = null

    /** Last bottom-HUD overspeed chrome flag (mirrored from MainActivity). */
    @Volatile
    var lastOverspeed: Boolean = false

    /**
     * Optional speed (km/h) for the next [pendingInjectFixLatLon] inject.
     * Cleared after one shot.
     */
    @Volatile
    var pendingInjectFixSpeedKmh: Double? = null

    /**
     * Sustained debug fake GPS (debuggable builds only). While set, live
     * LocationManager fixes are ignored and the puck stays at these coords
     * until [clearDebugGpsInject] / `navi_clear_gps`. Not a movement track.
     */
    @Volatile
    var heldDebugGpsLatLon: Pair<Double, Double>? = null

    /**
     * Pin a fixed debug GPS position. No-op on release ([replayHooksEnabled]
     * is false). Prefer this over FakeTraveler for tablet gate starts.
     */
    fun holdDebugGps(
        lat: Double,
        lon: Double,
    ) {
        if (!replayHooksEnabled()) return
        if (!lat.isFinite() || !lon.isFinite()) return
        heldDebugGpsLatLon = lat to lon
        ignoreLiveGpsFixes = true
        releaseIgnoreLiveGpsAfterNextInject = false
        pendingInjectFixLatLon = lat to lon
        pendingInjectFixSpeedKmh = null
    }

    /**
     * Drop every in-memory GPS inject pin. Injected positions must not outlive
     * the test or an activity restart. Never persisted to prefs.
     */
    fun clearDebugGpsInject() {
        pendingInjectFixLatLon = null
        pinGpsAfterPlanLatLon = null
        heldDebugGpsLatLon = null
        ignoreLiveGpsFixes = false
        releaseIgnoreLiveGpsAfterNextInject = false
        pendingInjectFixSpeedKmh = null
    }

    /**
     * When set, MainActivity applies this as [DriveHudState.currentStreet] once
     * (instrumented UTF-8 / layout checks without a full corridor rebuild).
     */
    @Volatile
    var pendingCurrentStreet: String? = null

    @Volatile
    var lastDistanceToManeuverM: Double? = null

    @Volatile
    var lastViaIndex: Int = -1

    /** Latest localized status line when [lastViaIndex] advances (toast / debug hook). */
    @Volatile
    var lastViaReachedSpeech: String = ""

    @Volatile
    var lastSimAlongM: Double = 0.0

    @Volatile
    var lastArrivedAtEnd: Boolean = false

    @Volatile
    var lastManeuverKind: String? = null

    /** Approach box icon key stem last applied (e.g. nav_right_1). */
    @Volatile
    var lastApproachIconKey: String? = null

    /** Last road-sign approach warning JSON from live/sim position (or `{}`). */
    @Volatile
    var lastRoadSignWarningJson: String = "{}"

    /** Last school-proximity fallback warning JSON from live/sim position (or `{}`). */
    @Volatile
    var lastSchoolProximityWarningJson: String = "{}"

    /** Number of school POIs inside the current planned route corridor (200 m band). */
    @Volatile
    var lastRouteSchoolPoiCount: Int = 0

    /** Length of the in-memory school POI list after PBF load (`-1` = not loaded). */
    @Volatile
    var lastSchoolPoisIndexed: Int = -1

    /** Length of the in-memory road-sign index after PBF load (`-1` = not loaded). */
    @Volatile
    var lastRoadSignsIndexed: Int = -1

    /**
     * When true (default), route-independent 300 m heading cone is used whenever there
     * is no planned route. Set false for overhead A/B (feature-off baseline).
     */
    @Volatile
    var liveHazardConeEnabled: Boolean = true

    /** Last Nearby attractions look-ahead query JSON (for instrumented tests). */
    @Volatile
    var lastPoiLookaheadJson: String = """{"hits":[]}"""

    /** Compact live-hazard load stats from [ensureLiveHazardsLoaded] (`-1` = not loaded). */
    @Volatile
    var lastLiveHazardSigns: Int = -1

    @Volatile
    var lastLiveHazardChildren: Int = -1

    @Volatile
    var lastLiveHazardCameras: Int = -1

    @Volatile
    var lastLiveHazardBumps: Int = -1

    @Volatile
    var lastLiveHazardCompactUtf8: Long = -1

    @Volatile
    var lastLiveHazardConeM: Double = Double.NaN

    /**
     * One-shot: start route simulation along [liveConeSimCoordsJson] without a planned
     * route (progress tracker cleared). Coords JSON: `[[lat,lon],…]`.
     */
    @Volatile
    var requestStartLiveConeSimulation: Boolean = false

    @Volatile
    var liveConeSimCoordsJson: String? = null

    @Volatile
    var liveConeSimSpeedKmh: Double = 40.0
}
