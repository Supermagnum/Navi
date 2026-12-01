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
import uniffi.navi.TravelProfile
import uniffi.navi.defaultPackServerBaseUrl
import uniffi.navi.mwmInstallLeaves
import uniffi.navi.mwmInstalled
import uniffi.navi.mwmListRegions
import uniffi.navi.mwmStorageDeleteLeaf
import uniffi.navi.mwmStorageSummary
import java.io.File

/**
 * Geographic neighbour overviews (150 km packed_polygons buffer), Gjendebu z7
 * with/without neighbours, delete prune, and Oslo→Stockholm missing-maps.
 *
 * Expects a clean app data dir (`pm clear`) before step a. Does **not** install
 * any Swedish leaves.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class OverviewNeighbourRoutingE2eInstrumentedTest {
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

    private fun overviewsDir(): File = File(mwmRoot, "releases/${activeVersion()}/overviews")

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

    private fun overviewRegions(): List<String> =
        overviewsDir()
            .list()
            ?.filter { it.startsWith("NaviOverview-") && it.endsWith(".mwm") }
            ?.map { it.removePrefix("NaviOverview-").removeSuffix(".mwm") }
            ?.sorted()
            .orEmpty()

    private fun neighbourOverviewRegions(installed: Set<String>): List<String> =
        overviewRegions().filter { it !in installed }

    private fun overviewBytes(regions: Collection<String>): Long {
        val dir = overviewsDir()
        return regions.sumOf { region ->
            val mwm = File(dir, "NaviOverview-$region.mwm")
            val meta = File(dir, "NaviOverview-$region.meta.json")
            (if (mwm.isFile) mwm.length() else 0L) + (if (meta.isFile) meta.length() else 0L)
        }
    }

    private fun shotGjendebu(name: String) {
        assertTrue("session", ComapsSessionBootstrap.ensureOpen(ctx, force = true))
        h.ensureShellDirs()
        MapHudPrefs.saveContoursEnabled(ctx, false)
        MapHudPrefs.saveOptIn3d(ctx, false)
        MapHudPrefs.saveCameraTiltDeg(ctx, 0.0)
        NaviMapTestHooks.hideUiChrome = true
        NaviMapTestHooks.hideSearchChrome = true
        NaviMapTestHooks.disableGpsFollow = true
        NaviMapTestHooks.followGps = false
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
        fun camOk(): Boolean =
            kotlin.math.abs(NaviMapTestHooks.lastCameraLat - 61.49) < 0.08 &&
                kotlin.math.abs(NaviMapTestHooks.lastCameraLon - 8.35) < 0.08 &&
                kotlin.math.abs(NaviMapTestHooks.lastCameraZoom - 7.0) < 1.5
        NaviMapTestHooks.pendingCamera = Triple(61.49, 8.35, 7.0)
        var ok =
            h.waitFor(60_000, 400) {
                NaviMapTestHooks.disableGpsFollow = true
                NaviMapTestHooks.followGps = false
                if (!camOk()) NaviMapTestHooks.pendingCamera = Triple(61.49, 8.35, 7.0)
                camOk()
            }
        if (!ok) {
            h.shell(
                "am start -n no.navi.app.releasetest/no.navi.app.MainActivity " +
                    "--ed navi_camera_lat 61.49 --ed navi_camera_lon 8.35 --ed navi_camera_zoom 7.0",
            )
            ok =
                h.waitFor(45_000, 400) {
                    NaviMapTestHooks.disableGpsFollow = true
                    camOk()
                }
        }
        assertTrue(
            "camera $name z=${NaviMapTestHooks.lastCameraZoom} " +
                "lat=${NaviMapTestHooks.lastCameraLat} lon=${NaviMapTestHooks.lastCameraLon}",
            ok,
        )
        h.screenshot(name, settleMs = 12_000)
        val src = "${h.SHELL_DIR}/screenshots/$name.png"
        val dest = File(outDir, "$name.png")
        h.shell("cp $src ${dest.absolutePath}")
        assertTrue("screenshot $name", dest.isFile && dest.length() > 20_000)
        runCatching { activityRule.finishActivity() }
        NaviMapTestHooks.hideUiChrome = false
    }

    @Test
    fun a_norway_only_neighbour_overviews() {
        MwmClientBootstrap.ensureInitialized()
        assumeTrue("MWM flag off", MwmClientBootstrap.isEnabled())
        assertTrue(
            "packed_polygons.bin must be staged for neighbour selection",
            ComapsSessionBootstrap.ensureResourcesStaged(ctx),
        )
        assertTrue(
            "packed_polygons.bin missing",
            File(mwmRoot, "packed_polygons.bin").isFile,
        )
        // Scrub any leftover non-Norway leaves from prior suites so neighbour
        // overviews are not explained by an installed Swedish leaf.
        for (leaf in mwmInstalled(dataDir.absolutePath).leafIds) {
            if (leaf.startsWith("Norway_") || leaf == "World" || leaf == "WorldCoasts") continue
            runCatching { mwmStorageDeleteLeaf(dataDir.absolutePath, leaf) }
        }

        val norway = norwayLeafIds()
        Log.i(TAG, "neighbour-check: installing ONLY Norway leaves (${norway.size}): $norway")
        val res = mwmInstallLeaves(dataDir.absolutePath, defaultPackServerBaseUrl(), norway)
        out(
            "n_install.json",
            JSONObject()
                .put("ok", res.ok)
                .put("error", res.error ?: JSONObject.NULL)
                .put("downloaded", res.downloadedLeaves.toInt())
                .put("already", res.alreadyInstalledLeaves.toInt())
                .put("leaves", JSONArray(norway)),
        )
        assertTrue(res.error ?: "Norway install failed", res.ok)

        val installed = mwmInstalled(dataDir.absolutePath).leafIds.toSet()
        assertFalse("Sweden must not be installed", installed.any { it.startsWith("Sweden_") })

        val regions = overviewRegions()
        val neighbours = neighbourOverviewRegions(installed)
        val sweden = neighbours.filter { it.startsWith("Sweden_") }
        val finland = neighbours.filter { it.startsWith("Finland_") }
        val totalBytes = overviewBytes(neighbours)

        val why =
            JSONObject()
                .put(
                    "intended",
                    "For each installed leaf, also fetch overviews of catalog regions whose " +
                        "packed_polygons limit rect intersects the leaf rect expanded by 150 km.",
                )
                .put(
                    "actual_code_path",
                    "core/src/mwm/overview_neighbours.rs + sync_overviews_for_installed; " +
                        "reads mwm/packed_polygons.bin INFO rects; NAVI_OVERVIEW_NEIGHBOUR_BUFFER_KM default 150.",
                )
                .put("geographic_expansion", true)
                .put("buffer_km_default", 150)

        val report =
            JSONObject()
                .put("overviews_dir", overviewsDir().absolutePath)
                .put("installed_leaves", JSONArray(installed.toList().sorted()))
                .put("overview_regions", JSONArray(regions))
                .put("neighbour_overviews", JSONArray(neighbours))
                .put("sweden_overviews_fetched", JSONArray(sweden))
                .put("finland_overviews_fetched", JSONArray(finland))
                .put("neighbour_total_bytes", totalBytes)
                .put("neighbour_logic", why)
                .put("pass_geographic_neighbours", sweden.isNotEmpty())

        out("n_neighbours.json", report)
        Log.i(
            TAG,
            "neighbour-check: neighbours=$neighbours sweden=$sweden finland=$finland bytes=$totalBytes",
        )
        assertTrue("expected Norway overviews", regions.any { it.startsWith("Norway_") })
        assertTrue(
            "expected Swedish border neighbour overviews, got neighbours=$neighbours",
            sweden.isNotEmpty(),
        )

        val summaryText = mwmStorageSummary(dataDir.absolutePath, defaultPackServerBaseUrl(), true)
        assertFalse(
            "NaviOverview must not appear in storage summary",
            summaryText.contains("NaviOverview"),
        )
        out("n_storage_summary.json", JSONObject(summaryText))
    }

    @Test
    fun b_gjendebu_z7_with_neighbours() {
        assumeTrue("need Norway", mwmInstalled(dataDir.absolutePath).leafIds.any { it.startsWith("Norway_") })
        assumeTrue("need neighbour overviews", neighbourOverviewRegions(mwmInstalled(dataDir.absolutePath).leafIds.toSet()).isNotEmpty())
        shotGjendebu("gjendebu_z7_with_neighbours")
        out(
            "b_gjendebu_with.json",
            JSONObject()
                .put("shot", "gjendebu_z7_with_neighbours.png")
                .put("neighbours", JSONArray(neighbourOverviewRegions(mwmInstalled(dataDir.absolutePath).leafIds.toSet()))),
        )
    }

    @Test
    fun c_gjendebu_z7_without_neighbours() {
        assumeTrue("need Norway", mwmInstalled(dataDir.absolutePath).leafIds.any { it.startsWith("Norway_") })
        val installed = mwmInstalled(dataDir.absolutePath).leafIds.toSet()
        val neighbours = neighbourOverviewRegions(installed)
        assumeTrue("need neighbours to strip", neighbours.isNotEmpty())
        val dir = overviewsDir()
        for (region in neighbours) {
            File(dir, "NaviOverview-$region.mwm").delete()
            File(dir, "NaviOverview-$region.meta.json").delete()
        }
        assertTrue(
            "neighbour overviews removed",
            neighbourOverviewRegions(installed).isEmpty(),
        )
        // Re-open so Framework drops removed overview MWMs.
        assertTrue(ComapsSessionBootstrap.ensureOpen(ctx, force = true))
        shotGjendebu("gjendebu_z7_without_neighbours")
        out(
            "c_gjendebu_without.json",
            JSONObject()
                .put("shot", "gjendebu_z7_without_neighbours.png")
                .put("stripped_neighbours", JSONArray(neighbours)),
        )
        // Restore neighbours for delete-step / routing by re-sync install.
        val norway = norwayLeafIds()
        val res = mwmInstallLeaves(dataDir.absolutePath, defaultPackServerBaseUrl(), norway)
        assertTrue(res.error ?: "re-sync neighbours failed", res.ok)
        assertTrue(
            "neighbours restored",
            neighbourOverviewRegions(mwmInstalled(dataDir.absolutePath).leafIds.toSet()).isNotEmpty(),
        )
    }

    @Test
    fun d_delete_norway_removes_neighbour_only_overviews() {
        assumeTrue("need Norway", mwmInstalled(dataDir.absolutePath).leafIds.any { it.startsWith("Norway_") })
        val beforeNeighbours =
            neighbourOverviewRegions(mwmInstalled(dataDir.absolutePath).leafIds.toSet())
        assumeTrue("need neighbours before delete", beforeNeighbours.isNotEmpty())

        val norway = mwmInstalled(dataDir.absolutePath).leafIds.filter { it.startsWith("Norway_") }
        for (leaf in norway) {
            val raw = mwmStorageDeleteLeaf(dataDir.absolutePath, leaf)
            val obj = JSONObject(raw)
            assertTrue("delete $leaf: $raw", obj.optBoolean("ok", false))
        }

        val installed = mwmInstalled(dataDir.absolutePath).leafIds
        assertFalse("Norway leaves must be gone", installed.any { it.startsWith("Norway_") })
        val remainingOverviews = overviewRegions()
        val leftoverNeighbours = remainingOverviews.filter { it in beforeNeighbours }
        out(
            "d_delete_prune.json",
            JSONObject()
                .put("before_neighbours", JSONArray(beforeNeighbours))
                .put("remaining_overviews", JSONArray(remainingOverviews))
                .put("leftover_neighbours", JSONArray(leftoverNeighbours))
                .put("pass_prune", leftoverNeighbours.isEmpty()),
        )
        assertTrue(
            "neighbour-only overviews must be removed after deleting Norway, leftover=$leftoverNeighbours",
            leftoverNeighbours.isEmpty(),
        )
    }

    @Test
    fun e_oslo_stockholm_missing_maps_prompt() {
        MwmClientBootstrap.ensureInitialized()
        assumeTrue(MwmClientBootstrap.isEnabled())
        // Re-install Norway only (delete step removed it).
        val norway = norwayLeafIds()
        val res = mwmInstallLeaves(dataDir.absolutePath, defaultPackServerBaseUrl(), norway)
        assertTrue(res.error ?: "Norway reinstall failed", res.ok)
        assertTrue("session", ComapsSessionBootstrap.ensureOpen(ctx, force = true))

        val installed = mwmInstalled(dataDir.absolutePath).leafIds
        assertTrue("Norway leaves required", installed.any { it.startsWith("Norway_") })
        assertFalse("Sweden must stay uninstalled", installed.any { it.startsWith("Sweden_") })

        val planned =
            MwmProductionPlanner.plan(
                context = ctx,
                profile = TravelProfile.CAR,
                startLat = OSLO_LAT,
                startLon = OSLO_LON,
                endLat = STOCKHOLM_LAT,
                endLon = STOCKHOLM_LON,
                vias = emptyList(),
                avoidMotorways = false,
                avoidTolls = false,
                avoidFerries = false,
                turnsLocale = "en",
            )
        val missing =
            Regex("""missing_leaves=([^\n]+)""")
                .find(planned.report)
                ?.groupValues
                ?.getOrNull(1)
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
        val needMore = planned.report.contains("comaps_route_code=NEED_MORE_MAPS")
        out(
            "r_plan.json",
            JSONObject()
                .put("need_more_maps", needMore)
                .put("missing_leaves", JSONArray(missing))
                .put("report", planned.report.take(4000))
                .put("has_navioverview_in_missing", missing.any { it.contains("NaviOverview") }),
        )
        assertTrue("expected NEED_MORE_MAPS for Oslo→Stockholm without Sweden", needMore)
        assertFalse(
            "NaviOverview must not appear in missing_leaves: $missing",
            missing.any { it.contains("NaviOverview", ignoreCase = true) },
        )

        h.ensureShellDirs()
        MapHudPrefs.saveLongTripEnabled(ctx, false)
        MapHudPrefs.saveSpeedCameraPromptShown(ctx, true)
        activityRule.launchActivity(null)
        assertTrue(
            "drape ready",
            h.waitFor(90_000, 500) {
                NaviMapTestHooks.drapeState == "READY" || NaviMapTestHooks.drapeState == "FAILED"
            },
        )
        NaviMapTestHooks.lastPlanReport = ""
        NaviMapTestHooks.pendingTripPlan =
            NaviMapTestHooks.PendingTripPlan(
                fromName = "Oslo",
                fromLat = OSLO_LAT,
                fromLon = OSLO_LON,
                toName = "Stockholm",
                toLat = STOCKHOLM_LAT,
                toLon = STOCKHOLM_LON,
                vias = emptyList(),
                enableLongTrip = false,
                autoPlan = true,
                profile = TravelProfile.CAR,
                injectGpsAtFrom = true,
            )
        h.waitFor(120_000, 1_000) {
            val report = NaviMapTestHooks.lastPlanReport
            report.contains("NEED_MORE_MAPS") || report.contains("missing_leaves=")
        }
        h.screenshot("oslo_stockholm_missing_maps", settleMs = 2_000)
        val src = "${h.SHELL_DIR}/screenshots/oslo_stockholm_missing_maps.png"
        val dest = File(outDir, "oslo_stockholm_missing_maps.png")
        h.shell("cp $src ${dest.absolutePath}")
        out(
            "r_screenshot.json",
            JSONObject()
                .put("shell", src)
                .put("external", dest.absolutePath)
                .put("bytes", dest.takeIf { it.isFile }?.length() ?: 0)
                .put("missing_leaves", JSONArray(missing)),
        )
        assertTrue("screenshot missing", dest.isFile && dest.length() > 20_000)
        runCatching { activityRule.finishActivity() }
    }

    companion object {
        private const val TAG = "OverviewNeighbourE2E"
        private const val OSLO_LAT = 59.9139
        private const val OSLO_LON = 10.7522
        private const val STOCKHOLM_LAT = 59.3293
        private const val STOCKHOLM_LON = 18.0686
    }
}
