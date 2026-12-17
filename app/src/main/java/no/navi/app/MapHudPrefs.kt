package no.navi.app

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.telephony.TelephonyManager
import uniffi.navi.longTripOrsDefaultBaseUrl

/** Session map-HUD preferences persisted on device. */
object MapHudPrefs {
    private const val PREFS = "navi_map_hud"
    private const val KEY_AUTO_ZOOM_LEVEL = "auto_zoom_level"
    private const val KEY_AUTO_ZOOM_ON = "auto_zoom_on"
    private const val KEY_BREAK_AS_DISTANCE = "break_as_distance"
    private const val KEY_BREAK_REMINDERS_ENABLED = "break_reminders_enabled"
    private const val KEY_PREFER_METRIC = "prefer_metric"
    private const val KEY_UNIT_SYSTEM = "unit_system"
    private const val KEY_OPT_IN_3D = "opt_in_3d"
    private const val KEY_CONTOURS_ENABLED = "contours_enabled"
    private const val KEY_SPEED_CAMERA_OPT_IN = "speed_camera_opt_in"
    private const val KEY_SPEED_CAMERA_PROMPT_SHOWN = "speed_camera_prompt_shown"
    private const val KEY_CAMERA_TILT = "camera_tilt_deg"
    private const val KEY_PMTILES_BASE_URL = "pmtiles_base_url"

    /** SharedPreferences default for planet PMTiles URL — must stay empty. */
    const val PMTILES_BASE_URL_DEFAULT = ""
    private const val KEY_GEOFABRIK_PATH = "geofabrik_path"
    private const val KEY_DIAGNOSTIC_LOGGING = "diagnostic_logging"
    private const val KEY_LOCATION_DIAGNOSTICS = "location_diagnostics"
    private const val KEY_LOCATION_DIAG_OVERLAY = "location_diag_overlay"
    private const val KEY_DOWNLOADED_PMTILES_REGIONS = "downloaded_pmtiles_regions"
    private const val KEY_SNAP_ROTATION_BACK = "snap_rotation_back"
    private const val KEY_WEATHER_PLUGIN_ENABLED = "weather_plugin_enabled"
    private const val KEY_WEATHER_MAP_SYMBOLS = "weather_map_symbols_enabled"
    private const val KEY_DATEX_PLUGIN_ENABLED = "datex_plugin_enabled"
    private const val KEY_DATEX_HOST = "datex_host"
    private const val KEY_DATEX_PORT = "datex_port"
    private const val KEY_DATEX_WIFI_ONLY = "datex_wifi_only"
    private const val KEY_LONG_TRIP_ENABLED = "long_trip_enabled"
    private const val KEY_LONG_TRIP_PACK_VOLUME_ID = "long_trip_pack_volume_id"
    private const val KEY_STAY_IN_COUNTRY = "stay_in_country"
    private const val KEY_ORS_API_KEY = "ors_api_key"
    private const val KEY_ORS_BASE_URL = "ors_base_url"
    private const val KEY_ONLINE_PLACE_SEARCH = "online_place_search"
    private const val KEY_NOMINATIM_BASE_URL = "nominatim_base_url"
    private const val KEY_POI_LOOKAHEAD_ENABLED = "poi_lookahead_enabled"
    private const val KEY_POI_LOOKAHEAD_STRICT_HOURS = "poi_lookahead_strict_hours_unknown"
    private const val KEY_POI_LOOKAHEAD_DISMISSED = "poi_lookahead_dismissed_ids"
    private const val KEY_CAMPING_PLUGIN_ENABLED = "camping_plugin_enabled"
    private const val KEY_CAMPING_RESIDENCY_COUNTRY = "camping_residency_country"
    private const val KEY_CAMPING_PROFESSIONAL_DRIVER = "camping_professional_driver"
    private const val KEY_CAT_PLUGIN_ENABLED = "cat_plugin_enabled"
    private const val KEY_CLUSTER_PLUGIN_ENABLED = "cluster_plugin_enabled"
    private const val KEY_CLUSTER_SINK_KIND = "cluster_sink_kind"
    private const val KEY_CLUSTER_UDP_HOST = "cluster_json_udp_host"
    private const val KEY_CLUSTER_UDP_PORT = "cluster_json_udp_port"
    private const val KEY_CLUSTER_KUKSA_HOST = "cluster_kuksa_host"
    private const val KEY_CLUSTER_KUKSA_PORT = "cluster_kuksa_port"
    private const val KEY_CAT_RIG_MODEL = "cat_rig_model"
    private const val KEY_CAT_BAUD_RATE = "cat_baud_rate"
    private const val KEY_CAT_BACKEND = "cat_backend"
    private const val KEY_CAT_SCRATCH_CHANNEL = "cat_scratch_channel"
    private const val KEY_CAT_BENSHI_ADDRESS = "cat_benshi_address"
    private const val KEY_CAT_DEMO_MODE = "cat_demo_mode_developer"
    private const val KEY_CAT_NETWORK_CHOICE = "cat_network_choice"
    private const val KEY_CAT_CONSENSUS = "cat_consensus_relocation"
    private const val KEY_CAT_DROP_IMPORTED = "cat_drop_imported"

