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
import java.io.File

/**
 * Follow-up E2E: Norway-only neighbour overview fetch, and Oslo→Stockholm missing-maps UI.
 *
 * Expects a clean app data dir (`pm clear`) before step a. Does **not** install any
 * Swedish leaves — neighbour overviews must appear only if client logic fetches them.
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

    /** Swedish overview regions that border Norway (catalog geography). */
    private fun swedishBorderOverviewCandidates(): List<String> =
        listOf(
            "Sweden_Bergslagen",
            "Sweden_Vastra Gotaland",
            "Sweden_Malardalen",
            "Sweden_Norra Sverige",
            "Sweden_Mellannorrland",
            "Sweden_Stockholm",
            "Sweden_Ostra Gotaland",
            "Sweden_Sodra Gotaland",
        )

    @Test
    fun a_norway_only_neighbour_overviews() {
        MwmClientBootstrap.ensureInitialized()
        assumeTrue("MWM flag off", MwmClientBootstrap.isEnabled())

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

        val dir = overviewsDir()
        val overviewRegions =
            dir.list()
                ?.filter { it.startsWith("NaviOverview-") && it.endsWith(".mwm") }
                ?.map { it.removePrefix("NaviOverview-").removeSuffix(".mwm") }
                ?.sorted()
                .orEmpty()

        val swedenFetched = overviewRegions.filter { it.startsWith("Sweden_") }
        val candidates = swedishBorderOverviewCandidates()
        val hitCandidates = swedenFetched.filter { it in candidates }

        val why =
            JSONObject()
                .put(
                    "intended",
                    "Download overview for each installed region plus adjacent non-installed " +
                        "neighbour regions (e.g. Swedish border leaves when Norway is installed).",
                )
                .put(
                    "actual_code_path",
                    "core/src/mwm/install.rs: overview_targets = requested ∪ installed_leaf_ids; " +
                        "download_overviews_for_leaves only calls catalog.overview_for_region(leaf_id). " +
                        "Comment 'also_neighbours' means other *already-installed* leaves, not geographic neighbours.",
                )
                .put("geographic_expansion", false)

        val report =
            JSONObject()
                .put("overviews_dir", dir.absolutePath)
                .put("installed_leaves", JSONArray(installed.toList().sorted()))
                .put("overview_regions", JSONArray(overviewRegions))
                .put("sweden_overviews_fetched", JSONArray(swedenFetched))
                .put("swedish_border_candidates", JSONArray(candidates))
                .put("swedish_border_hits", JSONArray(hitCandidates))
                .put("neighbour_logic", why)
                .put("pass_geographic_neighbours", hitCandidates.isNotEmpty())

        out("n_neighbours.json", report)
        Log.i(
            TAG,
            "neighbour-check: overviews=${overviewRegions.size} sweden=$swedenFetched " +
                "border_hits=$hitCandidates geographic_expansion=false",
        )
        if (hitCandidates.isEmpty()) {
            Log.w(TAG, "NEIGHBOUR GAP: " + why.getString("actual_code_path"))
        }
        assertTrue(
            "expected Norway overviews after Norway-only install",
            overviewRegions.any { it.startsWith("Norway_") },
        )
    }

    @Test
    fun b_oslo_stockholm_missing_maps_prompt() {
        MwmClientBootstrap.ensureInitialized()
        assumeTrue(MwmClientBootstrap.isEnabled())
        assertTrue("session", ComapsSessionBootstrap.ensureOpen(ctx, force = true))

        val installed = mwmInstalled(dataDir.absolutePath).leafIds
        assertTrue("Norway leaves required", installed.any { it.startsWith("Norway_") })
        assertFalse("Sweden must stay uninstalled", installed.any { it.startsWith("Sweden_") })

        // Headless planner evidence first.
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
        Log.i(TAG, "oslo-stockholm needMore=$needMore missing=$missing")
        assertTrue("expected NEED_MORE_MAPS for Oslo→Stockholm without Sweden", needMore)
        assertTrue("expected missing_leaves", missing.isNotEmpty())
        assertFalse(
            "NaviOverview must not appear in missing_leaves: $missing",
            missing.any { it.contains("NaviOverview", ignoreCase = true) },
        )

        // In-app plan via pendingTripPlan so MainActivity shows MwmMissingMapsDialog.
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

        val dialogVisible =
            h.waitFor(180_000, 1_000) {
                h.shell("uiautomator dump /data/local/tmp/mwm_missing.xml >/dev/null 2>&1; true")
                val dump = h.shell("cat /data/local/tmp/mwm_missing.xml 2>/dev/null")
                val report = NaviMapTestHooks.lastPlanReport
                dump.contains("mwm_missing_body") ||
                    dump.contains("Missing maps") ||
                    dump.contains("btn_mwm_missing") ||
                    report.contains("NEED_MORE_MAPS") ||
                    report.contains("missing_leaves=")
            }
        val dump = h.shell("cat /data/local/tmp/mwm_missing.xml 2>/dev/null")
        out(
            "r_ui_dump.json",
            JSONObject()
                .put("dialog_or_plan_seen", dialogVisible)
                .put("dump_has_navioverview", dump.contains("NaviOverview"))
                .put("last_plan_report", NaviMapTestHooks.lastPlanReport.take(2000))
                .put("dump_excerpt", dump.take(4000)),
        )
        assertTrue("missing-maps UI or plan report not observed", dialogVisible)
        assertFalse("UI dump must not mention NaviOverview", dump.contains("NaviOverview"))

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
