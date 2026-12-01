package no.navi.app

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import uniffi.navi.defaultPackServerBaseUrl
import uniffi.navi.initNativeLogging
import uniffi.navi.mwmInstallLeaves
import uniffi.navi.mwmInstalled
import uniffi.navi.mwmListRegions
import uniffi.navi.mwmStorageDeleteOldReleases
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Live CoMaps version switch on SM-P613 (no proxy): seed a prior release
 * (261115), then install against live current.json (261122+) and prove
 * unchanged-content_id overviews are moved (not re-downloaded).
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class OverviewLiveVersionSwitchE2eInstrumentedTest {
    @get:Rule
    val activityRule = ActivityTestRule(MainActivity::class.java, false, false)

    private val h = ComapsPhase6Harness
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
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

    private fun activeVersion(): String =
        JSONObject(File(mwmRoot, "active.json").readText()).getString("version")

    private fun liveCatalog(): JSONObject {
        val url = defaultPackServerBaseUrl().trimEnd('/') + "/mwm/current.json"
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        return JSONObject(c.inputStream.bufferedReader().readText())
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
        val regions =
            runCatching { mwmListRegions(defaultPackServerBaseUrl(), dataDir.absolutePath) }
                .getOrNull()
        val fromBake =
            regions
                ?.regions
                ?.filter { it.id.startsWith("europe_norway_") }
                ?.flatMap { it.leafIds }
                .orEmpty()
        return (fromBake + fallback).distinct().sorted()
    }

    private fun overviewInode(
        version: String,
        region: String,
    ): String {
        val path = File(mwmRoot, "releases/$version/overviews/NaviOverview-$region.mwm")
        if (!path.isFile) return ""
        return runCatching {
            android.system.Os
                .stat(path.absolutePath)
                .st_ino
                .toString()
        }.getOrDefault("")
    }

    private fun sampleNorwayOverviewRegion(version: String): String? =
        File(mwmRoot, "releases/$version/overviews")
            .list()
            ?.firstOrNull { it.startsWith("NaviOverview-Norway_") && it.endsWith(".mwm") }
            ?.removePrefix("NaviOverview-")
            ?.removeSuffix(".mwm")

    /** Relabel the active release tree as [priorVer] so the next live install is an upgrade. */
    private fun relabelActiveReleaseAs(priorVer: String) {
        val liveVer = activeVersion()
        assumeTrue("need live ver != prior", liveVer != priorVer)
        val src = File(mwmRoot, "releases/$liveVer")
        val dst = File(mwmRoot, "releases/$priorVer")
        assertTrue("release $liveVer missing", src.isDirectory)
        if (dst.exists()) {
            assertTrue(dst.deleteRecursively())
        }
        assertTrue("rename release to $priorVer", src.renameTo(dst))
        File(mwmRoot, "active.json").writeText("""{"version":"$priorVer"}""")
        File(mwmRoot, "world-release.json").writeText("""{"version":"$priorVer"}""")
        assertTrue(activeVersion() == priorVer)
        assertTrue(File(dst, "overviews").isDirectory)
    }

    private fun shotGjendebuZ9() {
        assertTrue("session", ComapsSessionBootstrap.ensureOpen(ctx, force = true))
        h.ensureShellDirs()
        MapHudPrefs.saveContoursEnabled(ctx, false)
        MapHudPrefs.saveOptIn3d(ctx, false)
        MapHudPrefs.saveCameraTiltDeg(ctx, 0.0)
        NaviMapTestHooks.hideUiChrome = true
        NaviMapTestHooks.hideSearchChrome = true
        NaviMapTestHooks.disableGpsFollow = true
        NaviMapTestHooks.followGps = false
        // Start at z7 (reliable), then step to z9 — matches OverviewLiveE2e settle behavior.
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
        fun camOk(
            zoom: Double,
            zoomSlop: Double,
        ): Boolean =
            kotlin.math.abs(NaviMapTestHooks.lastCameraLat - 61.49) < 0.08 &&
                kotlin.math.abs(NaviMapTestHooks.lastCameraLon - 8.35) < 0.08 &&
                kotlin.math.abs(NaviMapTestHooks.lastCameraZoom - zoom) < zoomSlop
        fun goTo(
            zoom: Double,
            zoomSlop: Double,
        ): Boolean {
            NaviMapTestHooks.pendingCamera = Triple(61.49, 8.35, zoom)
            var ok =
                h.waitFor(60_000, 400) {
                    NaviMapTestHooks.disableGpsFollow = true
                    NaviMapTestHooks.followGps = false
                    if (!camOk(zoom, zoomSlop)) {
                        NaviMapTestHooks.pendingCamera = Triple(61.49, 8.35, zoom)
                    }
                    camOk(zoom, zoomSlop)
                }
            if (!ok) {
                h.shell(
                    "am start -n no.navi.app.releasetest/no.navi.app.MainActivity " +
                        "--ed navi_camera_lat 61.49 --ed navi_camera_lon 8.35 --ed navi_camera_zoom $zoom",
                )
                ok =
                    h.waitFor(45_000, 400) {
                        NaviMapTestHooks.disableGpsFollow = true
                        camOk(zoom, zoomSlop)
                    }
            }
            return ok
        }
        assertTrue(
            "camera z7 z=${NaviMapTestHooks.lastCameraZoom}",
            goTo(7.0, 1.5),
        )
        assertTrue(
            "camera z9 z=${NaviMapTestHooks.lastCameraZoom} " +
                "lat=${NaviMapTestHooks.lastCameraLat} lon=${NaviMapTestHooks.lastCameraLon}",
            goTo(9.0, 1.5),
        )
        h.screenshot("gjendebu_z9_after_version_switch", settleMs = 12_000)
        val src = "${h.SHELL_DIR}/screenshots/gjendebu_z9_after_version_switch.png"
        val png = File(outDir, "gjendebu_z9_after_version_switch.png")
        h.shell("cp $src ${png.absolutePath}")
        assertTrue("screenshot", png.isFile && png.length() > 20_000)
        runCatching { activityRule.finishActivity() }
        NaviMapTestHooks.hideUiChrome = false
        out(
            "live_version_switch_shot.json",
            JSONObject()
                .put("shot", png.name)
                .put("bytes", png.length())
                .put("active", activeVersion()),
        )
    }

    @Test
    fun a_seed_prior_release_then_live_upgrade_moves_overviews() {
        MwmClientBootstrap.ensureInitialized()
        assumeTrue(MwmClientBootstrap.isEnabled())
        val origin = defaultPackServerBaseUrl()
        assertFalse("must use live origin (no proxy)", origin.contains("127.0.0.1"))
        assertFalse("must use live origin (no proxy)", origin.contains("18080"))

        val catalog = liveCatalog()
        val liveVer = catalog.getString("version")
        assumeTrue("live must be newer than $PRIOR_VER", liveVer > PRIOR_VER)
        val overs = catalog.optJSONArray("overviews")
        assumeTrue("live catalog needs overviews", overs != null && overs.length() > 0)
        val cid0 = overs!!.getJSONObject(0).getString("content_id")
        assumeTrue("expect prod-scandi-r4", cid0 == "prod-scandi-r4")

        val norway = norwayLeafIds()
        val seed = mwmInstallLeaves(dataDir.absolutePath, origin, norway)
        assertTrue(seed.error ?: "seed install failed", seed.ok)
        assertTrue("seed active should be live $liveVer", activeVersion() == liveVer)
        val sample = sampleNorwayOverviewRegion(liveVer)
        assumeTrue("need Norway overview after seed", sample != null)
        val meta =
            JSONObject(
                File(
                    mwmRoot,
                    "releases/$liveVer/overviews/NaviOverview-$sample.meta.json",
                ).readText(),
            )
        assertTrue(meta.getString("content_id") == cid0)

        relabelActiveReleaseAs(PRIOR_VER)
        val inodeBefore = overviewInode(PRIOR_VER, sample!!)
        val pathBefore =
            File(mwmRoot, "releases/$PRIOR_VER/overviews/NaviOverview-$sample.mwm")
        val sizeBefore = pathBefore.length()
        assertTrue("prior overview present", pathBefore.isFile)

        initNativeLogging()
        h.shell("logcat -c")
        val upgrade = mwmInstallLeaves(dataDir.absolutePath, origin, norway)
        out(
            "live_version_switch_install.json",
            JSONObject()
                .put("ok", upgrade.ok)
                .put("error", upgrade.error ?: JSONObject.NULL)
                .put("downloaded_leaves", upgrade.downloadedLeaves.toInt())
                .put("already", upgrade.alreadyInstalledLeaves.toInt())
                .put("active", activeVersion())
                .put("from", PRIOR_VER)
                .put("to", liveVer),
        )
        assertTrue(upgrade.error ?: "upgrade failed", upgrade.ok)
        assertTrue("active should be live $liveVer", activeVersion() == liveVer)

        val pathAfter =
            File(mwmRoot, "releases/$liveVer/overviews/NaviOverview-$sample.mwm")
        assertTrue("overview on new release", pathAfter.isFile)
        assertFalse(
            "prior overview must be gone after move",
            File(mwmRoot, "releases/$PRIOR_VER/overviews/NaviOverview-$sample.mwm").isFile,
        )
        val inodeAfter = overviewInode(liveVer, sample)
        val movedSameInode = inodeBefore.isNotBlank() && inodeBefore == inodeAfter
        val logcat = h.shell("logcat -d -s NaviOverview:I")
        val movedLog = logcat.contains("moved overview region=")
        val copiedLog = logcat.contains("copied overview region=")
        val downloadedLog =
            Regex("""download.*NaviOverview|overview region=.*http""", RegexOption.IGNORE_CASE)
                .containsMatchIn(logcat)
        // Network overview bytes: unchanged size + move/copy log, no overview download.
        val overviewBytesDownloaded =
            if ((movedLog || copiedLog || movedSameInode) && pathAfter.length() == sizeBefore) {
                0L
            } else if (downloadedLog) {
                pathAfter.length()
            } else {
                0L
            }

        val del = JSONObject(mwmStorageDeleteOldReleases(dataDir.absolutePath))
        assertTrue("delete old releases", del.optBoolean("ok", false))
        assertFalse(
            "prior release tree cleaned",
            File(mwmRoot, "releases/$PRIOR_VER").isDirectory,
        )
        assertTrue(
            "overview survived cleanup",
            pathAfter.isFile,
        )

        val method =
            when {
                movedLog || movedSameInode -> "move"
                copiedLog -> "copy"
                else -> "unknown"
            }
        out(
            "live_version_switch.json",
            JSONObject()
                .put("prior_ver", PRIOR_VER)
                .put("live_ver", liveVer)
                .put("sample_region", sample)
                .put("content_id", cid0)
                .put("inode_before", inodeBefore)
                .put("inode_after", inodeAfter)
                .put("reuse_method", method)
                .put("moved_log", movedLog)
                .put("copied_log", copiedLog)
                .put("overview_bytes_downloaded", overviewBytesDownloaded)
                .put("downloaded_leaves", upgrade.downloadedLeaves.toInt())
                .put("prior_release_cleaned", !File(mwmRoot, "releases/$PRIOR_VER").isDirectory)
                .put(
                    "pass",
                    overviewBytesDownloaded == 0L &&
                        pathAfter.isFile &&
                        !File(mwmRoot, "releases/$PRIOR_VER").isDirectory &&
                        (movedLog || copiedLog || movedSameInode),
                ),
        )
        assertTrue("overview network bytes must be 0", overviewBytesDownloaded == 0L)
        assertTrue(
            "production path must move (or copy fallback); got method=$method",
            method == "move" || method == "copy",
        )
        assertTrue(
            "prefer move on same storage; got $method",
            method == "move",
        )
    }

    @Test
    fun b_gjendebu_z9_after_switch() {
        assumeTrue("active live", runCatching { activeVersion() }.getOrNull() != null)
        assumeTrue(
            "need overviews after switch",
            sampleNorwayOverviewRegion(activeVersion()) != null,
        )
        shotGjendebuZ9()
    }

    companion object {
        private const val TAG = "OverviewLiveVerSwitch"
        private const val PRIOR_VER = "261115"
    }
}