    const val CAT_NETWORK_AUTO = "auto"
    const val CAT_NETWORK_OFF = "off"
    const val CAT_NETWORK_STANDALONE = "standalone"

    /** Hamlib TCP / FFI vs native Benshi Bluetooth. */
    const val CAT_BACKEND_HAMLIB = "hamlib"
    const val CAT_BACKEND_BENSHI = "benshi"

    /** Product path for VGC VR-N76: native Benshi RFCOMM (not Hamlib/TS-2000). */
    const val CAT_BACKEND_DEFAULT = CAT_BACKEND_BENSHI
    const val CAT_SCRATCH_CHANNEL_DEFAULT = 0

    /**
     * Developer/test demo mode (5 s per repeater along a corridor). Must remain
     * false (off by default). Not a product path.
     */
    const val CAT_DEMO_MODE_DEFAULT_ENABLED = false

    /**
     * Product default for the weather plugin enable toggle.
     * Must remain false (opt-in). [WeatherPluginDefaultOffTest] fails the build if flipped.
     */
    const val WEATHER_PLUGIN_DEFAULT_ENABLED = false

    /**
     * Independent regional map-weather symbols toggle. Must remain false even when
     * the main weather plugin is enabled. [MapWeatherSymbolsDefaultOffTest].
     */
    const val WEATHER_MAP_SYMBOLS_DEFAULT_ENABLED = false

    /**
     * Product default for DATEX overlay. Must remain false (opt-in).
     * [DatexPluginDefaultOffTest] fails the build if flipped.
     */
    const val DATEX_PLUGIN_DEFAULT_ENABLED = false

    /**
     * Nearby attractions (POI look-ahead cone). Must remain false (opt-in).
     * [PoiLookaheadDefaultOffTest] fails the build if flipped.
     */
    const val POI_LOOKAHEAD_DEFAULT_ENABLED = false

    /** Hide venues with unknown opening hours — default off (show with label). */
    const val POI_LOOKAHEAD_STRICT_HOURS_UNKNOWN_DEFAULT = false

    /** Right-to-roam camping plugin — defaults OFF (opt-in). */
    const val CAMPING_PLUGIN_DEFAULT_ENABLED = false

    /** CATS / CAT radio plugin — defaults OFF (opt-in). */
    const val CAT_PLUGIN_DEFAULT_ENABLED = false

    /** Instrument cluster export — defaults OFF (opt-in). */
    const val CLUSTER_PLUGIN_DEFAULT_ENABLED = false

    /** Default host sink for cluster publish (`log`). */
    const val CLUSTER_SINK_KIND_DEFAULT = "log"

    /**
     * Default Hamlib model: NET rigctl (remote / emulator TCP path).
     * Onboard FFI / USB-BT loopback should use the radio's real model id.
     */
    const val CAT_RIG_MODEL_DEFAULT = 2

    /** Default USB/BT serial baud for CAT loopback bridges. */
    const val CAT_BAUD_RATE_DEFAULT = 9600

    /** Residency ISO 3166-1 alpha-2; empty = unknown. */
    const val CAMPING_RESIDENCY_DEFAULT = ""

    /** Professional driver under driving/rest-time rules — default off. */
    const val CAMPING_PROFESSIONAL_DRIVER_DEFAULT = false

    /**
     * Online place search (Nominatim-compatible). Must remain false (opt-in).
     * [OnlinePlaceSearchDefaultOffTest] fails the build if flipped.
     */
    const val ONLINE_PLACE_SEARCH_DEFAULT_ENABLED = false

    /** Public Nominatim instance. Empty stored value means no online calls. */
    const val NOMINATIM_DEFAULT_BASE_URL = "https://nominatim.openstreetmap.org"

