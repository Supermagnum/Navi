package no.navi.app

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Debug-only helper: copy trial `NaviOverview-*.mwm` files into the active
 * release so drape can register them before Scandinavia is published live.
 *
 * Host scratch: `/media/navi/haaken-scratch/navi-overview-trial` (also on 192.168.1.195).
 * Push into the app-files tree (scoped storage cannot list bare `/sdcard/...`):
 * `{externalFiles}/navi-overview-trial`. Intent: `navi_overview_sideload_dir`
 * (debuggable / releasetest only).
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
        val leaves = File(root, "releases/$version/leaves").also { it.mkdirs() }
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
                src.copyTo(File(leaves, src.name), overwrite = true)
                n++
                Log.i(TAG, "sideloaded ${src.name} bytes=${dest.length()}")
            }
        return n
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
