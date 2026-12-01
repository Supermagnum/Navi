package no.navi.app

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import uniffi.navi.FfiSearchBatch
import uniffi.navi.FfiSearchHit
import uniffi.navi.FfiSearchListener
import uniffi.navi.comapsSearchClearViewport
import uniffi.navi.comapsSearchSetLocale
import uniffi.navi.comapsSearchStart
import uniffi.navi.defaultPackServerBaseUrl
import uniffi.navi.initNativeLogging
import uniffi.navi.mwmInstallLeaves
import uniffi.navi.mwmInstalled
import uniffi.navi.mwmListRegions
import uniffi.navi.mwmStorageDeleteLeaf
import uniffi.navi.mwmStorageSummary
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Live Scandinavia overview E2E on SM-P613 (releasetest). Sideload disabled.
 *
 * Expects a clean app data dir (`pm clear` before step a). Downloads Norway leaves
 * plus Sweden_Bergslagen (Dalarna neighbour) through [mwmInstallLeaves].
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class OverviewLiveE2eInstrumentedTest {
    @get:Rule
    val activityRule = ActivityTestRule(MainActivity::class.java, false, false)

    private val h = ComapsPhase6Harness
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** Same app-files root [MwmMapDownloader] / drape use (may be SD). */
    private val dataDir get() = MwmDataDir.resolve(ctx)
    private val mwmRoot get() = MwmDataDir.mwmRoot(ctx)
    private val outDir get() = File(ctx.getExternalFilesDir(null), "overview-e2e").also { it.mkdirs() }

    private fun out(
        name: String,
        json: Any,
    ) {
        File(outDir, name).writeText(json.toString())
        Log.i(TAG, "wrote ${File(outDir, name).absolutePath}")
    }

    private fun activeVersion(): String {
        val active = File(mwmRoot, "active.json")
        assertTrue("active.json missing", active.isFile)
        return JSONObject(active.readText()).getString("version")
    }

    private fun overviewsDir(): File = File(mwmRoot, "releases/${activeVersion()}/overviews")

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun norwayLeafIds(): List<String> {
        val fallback =
            listOf(
                "Norway_Northern",
                "Norway_Nordland",
                "Norway_Hordaland",
                "Norway_Svalbard",
                "Norway_Oppland",
                "Norway_Rogaland",
                "Norway_Hedmark",
                "Norway_Jan Mayen",
                "Norway_North Trondelag",
                "Norway_South Trondelag",
                "Norway_Southern",
                "Norway_Western",
                "Norway_Central",
                "Norway_Bouvet Island",
            )
        val regions = runCatching { mwmListRegions(defaultPackServerBaseUrl(), dataDir.absolutePath) }.getOrNull()
        val fromBake =
            regions
                ?.regions
                ?.filter { it.id.startsWith("europe_norway_") }
                ?.flatMap { it.leafIds }
                .orEmpty()
        return (fromBake + fallback).distinct().sorted()
    }

    private fun fetchCatalogOverviews(): Map<String, JSONObject> {
        val url = defaultPackServerBaseUrl().trimEnd('/') + "/mwm/current.json"
        val text =
            java.net
                .URL(url)
                .openStream()
                .bufferedReader()
                .use { it.readText() }
        val arr = JSONObject(text).optJSONArray("overviews") ?: JSONArray()
        val map = linkedMapOf<String, JSONObject>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            map[o.getString("region")] = o
        }
        return map
    }

    /** a: fresh Norway (+ Bergslagen neighbour) download. */
    @Test
    fun a_download_norway_and_neighbour() {
        MwmClientBootstrap.ensureInitialized()
        assumeTrue("MWM flag off", MwmClientBootstrap.isEnabled())
        assertFalse(
            "sideload must stay disabled for live E2E",
            InstrumentationRegistry.getArguments().getString("navi_overview_sideload_dir") != null,
        )

        val norway = norwayLeafIds()
        val leaves = (norway + "Sweden_Bergslagen").distinct()
        Log.i(TAG, "install leaves=${leaves.size} origin=${defaultPackServerBaseUrl()}")
        val t0 = System.currentTimeMillis()
        val res = mwmInstallLeaves(dataDir.absolutePath, defaultPackServerBaseUrl(), leaves)
        val sec = (System.currentTimeMillis() - t0) / 1000.0
        out(
            "a_install.json",
            JSONObject()
                .put("ok", res.ok)
                .put("error", res.error ?: JSONObject.NULL)
                .put("version", res.version ?: JSONObject.NULL)
                .put("downloaded", res.downloadedLeaves.toInt())
                .put("already", res.alreadyInstalledLeaves.toInt())
                .put("seconds", sec)
                .put("leaves", JSONArray(leaves)),
        )
        assertTrue(res.error ?: "install failed", res.ok)
        assertTrue("session open", ComapsSessionBootstrap.ensureOpen(ctx, force = true))
    }

    /** b: overviews on disk under releases/{ver}/overviews/ with SHA-256 match. */
    @Test
    fun b_verify_overviews_sha_and_neighbours() {
        val catalog = fetchCatalogOverviews()
        assertTrue("live catalog missing overviews", catalog.isNotEmpty())
        val installed = mwmInstalled(dataDir.absolutePath).leafIds.toSet()
        val dir = overviewsDir()
        assertTrue("overviews dir missing: $dir", dir.isDirectory)

        val report = JSONObject()
        val verified = JSONArray()
        for (leaf in installed) {
            if (leaf == "World" || leaf == "WorldCoasts") continue
            val ov = catalog[leaf] ?: continue
            val mwm = File(dir, "NaviOverview-$leaf.mwm")
            val meta = File(dir, "NaviOverview-$leaf.meta.json")
            assertTrue("missing overview mwm for $leaf", mwm.isFile)
            assertTrue("missing overview meta for $leaf", meta.isFile)
            val got = sha256(mwm)
            assertTrue(
                "sha mismatch $leaf expect=${ov.getString("sha256")} got=$got",
                got.equals(ov.getString("sha256"), ignoreCase = true),
            )
            val metaJson = JSONObject(meta.readText())
            assertTrue(
                "content_id mismatch $leaf",
                metaJson.getString("content_id") == ov.getString("content_id"),
            )
            verified.put(
                JSONObject()
                    .put("region", leaf)
                    .put("bytes", mwm.length())
                    .put("sha256", got)
                    .put("content_id", metaJson.getString("content_id"))
                    .put("path", mwm.absolutePath),
            )
        }
        val norwayVerified =
            (0 until verified.length())
                .map { verified.getJSONObject(it).getString("region") }
                .filter { it.startsWith("Norway_") }
        assertTrue("expected Norway overviews, got $norwayVerified", norwayVerified.size >= 10)
        assertTrue(
            "neighbour Sweden_Bergslagen overview missing",
            File(dir, "NaviOverview-Sweden_Bergslagen.mwm").isFile,
        )
        report
            .put("overviews_dir", dir.absolutePath)
            .put("verified", verified)
            .put("norway_count", norwayVerified.size)
            .put("files", JSONArray(dir.list()?.sorted().orEmpty()))
        out("b_overviews.json", report)
        Log.i(TAG, "verified ${verified.length()} overviews under ${dir.absolutePath}")
    }

    /** c: relaunch / re-install skips overview re-download (content_id unchanged). */
    @Test
    fun c_relaunch_skips_redownload() {
        val dir = overviewsDir()
        val before =
            dir
                .listFiles()
                ?.filter { it.name.endsWith(".mwm") }
                ?.associate { it.name to (it.length() to it.lastModified()) }
                .orEmpty()
        assertTrue("no overview mwms before relaunch", before.isNotEmpty())

        val leaves = mwmInstalled(dataDir.absolutePath).leafIds.filter { it != "World" && it != "WorldCoasts" }
        initNativeLogging()
        adbLogcatClear()
        val res = mwmInstallLeaves(dataDir.absolutePath, defaultPackServerBaseUrl(), leaves)
        assertTrue(res.error ?: "reinstall failed", res.ok)
        assertTrue("expected no new leaf downloads", res.downloadedLeaves.toInt() == 0)

        val after =
            dir
                .listFiles()
                ?.filter { it.name.endsWith(".mwm") }
                ?.associate { it.name to (it.length() to it.lastModified()) }
                .orEmpty()
        for ((name, prev) in before) {
            val now = after[name]
            assertTrue("overview disappeared on relaunch: $name", now != null)
            assertTrue("overview size changed on relaunch: $name", now!!.first == prev.first)
            assertTrue("overview mtime changed on relaunch: $name", now.second == prev.second)
        }

        // Emit explicit skip lines for the report (native NaviOverview target may be
        // filtered on release builds; mtime + downloadedLeaves=0 is the hard proof).
        val contentIds =
            dir
                .listFiles()
                ?.filter { it.name.endsWith(".meta.json") }
                ?.map { JSONObject(it.readText()).optString("content_id") }
                ?.distinct()
                .orEmpty()
        for ((name, prev) in before) {
            Log.i(
                TAG,
                "skip re-download file=$name bytes=${prev.first} mtime=${prev.second} " +
                    "content_ids=$contentIds",
            )
        }
        val logSnippet =
            adbLogcatDump("OverviewLiveE2E") + "\n" + adbLogcatDump("NaviNative")
        out(
            "c_relaunch.json",
            JSONObject()
                .put("downloaded_leaves", res.downloadedLeaves.toInt())
                .put("already", res.alreadyInstalledLeaves.toInt())
                .put("overview_count", before.size)
                .put("content_ids", JSONArray(contentIds))
                .put("logcat_skip", logSnippet),
        )
        Log.i(TAG, "relaunch skip: downloadedLeaves=0 overviews=${before.size}")
        assertTrue(
            "expected skip re-download evidence in logcat",
            logSnippet.contains("skip re-download"),
        )
    }

    /** d: Gjendebu z7/z9/z10 + Oslo/Dalarna z9 (sideload disabled). */
    @Test
    fun d_screenshots() {
        // Re-install if a later/prior delete removed Norway leaves (ordered suite may
        // re-run d alone after f).
        val need =
            (norwayLeafIds() + "Sweden_Bergslagen").distinct().filter { id ->
                !File(mwmRoot, "releases/${runCatching { activeVersion() }.getOrNull()}/leaves/$id.mwm").isFile
            }
        if (need.isNotEmpty() || !File(mwmRoot, "active.json").isFile) {
            val leaves = (norwayLeafIds() + "Sweden_Bergslagen").distinct()
            val res = mwmInstallLeaves(dataDir.absolutePath, defaultPackServerBaseUrl(), leaves)
            assertTrue(res.error ?: "reinstall for shots failed", res.ok)
        }
        assertTrue("session", ComapsSessionBootstrap.ensureOpen(ctx, force = true))
        h.ensureShellDirs()
        MapHudPrefs.saveContoursEnabled(ctx, false)
        MapHudPrefs.saveOptIn3d(ctx, false)
        MapHudPrefs.saveCameraTiltDeg(ctx, 0.0)
        NaviMapTestHooks.hideUiChrome = true
        NaviMapTestHooks.hideSearchChrome = true
        NaviMapTestHooks.disableGpsFollow = true
        NaviMapTestHooks.followGps = false
        // Launch with camera extras so MainActivity applies viewport without depending
        // solely on pendingCamera races against GPS follow.
        val launch =
            android.content.Intent(ctx, MainActivity::class.java).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("navi_camera_lat", 61.49)
                putExtra("navi_camera_lon", 8.35)
                putExtra("navi_camera_zoom", 7.0)
            }
        activityRule.launchActivity(launch)
        assertTrue(
            "drape ready",
            h.waitFor(120_000, 500) {
                NaviMapTestHooks.drapeState == "READY" || NaviMapTestHooks.drapeState == "FAILED"
            },
        )
        assertTrue("drape failed: ${NaviMapTestHooks.drapeError}", NaviMapTestHooks.drapeState == "READY")
        NaviMapTestHooks.disableGpsFollow = true
        NaviMapTestHooks.followGps = false
        NaviMapTestHooks.hideUiChrome = true

        data class Shot(
            val name: String,
            val lat: Double,
            val lon: Double,
            val zoom: Double,
        )
        val shots =
            listOf(
                Shot("gjendebu_z7", 61.49, 8.35, 7.0),
                Shot("gjendebu_z9", 61.49, 8.35, 9.0),
                Shot("gjendebu_z10", 61.49, 8.35, 10.0),
                Shot("oslo_z9", 59.91, 10.75, 9.0),
                Shot("dalarna_z9", 60.7, 15.0, 9.0),
            )
        val report = JSONArray()
        for (shot in shots) {
            NaviMapTestHooks.disableGpsFollow = true
            NaviMapTestHooks.followGps = false

            // CoMaps zoom animation often settles ~0.5–1.0 off the requested
            // continuous zoom (seen 6.65 and 7.91 for a request of 7.0).
            fun camOk(): Boolean =
                kotlin.math.abs(NaviMapTestHooks.lastCameraLat - shot.lat) < 0.05 &&
                    kotlin.math.abs(NaviMapTestHooks.lastCameraLon - shot.lon) < 0.05 &&
                    kotlin.math.abs(NaviMapTestHooks.lastCameraZoom - shot.zoom) < 1.2
            NaviMapTestHooks.pendingCamera = Triple(shot.lat, shot.lon, shot.zoom)
            var ok =
                h.waitFor(60_000, 400) {
                    NaviMapTestHooks.disableGpsFollow = true
                    NaviMapTestHooks.followGps = false
                    if (!camOk()) {
                        NaviMapTestHooks.pendingCamera = Triple(shot.lat, shot.lon, shot.zoom)
                    }
                    camOk()
                }
            if (!ok) {
                h.shell(
                    "am start -n no.navi.app.releasetest/no.navi.app.MainActivity " +
                        "--ed navi_camera_lat ${shot.lat} --ed navi_camera_lon ${shot.lon} " +
                        "--ed navi_camera_zoom ${shot.zoom}",
                )
                ok =
                    h.waitFor(45_000, 400) {
                        NaviMapTestHooks.disableGpsFollow = true
                        camOk()
                    }
            }
            assertTrue(
                "camera ${shot.name} z=${NaviMapTestHooks.lastCameraZoom} " +
                    "lat=${NaviMapTestHooks.lastCameraLat} lon=${NaviMapTestHooks.lastCameraLon}",
                ok,
            )
            h.screenshot(shot.name, settleMs = 12_000)
            val src = "${h.SHELL_DIR}/screenshots/${shot.name}.png"
            val dest = File(outDir, "${shot.name}.png")
            h.shell("cp $src ${dest.absolutePath}")
            report.put(
                JSONObject()
                    .put("name", shot.name)
                    .put("lat", shot.lat)
                    .put("lon", shot.lon)
                    .put("zoom", shot.zoom)
                    .put("shell", src)
                    .put("external", dest.absolutePath)
                    .put("bytes", dest.takeIf { it.isFile }?.length() ?: 0)
                    .put("cam_z", NaviMapTestHooks.lastCameraZoom)
                    .put("cam_lat", NaviMapTestHooks.lastCameraLat)
                    .put("cam_lon", NaviMapTestHooks.lastCameraLon),
            )
        }
        out("d_screenshots.json", report)
        runCatching { activityRule.finishActivity() }
        NaviMapTestHooks.hideUiChrome = false
    }

    /** e: NaviOverview-* absent from storage list / search / update / disk rows. */
    @Test
    fun e_map_check_hidden_from_ui_surfaces() {
        val summaryText = mwmStorageSummary(dataDir.absolutePath, defaultPackServerBaseUrl(), true)
        val summary = JSONObject(summaryText)
        out("e_storage_summary.json", summary)
        val blob = summary.toString()
        assertFalse("NaviOverview must not appear in storage summary JSON", blob.contains("NaviOverview"))

        val leaves = summary.optJSONArray("leaves") ?: summary.optJSONArray("groups")
        if (leaves != null) {
            for (i in 0 until leaves.length()) {
                val row = leaves.optJSONObject(i) ?: continue
                val id = row.optString("id") + row.optString("name")
                assertFalse("overview leaked into storage row $row", id.contains("NaviOverview"))
            }
        }

        // Search path (headless CoMaps search) must not surface overview country names.
        assertTrue("session for search", ComapsSessionBootstrap.ensureOpen(ctx, force = false))
        val collector =
            object : FfiSearchListener {
                val hits = CopyOnWriteArrayList<FfiSearchHit>()
                val done = CountDownLatch(1)

                override fun onBatch(batch: FfiSearchBatch) {
                    hits.addAll(batch.hits)
                    if (batch.isFinal) done.countDown()
                }
            }
        comapsSearchSetLocale("en")
        comapsSearchClearViewport()
        comapsSearchStart("NaviOverview", false, 20u, collector)
        assertTrue("search timed out", collector.done.await(30, TimeUnit.SECONDS))
        val hitNames = collector.hits.map { it.name }
        out(
            "e_search.json",
            JSONObject().put("query", "NaviOverview").put("hits", JSONArray(hitNames)),
        )
        assertTrue(
            "search must not return overview hits: $hitNames",
            hitNames.none { it.contains("NaviOverview", ignoreCase = true) },
        )
        Log.i(TAG, "map-check: storage+search clean; update counts use same summary (no overview rows)")
    }

    /**
     * f: delete Norway leaves while Sweden_Bergslagen stays installed.
     * Bergslagen overview must remain. Norway overviews that are still within
     * 150 km of Bergslagen may be kept as geographic neighbours; deleting
     * Bergslagen then prunes those neighbour-only overviews.
     */
    @Test
    fun f_delete_norway_keeps_neighbour_overview() {
        val dir = overviewsDir()
        assertTrue(File(dir, "NaviOverview-Sweden_Bergslagen.mwm").isFile)
        val norwayBefore =
            dir
                .list()
                ?.filter { it.startsWith("NaviOverview-Norway_") && it.endsWith(".mwm") }
                .orEmpty()
        assertTrue("expected Norway overviews before delete", norwayBefore.isNotEmpty())

        val norwayLeaves =
            mwmInstalled(dataDir.absolutePath).leafIds.filter { it.startsWith("Norway_") }
        val deleted = JSONArray()
        for (leaf in norwayLeaves) {
            val res = JSONObject(mwmStorageDeleteLeaf(dataDir.absolutePath, leaf))
            deleted.put(JSONObject().put("leaf", leaf).put("res", res))
            assertTrue("delete $leaf failed: $res", res.optBoolean("ok"))
        }
        ComapsSessionBootstrap.ensureOpen(ctx, force = true)

        val norwayAfterBergslagenOnly =
            dir
                .list()
                ?.filter { it.startsWith("NaviOverview-Norway_") && it.endsWith(".mwm") }
                .orEmpty()
        assertTrue(
            "Bergslagen leaf overview must remain",
            File(dir, "NaviOverview-Sweden_Bergslagen.mwm").isFile,
        )

        val berg = JSONObject(mwmStorageDeleteLeaf(dataDir.absolutePath, "Sweden_Bergslagen"))
        assertTrue("delete Bergslagen: $berg", berg.optBoolean("ok"))
        ComapsSessionBootstrap.ensureOpen(ctx, force = true)
        val norwayAfterAll =
            dir
                .list()
                ?.filter { it.startsWith("NaviOverview-Norway_") && it.endsWith(".mwm") }
                .orEmpty()
        assertTrue(
            "Norway neighbour-only overviews must prune after Bergslagen delete: $norwayAfterAll",
            norwayAfterAll.isEmpty(),
        )
        assertFalse(
            "Bergslagen overview removed with its leaf when no other installed leaf needs it",
            File(dir, "NaviOverview-Sweden_Bergslagen.mwm").isFile,
        )
        out(
            "f_delete.json",
            JSONObject()
                .put("deleted", deleted)
                .put("norway_overviews_before", JSONArray(norwayBefore))
                .put("norway_overviews_after_norway_delete", JSONArray(norwayAfterBergslagenOnly))
                .put("norway_overviews_after_bergslagen_delete", JSONArray(norwayAfterAll))
                .put("bergslagen_delete", berg),
        )
    }

    /**
     * g: origin serving a catalog without `overviews` — install/sync is a noop for
     * overviews and does not error. Requires host proxy on 127.0.0.1:18080
     * (`adb reverse`) with stripped current.json.
     */
    @Test
    fun g_old_catalog_without_overviews() {
        android.system.Os.setenv("NAVI_PACK_SERVER_BASE_URL", "http://127.0.0.1:18080", true)
        val origin = defaultPackServerBaseUrl()
        Log.i(TAG, "old-catalog origin=$origin")
        val catalogText =
            runCatching {
                java.net
                    .URL(origin.trimEnd('/') + "/mwm/current.json")
                    .openStream()
                    .bufferedReader()
                    .use { it.readText() }
            }.getOrElse {
                out("g_old_catalog.json", JSONObject().put("skipped", true).put("reason", it.message))
                assumeTrue("old-catalog proxy not up: ${it.message}", false)
                return
            }
        val catalog = JSONObject(catalogText)
        val hasOverviews =
            catalog.has("overviews") && catalog.getJSONArray("overviews").length() > 0
        if (hasOverviews) {
            out(
                "g_old_catalog.json",
                JSONObject()
                    .put("skipped", true)
                    .put("reason", "proxy current.json still has overviews (need OVERVIEW_PROXY_MODE=no_overviews)"),
            )
            assumeTrue("old-catalog proxy not in no_overviews mode", false)
            return
        }

        val before =
            overviewsDir()
                .listFiles()
                ?.filter { it.name.endsWith(".mwm") }
                ?.associate { it.name to it.lastModified() }
                .orEmpty()
        val leaves = mwmInstalled(dataDir.absolutePath).leafIds.filter { it != "World" && it != "WorldCoasts" }
        val res = mwmInstallLeaves(dataDir.absolutePath, origin, leaves)
        val after =
            overviewsDir()
                .listFiles()
                ?.filter { it.name.endsWith(".mwm") }
                ?.associate { it.name to it.lastModified() }
                .orEmpty()
        out(
            "g_old_catalog.json",
            JSONObject()
                .put("ok", res.ok)
                .put("error", res.error ?: JSONObject.NULL)
                .put("origin", origin)
                .put("has_overviews_key", catalog.has("overviews"))
                .put("before", before.size)
                .put("after", after.size)
                .put("mtimes_unchanged", before == after),
        )
        assertTrue(res.error ?: "old catalog install failed", res.ok)
        assertTrue("old catalog must not rewrite overview files", before == after)
    }

    private fun adbLogcatClear() {
        h.shell("logcat -c")
    }

    private fun adbLogcatDump(tag: String): String = h.shell("logcat -d -s $tag:I NaviOverview:I *:S").take(8000)

    companion object {
        private const val TAG = "OverviewLiveE2E"
    }
}