    /** Settings default host; discovery prefers LAN→duckdns unless overridden. */
    const val DATEX_SETTINGS_DEFAULT_HOST = "navigate-me.duckdns.org"
    const val DATEX_SETTINGS_DEFAULT_PORT = 80
    const val DATEX_WIFI_ONLY_DEFAULT = true
    const val DEFAULT_AUTO_ZOOM_LEVEL = 16.5
    const val MIN_ZOOM = 3.0
    const val MAX_ZOOM = 20.0

    /** Assumed cruise speed used only to present break time as distance. */
    const val BREAK_DISPLAY_SPEED_KMH = 80.0

    /**
     * MapLibre Native clamps camera tilt to
     * `[0, MAPLIBRE_MAX_TILT_DEG]` (`CameraPosition.Builder.tilt`). Presets must
     * stay inside that range — a preset above the clamp (e.g. former 65°) never
     * matches the live camera, so idle style/tilt re-apply fights HUD zoom.
     */
    const val MAPLIBRE_MAX_TILT_DEG = 60.0

    /** Camera tilt presets (degrees). Slider snaps to these only. */
    val CAMERA_TILT_PRESETS: DoubleArray = doubleArrayOf(0.0, 35.0, 45.0, MAPLIBRE_MAX_TILT_DEG)
    const val DEFAULT_CAMERA_TILT_DEG = 0.0

    /**
     * 3D / tilt gate. Name retained for less churn: APK now links GLES
     * (`android-sdk`), not `android-sdk-vulkan`. Still returns true so 3D is
     * not gated on the SDK artifact.
     */
    fun vulkanRendererAvailable(): Boolean = true

    fun clampZoom(level: Double): Double = level.coerceIn(MIN_ZOOM, MAX_ZOOM)

    /** Snap to the nearest [CAMERA_TILT_PRESETS] value (within MapLibre max). */
    fun snapTilt(deg: Double): Double {
        val clamped = deg.coerceIn(0.0, MAPLIBRE_MAX_TILT_DEG)
        var best = CAMERA_TILT_PRESETS[0]
        var bestD = kotlin.math.abs(clamped - best)
        for (p in CAMERA_TILT_PRESETS) {
            val d = kotlin.math.abs(clamped - p)
            if (d < bestD) {
                best = p
                bestD = d
            }
        }
        return best
    }

    fun loadCameraTiltDeg(context: Context): Double {
        val raw =
            context
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getFloat(KEY_CAMERA_TILT, DEFAULT_CAMERA_TILT_DEG.toFloat())
                .toDouble()
        return snapTilt(raw)
    }

