package no.navi.app

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Debug-only helper: copy trial `NaviOverview-*.mwm` files into the active
 * release `overviews/` so drape can register them before Scandinavia is live.
 *
 * Host scratch: `/media/navi/haaken-scratch/navi-overview-trial` (also on 192.168.1.195).
 * Push into the app-files tree (scoped storage cannot list bare `/sdcard/...`):
 * `{externalFiles}/navi-overview-trial`. Intent: `navi_overview_sideload_dir`
 * (debuggable / releasetest only).
 *
 * Files stay under `releases/{ver}/overviews/` — not `leaves/` — so CoMaps
 * Storage never sees them; [ComapsDrapeBootstrap] registers via Framework only.
 */
object OverviewSideload {
    private const val TAG = "OverviewSideload"
    private const val PREFIX = "NaviOverview-"

    fun installFromDir(
        context: Context,
        trialDir: File,
    ): Int {
        if (!trialDir.isDirectory) {
            Log.w(TAG, "missing trial dir ${trialDir.absolutePath}")
            return 0
        }
        val root = MwmDataDir.mwmRoot(context)
        val active = File(root, "active.json")
        val version =
            runCatching {
                JSONObject(active.readText()).optString("version").trim().ifEmpty { null }
            }.getOrNull()
        if (version.isNullOrBlank()) {
            Log.w(TAG, "no active release under ${root.absolutePath}")
            return 0
        }
        val overviews = File(root, "releases/$version/overviews").also { it.mkdirs() }
        // Drop legacy leaf hardlinks from earlier Storage-based installs.
        val leaves = File(root, "releases/$version/leaves")
        var n = 0
        trialDir
            .listFiles { f -> f.isFile && f.name.startsWith(PREFIX) && f.name.endsWith(".mwm") }
            .orEmpty()
            .forEach { src ->
                val dest = File(overviews, src.name)
                src.copyTo(dest, overwrite = true)
                val sha = sha256Hex(dest)
                File(overviews, src.name.removeSuffix(".mwm") + ".meta.json").writeText(
                    JSONObject()
                        .put("content_id", sha)
                        .put("sha256", sha)
                        .put("bytes", dest.length())
                        .toString(),
                )
                File(leaves, src.name).takeIf { it.isFile }?.delete()
                n++
                Log.i(TAG, "sideloaded ${src.name} bytes=${dest.length()}")
            }
        return n
    }

    /** Absolute path of the active release overviews directory, or null. */
    fun overviewsDir(context: Context): File? {
        val root = MwmDataDir.mwmRoot(context)
        val version = activeVersion(context) ?: return null
        return File(root, "releases/$version/overviews")
    }

    /**
     * Startup scrub: remove legacy `NaviOverview-*.mwm` files/hardlinks from
     * `leaves/` so Storage never sees them. Returns how many were deleted.
     */
    fun scrubLegacyOverviewLeaves(context: Context): Int {
        val root = MwmDataDir.mwmRoot(context)
        val version = activeVersion(context) ?: return 0
        val leaves = File(root, "releases/$version/leaves")
        if (!leaves.isDirectory) return 0
        var n = 0
        leaves
            .listFiles { f -> f.isFile && f.name.startsWith(PREFIX) && f.name.endsWith(".mwm") }
            .orEmpty()
            .forEach { f ->
                if (f.delete()) n++
            }
        if (n > 0) Log.i(TAG, "scrubbed $n legacy NaviOverview leaf files under ${leaves.absolutePath}")
        return n
    }

    private fun activeVersion(context: Context): String? {
        val root = MwmDataDir.mwmRoot(context)
        return runCatching {
            JSONObject(File(root, "active.json").readText())
                .optString("version")
                .trim()
                .ifEmpty { null }
        }.getOrNull()
    }

    private fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r <= 0) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { b -> "%02x".format(b) }
    }
}
