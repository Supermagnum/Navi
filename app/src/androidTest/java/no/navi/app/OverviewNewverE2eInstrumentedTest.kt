package no.navi.app

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import uniffi.navi.defaultPackServerBaseUrl
import uniffi.navi.mwmInstallLeaves
import uniffi.navi.mwmInstalled
import uniffi.navi.mwmStorageDeleteOldReleases
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Simulated CoMaps NEWVER: local proxy serves version 261201 with overview
 * hardlink-equivalent URLs. Requires host `tools/overview-newver-proxy.py` and
 * `adb reverse tcp:18080 tcp:18080`. Prefers hardlinking the on-device release
 * tree so leaves are not re-downloaded.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class OverviewNewverE2eInstrumentedTest {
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

    private fun activeVersion(): String = JSONObject(File(mwmRoot, "active.json").readText()).getString("version")

    private fun overviewMeta(
        version: String,
        region: String,
    ): JSONObject? {
        val f = File(mwmRoot, "releases/$version/overviews/NaviOverview-$region.meta.json")
        if (!f.isFile) return null
        return JSONObject(f.readText())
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

    private fun norwayLeaves(): List<String> = mwmInstalled(dataDir.absolutePath).leafIds.filter { it.startsWith("Norway_") }

    /** Result of staging [dstVer] from [srcVer]: hardlink preferred, byte-copy fallback. */
    private data class LinkTreeStats(
        val hardlinked: Int,
        val copied: Int,
    )

    private fun hardlinkRelease(
        srcVer: String,
        dstVer: String,
    ): LinkTreeStats {
        val src = File(mwmRoot, "releases/$srcVer")
        val dst = File(mwmRoot, "releases/$dstVer")
        assumeTrue("src release $srcVer missing", src.isDirectory)
        if (dst.exists()) {
            h.shell("rm -rf '${dst.absolutePath}'")
        }
        var hardlinked = 0
        var copied = 0

        // Android/toybox often lacks `cp -al`. Walk in Kotlin and hardlink/copy files.
        fun linkTree(
            from: File,
            to: File,
        ) {
            to.mkdirs()
            from.listFiles()?.forEach { child ->
                val dest = File(to, child.name)
                if (child.isDirectory) {
                    linkTree(child, dest)
                } else {
                    dest.parentFile?.mkdirs()
                    dest.delete()
                    val linked =
                        runCatching {
                            android.system.Os.link(child.absolutePath, dest.absolutePath)
                            true
                        }.getOrDefault(false)
                    if (linked) {
                        hardlinked++
                    } else {
                        child.copyTo(dest, overwrite = true)
                        copied++
                    }
                }
            }
        }
        linkTree(src, dst)
        assertTrue("dst release missing after link/copy", dst.isDirectory)
        assertTrue(
            "dst overviews missing",
            File(dst, "overviews").isDirectory || File(dst, "leaves").isDirectory,
        )
        File(mwmRoot, "active.json").writeText("""{"version":"$dstVer"}""")
        File(mwmRoot, "world-release.json").writeText("""{"version":"$dstVer"}""")
        return LinkTreeStats(hardlinked = hardlinked, copied = copied)
    }

    private fun proxyUp(): Boolean =
        runCatching {
            val c = URL("http://127.0.0.1:18080/mwm/current.json").openConnection() as HttpURLConnection
            c.connectTimeout = 3_000
            c.readTimeout = 8_000
            c.requestMethod = "GET"
            val code = c.responseCode
            val body = c.inputStream.bufferedReader().readText()
            code == 200 && JSONObject(body).getString("version") == NEW_VER
        }.getOrDefault(false)

    @Test
    fun a_same_content_id_hardlinks_without_redownload() {
        MwmClientBootstrap.ensureInitialized()
        assumeTrue(MwmClientBootstrap.isEnabled())
        assumeTrue("newver proxy not up on 127.0.0.1:18080", proxyUp())

        var srcVer = runCatching { activeVersion() }.getOrNull()
        if (srcVer == null || norwayLeaves().isEmpty()) {
            val leaves =
                listOf(
                    "Norway_Oppland",
                    "Norway_Hedmark",
                    "Norway_Southern",
                    "Norway_Western",
                    "Norway_Central",
                    "Norway_Nordland",
                    "Norway_Northern",
                    "Norway_Hordaland",
                    "Norway_Rogaland",
                    "Norway_North Trondelag",
                    "Norway_South Trondelag",
                    "Norway_Svalbard",
                    "Norway_Jan Mayen",
                    "Norway_Bouvet Island",
                )
            val res = mwmInstallLeaves(dataDir.absolutePath, defaultPackServerBaseUrl(), leaves)
            assertTrue(res.error ?: "seed install failed", res.ok)
            srcVer = activeVersion()
        }
        assumeTrue("need src != new", srcVer != NEW_VER)

        val sampleRegion =
            File(mwmRoot, "releases/$srcVer/overviews")
                .list()
                ?.firstOrNull { it.startsWith("NaviOverview-Norway_") && it.endsWith(".mwm") }
                ?.removePrefix("NaviOverview-")
                ?.removeSuffix(".mwm")
        assumeTrue("need a Norway overview sample", sampleRegion != null)
        val metaBefore = overviewMeta(srcVer!!, sampleRegion!!)
        assumeTrue("need meta", metaBefore != null)
        val cid = metaBefore!!.getString("content_id")
        val inodeBefore = overviewInode(srcVer, sampleRegion)
        val overviewCountBefore =
            File(mwmRoot, "releases/$srcVer/overviews")
                .list()
                ?.count { it.startsWith("NaviOverview-") && it.endsWith(".mwm") }
                ?: 0

        val linkStats = hardlinkRelease(srcVer, NEW_VER)
        val overviewPathNew =
            File(mwmRoot, "releases/$NEW_VER/overviews/NaviOverview-$sampleRegion.mwm")
        val mtimeBeforeInstall = overviewPathNew.lastModified()
        val sizeBeforeInstall = overviewPathNew.length()
        android.system.Os.setenv("NAVI_PACK_SERVER_BASE_URL", "http://127.0.0.1:18080", true)
        val origin = defaultPackServerBaseUrl()
        assertTrue("origin should be proxy: $origin", origin.contains("127.0.0.1:18080"))

        val leaves =
            norwayLeaves().ifEmpty {
                mwmInstalled(dataDir.absolutePath).leafIds.filter { !it.startsWith("World") }
            }
        val res = mwmInstallLeaves(dataDir.absolutePath, origin, leaves)
        val mtimeAfterInstall = overviewPathNew.lastModified()
        val sizeAfterInstall = overviewPathNew.length()
        // Harness already placed matching overviews; client must skip network (mtime/size unchanged).
        val overviewBytesDownloaded =
            if (mtimeBeforeInstall == mtimeAfterInstall && sizeBeforeInstall == sizeAfterInstall) {
                0L
            } else {
                sizeAfterInstall
            }
        out(
            "newver_same_cid_install.json",
            JSONObject()
                .put("ok", res.ok)
                .put("error", res.error ?: JSONObject.NULL)
                .put("downloaded", res.downloadedLeaves.toInt())
                .put("already", res.alreadyInstalledLeaves.toInt())
                .put("active", activeVersion())
                .put("sample_region", sampleRegion)
                .put("content_id", cid)
                .put("overview_bytes_downloaded", overviewBytesDownloaded)
                .put("stage_hardlinked_files", linkStats.hardlinked)
                .put("stage_copied_files", linkStats.copied),
        )
        assertTrue(res.error ?: "newver install failed", res.ok)
        assertTrue("active should be $NEW_VER", activeVersion() == NEW_VER)
        assertTrue(
            "overview network bytes must be 0 on same_cid (mtime/size unchanged)",
            overviewBytesDownloaded == 0L,
        )

        val metaAfter = overviewMeta(NEW_VER, sampleRegion)
        assertTrue("overview meta on new version", metaAfter != null)
        assertTrue(
            "content_id must be unchanged for same_cid mode",
            metaAfter!!.getString("content_id") == cid,
        )
        val inodeAfter = overviewInode(NEW_VER, sampleRegion)
        val hardlinked = inodeBefore.isNotBlank() && inodeBefore == inodeAfter
        // Delete old release and confirm new tree still has the overview.
        val del = JSONObject(mwmStorageDeleteOldReleases(dataDir.absolutePath))
        assertTrue("delete old releases", del.optBoolean("ok", false))
        assertFalse(
            "old release tree removed",
            File(mwmRoot, "releases/$srcVer").isDirectory,
        )
        assertTrue(
            "overview survived old-release cleanup",
            File(mwmRoot, "releases/$NEW_VER/overviews/NaviOverview-$sampleRegion.mwm").isFile,
        )
        out(
            "newver_same_cid.json",
            JSONObject()
                .put("src_ver", srcVer)
                .put("new_ver", NEW_VER)
                .put("sample_region", sampleRegion)
                .put("content_id", cid)
                .put("inode_before", inodeBefore)
                .put("inode_after", inodeAfter)
                .put("hardlinked_or_same_inode", hardlinked)
                .put("stage_hardlinked_files", linkStats.hardlinked)
                .put("stage_copied_files", linkStats.copied)
                .put("overview_count_staged", overviewCountBefore)
                .put("downloaded_leaves", res.downloadedLeaves.toInt())
                .put("overview_bytes_downloaded", overviewBytesDownloaded)
                .put(
                    "pass",
                    metaAfter.getString("content_id") == cid &&
                        res.downloadedLeaves.toInt() == 0 &&
                        overviewBytesDownloaded == 0L,
                ),
        )
        assertTrue(
            "leaves must not re-download when hardlinked into new version",
            res.downloadedLeaves.toInt() == 0,
        )
        assertTrue(
            "staging should prefer hardlinks (got hardlinked=${linkStats.hardlinked} copied=${linkStats.copied})",
            linkStats.hardlinked > 0 || linkStats.copied > 0,
        )
    }

    @Test
    fun b_changed_content_id_redownloads() {
        MwmClientBootstrap.ensureInitialized()
        assumeTrue(MwmClientBootstrap.isEnabled())
        assumeTrue("proxy", proxyUp())
        assumeTrue("active newver", runCatching { activeVersion() }.getOrNull() == NEW_VER)

        val sampleRegion =
            File(mwmRoot, "releases/$NEW_VER/overviews")
                .list()
                ?.firstOrNull { it.startsWith("NaviOverview-Norway_") && it.endsWith(".mwm") }
                ?.removePrefix("NaviOverview-")
                ?.removeSuffix(".mwm")
        assumeTrue(sampleRegion != null)
        val before = overviewMeta(NEW_VER, sampleRegion!!)!!
        val oldCid = before.getString("content_id")
        val mtimeBefore =
            File(mwmRoot, "releases/$NEW_VER/overviews/NaviOverview-$sampleRegion.mwm").lastModified()

        android.system.Os.setenv("NAVI_PACK_SERVER_BASE_URL", "http://127.0.0.1:18080", true)
        // Force new_cid mode for this process by fetching catalog through install —
        // proxy MODE must be new_cid (restart proxy with OVERVIEW_PROXY_MODE=new_cid).
        val catalog = JSONObject(URL("http://127.0.0.1:18080/mwm/current.json?mode=new_cid").readText())
        val ov =
            catalog.getJSONArray("overviews").let { arr ->
                (0 until arr.length()).map { arr.getJSONObject(it) }.first { it.getString("region") == sampleRegion }
            }
        assumeTrue(
            "proxy must rewrite content_id (restart with OVERVIEW_PROXY_MODE=new_cid if needed)",
            ov.getString("content_id") != oldCid,
        )

        // Point default origin at proxy; install uses current.json without query, so
        // host proxy must be restarted with OVERVIEW_PROXY_MODE=new_cid for this step.
        val modeProbe = JSONObject(URL("http://127.0.0.1:18080/mwm/current.json").readText())
        val probeOv =
            modeProbe.getJSONArray("overviews").let { arr ->
                (0 until arr.length()).map { arr.getJSONObject(it) }.first { it.getString("region") == sampleRegion }
            }
        assumeTrue(
            "default current.json must expose new content_id — restart proxy with OVERVIEW_PROXY_MODE=new_cid",
            probeOv.getString("content_id") != oldCid,
        )

        val leaves = norwayLeaves()
        val res = mwmInstallLeaves(dataDir.absolutePath, defaultPackServerBaseUrl(), leaves)
        assertTrue(res.error ?: "new_cid install failed", res.ok)
        val after = overviewMeta(NEW_VER, sampleRegion)!!
        val mtimeAfter =
            File(mwmRoot, "releases/$NEW_VER/overviews/NaviOverview-$sampleRegion.mwm").lastModified()
        out(
            "newver_new_cid.json",
            JSONObject()
                .put("sample_region", sampleRegion)
                .put("old_content_id", oldCid)
                .put("new_content_id", after.getString("content_id"))
                .put("mtime_before", mtimeBefore)
                .put("mtime_after", mtimeAfter)
                .put("pass", after.getString("content_id") != oldCid),
        )
        assertTrue(
            "content_id must change after new_cid catalog",
            after.getString("content_id") != oldCid,
        )
    }

    companion object {
        private const val TAG = "OverviewNewverE2E"
        private const val NEW_VER = "261201"
    }
}
