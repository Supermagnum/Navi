package no.navi.app

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Reads per-leaf vehicle-limit coverage from the active MWM catalog snapshot
 * (`mwm/releases/{version}/catalog.json`), then from the leaf sidecar VL01
 * header when the catalog omits `vehicle_limits_coverage`.
 */
object VehicleLimitsCoverageStore {
    data class LeafCoverage(
        val matchRate: Double?,
        val mapRelease: String?,
    )

    fun leafCoverage(
        context: Context,
        leafId: String,
    ): LeafCoverage? {
        val dataDir = NaviAppData.resolve(context)
        return leafCoverage(dataDir, leafId)
    }

    internal fun leafCoverage(
        dataDir: File,
        leafId: String,
    ): LeafCoverage? {
        val fromCatalog = catalogCoverage(dataDir, leafId)
        if (fromCatalog?.matchRate != null) {
            return fromCatalog
        }
        val fromNative = nativeCoverage(leafId)
        if (fromNative?.matchRate != null) {
            return fromNative
        }
        val fromSidecar = sidecarCoverage(dataDir, leafId)
        return fromSidecar ?: fromCatalog
    }

    private fun nativeCoverage(leafId: String): LeafCoverage? {
        val cov =
            runCatching {
                uniffi.navi.comapsLeafVehicleLimitsCoverage(leafId)
            }.getOrNull() ?: return null
        return LeafCoverage(matchRate = cov.matchRate, mapRelease = cov.mapRelease)
    }

    /** Leaves that are present but below [threshold], or have no coverage object. */
    fun partialLeaves(
        context: Context,
        leafIds: Collection<String>,
        threshold: Double = VehicleLimitsCoverageConfig.threshold(context),
    ): List<String> {
        val out = ArrayList<String>()
        for (id in leafIds) {
            if (id.isBlank()) continue
            val cov = leafCoverage(context, id)
            val rate = cov?.matchRate
            if (rate == null || rate + 1e-9 < threshold) {
                out.add(id)
            }
        }
        return out
    }

    private fun catalogCoverage(
        dataDir: File,
        leafId: String,
    ): LeafCoverage? {
        val catalog = catalogFile(dataDir) ?: return null
        return runCatching {
            val root = JSONObject(catalog.readText())
            val leaves = root.optJSONArray("leaves") ?: return null
            for (i in 0 until leaves.length()) {
                val leaf = leaves.optJSONObject(i) ?: continue
                if (leaf.optString("id") != leafId) continue
                val cov =
                    leaf.optJSONObject("vehicle_limits_coverage")
                        ?: return LeafCoverage(null, null)
                return LeafCoverage(
                    matchRate = if (cov.has("match_rate")) cov.getDouble("match_rate") else null,
                    mapRelease = cov.optString("map_release").ifBlank { null },
                )
            }
            null
        }.getOrNull()
    }

    private fun sidecarCoverage(
        dataDir: File,
        leafId: String,
    ): LeafCoverage? {
        val sidecar = sidecarFile(dataDir, leafId) ?: return null
        val cov = VehicleLimitsSidecar.coverageFromFile(sidecar) ?: return null
        return LeafCoverage(matchRate = cov.matchRate, mapRelease = cov.mapRelease)
    }

    private fun sidecarFile(
        dataDir: File,
        leafId: String,
    ): File? {
        if (
            leafId.isBlank() ||
            leafId.contains('/') ||
            leafId.contains('\\') ||
            leafId.contains("..")
        ) {
            return null
        }
        val version = activeVersion(dataDir) ?: return null
        val name = leafId + VehicleLimitsSidecar.FILE_SUFFIX
        return listOf(
            File(dataDir, "mwm/releases/$version/sidecars/$name"),
            File(dataDir, "mwm/releases/$version/leaves/$name"),
        ).firstOrNull { it.isFile }
    }

    private fun catalogFile(dataDir: File): File? {
        val version = activeVersion(dataDir) ?: return null
        val catalog = File(dataDir, "mwm/releases/$version/catalog.json")
        return catalog.takeIf { it.isFile }
    }

    private fun activeVersion(dataDir: File): String? {
        val active = File(dataDir, "mwm/active.json")
        if (!active.isFile) return null
        return runCatching {
            JSONObject(active.readText()).optString("version")
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}