    fun saveCameraTiltDeg(
        context: Context,
        deg: Double,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_CAMERA_TILT, snapTilt(deg).toFloat())
            .apply()
    }

    fun loadAutoZoomLevel(context: Context): Double {
        val raw =
            context
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getFloat(KEY_AUTO_ZOOM_LEVEL, DEFAULT_AUTO_ZOOM_LEVEL.toFloat())
                .toDouble()
        return clampZoom(raw)
    }

    fun loadAutoZoomOn(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_ZOOM_ON, false)

    fun saveAutoZoom(
        context: Context,
        level: Double,
        enabled: Boolean? = null,
    ) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        prefs.putFloat(KEY_AUTO_ZOOM_LEVEL, clampZoom(level).toFloat())
        if (enabled != null) {
            prefs.putBoolean(KEY_AUTO_ZOOM_ON, enabled)
        }
        prefs.apply()
    }

    /** When true, bottom HUD shows break remaining as distance; otherwise as time. */
    fun loadBreakAsDistance(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_BREAK_AS_DISTANCE, false)

    fun saveBreakAsDistance(
        context: Context,
        asDistance: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_BREAK_AS_DISTANCE, asDistance)
            .apply()
    }

    /** Drive "Breaks" toggle — default on (match [DriveHudState.breakRemindersEnabled]). */
    const val BREAK_REMINDERS_DEFAULT_ENABLED = true

    fun loadBreakRemindersEnabled(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_BREAK_REMINDERS_ENABLED, BREAK_REMINDERS_DEFAULT_ENABLED)

    fun saveBreakRemindersEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_BREAK_REMINDERS_ENABLED, enabled)
            .apply()
    }

    /**
     * Distance / speed / altitude display profile.
     *
     * Persistence uses [KEY_UNIT_SYSTEM] (`contains` so unset is distinct from
     * metric). Legacy [KEY_PREFER_METRIC] is still written and, if present
     * without [KEY_UNIT_SYSTEM], migrated (true → metric, false → US imperial)
     * and never re-inferred.
     *
     * First install with neither key: infer once from SIM/network ISO
     * (GB → UK miles/mph, US/LR/MM → US ft/mph, else metric). No country
     * signal, or a likely emulator/test harness, stays metric. The Drive
     * settings chips always override and persist.
     */
    fun loadUnitSystem(context: Context): UnitSystem {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.contains(KEY_UNIT_SYSTEM)) {
            return UnitSystem.fromPersistId(prefs.getString(KEY_UNIT_SYSTEM, null))
                ?: UnitSystem.METRIC
        }
        if (prefs.contains(KEY_PREFER_METRIC)) {
            val migrated =
                UnitSystem.fromPreferMetric(prefs.getBoolean(KEY_PREFER_METRIC, true))
            persistUnitSystem(prefs, migrated)
            return migrated
        }
        val inferred =
            if (likelyEmulatorDevice()) {
                UnitSystem.METRIC
            } else {
                UnitSystem.defaultForCountryIso(simOrNetworkCountryIso(context))
            }
        persistUnitSystem(prefs, inferred)
        return inferred
    }

    fun saveUnitSystem(
        context: Context,
        unitSystem: UnitSystem,
    ) {
        persistUnitSystem(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
            unitSystem,
        )
    }

    fun loadPreferMetric(context: Context): Boolean = loadUnitSystem(context).isMetric

    fun savePreferMetric(
        context: Context,
        preferMetric: Boolean,
    ) {
        saveUnitSystem(context, UnitSystem.fromPreferMetric(preferMetric))
    }

    private fun persistUnitSystem(
        prefs: SharedPreferences,
        unitSystem: UnitSystem,
    ) {
        prefs
            .edit()
            .putString(KEY_UNIT_SYSTEM, unitSystem.persistId)
            .putBoolean(KEY_PREFER_METRIC, unitSystem.isMetric)
            .apply()
    }

    /** SIM then network ISO; empty when the radio has no country. No extra permission. */
    fun simOrNetworkCountryIso(context: Context): String? {
        val tm =
            context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                ?: return null
        val sim = tm.simCountryIso?.trim().orEmpty()
        if (sim.isNotEmpty()) return sim
        val network = tm.networkCountryIso?.trim().orEmpty()
        return network.ifEmpty { null }
    }

    internal fun likelyEmulatorDevice(): Boolean =
        UnitSystem.looksLikeEmulator(
            fingerprint = Build.FINGERPRINT,
            product = Build.PRODUCT,
            model = Build.MODEL,
        )

    /** Drape graphics API pref: `Vulkan`, `OpenGLES3` or null (CoMaps default). */
    fun loadDrapeGraphicsApi(context: Context): String? =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("drape_graphics_api", null)
            ?.takeIf { it == "Vulkan" || it == "OpenGLES3" }

    /**
     * Map day/night source. Default is sunrise/sunset at the current position so daylight
     * keeps the light map even when the phone UI is in dark mode; `system` is opt-in.
     */
    fun loadDrapeDayNight(context: Context): DrapeDayNight =
        when (
            context
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("drape_day_night", "auto_sun")
        ) {
            "system" -> DrapeDayNight.SYSTEM
            else -> DrapeDayNight.AUTO_SUN
        }

    fun saveDrapeDayNight(
        context: Context,
        mode: DrapeDayNight,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("drape_day_night", if (mode == DrapeDayNight.AUTO_SUN) "auto_sun" else "system")
            .apply()
    }

    /** Opt-in experimental OpenFreeMap 3D (online only). Never the default. */
    fun loadOptIn3d(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_OPT_IN_3D, false)

    fun saveOptIn3d(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_OPT_IN_3D, enabled)
            .apply()
    }

    /** Opt-in elevation contour lines (Mapterhorn DEM). Independent of hillshade. */
    fun loadContoursEnabled(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CONTOURS_ENABLED, false)

    fun saveContoursEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CONTOURS_ENABLED, enabled)
            .apply()
    }

    /**
     * Speed-camera warnings (display only). Default off; first-run prompt in
     * allowed jurisdictions (NO/UK). Never enable silently.
     */
    fun loadSpeedCameraOptIn(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_SPEED_CAMERA_OPT_IN, false)

    fun saveSpeedCameraOptIn(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SPEED_CAMERA_OPT_IN, enabled)
            .apply()
    }

    fun loadSpeedCameraPromptShown(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_SPEED_CAMERA_PROMPT_SHOWN, false)

    fun saveSpeedCameraPromptShown(
        context: Context,
        shown: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SPEED_CAMERA_PROMPT_SHOWN, shown)
            .apply()
    }

    fun loadPmtilesBaseUrl(context: Context): String =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PMTILES_BASE_URL, PMTILES_BASE_URL_DEFAULT)
            .orEmpty()

    fun savePmtilesBaseUrl(
        context: Context,
        url: String,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PMTILES_BASE_URL, url.trim())
            .apply()
    }

    fun loadGeofabrikPath(context: Context): String =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_GEOFABRIK_PATH, "europe/norway/ostlandet")
            .orEmpty()
            .ifBlank { "europe/norway/ostlandet" }

    fun saveGeofabrikPath(
        context: Context,
        path: String,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_GEOFABRIK_PATH, path.trim().trim('/'))
            .apply()
    }

    /**
     * Diagnostic session log toggle (default **off**). Persisted with other map HUD
     * prefs so it survives restarts; [DiagnosticLog] is a no-op while false.
     */
    fun loadDiagnosticLogging(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_DIAGNOSTIC_LOGGING, false)

    fun saveDiagnosticLogging(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DIAGNOSTIC_LOGGING, enabled)
            .apply()
    }

    /** Per-fix location diagnostics (default off). Independent of [loadDiagnosticLogging]. */
    fun loadLocationDiagnostics(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_LOCATION_DIAGNOSTICS, false)

    fun saveLocationDiagnostics(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_LOCATION_DIAGNOSTICS, enabled)
            .apply()
    }

    /** On-screen location diagnostics overlay (default off). */
    fun loadLocationDiagOverlay(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_LOCATION_DIAG_OVERLAY, false)

    fun saveLocationDiagOverlay(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_LOCATION_DIAG_OVERLAY, enabled)
            .apply()
    }

    /**
     * Region keys for basemap PMTiles the user successfully downloaded.
     * Survives `install -r` (same UID); wiped on uninstall — pair with
     * [OfflineDataIntegrity] staging detection for full reinstall cases.
     */
    fun loadDownloadedPmtilesRegions(context: Context): Set<String> =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_DOWNLOADED_PMTILES_REGIONS, emptySet())
            ?.toSet()
            .orEmpty()

    /**
     * When true (default), a manual rotate gesture is temporary: after a short
     * pause the active Compass/Travel/N-up mode reasserts its bearing. When
     * false, manual bearing persists until the user picks a rotation mode chip.
     */
    fun loadSnapRotationBack(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_SNAP_ROTATION_BACK, true)

    fun saveSnapRotationBack(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SNAP_ROTATION_BACK, enabled)
            .apply()
    }

    fun rememberDownloadedPmtilesRegion(
        context: Context,
        regionKey: String,
    ) {
        val key = regionKey.trim()
        if (key.isEmpty()) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val next = prefs.getStringSet(KEY_DOWNLOADED_PMTILES_REGIONS, emptySet())!!.toMutableSet()
        next.add(key)
        prefs.edit().putStringSet(KEY_DOWNLOADED_PMTILES_REGIONS, next).apply()
    }

    /** Drop a PMTiles region key after user delete (or failed install cleanup). */
    fun forgetDownloadedPmtilesRegion(
        context: Context,
        regionKey: String,
    ) {
        val key = regionKey.trim()
        if (key.isEmpty()) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val next = prefs.getStringSet(KEY_DOWNLOADED_PMTILES_REGIONS, emptySet())!!.toMutableSet()
        if (!next.remove(key)) return
        prefs.edit().putStringSet(KEY_DOWNLOADED_PMTILES_REGIONS, next).apply()
    }

    /** Weather overlay plugin — defaults OFF per plugins.md. */
    fun loadWeatherPluginEnabled(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_WEATHER_PLUGIN_ENABLED, WEATHER_PLUGIN_DEFAULT_ENABLED)

    fun saveWeatherPluginEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_WEATHER_PLUGIN_ENABLED, enabled)
            .apply()
    }

    /** Low-zoom city weather symbols — defaults OFF independently of the plugin. */
    fun loadWeatherMapSymbolsEnabled(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_WEATHER_MAP_SYMBOLS, WEATHER_MAP_SYMBOLS_DEFAULT_ENABLED)

    fun saveWeatherMapSymbolsEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_WEATHER_MAP_SYMBOLS, enabled)
            .apply()
    }

    /** DATEX overlay plugin — defaults OFF per plugins.md. */
    fun loadDatexPluginEnabled(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_DATEX_PLUGIN_ENABLED, DATEX_PLUGIN_DEFAULT_ENABLED)

    fun saveDatexPluginEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DATEX_PLUGIN_ENABLED, enabled)
            .apply()
    }

    fun loadDatexHost(context: Context): String =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_DATEX_HOST, DATEX_SETTINGS_DEFAULT_HOST)
            ?.trim()
            ?.ifBlank { DATEX_SETTINGS_DEFAULT_HOST }
            ?: DATEX_SETTINGS_DEFAULT_HOST

    fun saveDatexHost(
        context: Context,
        host: String,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DATEX_HOST, host.trim().ifBlank { DATEX_SETTINGS_DEFAULT_HOST })
            .apply()
    }

    fun loadDatexPort(context: Context): Int =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_DATEX_PORT, DATEX_SETTINGS_DEFAULT_PORT)

    fun saveDatexPort(
        context: Context,
        port: Int,
    ) {
        val p = port.coerceIn(1, 65535)
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_DATEX_PORT, p)
            .apply()
    }

    fun loadDatexWifiOnly(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_DATEX_WIFI_ONLY, DATEX_WIFI_ONLY_DEFAULT)

    fun saveDatexWifiOnly(
        context: Context,
        wifiOnly: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DATEX_WIFI_ONLY, wifiOnly)
            .apply()
    }

    /** Long-trip mode toggle — default OFF. */
    fun loadLongTripEnabled(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_LONG_TRIP_ENABLED, false)

    fun saveLongTripEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_LONG_TRIP_ENABLED, enabled)
            .apply()
    }

    /** Stay in Country route option — default OFF. */
    const val STAY_IN_COUNTRY_DEFAULT = false

    fun loadStayInCountry(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_STAY_IN_COUNTRY, STAY_IN_COUNTRY_DEFAULT)

    fun saveStayInCountry(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_STAY_IN_COUNTRY, enabled)
            .apply()
    }

    /**
     * Volume id for long-trip pack downloads: [NaviStorageVolumes.INTERNAL_ID] or a
     * removable id from [NaviStorageVolumes.list]. Empty → treat as internal.
     */
    fun loadLongTripPackVolumeId(context: Context): String =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LONG_TRIP_PACK_VOLUME_ID, NaviStorageVolumes.INTERNAL_ID)
            .orEmpty()
            .ifBlank { NaviStorageVolumes.INTERNAL_ID }

    fun saveLongTripPackVolumeId(
        context: Context,
        volumeId: String,
    ) {
        val id = volumeId.trim().ifBlank { NaviStorageVolumes.INTERNAL_ID }
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LONG_TRIP_PACK_VOLUME_ID, id)
            .apply()
    }

    /** ORS API key from user settings — never log this value. */
    fun loadOrsApiKey(context: Context): String =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ORS_API_KEY, "")
            .orEmpty()

    fun saveOrsApiKey(
        context: Context,
        key: String,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ORS_API_KEY, key.trim())
            .apply()
    }

    fun loadOrsBaseUrl(context: Context): String {
        val raw =
            context
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_ORS_BASE_URL, "")
                .orEmpty()
                .trim()
        // Keep default in sync with core via UniFFI `long_trip_ors_default_base_url`.
        return raw.ifEmpty {
            runCatching { longTripOrsDefaultBaseUrl() }
                .getOrDefault("https://api.heigit.org/openrouteservice")
        }
    }

    fun saveOrsBaseUrl(
        context: Context,
        url: String,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ORS_BASE_URL, url.trim())
            .apply()
    }

    fun loadOnlinePlaceSearchEnabled(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ONLINE_PLACE_SEARCH, ONLINE_PLACE_SEARCH_DEFAULT_ENABLED)

    fun saveOnlinePlaceSearchEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ONLINE_PLACE_SEARCH, enabled)
            .apply()
    }

    /**
     * Nominatim-compatible base URL. Missing key → public default. An explicit
     * empty string means "none" (no online place-search calls).
     */
    fun loadNominatimBaseUrl(context: Context): String =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_NOMINATIM_BASE_URL, NOMINATIM_DEFAULT_BASE_URL)
            .orEmpty()
            .trim()

    fun saveNominatimBaseUrl(
        context: Context,
        url: String,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_NOMINATIM_BASE_URL, url.trim())
            .apply()
    }

    /** Nearby attractions cone — defaults OFF. */
    fun loadPoiLookaheadEnabled(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_POI_LOOKAHEAD_ENABLED, POI_LOOKAHEAD_DEFAULT_ENABLED)

    fun savePoiLookaheadEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_POI_LOOKAHEAD_ENABLED, enabled)
            .apply()
    }

    fun loadPoiLookaheadStrictHoursUnknown(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(
                KEY_POI_LOOKAHEAD_STRICT_HOURS,
                POI_LOOKAHEAD_STRICT_HOURS_UNKNOWN_DEFAULT,
            )

    fun savePoiLookaheadStrictHoursUnknown(
        context: Context,
        strict: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_POI_LOOKAHEAD_STRICT_HOURS, strict)
            .apply()
    }

    fun loadPoiLookaheadDismissedIds(context: Context): Set<String> =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_POI_LOOKAHEAD_DISMISSED, emptySet())
            ?.toSet()
            ?: emptySet()

    fun savePoiLookaheadDismissedIds(
        context: Context,
        ids: Set<String>,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_POI_LOOKAHEAD_DISMISSED, ids)
            .apply()
    }

    fun loadCampingPluginEnabled(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAMPING_PLUGIN_ENABLED, CAMPING_PLUGIN_DEFAULT_ENABLED)

    fun saveCampingPluginEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAMPING_PLUGIN_ENABLED, enabled)
            .apply()
    }

    fun loadCampingResidencyCountry(context: Context): String =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CAMPING_RESIDENCY_COUNTRY, CAMPING_RESIDENCY_DEFAULT)
            ?.trim()
            ?.lowercase()
            ?: CAMPING_RESIDENCY_DEFAULT

    fun saveCampingResidencyCountry(
        context: Context,
        iso: String,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CAMPING_RESIDENCY_COUNTRY, iso.trim().lowercase())
            .apply()
    }

    fun loadCampingProfessionalDriver(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAMPING_PROFESSIONAL_DRIVER, CAMPING_PROFESSIONAL_DRIVER_DEFAULT)

    fun saveCampingProfessionalDriver(
        context: Context,
        on: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAMPING_PROFESSIONAL_DRIVER, on)
            .apply()
    }

    fun loadCatPluginEnabled(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAT_PLUGIN_ENABLED, CAT_PLUGIN_DEFAULT_ENABLED)

    fun saveCatPluginEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAT_PLUGIN_ENABLED, enabled)
            .apply()
    }

    fun loadClusterPluginEnabled(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CLUSTER_PLUGIN_ENABLED, CLUSTER_PLUGIN_DEFAULT_ENABLED)

    fun saveClusterPluginEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CLUSTER_PLUGIN_ENABLED, enabled)
            .apply()
    }

    fun loadClusterSinkKind(context: Context): uniffi.navi.ClusterSinkKindFfi {
        val raw =
            context
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_CLUSTER_SINK_KIND, CLUSTER_SINK_KIND_DEFAULT)
                ?: CLUSTER_SINK_KIND_DEFAULT
        return when (raw) {
            "usb_ndjson", "usb", "ndjson" -> uniffi.navi.ClusterSinkKindFfi.USB_NDJSON
            "kuksa", "vss" -> uniffi.navi.ClusterSinkKindFfi.KUKSA
            "json_udp", "udp", "ws", "json_ws" -> uniffi.navi.ClusterSinkKindFfi.JSON_UDP
            else -> uniffi.navi.ClusterSinkKindFfi.LOG
        }
    }

    fun saveClusterSinkKind(
        context: Context,
        kind: uniffi.navi.ClusterSinkKindFfi,
    ) {
        val raw =
            when (kind) {
                uniffi.navi.ClusterSinkKindFfi.LOG -> "log"
                uniffi.navi.ClusterSinkKindFfi.USB_NDJSON -> "usb_ndjson"
                uniffi.navi.ClusterSinkKindFfi.KUKSA -> "kuksa"
                uniffi.navi.ClusterSinkKindFfi.JSON_UDP -> "json_udp"
            }
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CLUSTER_SINK_KIND, raw)
            .apply()
    }

    fun loadClusterEndpoints(context: Context): uniffi.navi.ClusterEndpointsFfi {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return uniffi.navi.ClusterEndpointsFfi(
            jsonUdpHost = p.getString(KEY_CLUSTER_UDP_HOST, "127.0.0.1") ?: "127.0.0.1",
            jsonUdpPort = p.getInt(KEY_CLUSTER_UDP_PORT, 8765).toUInt(),
            kuksaHost = p.getString(KEY_CLUSTER_KUKSA_HOST, "127.0.0.1") ?: "127.0.0.1",
            kuksaPort = p.getInt(KEY_CLUSTER_KUKSA_PORT, 55556).toUInt(),
        )
    }

    fun saveClusterEndpoints(
        context: Context,
        endpoints: uniffi.navi.ClusterEndpointsFfi,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CLUSTER_UDP_HOST, endpoints.jsonUdpHost)
            .putInt(KEY_CLUSTER_UDP_PORT, endpoints.jsonUdpPort.toInt())
            .putString(KEY_CLUSTER_KUKSA_HOST, endpoints.kuksaHost)
            .putInt(KEY_CLUSTER_KUKSA_PORT, endpoints.kuksaPort.toInt())
            .apply()
    }

    fun loadCatRigModel(context: Context): Int =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_CAT_RIG_MODEL, CAT_RIG_MODEL_DEFAULT)
            .coerceAtLeast(1)

    fun saveCatRigModel(
        context: Context,
        model: Int,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAT_RIG_MODEL, model.coerceAtLeast(1))
            .apply()
    }

    fun loadCatBaudRate(context: Context): Int {
        val v =
            context
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_CAT_BAUD_RATE, CAT_BAUD_RATE_DEFAULT)
        return no.navi.app.cat.CatSerialLoopbackBridge
            .normalizeBaud(v)
    }

    fun saveCatBaudRate(
        context: Context,
        baud: Int,
    ) {
        val v =
            no.navi.app.cat.CatSerialLoopbackBridge
                .normalizeBaud(baud)
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAT_BAUD_RATE, v)
            .apply()
    }

    fun loadCatNetworkChoice(context: Context): String =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CAT_NETWORK_CHOICE, CAT_NETWORK_AUTO)
            ?: CAT_NETWORK_AUTO

    fun saveCatNetworkChoice(
        context: Context,
        choice: String,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CAT_NETWORK_CHOICE, choice)
            .apply()
    }

    fun loadCatConsensusRelocation(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAT_CONSENSUS, false)

    fun saveCatConsensusRelocation(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAT_CONSENSUS, enabled)
            .apply()
    }

    fun loadCatDropImported(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAT_DROP_IMPORTED, false)

    fun saveCatDropImported(
        context: Context,
        done: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAT_DROP_IMPORTED, done)
            .apply()
    }

    fun loadCatBackend(context: Context): String {
        val v =
            context
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_CAT_BACKEND, CAT_BACKEND_DEFAULT)
                ?: CAT_BACKEND_DEFAULT
        return when (v) {
            CAT_BACKEND_BENSHI -> CAT_BACKEND_BENSHI
            else -> CAT_BACKEND_HAMLIB
        }
    }

    fun saveCatBackend(
        context: Context,
        backend: String,
    ) {
        val v =
            when (backend) {
                CAT_BACKEND_BENSHI -> CAT_BACKEND_BENSHI
                else -> CAT_BACKEND_HAMLIB
            }
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CAT_BACKEND, v)
            .apply()
    }

    fun loadCatScratchChannel(context: Context): Int =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_CAT_SCRATCH_CHANNEL, CAT_SCRATCH_CHANNEL_DEFAULT)
            .coerceIn(0, 255)

    fun saveCatScratchChannel(
        context: Context,
        channel: Int,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CAT_SCRATCH_CHANNEL, channel.coerceIn(0, 255))
            .apply()
    }

    /** Bluetooth MAC of the bonded Benshi radio, or empty when none chosen. */
    fun loadCatBenshiAddress(context: Context): String =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CAT_BENSHI_ADDRESS, "")
            .orEmpty()

    fun saveCatBenshiAddress(
        context: Context,
        address: String,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CAT_BENSHI_ADDRESS, address)
            .apply()
    }

    fun loadCatDemoModeDeveloper(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CAT_DEMO_MODE, CAT_DEMO_MODE_DEFAULT_ENABLED)

    fun saveCatDemoModeDeveloper(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CAT_DEMO_MODE, enabled)
            .apply()
    }
}
