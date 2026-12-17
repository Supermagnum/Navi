package no.navi.app

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import uniffi.navi.bindGeofabrikRegion
import uniffi.navi.decideRegionAcquisition
import uniffi.navi.downloadProgressSnapshot
import uniffi.navi.ensurePlaceIndex
import uniffi.navi.ensurePlaceIndexForPackRegion
import uniffi.navi.geofabrikLatestPbfUrl
import uniffi.navi.pmtilesQueueRegion
import uniffi.navi.pmtilesRunJob
import uniffi.navi.provisionRegionData
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Process-scoped region download queue. Survives Compose cancellation.
 *
 * Regions are processed **one at a time**. When several are requested, the
 * region containing the user's current GPS fix is first; remaining regions
 * keep request order. For each region on the pack-server path: install packs
 * to Installed (routing-ready), then basemap + place index (from the
 * place-source file under `/packs/<region>/latest/`) continue in the
 * background so the next corridor download is not gated on indexing. The full
 * Geofabrik `{leaf}-latest.osm.pbf` is fetched only on local-bake fallback
 * (server unreachable / not published) or when place-source is missing.
 * Local-bake still builds place index from the extract before handing convert
 * to IndexedMapsBackground. Never start place-index while that region's pack
 * downloads are still in progress.
 * A force-stop still kills the HTTP stream, but [JOB_FILE] (with [Phase]) plus
 * `.partial` / [QUEUE_FILE] let the next launch resume without tapping Download
 * again.
 */
object RegionDownloadBackground {
    const val JOB_FILE = "region-download.json"
    const val QUEUE_FILE = "region-download-queue.json"
    private const val TAG = "RegionDownloadBg"
    private const val PHASE_TAG = "PHASE_TIMING"
    internal const val MIN_PBF_BYTES = 1_000_000L

    private val phaseIoAnchors = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Long>>()

    private fun phaseStart(phase: String): Long {
        Log.i(PHASE_TAG, "START phase=$phase")
        logHostSnapshot(phase)
        phaseIoAnchors[phase] = readProcSelfIo()
        return System.nanoTime()
    }

    private fun phaseEnd(
        phase: String,
        t0Ns: Long,
        detail: String = "",
    ) {
        val ms = (System.nanoTime() - t0Ns) / 1_000_000.0
        val suffix = if (detail.isEmpty()) "" else " $detail"
        Log.i(PHASE_TAG, "END phase=$phase elapsed_ms=${"%.1f".format(ms)}$suffix")
        logPhaseIoProxy(phase, ms)
    }

    /**
     * Lightweight always-on host snapshot at pipeline phase start (mirrors Rust
     * `phase_timing::start`). Best-effort reads of /proc and /sys — never throws.
     *
     * System `disk_*_sectors` are usually unavailable to the app UID (StatFs /
     * StorageStatsManager only expose capacity, not I/O rates). See IO_PROXY on
     * phase end for the process-throughput contention proxy.
     */
    private fun logHostSnapshot(phase: String) {
        try {
            val (availKb, freeKb, totalKb) = readMeminfoKb()
            val thermal = readThermalSample()
            val (diskRd, diskWr) = readDiskstatsSectors()
            val diskStats =
                if (diskRd > 0L || diskWr > 0L) {
                    "ok"
                } else {
                    "unavailable"
                }
            val (procR, procW) = readProcSelfIo()
            val availBytes = File("/data").usableSpace
            Log.i(
                PHASE_TAG,
                "HOST phase=$phase mem_avail_kb=$availKb mem_free_kb=$freeKb " +
                    "mem_total_kb=$totalKb thermal_mC=$thermal " +
                    "disk_rd_sectors=$diskRd disk_wr_sectors=$diskWr disk_stats=$diskStats " +
                    "proc_read_bytes=$procR proc_write_bytes=$procW " +
                    "avail_bytes=$availBytes",
            )
        } catch (_: Throwable) {
            Log.i(PHASE_TAG, "HOST phase=$phase mem_avail_kb=-1 error=snapshot_failed")
        }
    }

    private fun logPhaseIoProxy(
        phase: String,
        elapsedMs: Double,
    ) {
        val anchor = phaseIoAnchors.remove(phase) ?: return
        val (procR, procW) = readProcSelfIo()
        val readDelta = (procR - anchor.first).coerceAtLeast(0L)
        val writeDelta = (procW - anchor.second).coerceAtLeast(0L)
        val secs = (elapsedMs / 1000.0).coerceAtLeast(0.001)
        val readMbS = readDelta.toDouble() / (1024.0 * 1024.0) / secs
        val writeMbS = writeDelta.toDouble() / (1024.0 * 1024.0) / secs
        val suspected = suspectedDiskContention(phase, elapsedMs, readDelta, writeDelta, readMbS, writeMbS)
        Log.i(
            PHASE_TAG,
            "IO_PROXY phase=$phase elapsed_ms=${"%.1f".format(elapsedMs)} " +
                "proc_read_delta_b=$readDelta proc_write_delta_b=$writeDelta " +
                "proc_read_mb_s=${"%.3f".format(readMbS)} " +
                "proc_write_mb_s=${"%.3f".format(writeMbS)} " +
                "suspected_disk_contention=$suspected",
        )
    }

    /** Coarse pipeline IO_PROXY: flag collapsed process throughput on long phases. */
    private fun suspectedDiskContention(
        @Suppress("UNUSED_PARAMETER") phase: String,
        elapsedMs: Double,
        readDelta: Long,
        writeDelta: Long,
        readMbS: Double,
        writeMbS: Double,
    ): Int {
        if (elapsedMs < 15_000.0) return 0
        val minBytes = 1024L * 1024L
        // Prefer write floor for download / index / basemap walls; read floor
        // when the phase barely wrote (PBF-scan dominated).
        if (writeDelta >= minBytes && writeMbS < 0.25) return 1
        if (writeDelta < minBytes && readDelta >= minBytes && readMbS < 0.5) return 1
        return 0
    }

    private fun readProcSelfIo(): Pair<Long, Long> {
        var readBytes = 0L
        var writeBytes = 0L
        try {
            File("/proc/self/io").bufferedReader().useLines { lines ->
                for (line in lines) {
                    when {
                        line.startsWith("read_bytes:") ->
                            readBytes = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                        line.startsWith("write_bytes:") ->
                            writeBytes = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                    }
                }
            }
        } catch (_: Throwable) {
            return 0L to 0L
        }
        return readBytes to writeBytes
    }

    private fun readMeminfoKb(): Triple<Long, Long, Long> {
        var avail = -1L
        var free = -1L
        var total = -1L
        try {
            File("/proc/meminfo").bufferedReader().useLines { lines ->
                for (line in lines) {
                    when {
                        line.startsWith("MemAvailable:") ->
                            avail = line.split(Regex("\\s+")).getOrNull(1)?.toLongOrNull() ?: -1L
                        line.startsWith("MemFree:") ->
                            free = line.split(Regex("\\s+")).getOrNull(1)?.toLongOrNull() ?: -1L
                        line.startsWith("MemTotal:") ->
                            total = line.split(Regex("\\s+")).getOrNull(1)?.toLongOrNull() ?: -1L
                    }
                    if (avail >= 0 && free >= 0 && total >= 0) break
                }
            }
        } catch (_: Throwable) {
            // leave -1
        }
        return Triple(avail, free, total)
    }

    private fun readThermalSample(): String {
        val out = ArrayList<String>(4)
        try {
            for (idx in 0 until 16) {
                if (out.size >= 4) break
                val base = "/sys/class/thermal/thermal_zone$idx"
                val ty =
                    File("$base/type")
                        .takeIf { it.isFile }
                        ?.readText()
                        ?.trim()
                        .orEmpty()
                val temp =
                    File("$base/temp")
                        .takeIf { it.isFile }
                        ?.readText()
                        ?.trim()
                        .orEmpty()
                if (ty.isEmpty() || temp.isEmpty()) continue
                val prefer =
                    ty.contains("cpu", ignoreCase = true) ||
                        ty.contains("skin", ignoreCase = true) ||
                        ty.contains("battery", ignoreCase = true) ||
                        ty.contains("AP") ||
                        ty.contains("LITTLE") ||
                        ty.contains("BIG")
                if (prefer || out.size < 2) {
                    out.add("$ty:$temp")
                }
            }
        } catch (_: Throwable) {
            return "none"
        }
        return if (out.isEmpty()) "none" else out.joinToString(",")
    }

    private fun readDiskstatsSectors(): Pair<Long, Long> {
        val fromProc = readDiskstatsProc()
        if (fromProc.first > 0L || fromProc.second > 0L) return fromProc
        return readDiskstatsSysfs()
    }

    private fun keepBlockDevice(name: String): Boolean {
        if (name.startsWith("loop") || name.startsWith("ram") || name.startsWith("zram")) {
            return false
        }
        val last = name.lastOrNull() ?: return false
        val isPartition =
            last.isDigit() &&
                (
                    name.startsWith("sd") ||
                        name.startsWith("vd") ||
                        name.startsWith("nvme") ||
                        (name.startsWith("mmc") && name.contains('p'))
                )
        return !isPartition
    }

    private fun readDiskstatsProc(): Pair<Long, Long> {
        var rd = 0L
        var wr = 0L
        try {
            File("/proc/diskstats").bufferedReader().useLines { lines ->
                for (line in lines) {
                    val p = line.trim().split(Regex("\\s+"))
                    if (p.size < 10) continue
                    if (!keepBlockDevice(p[2])) continue
                    val rdSec = p[5].toLongOrNull() ?: continue
                    val wrSec = p[9].toLongOrNull() ?: continue
                    rd += rdSec
                    wr += wrSec
                }
            }
        } catch (_: Throwable) {
            return 0L to 0L
        }
        return rd to wr
    }

    private fun readDiskstatsSysfs(): Pair<Long, Long> {
        var rd = 0L
        var wr = 0L
        try {
            val block = File("/sys/block")
            if (!block.isDirectory) return 0L to 0L
            for (dev in block.listFiles().orEmpty()) {
                if (!keepBlockDevice(dev.name)) continue
                val text = File(dev, "stat").takeIf { it.isFile }?.readText() ?: continue
                val p = text.trim().split(Regex("\\s+"))
                if (p.size < 7) continue
                val rdSec = p[2].toLongOrNull() ?: continue
                val wrSec = p[6].toLongOrNull() ?: continue
                rd += rdSec
                wr += wrSec
            }
        } catch (_: Throwable) {
            return 0L to 0L
        }
        return rd to wr
    }

    /** Status prefix once packs, basemap, and place index have finished. */
    const val USABLE_STATUS_PREFIX = "Region ready"

    enum class Phase {
        PACKS,
        PLACE_INDEX,
        BASEMAP,
        ;

        fun wire(): String = name.lowercase()

        companion object {
            fun parse(raw: String?): Phase =
                when (raw?.trim()?.lowercase()) {
                    "place_index", "place-index", "index" -> PLACE_INDEX
                    "basemap", "pmtiles" -> BASEMAP
                    else -> PACKS
                }
        }
    }

    data class Job(
        val url: String,
        val filename: String,
        val geofabrikPath: String,
        val phase: Phase = Phase.PACKS,
        /** Absolute pack write root; null → [dataDir] (Tools / internal). */
        val packDirPath: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val running = AtomicBoolean(false)
    private val lastStatus = AtomicReference("")
    private val resuming = AtomicBoolean(false)

    /** Geofabrik path of the region currently in the pipeline (for progress labels). */
    private val activeRegionPath = AtomicReference("")

    /**
     * Last formatted place-index progress line. The shared native Download slot
     * is also used by DEM / pack fetches; keep a sticky copy so Tools still
     * shows indexing % while another writer briefly owns the slot.
     */
    private val lastPlaceIndexLine = AtomicReference("")

    /** Region id currently driving download/index progress (empty when idle). */
    fun activeRegionPath(): String = activeRegionPath.get()

    /** Sticky place-index progress for the Tools footer (may be blank when idle). */
    fun placeIndexProgressLine(): String = IndexingUiCopy.sanitizeProgress(lastPlaceIndexLine.get())

    /**
     * Set [lastStatus] so the line always names the active region (and N-of-M
     * when a long-trip corridor plan is present).
     */
    private fun appStr(
        context: Context,
        id: Int,
        vararg args: Any,
    ): String = if (args.isEmpty()) context.getString(id) else context.getString(id, *args)

    private fun setStatus(
        message: String,
        regionId: String = activeRegionPath.get(),
    ) {
        val id = regionId.trim().trim('/')
        val line =
            if (id.isEmpty()) {
                message
            } else {
                val seq = RegionProgressMessages.sequenceFor(id)
                RegionProgressMessages.annotate(message, id, seq?.first, seq?.second)
            }
        lastStatus.set(line)
        if (isPlaceIndexStatusLine(line)) {
            lastPlaceIndexLine.set(line)
        }
        if (line == "done" ||
            line.startsWith("done ") ||
            line.startsWith("failed") ||
            line == "cancelled"
        ) {
            lastPlaceIndexLine.set("")
        }
        Log.i(TAG, "status: $line")
    }

    private fun rememberPlaceIndexSnapshot() {
        val snap = formattedNativeSnapshot() ?: return
        if (isPlaceIndexStatusLine(snap.first)) {
            lastPlaceIndexLine.set(snap.second)
        }
    }

    /** True for legacy native "Place index" labels and the sanitized UI equivalents. */
    private fun isPlaceIndexStatusLine(line: String): Boolean {
        val lower = line.lowercase()
        return lower.contains("place index") ||
            lower.contains("preparing search") ||
            lower.startsWith("region ready")
    }

    /** Last successful region path (for UI style refresh after full `done`). */
    private val lastCompletedPath = AtomicReference("")

    /** Set when an MWM handoff installed leaves; drained after the queue idles. */
    private val pendingComapsSessionRefresh = AtomicBoolean(false)

    /**
     * Region path that became usable for routing/search (packs + place index)
     * while basemap may still be downloading. Consumed once by the UI.
     */
    private val lastUsablePath = AtomicReference("")

    /**
     * When set, pack/PBF writes go here while job/queue sidecars and place index
     * stay on the [dataDir] passed to [ensureStarted] (internal [NaviAppData]).
     */
    private val packDirOverride = AtomicReference<File?>(null)

    /** When true, [ensureStarted] refuses to drain unless Wi‑Fi/Ethernet. */
    private val requireUnmeteredGate = AtomicBoolean(false)

    fun interface PhaseListener {
        fun onRegionPhase(
            geofabrikPath: String,
            phase: String,
        )
    }

    private val phaseListeners = java.util.concurrent.CopyOnWriteArrayList<PhaseListener>()

    fun addPhaseListener(listener: PhaseListener) {
        phaseListeners.addIfAbsent(listener)
    }

    fun removePhaseListener(listener: PhaseListener) {
        phaseListeners.remove(listener)
    }

    private fun emitPhase(
        path: String,
        phase: String,
    ) {
        for (l in phaseListeners) {
            runCatching { l.onRegionPhase(path, phase) }
        }
    }

    /** Host-test helper: fan-out a synthetic phase to [PhaseListener]s. */
    internal fun emitPhaseForTests(
        path: String,
        phase: String,
    ) {
        emitPhase(path, phase)
    }

    /** Active pack write root (per-job path, override, long-trip prefs, or [dataDir]). */
    internal fun packRoot(dataDir: File): File = packDirOverride.get() ?: dataDir

    private fun resolvePackRoot(
        context: Context?,
        dataDir: File,
        job: Job,
    ): File {
        // Prefer the live long-trip volume selection over a stale job sidecar.
        // After SD became unavailable, jobs were persisted with
        // packDirPath=.../files/long-trip-packs (internal); resuming those must
        // not keep dumping multi-GB packs onto internal once a writable
        // removable volume is selected again.
        if (context != null) {
            val id = LongTripPackStorage.selectedVolumeId(context)
            if (id != NaviStorageVolumes.INTERNAL_ID) {
                val preferred = LongTripPackStorage.packDownloadDir(context)
                val preferredPath = preferred.absolutePath
                val staleInternal =
                    job.packDirPath
                        ?.takeIf { it.isNotBlank() }
                        ?.let { path ->
                            path != preferredPath &&
                                path.contains("/${LongTripPackStorage.PACKS_SUBDIR}") &&
                                !path.contains("/storage/") &&
                                path.contains(dataDir.absolutePath)
                        } == true
                if (staleInternal) {
                    Log.w(
                        TAG,
                        "ignoring stale internal job packDirPath=${job.packDirPath}; " +
                            "using preferred $preferredPath",
                    )
                } else {
                    job.packDirPath
                        ?.takeIf { it.isNotBlank() && it == preferredPath }
                        ?.let { path ->
                            val dir = File(path)
                            if (dir.mkdirs() || dir.isDirectory) return dir
                        }
                }
                return preferred
            }
        }
        job.packDirPath
            ?.takeIf { it.isNotBlank() }
            ?.let { path ->
                val dir = File(path)
                if (dir.mkdirs() || dir.isDirectory) return dir
                Log.w(TAG, "job packDirPath unusable: $path")
            }
        packDirOverride.get()?.let { return it }
        return dataDir
    }

    /**
     * Cancel pending queue entries and clear the active job sidecar. Does **not**
     * delete installed packs or place-index data (long-trip toggle OFF).
     */
    fun cancelPending(dataDir: File) {
        mutex.tryLock().let { locked ->
            try {
                saveQueue(dataDir, emptyList())
                clearJob(dataDir)
                setStatus("cancelled")
                Log.i(TAG, "cancelPending cleared queue+job under ${dataDir.absolutePath}")
            } finally {
                if (locked) mutex.unlock()
            }
        }
        // Best-effort if mutex busy (drain in flight): still wipe files.
        saveQueue(dataDir, emptyList())
        clearJob(dataDir)
    }

    fun isRunning(): Boolean = running.get()

    fun isResuming(): Boolean = resuming.get()

    fun statusLine(): String = IndexingUiCopy.sanitizeProgress(statusLineRaw())

    private fun statusLineRaw(): String {
        if (running.get()) {
            rememberPlaceIndexSnapshot()
            formattedNativeSnapshot()
                ?.takeIf { isPlaceIndexStatusLine(it.first) }
                ?.let { return it.second }
            lastPlaceIndexLine.get().takeIf { it.isNotBlank() }?.let { return it }
        }
        return lastStatus.get()
    }

    fun uiLine(): String = IndexingUiCopy.sanitizeProgress(uiLineRaw())

    private fun uiLineRaw(): String {
        if (!running.get()) return lastStatus.get()
        rememberPlaceIndexSnapshot()
        val native = formattedNativeSnapshot()
        if (native != null && isPlaceIndexStatusLine(native.first)) {
            return native.second
        }
        // Prefer sticky place-index % over a clobbering DEM/pack label while indexing.
        val sticky = lastPlaceIndexLine.get()
        if (sticky.isNotBlank() &&
            (
                isPlaceIndexStatusLine(lastStatus.get()) ||
                    sticky.contains('%')
            )
        ) {
            return sticky
        }
        return native?.second ?: lastStatus.get()
    }

    fun takeLastCompletedPath(): String = lastCompletedPath.getAndSet("")

    fun takeLastUsablePath(): String = lastUsablePath.getAndSet("")

    fun jobFile(dataDir: File): File = File(dataDir, JOB_FILE)

    fun findPartialPbf(dataDir: File): File? =
        dataDir.listFiles()?.firstOrNull {
            it.isFile && it.name.endsWith(".osm.pbf.partial") && it.length() > 0L
        }

    fun loadJob(dataDir: File): Job? {
        val f = jobFile(dataDir)
        if (!f.isFile) return null
        return runCatching {
            val text = f.readText()
            Job(
                url = jsonStringField(text, "url") ?: return null,
                filename = jsonStringField(text, "filename") ?: return null,
                geofabrikPath = jsonStringField(text, "geofabrikPath").orEmpty(),
                phase = Phase.parse(jsonStringField(text, "phase")),
                packDirPath = jsonStringField(text, "packDirPath"),
            )
        }.getOrNull()
    }

    fun writeJob(
        dataDir: File,
        job: Job,
    ) {
        dataDir.mkdirs()
        // Hand-rolled JSON so JVM unit tests do not need org.json mocks.
        jobFile(dataDir).writeText(
            buildString {
                append('{')
                append("\"url\":").append(jsonQuote(job.url)).append(',')
                append("\"filename\":").append(jsonQuote(job.filename)).append(',')
                append("\"geofabrikPath\":").append(jsonQuote(job.geofabrikPath)).append(',')
                append("\"phase\":").append(jsonQuote(job.phase.wire()))
                val pack = job.packDirPath
                if (!pack.isNullOrBlank()) {
                    append(',').append("\"packDirPath\":").append(jsonQuote(pack))
                }
                append('}')
            },
        )
    }

    private fun jsonQuote(s: String): String =
        buildString {
            append('"')
            for (c in s) {
                when (c) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(c)
                }
            }
            append('"')
        }

    private fun jsonStringField(
        json: String,
        key: String,
    ): String? {
        val needle = "\"$key\""
        val keyAt = json.indexOf(needle)
        if (keyAt < 0) return null
        var i = keyAt + needle.length
        while (i < json.length && (json[i] == ' ' || json[i] == '\t' || json[i] == ':')) i++
        if (i >= json.length || json[i] != '"') return null
        i++
        val out = StringBuilder()
        while (i < json.length) {
            val c = json[i++]
            when {
                c == '\\' && i < json.length -> {
                    when (val e = json[i++]) {
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        else -> out.append(e)
                    }
                }
                c == '"' -> return out.toString()
                else -> out.append(c)
            }
        }
        return null
    }

    fun clearJob(dataDir: File) {
        jobFile(dataDir).delete()
    }

    /**
     * Drop [JOB_FILE] / queue entries for [geofabrikPath] so a deleted region
     * cannot resume as a ghost download. Does not cancel an in-flight worker
     * (callers must [DownloadedRegionDelete.blockReason] first).
     */
    fun clearBookkeepingForRegion(
        dataDir: File,
        geofabrikPath: String,
    ) {
        val path = PackRegionAvailability.normalize(geofabrikPath)
        if (path.isEmpty()) return
        val job = loadJob(dataDir)
        if (job != null) {
            val jobPath =
                job.geofabrikPath.ifBlank {
                    RegionCoverage.geofabrikPathForPbfName(job.filename).orEmpty()
                }
            if (PackRegionAvailability.regionIdsMatchForCatalog(jobPath, path)) {
                clearJob(dataDir)
                Log.i(TAG, "cleared region-download.json for $path")
            }
        }
        val queue = loadQueue(dataDir)
        val kept =
            queue.filterNot {
                PackRegionAvailability.regionIdsMatchForCatalog(it.geofabrikPath, path)
            }
        if (kept.size != queue.size) {
            saveQueue(dataDir, kept)
            Log.i(TAG, "removed $path from region-download-queue.json")
        }
    }

    fun partialBytes(
        dataDir: File,
        filename: String,
    ): Long {
        val partial = File(dataDir, "$filename.partial")
        return if (partial.isFile) partial.length() else 0L
    }

    /**
     * Incomplete region work persisted on disk: phase-aware [JOB_FILE], or an
     * orphan `.partial` PBF. Unlike the old PBF-only check, a completed PBF does
     * **not** clear the job while [Phase.PLACE_INDEX] / [Phase.BASEMAP] remain.
     */
    fun discoverPending(dataDir: File): Job? {
        loadJob(dataDir)?.let { job ->
            val path =
                job.geofabrikPath.ifBlank {
                    RegionCoverage.geofabrikPathForPbfName(job.filename).orEmpty()
                }
            if (path.isNotBlank() && !GeofabrikDownloadCatalog.isKnownPackRegionId(path)) {
                Log.e(
                    TAG,
                    "discoverPending: rejecting unknown region id=$path from job file",
                )
                clearJob(dataDir)
                return null
            }
            val advanced = advanceFinishedPhases(dataDir, job.copy(geofabrikPath = path))
            if (advanced == null) {
                clearJob(dataDir)
                return null
            }
            if (advanced.phase != job.phase || advanced.geofabrikPath != job.geofabrikPath) {
                writeJob(dataDir, advanced)
            }
            return advanced
        }
        val partial = findPartialPbf(dataDir) ?: return null
        val filename = partial.name.removeSuffix(".partial")
        val path =
            RegionCoverage
                .geofabrikPathForPbfName(filename)
                ?.trim()
                ?.trim('/')
                ?.takeIf { GeofabrikDownloadCatalog.isKnownPackRegionId(it) }
                ?: return null
        // Extract URL for place-index PBF only; region id must already be a
        // pack-catalog path (navigate-me.duckdns.org), never invented from stem.
        val url =
            runCatching { geofabrikLatestPbfUrl(path) }
                .getOrDefault("")
        return Job(
            url = url,
            filename = filename,
            geofabrikPath = path,
            phase = Phase.PACKS,
        )
    }

    /**
     * If packs are on disk for [preferredPath] but place index / basemap still
     * missing, synthesize a job so launch resume does not require a leftover
     * PBF `.partial` or an intact sidecar from mid-download.
     */
    fun discoverIncompleteForPath(
        dataDir: File,
        preferredPath: String,
    ): Job? {
        discoverPending(dataDir)?.let { return it }
        val path = preferredPath.trim().trim('/')
        if (path.isEmpty()) return null
        if (!PackRegionAvailability.localBakeReady(dataDir, path)) return null
        // A lone manifest (no graph packs / real PBF) must not synthesize resume work —
        // that looked like indexing on cold start with nothing downloaded.
        val hasRealPbf = PackRegionAvailability.resolvePbfForRegion(dataDir, path) != null
        val stem = PackRegionAvailability.localStem(path)
        val hasGraph =
            dataDir.listFiles()?.any { f ->
                f.isFile &&
                    f.length() > 0L &&
                    f.name.startsWith(stem) &&
                    f.name.contains(".navi-graph-") &&
                    f.name.endsWith(".rkyv")
            } == true
        if (!hasRealPbf && !hasGraph) return null
        // Sweden län share the country extract filename (europe/sweden → sweden-latest).
        val extractPath = GeofabrikDownloadCatalog.extractPathForPbf(path)
        val leaf = extractPath.substringAfterLast('/')
        val filename = "$leaf-latest.osm.pbf"
        val indexReady = placeIndexLooksReady(dataDir, path)
        val phase =
            when {
                indexReady -> return null
                // Incomplete in-progress index may resume. Empty stamped regions
                // are missing but must not auto-synthesize a multi-hour PLACE_INDEX.
                placeIndexBuildIncomplete(dataDir, path) -> Phase.PLACE_INDEX
                !PackRegionAvailability.localPmtilesReady(dataDir, path) -> Phase.BASEMAP
                else -> return null
            }
        // Extract URL for place-index PBF; packs come from the pack server.
        val url =
            runCatching { geofabrikLatestPbfUrl(path) }
                .getOrDefault("")
        return Job(
            url = url,
            filename = filename,
            geofabrikPath = path,
            phase = phase,
        )
    }

    /** Drop phases that are already satisfied; null when everything is done.
     *
     * Pipeline order: packs → basemap → place index (place-source on the
     * pack-server path; Geofabrik extract only on local-bake / missing
     * place-source fallback).
     */
    private fun advanceFinishedPhases(
        dataDir: File,
        job: Job,
    ): Job? {
        var phase = job.phase
        val path = job.geofabrikPath.trim().trim('/')
        if (path.isEmpty()) return job
        val packsReady = PackRegionAvailability.localBakeReady(dataDir, path)
        val basemapReady = PackRegionAvailability.localPmtilesReady(dataDir, path)
        val indexReady = placeIndexLooksReady(dataDir, path)
        if (packsReady && basemapReady && indexReady) {
            return null
        }
        if (phase == Phase.PACKS && packsReady) {
            phase =
                when {
                    !basemapReady -> Phase.BASEMAP
                    placeIndexBuildIncomplete(dataDir, path) -> Phase.PLACE_INDEX
                    else -> return null
                }
        }
        if (phase == Phase.BASEMAP && basemapReady) {
            phase =
                if (placeIndexBuildIncomplete(dataDir, path)) {
                    Phase.PLACE_INDEX
                } else {
                    return null
                }
        }
        if (phase == Phase.PLACE_INDEX && indexReady) {
            return null
        }
        return job.copy(phase = phase, geofabrikPath = path)
    }

    /**
     * Cheap readiness check for launch rediscovery — never calls ensurePlaceIndex
     * (that can rebuild for minutes). Prefer a read-only region_id probe; fall
     * back to "any entries exist" when the column is missing (pre-v3 DBs).
     *
     * Also requires [PLACE_INDEX_SCHEMA_VERSION] so classify_named bumps (e.g.
     * named buildings → `kind=building`) trigger an automatic reindex instead
     * of a permanent cache hit on older on-device DBs.
     */
    internal fun placeIndexLooksReady(
        dataDir: File,
        regionId: String,
    ): Boolean {
        val rid = regionId.trim().trim('/')
        if (rid.isEmpty()) return false
        InstalledMaps.region(rid, dataDir)?.let { snap ->
            return snap.placeIndex == InstalledMaps.PlaceIndexState.INTACT ||
                snap.placeIndex == InstalledMaps.PlaceIndexState.LEGACY_INTACT
        }
        return PlaceIndexIntact.isIntact(dataDir, rid)
    }

    /**
     * Must match core `PLACE_INDEX_SCHEMA_VERSION`
     * (v5 = search_doc FTS for alt_name / loc_name).
     */
    internal const val PLACE_INDEX_SCHEMA_VERSION = 6

    internal fun placeIndexSchemaCurrent(dbFile: File): Boolean {
        if (!dbFile.isFile) return false
        return runCatching {
            val v =
                PlaceIndexIntact
                    .readRows(dbFile, "PRAGMA user_version")
                    .firstOrNull()
                    ?.firstOrNull()
                    ?.toIntOrNull() ?: return@runCatching false
            v >= PLACE_INDEX_SCHEMA_VERSION
        }.getOrDefault(false)
    }

    private fun placeIndexHasRowsForRegion(
        dbFile: File,
        rid: String,
    ): Boolean =
        runCatching {
            val byRegion =
                runCatching {
                    PlaceIndexIntact
                        .readRows(dbFile, "SELECT 1 FROM name_entries WHERE region_id = ? LIMIT 1", rid)
                        .isNotEmpty()
                }
            when {
                byRegion.isSuccess -> byRegion.getOrThrow()
                else -> PlaceIndexIntact.readRows(dbFile, "SELECT 1 FROM name_entries LIMIT 1").isNotEmpty()
            }
        }.getOrDefault(false)

    /**
     * False while sqlite_insert_rows is in progress (complete=0). Missing
     * `name_index_build` table (legacy DB) is treated as complete.
     */
    internal fun placeIndexBuildComplete(
        dbFile: File,
        rid: String,
    ): Boolean =
        runCatching {
            val row =
                PlaceIndexIntact
                    .readRows(dbFile, "SELECT complete FROM name_index_build WHERE region_id = ? LIMIT 1", rid)
                    .firstOrNull() ?: return@runCatching true
            (row.firstOrNull()?.toIntOrNull() ?: 0) != 0
        }.getOrDefault(true)

    /**
     * True when `name_index_build` explicitly records complete=0 for [regionId].
     * Missing DB / missing row / legacy DB → false (not an interrupted mid-build).
     */
    internal fun placeIndexBuildIncomplete(
        dataDir: File,
        regionId: String,
    ): Boolean {
        val rid = regionId.trim().trim('/')
        if (rid.isEmpty()) return false
        val dbFile = File(dataDir, "place_index.db")
        if (!dbFile.isFile || dbFile.length() < 100L) return false
        return runCatching {
            val row =
                PlaceIndexIntact
                    .readRows(dbFile, "SELECT complete FROM name_index_build WHERE region_id = ? LIMIT 1", rid)
                    .firstOrNull() ?: return@runCatching false
            (row.firstOrNull()?.toIntOrNull() ?: 0) == 0
        }.getOrDefault(false)
    }

    /**
     * Whether pipeline start should wipe `name_entries` for [regionId].
     * False for PLACE_INDEX resume with an explicit complete=0 build row, and
     * always false for BASEMAP (PMTiles must not un-index a corridor region).
     */
    internal fun shouldClearPlaceRowsOnPipelineStart(
        phase: Phase,
        dataDir: File,
        regionId: String,
    ): Boolean {
        if (phase == Phase.BASEMAP) return false
        if (PlaceIndexIntact.isIntact(dataDir, regionId)) return false
        return !(phase == Phase.PLACE_INDEX && placeIndexBuildIncomplete(dataDir, regionId))
    }

    /**
     * Native download-slot snapshot as (raw label, formatted "label N% (done / tot)").
     * [runCatching] so JVM unit tests without libnavi still compile and run.
     * Labels are annotated with the active region name / N-of-M when missing.
     */
    private fun formattedNativeSnapshot(): Pair<String, String>? {
        val snap = runCatching { downloadProgressSnapshot() }.getOrNull() ?: return null
        if (snap.label.isBlank()) return null
        val region = activeRegionPath.get()
        val seq = RegionProgressMessages.sequenceFor(region)
        val label =
            RegionProgressMessages.annotate(
                snap.label,
                region,
                seq?.first,
                seq?.second,
            )
        val tot = snap.unitsTotal
        val done = snap.unitsDone
        val pct =
            if (tot != null && tot > 0uL) {
                ((done.toDouble() * 100.0) / tot.toDouble()).toInt().coerceIn(0, 100)
            } else {
                null
            }
        val formatted =
            when {
                pct != null && tot != null -> "$label $pct% ($done / $tot)"
                pct != null -> "$label $pct%"
                else -> label
            }
        return label to formatted
    }

    fun ensureStartedFromPending(
        context: Context,
        dataDir: File,
        preferredPath: String = "",
    ) {
        val job =
            discoverPending(dataDir)
                ?: discoverIncompleteForPath(dataDir, preferredPath)
                ?: return
        if (job.geofabrikPath.isNotBlank()) {
            activeRegionPath.set(job.geofabrikPath.trim().trim('/'))
        }
        setStatus(
            when (job.phase) {
                Phase.PACKS ->
                    if (partialBytes(dataDir, job.filename) > 0L) {
                        "Resuming download of ${job.geofabrikPath}…"
                    } else {
                        "Resuming download of ${job.geofabrikPath}…"
                    }
                Phase.PLACE_INDEX -> "Resuming install for ${job.geofabrikPath}…"
                Phase.BASEMAP -> "Resuming basemap for ${job.geofabrikPath}…"
            },
            job.geofabrikPath,
        )
        ensureStarted(
            context,
            dataDir,
            job.url,
            job.filename,
            job.geofabrikPath,
            startPhase = job.phase,
            packDir =
                job.packDirPath?.let { File(it) }
                    ?: LongTripPackStorage.packDownloadDir(context).takeIf {
                        LongTripPackStorage.selectedVolumeId(context) !=
                            NaviStorageVolumes.INTERNAL_ID
                    },
        )
    }

    /**
     * Claim the pipeline slot before any IO coroutine. [isRunning] must be true
     * as soon as this returns so MainActivity cannot start PlaceIndexBackground
     * against the same DB (launch used to set [running] only inside Dispatchers.IO).
     */
    internal fun claimWorker(): Boolean = running.compareAndSet(false, true)

    internal fun releaseWorker() {
        running.set(false)
        resuming.set(false)
    }

    fun ensureStarted(
        context: Context,
        dataDir: File,
        url: String,
        filename: String,
        geofabrikPath: String,
        startPhase: Phase = Phase.PACKS,
        userLat: Double? = null,
        userLon: Double? = null,
        /** Long-trip pack directory; null → write packs into [dataDir]. */
        packDir: File? = null,
        /** When true, apply [NetworkUnmetered] at this real wiring point. */
        requireUnmetered: Boolean = false,
    ) {
        ensureStartedWithNetworkState(
            context = context,
            dataDir = dataDir,
            url = url,
            filename = filename,
            geofabrikPath = geofabrikPath,
            startPhase = startPhase,
            userLat = userLat,
            userLon = userLon,
            packDir = packDir,
            requireUnmetered = requireUnmetered,
            unmeteredNow = NetworkUnmetered.isWifiOrEthernet(context),
        )
    }

    /**
     * Same as [ensureStarted] but with an explicit unmetered reading so host tests
     * can prove the Wi‑Fi/Ethernet gate at this wiring point without a live radio.
     */
    internal fun ensureStartedWithNetworkState(
        context: Context?,
        dataDir: File,
        url: String,
        filename: String,
        geofabrikPath: String,
        startPhase: Phase = Phase.PACKS,
        userLat: Double? = null,
        userLon: Double? = null,
        packDir: File? = null,
        requireUnmetered: Boolean = false,
        unmeteredNow: Boolean,
    ) {
        requireUnmeteredGate.set(requireUnmetered)
        // Never clear an in-flight long-trip pack root with a Tools null packDir.
        if (packDir != null) {
            packDirOverride.set(packDir)
        }
        val packDirPath = packDir?.absolutePath
        if (requireUnmetered && !unmeteredNow) {
            Log.i(TAG, "long-trip gate: not on Wi-Fi/Ethernet; pause enqueue of $geofabrikPath")
            val path = GeofabrikDownloadCatalog.canonicalizePath(geofabrikPath)
            activeRegionPath.set(path)
            val pausedMsg =
                context?.let { appStr(it, R.string.status_paused_waiting_wifi) }
                    ?: "Paused — waiting for Wi-Fi/Ethernet"
            setStatus(pausedMsg, path)
            emitPhase(path, "paused_unmetered")
            // Still record the job on the queue so remount/unmetered resume can drain.
            val job =
                Job(
                    url = url,
                    filename = filename,
                    geofabrikPath = path,
                    phase = startPhase,
                    packDirPath = packDirPath,
                )
            // Synchronous queue write (no claim) so Tools behaviour is unchanged when
            // requireUnmetered=false; long-trip can resume later via ensureStartedFromPending.
            runCatching {
                kotlinx.coroutines.runBlocking {
                    mutex.withLock { enqueueJobLocked(dataDir, job, userLat, userLon) }
                }
            }
            return
        }
        val startDrain = claimWorker()
        scope.launch {
            runCatching {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            }
            val path = GeofabrikDownloadCatalog.canonicalizePath(geofabrikPath)
            val job =
                Job(
                    url = url,
                    filename = filename,
                    geofabrikPath = path,
                    phase = startPhase,
                    packDirPath = packDirPath,
                )
            if (!startDrain) {
                mutex.withLock {
                    enqueueJobLocked(dataDir, job, userLat, userLon)
                }
                Log.i(TAG, "queued behind active download path=$path")
                lastStatus.set(queueStatusLine(dataDir, path))
                emitPhase(path, "queued")
                return@launch
            }
            try {
                mutex.withLock {
                    enqueueJobLocked(dataDir, job, userLat, userLon)
                }
                // Production drain needs a Context; host gate/queue tests never reach here
                // with a null context (they pause or only enqueue behind an active claim).
                val ctx =
                    context
                        ?: run {
                            Log.e(TAG, "ensureStarted drain skipped: null Context")
                            return@launch
                        }
                drainQueue(ctx, dataDir)
            } finally {
                packDirOverride.set(null)
                requireUnmeteredGate.set(false)
                releaseWorker()
            }
        }
    }

    /** True when the long-trip unmetered gate is armed on the active worker. */
    internal fun requireUnmeteredGateArmed(): Boolean = requireUnmeteredGate.get()

    private fun queueStatusLine(
        dataDir: File,
        justQueued: String,
    ): String {
        val n = loadQueue(dataDir).size
        val active = loadJob(dataDir)?.geofabrikPath.orEmpty()
        val queuedName = RegionProgressMessages.regionName(justQueued).ifBlank { justQueued }
        val activeName =
            if (active.isNotBlank()) {
                RegionProgressMessages.regionName(active).ifBlank { active }
            } else {
                ""
            }
        val seq = RegionProgressMessages.sequenceFor(justQueued)
        val base =
            when {
                activeName.isNotBlank() && n > 0 ->
                    "Queued $queuedName (after $activeName; $n waiting)…"
                n > 0 -> "Queued $queuedName ($n waiting)…"
                else -> "Queued $queuedName…"
            }
        return if (seq != null) {
            RegionProgressMessages.annotate(base, justQueued, seq.first, seq.second)
        } else {
            base
        }
    }

    private fun enqueueJobLocked(
        dataDir: File,
        job: Job,
        userLat: Double?,
        userLon: Double?,
    ) {
        val path = job.geofabrikPath.trim().trim('/')
        if (path.isEmpty()) return
        val active = loadJob(dataDir)
        val q = loadQueue(dataDir).toMutableList()
        val alreadyActive =
            active != null &&
                PackRegionAvailability.regionIdsMatchForCatalog(active.geofabrikPath, path)
        val alreadyQueued =
            q.any { PackRegionAvailability.regionIdsMatchForCatalog(it.geofabrikPath, path) }
        if (!alreadyActive && !alreadyQueued) {
            q.add(job)
        }
        val orderedPaths =
            PlaceIndexReady.prioritizePaths(
                q.map { it.geofabrikPath },
                userLat,
                userLon,
            )
        val byPath = q.associateBy { PackRegionAvailability.normalize(it.geofabrikPath) }
        val ordered =
            orderedPaths.mapNotNull { p ->
                byPath[PackRegionAvailability.normalize(p)]
            }
        saveQueue(dataDir, ordered)
        if (userLat != null && userLon != null) {
            saveQueueLocation(dataDir, userLat, userLon)
        }
    }

    private const val QUEUE_LOC_FILE = "region-download-queue-loc.json"

    private fun queueFile(dataDir: File) = File(dataDir, QUEUE_FILE)

    /**
     * Parse [QUEUE_FILE] via [JSONArray]. Dedupes by Geofabrik path (first wins)
     * so a corrupt/legacy file cannot schedule the same region twice.
     */
    internal fun loadQueue(dataDir: File): List<Job> {
        val f = queueFile(dataDir)
        if (!f.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText())
            val jobs = mutableListOf<Job>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url", "")
                val filename = o.optString("filename", "")
                if (url.isBlank() || filename.isBlank()) continue
                jobs.add(
                    Job(
                        url = url,
                        filename = filename,
                        geofabrikPath = o.optString("geofabrikPath", ""),
                        phase = Phase.parse(o.optString("phase").ifBlank { null }),
                        packDirPath =
                            o.optString("packDirPath", "").ifBlank { null },
                    ),
                )
            }
            dedupeQueueJobs(jobs)
        }.getOrDefault(emptyList())
    }

    /** Keep first job per normalized Geofabrik path. */
    internal fun dedupeQueueJobs(jobs: List<Job>): List<Job> {
        val seen = LinkedHashSet<String>()
        val out = ArrayList<Job>(jobs.size)
        for (j in jobs) {
            val key = PackRegionAvailability.normalize(j.geofabrikPath)
            if (key.isEmpty()) continue
            if (!seen.add(key)) continue
            out.add(j.copy(geofabrikPath = key))
        }
        return out
    }

    internal fun saveQueue(
        dataDir: File,
        jobs: List<Job>,
    ) {
        dataDir.mkdirs()
        val deduped = dedupeQueueJobs(jobs)
        if (deduped.isEmpty()) {
            queueFile(dataDir).delete()
            return
        }
        val arr = JSONArray()
        for (j in deduped) {
            arr.put(
                JSONObject()
                    .put("url", j.url)
                    .put("filename", j.filename)
                    .put("geofabrikPath", j.geofabrikPath)
                    .put("phase", j.phase.wire())
                    .also { o ->
                        val p = j.packDirPath
                        if (!p.isNullOrBlank()) o.put("packDirPath", p)
                    },
            )
        }
        queueFile(dataDir).writeText(arr.toString())
    }

    /** Pop the next prioritized queue job (GPS location from [QUEUE_LOC_FILE]). */
    internal fun popQueue(dataDir: File): Job? {
        val q = loadQueue(dataDir).toMutableList()
        if (q.isEmpty()) return null
        val loc = loadQueueLocation(dataDir)
        val orderedPaths =
            PlaceIndexReady.prioritizePaths(
                q.map { it.geofabrikPath },
                loc?.first,
                loc?.second,
            )
        val firstPath = orderedPaths.firstOrNull() ?: return null
        val idx =
            q.indexOfFirst {
                PackRegionAvailability.regionIdsMatchForCatalog(it.geofabrikPath, firstPath)
            }
        if (idx < 0) return null
        val job = q.removeAt(idx)
        saveQueue(dataDir, q)
        return job
    }

    private fun saveQueueLocation(
        dataDir: File,
        lat: Double,
        lon: Double,
    ) {
        File(dataDir, QUEUE_LOC_FILE).writeText("""{"lat":$lat,"lon":$lon}""")
    }

    private fun loadQueueLocation(dataDir: File): Pair<Double, Double>? {
        val f = File(dataDir, QUEUE_LOC_FILE)
        if (!f.isFile) return null
        val text = f.readText()
        val lat =
            Regex(""""lat"\s*:\s*(-?\d+(?:\.\d+)?)""")
                .find(text)
                ?.groupValues
                ?.get(1)
                ?.toDoubleOrNull()
                ?: return null
        val lon =
            Regex(""""lon"\s*:\s*(-?\d+(?:\.\d+)?)""")
                .find(text)
                ?.groupValues
                ?.get(1)
                ?.toDoubleOrNull()
                ?: return null
        return lat to lon
    }

    private suspend fun drainQueue(
        context: Context,
        dataDir: File,
    ) {
        while (true) {
            if (PlaceIndexReady.deferWritesDuringPlan()) {
                setStatus(appStr(context, R.string.status_paused_waiting_plan))
                Log.i(TAG, "drainQueue deferred: route plan in flight")
                break
            }
            if (requireUnmeteredGate.get() && !NetworkUnmetered.isWifiOrEthernet(context)) {
                setStatus(appStr(context, R.string.status_paused_waiting_wifi))
                Log.i(TAG, "drainQueue paused: unmetered gate")
                break
            }
            val next =
                mutex.withLock {
                    popQueue(dataDir)
                        ?: loadJob(dataDir)?.also {
                            // Solo sidecar resume (no queue entry yet).
                        }
                } ?: break
            // Avoid processing the same sidecar twice if it was also queued.
            if (loadJob(dataDir)?.geofabrikPath == next.geofabrikPath) {
                // runOneRegion will rewrite the sidecar.
            }
            runOneRegion(context, dataDir, next)
        }
        refreshComapsSessionIfPending(context)
    }

    /** Re-register CoMaps leaves after MWM installs (once per drain, not per region). */
    private fun refreshComapsSessionIfPending(context: Context) {
        if (!pendingComapsSessionRefresh.compareAndSet(true, false)) return
        val sessionOk =
            runCatching {
                ComapsSessionBootstrap.ensureOpenWithRetry(context, force = true)
            }.getOrDefault(false)
        if (sessionOk) {
            runCatching {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    ComapsDrape.backend?.registerMaps()
                }
            }
            Log.i(TAG, "MWM queue drain: CoMaps session reopened after leaf installs")
        } else {
            // Leave the flag set so a later drain / ensureStarted retries.
            pendingComapsSessionRefresh.set(true)
            Log.w(TAG, "MWM queue drain: CoMaps session reopen failed; will retry")
        }
    }

    private suspend fun runOneRegion(
        context: Context,
        dataDir: File,
        incoming: Job,
    ) {
        val url = incoming.url
        val filename = incoming.filename
        val geofabrikPath = incoming.geofabrikPath.trim().trim('/')
        if (PlaceIndexReady.deferWritesDuringPlan()) {
            Log.i(TAG, "runOneRegion deferred: plan in flight path=$geofabrikPath")
            mutex.withLock {
                enqueueJobLocked(dataDir, incoming, null, null)
            }
            return
        }
        if (geofabrikPath.isNotBlank()) {
            activeRegionPath.set(geofabrikPath)
        }
        var startPhase = incoming.phase
        val packs = resolvePackRoot(context, dataDir, incoming)
        // Keep override aligned for any nested callers still using packRoot().
        packDirOverride.set(packs)
        val already = partialBytes(packs, filename)
        resuming.set(already > 0L || startPhase != Phase.PACKS)
        writeJob(dataDir, incoming.copy(packDirPath = packs.absolutePath))
        // Fresh pack download / complete-index replace: clear stamp + rows.
        // PLACE_INDEX resume with name_index_build.complete=0: stamp only —
        // keep partial name_entries so the next ensurePlaceIndex can finish
        // (full PBF reparse is accepted; discarding rows left regions stuck).
        if (geofabrikPath.isNotBlank() && startPhase != Phase.BASEMAP) {
            if (PlaceIndexReady.deferWritesDuringPlan()) {
                Log.i(TAG, "skip preparePipelineStart during plan path=$geofabrikPath")
                mutex.withLock {
                    enqueueJobLocked(dataDir, incoming, null, null)
                }
                return
            }
            val clearRows =
                shouldClearPlaceRowsOnPipelineStart(startPhase, dataDir, geofabrikPath)
            PlaceIndexReady.preparePipelineStart(
                dataDir,
                geofabrikPath,
                preserveIncompleteRows = !clearRows,
            )
            if (!clearRows) {
                Log.i(
                    TAG,
                    "PLACE_INDEX resume: preserving incomplete name_entries for $geofabrikPath",
                )
            }
        }
        if (lastStatus.get().isBlank() || !lastStatus.get().startsWith("Resuming")) {
            setStatus(
                if (already > 0L || startPhase != Phase.PACKS) {
                    "Resuming download of $geofabrikPath…"
                } else {
                    "Downloading $geofabrikPath… 0%"
                },
            )
        }
        when (startPhase) {
            Phase.PACKS -> emitPhase(geofabrikPath, "downloading")
            Phase.PLACE_INDEX -> emitPhase(geofabrikPath, "indexing")
            Phase.BASEMAP -> {
                // Keep Indexed/Installed; PMTiles is not a pack re-download.
            }
        }
        Log.i(
            TAG,
            "start provision filename=$filename resume_bytes=$already " +
                "path=$geofabrikPath phase=$startPhase packRoot=${packs.absolutePath}",
        )
        LongTripPackStorage.beginPackWrite(packs)
        try {
            runOneRegionPipeline(context, dataDir, packs, url, filename, geofabrikPath, startPhase)
        } catch (e: java.io.IOException) {
            setStatus("failed: ${e.message}")
            Log.e(TAG, "provisionRegionData crashed", e)
            val stems = LongTripPackStorage.handleWriteIoFailure(context, packs, e)
            emitPhase(geofabrikPath, "unavailable:${stems.joinToString(",")}")
        } catch (t: Throwable) {
            setStatus("failed: ${t.message}")
            Log.e(TAG, "provisionRegionData crashed", t)
            if (t.cause is java.io.IOException) {
                val stems = LongTripPackStorage.handleWriteIoFailure(context, packs, t)
                emitPhase(geofabrikPath, "unavailable:${stems.joinToString(",")}")
            } else {
                emitPhase(geofabrikPath, "failed")
            }
        } finally {
            LongTripPackStorage.endPackWrite(packs)
            clearJob(dataDir)
            activeRegionPath.set("")
        }
    }

    private fun runOneRegionPipeline(
        context: Context,
        dataDir: File,
        packDir: File,
        url: String,
        filename: String,
        geofabrikPath: String,
        startPhase: Phase,
    ) {
        val pathForDecision =
            geofabrikPath
                .ifBlank {
                    RegionCoverage.geofabrikPathForPbfName(filename).orEmpty()
                }.trim()
                .trim('/')
        if (pathForDecision.isBlank() ||
            !GeofabrikDownloadCatalog.isKnownPackRegionId(pathForDecision)
        ) {
            Log.e(
                TAG,
                "FAIL: unknown or blank region for pipeline filename=$filename " +
                    "path=$pathForDecision (pass an explicit pack-server region id)",
            )
            setStatus("failed (unknown region)", pathForDecision)
            lastCompletedPath.set(pathForDecision)
            return
        }
        activeRegionPath.set(pathForDecision)
        var phase = startPhase
        if (phase == Phase.PACKS) {
            val checkStarted = System.nanoTime()
            val decideT0 = phaseStart("pipeline.decide_acquisition")
            setStatus(appStr(context, R.string.status_fetching_pack_server))
            persistPhase(dataDir, url, filename, pathForDecision, Phase.PACKS)
            // MWM installs under the app files dir (`…/mwm`), not the long-trip
            // pack volume. When the client flag is on, prefer that root so a
            // retired→MWM handoff lands where CoMaps reads leaves.
            val acquisitionDataDir =
                if (MwmClientBootstrap.isEnabled()) {
                    NaviAppData.resolve(context).absolutePath
                } else {
                    packDir.absolutePath
                }
            val decision =
                runCatching {
                    decideRegionAcquisition(
                        regionId = pathForDecision,
                        packServerBaseUrl = null,
                        dataDir = acquisitionDataDir,
                    )
                }.getOrElse { t ->
                    Log.i(
                        TAG,
                        "pack routing failed soft: ${t.message}; using local convert",
                    )
                    null
                }
            phaseEnd(
                "pipeline.decide_acquisition",
                decideT0,
                "execute_local=${decision?.executeLocalConvert} reason=${decision?.decisionReason}",
            )
            val checkMs = (System.nanoTime() - checkStarted) / 1_000_000L
            if (decision != null) {
                Log.i(
                    TAG,
                    "pack routing source=${decision.source} " +
                        "data_source=${decision.dataSource} " +
                        "execute_local=${decision.executeLocalConvert} " +
                        "decision_reason=${decision.decisionReason} " +
                        "reason=${decision.reason} " +
                        "decide_region_acquisition_ms=$checkMs",
                )
                val mwmHandoff =
                    !decision.executeLocalConvert &&
                        (
                            decision.dataSource == "mwm" ||
                                decision.decisionReason == "mwm_ok"
                        )
                if (mwmHandoff) {
                    val mwmPathT0 = phaseStart("pipeline.mwm_path")
                    setStatus("Installing MWM maps…")
                    if (geofabrikPath.isNotBlank()) {
                        MapHudPrefs.saveGeofabrikPath(context, geofabrikPath)
                    }
                    // CoMaps routing uses installed leaves; no Geofabrik PBF.
                    // Defer session reopen until the download queue drains so
                    // we do not thrash registerMaps between corridor regions
                    // (that raced with MWM catalog HTTP and soft-fell to PBF).
                    pendingComapsSessionRefresh.set(true)
                    // Stamp before InstalledMaps.refresh so syncStampFromIndex can
                    // preserve this id (MWM regions never appear in PBF inventory).
                    PlaceIndexReady.markReady(dataDir, pathForDecision)
                    runCatching { MwmMapDownloader.refreshInstalled(context) }
                    runCatching { InstalledMaps.refresh(context) }
                    emitInstalledForRouting(pathForDecision)
                    // mwm_indexed: CoMaps leaves ready; skip PBF BuildingRoutes.
                    emitPhase(pathForDecision, "mwm_indexed")
                    lastCompletedPath.set(pathForDecision)
                    setStatus("done (MWM maps installed)")
                    phaseEnd("pipeline.mwm_path", mwmPathT0)
                    Log.i(
                        TAG,
                        "MWM handoff finished for $pathForDecision " +
                            "(decision_reason=${decision.decisionReason}); " +
                            "skipped Geofabrik PBF; comaps_session_refresh_pending=true",
                    )
                    return
                }
                if (!decision.executeLocalConvert) {
                    val packPathT0 = phaseStart("pipeline.pack_server_path")
                    setStatus(appStr(context, R.string.status_installing_packs, decision.dataSource))
                    runCatching {
                        bindGeofabrikRegion(
                            dataDir = packDir.absolutePath,
                            geofabrikRegion = pathForDecision,
                            pbfFilename = filename,
                            localSequence = null,
                        )
                    }
                    if (geofabrikPath.isNotBlank()) {
                        MapHudPrefs.saveGeofabrikPath(context, geofabrikPath)
                    }
                    // Pack-server path: do **not** download the full Geofabrik
                    // `{leaf}-latest.osm.pbf` here. Place index prefers the
                    // place-source file under `/packs/<region>/latest/`; the
                    // full extract is fetched only when that file is missing
                    // (inside ensurePlaceIndexForPackRegion). Local-bake /
                    // unreachable / NotPublished still use provisionRegionData
                    // below when executeLocalConvert is true.
                    // Packs alone are enough for the download queue to advance
                    // and for rest/overnight POI packs. Basemap + place-index
                    // continue in the background; long-trip planning waits for
                    // Indexed via LongTripCoordinator.corridorReadyForPlanning.
                    runCatching { InstalledMaps.refresh(context) }
                    emitInstalledForRouting(pathForDecision)
                    handOffBasemapAndPlaceIndex(
                        context = context,
                        dataDir = dataDir,
                        packDir = packDir,
                        filename = filename,
                        regionId = pathForDecision,
                    )
                    lastCompletedPath.set(pathForDecision)
                    setStatus("done (packs installed; preparing in background)")
                    phaseEnd("pipeline.pack_server_path", packPathT0)
                    Log.i(
                        TAG,
                        "pack server install finished for $pathForDecision " +
                            "(skipped full Geofabrik PBF; place-source path); " +
                            "basemap + place index handed off",
                    )
                    return
                }
            }
        }

        if (phase == Phase.PLACE_INDEX || phase == Phase.BASEMAP) {
            // Resume mid-pipeline. New order: basemap before place index.
            if (phase == Phase.BASEMAP) {
                persistPhase(dataDir, url, filename, pathForDecision, Phase.BASEMAP)
                if (pathForDecision.isNotBlank()) {
                    val basemapOk =
                        downloadBasemapPmtiles(context, dataDir, pathForDecision)
                    if (!basemapOk) {
                        lastCompletedPath.set(pathForDecision)
                        setStatus("done (basemap failed)")
                        return
                    }
                }
                phase = Phase.PLACE_INDEX
                persistPhase(dataDir, url, filename, pathForDecision, phase)
            }
            if (phase == Phase.PLACE_INDEX) {
                persistPhase(dataDir, url, filename, pathForDecision, Phase.PLACE_INDEX)
                val packsReady =
                    PackRegionAvailability.localBakeReady(packDir, pathForDecision) &&
                        pathForDecision.isNotBlank()
                val ok =
                    if (packsReady) {
                        // Pack-server installs: place-source first; Geofabrik
                        // extract only when place-source is missing.
                        runPlaceIndexForPackRegion(dataDir, packDir, pathForDecision)
                    } else {
                        runPlaceIndexLocal(dataDir, packDir, filename, pathForDecision)
                    }
                if (!ok) {
                    setStatus("done (search data failed)")
                    lastCompletedPath.set(pathForDecision)
                    return
                }
                PlaceIndexReady.markReady(dataDir, pathForDecision)
                markUsable(pathForDecision)
                // Local-bake resume: place index is done; convert is non-blocking.
                val resumePbf = File(packDir, filename)
                if (resumePbf.isFile &&
                    resumePbf.length() >= MIN_PBF_BYTES &&
                    PackRegionAvailability.localBakeReady(packDir, pathForDecision)
                ) {
                    val elev = File(dataDir, "elevation").takeIf { it.isDirectory }
                    IndexedMapsBackground.ensureStarted(
                        resumePbf,
                        dataDir,
                        elev,
                        pathForDecision.ifBlank { null },
                    )
                    Log.i(
                        TAG,
                        "local-bake place index ready (resume); convert handed to " +
                            "IndexedMapsBackground for $pathForDecision",
                    )
                }
                lastCompletedPath.set(pathForDecision)
                setStatus("done")
                return
            }
        }

        setStatus(
            if (resuming.get()) "Resuming download…" else "Downloading region… 0%",
        )
        persistPhase(dataDir, url, filename, pathForDecision, Phase.PACKS)
        val report =
            provisionRegionData(
                dataDir = packDir.absolutePath,
                pbfUrl = url,
                pbfFilename = filename,
                elevationTarUrl = null,
            )
        Log.i(TAG, "finished: ${report.take(240)}")
        if (report.contains("PASS")) {
            if (geofabrikPath.isNotBlank()) {
                MapHudPrefs.saveGeofabrikPath(context, geofabrikPath)
                runCatching {
                    bindGeofabrikRegion(
                        dataDir = packDir.absolutePath,
                        geofabrikRegion = geofabrikPath,
                        pbfFilename = filename,
                        localSequence = null,
                    )
                }
            }
            val basemapPath = geofabrikPath.ifBlank { pathForDecision }
            // All network downloads for this region before any index/convert work.
            if (basemapPath.isNotBlank()) {
                persistPhase(dataDir, url, filename, basemapPath, Phase.BASEMAP)
                if (!downloadBasemapPmtiles(context, dataDir, basemapPath)) {
                    lastCompletedPath.set(basemapPath)
                    setStatus("done (basemap failed)")
                    return
                }
            }
            val pbf = File(packDir, filename)
            if (pbf.isFile && pbf.length() >= MIN_PBF_BYTES) {
                // Place index only needs the OSM extract — do not wait on a
                // multi-hour local convert (same readiness as pack-server path).
                persistPhase(dataDir, url, filename, basemapPath, Phase.PLACE_INDEX)
                if (!runPlaceIndexLocal(dataDir, packDir, filename, basemapPath)) {
                    setStatus("done (search data failed)")
                    lastCompletedPath.set(basemapPath)
                    return
                }
                if (basemapPath.isNotBlank()) {
                    PlaceIndexReady.markReady(dataDir, basemapPath)
                    markUsable(basemapPath)
                }
                // Hand convert to IndexedMapsBackground (Convert progress slot) so
                // the region queue can proceed to the next download.
                val elev = File(dataDir, "elevation").takeIf { it.isDirectory }
                IndexedMapsBackground.ensureStarted(
                    pbf,
                    dataDir,
                    elev,
                    geofabrikPath.ifBlank { basemapPath }.ifBlank { null },
                )
                Log.i(
                    TAG,
                    "local-bake place index ready; convert handed to IndexedMapsBackground " +
                        "for ${geofabrikPath.ifBlank { basemapPath }}",
                )
            }
            lastCompletedPath.set(basemapPath)
            setStatus("done")
        } else {
            setStatus("failed")
        }
    }

    private fun persistPhase(
        dataDir: File,
        url: String,
        filename: String,
        geofabrikPath: String,
        phase: Phase,
    ) {
        writeJob(
            dataDir,
            Job(
                url = url,
                filename = filename,
                geofabrikPath = geofabrikPath,
                phase = phase,
                packDirPath = packDirOverride.get()?.absolutePath,
            ),
        )
    }

    private fun emitInstalledForRouting(path: String) {
        val trimmed = path.trim().trim('/')
        if (trimmed.isEmpty()) return
        emitPhase(trimmed, "installed")
        lastUsablePath.set(trimmed)
        setStatus("Packs installed — region ready for routing")
        Log.i(TAG, "region installed for routing path=$trimmed")
        runCatching {
            // Skeletons wait until place index finishes (download → index →
            // skeletons). Ferry sidecars also wait on that gate inside IdlePackJobs.
            IdlePackJobs.onInstalledMapsChanged()
            IdlePackJobs.onAppIdle()
        }
    }

    /**
     * After a real Geofabrik extract lands (possibly under the country stem for
     * Sweden län), delete the pack-server 16 KiB `{leaf}-latest.osm.pbf` stub
     * when it is not the extract filename itself.
     */
    internal fun scrubPackServerLeafStub(
        packDir: File,
        geofabrikPath: String,
        extractFilename: String,
    ) {
        val leafName = "${PackRegionAvailability.localStem(geofabrikPath)}.osm.pbf"
        if (leafName.equals(extractFilename, ignoreCase = true)) return
        val stub = File(packDir, leafName)
        if (!stub.isFile) return
        if (stub.length() >= MIN_PBF_BYTES) return
        if (stub.delete()) {
            Log.i(TAG, "removed pack-server stub PBF ${stub.name} after real extract $extractFilename")
        }
    }

    /**
     * After pack-server packs are Ready, finish basemap + place index without
     * holding the region download queue (next corridor leaf may download).
     * Place index uses the place-source file when listed; full Geofabrik PBF
     * only if that file is missing. Does not touch [JOB_FILE] — the download
     * worker clears that sidecar.
     */
    private fun handOffBasemapAndPlaceIndex(
        context: Context,
        dataDir: File,
        packDir: File,
        @Suppress("UNUSED_PARAMETER") filename: String,
        regionId: String,
    ) {
        val rid = regionId.trim().trim('/')
        if (rid.isEmpty()) return
        scope.launch {
            runCatching {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            }
            val basemapOk =
                runCatching {
                    downloadBasemapPmtiles(context, dataDir, rid)
                }.getOrDefault(false)
            if (!basemapOk) {
                Log.w(TAG, "background basemap failed for $rid")
            }
            val placeOk =
                runCatching {
                    runPlaceIndexForPackRegion(dataDir, packDir, rid)
                }.getOrDefault(false)
            if (placeOk) {
                PlaceIndexReady.markReady(dataDir, rid)
                markUsable(rid)
                Log.i(TAG, "background place index ready for $rid")
            } else {
                Log.w(TAG, "background place index failed for $rid")
            }
        }
    }

    /**
     * Pack-server place index: place-source under `/packs/<region>/latest/`
     * when listed (`index_source=place-source`); otherwise Geofabrik extract
     * fallback inside native [ensurePlaceIndexForPackRegion].
     */
    private fun runPlaceIndexForPackRegion(
        indexDataDir: File,
        packDir: File,
        regionId: String,
    ): Boolean {
        val rid = regionId.trim().trim('/')
        if (PlaceIndexReady.deferWritesDuringPlan()) {
            Log.i(TAG, "skip ensurePlaceIndexForPackRegion during plan region=$rid")
            return false
        }
        if (rid.isEmpty() || !GeofabrikDownloadCatalog.isKnownPackRegionId(rid)) {
            Log.e(
                TAG,
                "FAIL: refusing place index under unknown region_id=$rid",
            )
            setStatus("failed (unknown region)")
            return false
        }
        val placeDir =
            if (packDir.name == LongTripPackStorage.PACKS_SUBDIR) {
                packDir.parentFile ?: indexDataDir
            } else {
                indexDataDir
            }
        if (!NaviStorageVolumes.probeWritable(placeDir)) {
            Log.e(
                TAG,
                "FAIL: place index unavailable on pack volume dir=${placeDir.absolutePath} " +
                    "(not building elsewhere)",
            )
            setStatus("search data unavailable on pack volume")
            return false
        }
        emitPhase(rid, "indexing")
        setStatus("Preparing search… 0% (0 / 6)")
        if (PlaceIndexIntact.isIntact(placeDir, rid)) {
            Log.i(TAG, "place-index gate: $rid intact — skip rebuild")
            setStatus("Region ready 100% (6 / 6)")
            emitPhase(rid, "indexed")
            PlaceIndexReady.markReady(placeDir, rid)
            InstalledMaps.refreshFromDirs(
                indexDataDir,
                listOf(NaviStorageVolumes.INTERNAL_ID to packDir),
                placeIndexDir = placeDir,
                placeIndexLocationLine =
                    "place_index vol=pack-dir path=${File(placeDir, "place_index.db").absolutePath}",
            )
            CorridorSkeletonBackground.ensureAfterPlaceIndex(packDir, rid)
            return true
        }
        val placeReport =
            runCatching {
                ensurePlaceIndexForPackRegion(
                    packDir.absolutePath,
                    File(placeDir, "place_index.db").absolutePath,
                    rid,
                )
            }.getOrElse { t ->
                Log.e(TAG, "ensurePlaceIndexForPackRegion crashed", t)
                "FAIL: ${t.message}\n"
            }
        Log.i(TAG, "pack-region place index: ${placeReport.take(400)}")
        if (placeReport.contains("PAUSED") || placeReport.contains("action=paused")) {
            Log.i(TAG, "place index paused for plan region=$rid")
            return false
        }
        if (placeReport.contains("PASS")) {
            setStatus("Region ready 100% (6 / 6)")
            emitPhase(rid, "indexed")
            PlaceIndexReady.markReady(placeDir, rid)
            InstalledMaps.refreshFromDirs(
                indexDataDir,
                listOf(NaviStorageVolumes.INTERNAL_ID to packDir),
                placeIndexDir = placeDir,
                placeIndexLocationLine =
                    "place_index vol=pack-dir path=${File(placeDir, "place_index.db").absolutePath}",
            )
            CorridorSkeletonBackground.ensureAfterPlaceIndex(packDir, rid)
        }
        return placeReport.contains("PASS")
    }

    private fun markUsable(path: String) {
        val trimmed = path.trim().trim('/')
        if (trimmed.isEmpty()) return
        lastUsablePath.set(trimmed)
        setStatus("$USABLE_STATUS_PREFIX — region ready for routing and search")
        Log.i(TAG, "region usable for routing/search path=$trimmed")
        // No install-time ferry sidecar (lazy on plan corridor miss).
    }

    private fun runPlaceIndexLocal(
        indexDataDir: File,
        pbfDir: File,
        filename: String,
        regionId: String,
    ): Boolean {
        val pbf = File(pbfDir, filename)
        if (!pbf.isFile || pbf.length() < MIN_PBF_BYTES) return false
        val rid = regionId.trim().trim('/')
        if (PlaceIndexReady.deferWritesDuringPlan()) {
            Log.i(TAG, "skip ensurePlaceIndex during plan region=$rid")
            return false
        }
        if (rid.isEmpty() || !GeofabrikDownloadCatalog.isKnownPackRegionId(rid)) {
            Log.e(
                TAG,
                "FAIL: refusing place index under unknown region_id=$rid pbf=${pbf.name}",
            )
            setStatus("failed (unknown region)")
            return false
        }
        // Place index lives on the pack volume (parent of long-trip-packs).
        // Do not fall back to internal when that volume is unwritable.
        val placeDir =
            if (pbfDir.name == LongTripPackStorage.PACKS_SUBDIR) {
                pbfDir.parentFile ?: indexDataDir
            } else {
                indexDataDir
            }
        if (!NaviStorageVolumes.probeWritable(placeDir)) {
            Log.e(
                TAG,
                "FAIL: place index unavailable on pack volume dir=${placeDir.absolutePath} " +
                    "(not building elsewhere)",
            )
            setStatus("search data unavailable on pack volume")
            return false
        }
        Log.i(
            TAG,
            "local-bake pbf resolved region_id=$rid pbf=${pbf.absolutePath} expected_prefix=$rid " +
                "place_index_dir=${placeDir.absolutePath}",
        )
        if (!PackRegionAvailability.pbfMatchesRegionForPlaceIndex(pbf, rid)) {
            Log.e(
                TAG,
                "FAIL: PBF/region mismatch for place index region_id=$rid pbf=${pbf.name} " +
                    "expected_stem=${PackRegionAvailability.localStem(rid)} — " +
                    OfflineIndexGate.CANNOT_INDEX_YET,
            )
            setStatus(OfflineIndexGate.CANNOT_INDEX_YET)
            return false
        }
        val installed =
            PackRegionAvailability.installedPackRegionIds(
                InstalledMaps
                    .current()
                    ?.regions
                    ?.values
                    .orEmpty(),
            ) + PackRegionAvailability.normalize(rid)
        if (!PackRegionAvailability.mayIndexRegion(rid, pbf, installed, true)) {
            Log.e(TAG, "FAIL: refusing place index region=$rid (not own source / not an installed pack)")
            setStatus("failed (not own source)")
            return false
        }
        emitPhase(rid, "indexing")
        setStatus("Preparing search… 0% (0 / 6)")
        if (PlaceIndexIntact.isIntact(placeDir, rid)) {
            Log.i(TAG, "place-index gate: $rid intact — skip rebuild")
            setStatus("Region ready 100% (6 / 6)")
            emitPhase(rid, "indexed")
            PlaceIndexReady.markReady(placeDir, rid)
            InstalledMaps.refreshFromDirs(
                indexDataDir,
                listOf(NaviStorageVolumes.INTERNAL_ID to pbfDir),
                placeIndexDir = placeDir,
                placeIndexLocationLine =
                    "place_index vol=pack-dir path=${File(placeDir, "place_index.db").absolutePath}",
            )
            CorridorSkeletonBackground.ensureAfterPlaceIndex(pbfDir, rid)
            return true
        }
        // Native `ensure_place_index` single-flights discard/open/load so a
        // concurrent PlaceIndexBackground caller waits then cache-hits
        // (PLACE_INDEX_BUILD_LOCK in core).
        val placeReport =
            runCatching {
                ensurePlaceIndex(
                    pbf.absolutePath,
                    File(placeDir, "place_index.db").absolutePath,
                    rid,
                )
            }.getOrElse { t ->
                Log.e(TAG, "ensurePlaceIndex crashed", t)
                "FAIL: ${t.message}\n"
            }
        Log.i(TAG, "local-bake place index: ${placeReport.take(400)}")
        if (placeReport.contains("PASS")) {
            setStatus("Region ready 100% (6 / 6)")
            emitPhase(rid, "indexed")
            PlaceIndexReady.markReady(placeDir, rid)
            InstalledMaps.refreshFromDirs(
                indexDataDir,
                listOf(NaviStorageVolumes.INTERNAL_ID to pbfDir),
                placeIndexDir = placeDir,
                placeIndexLocationLine =
                    "place_index vol=pack-dir path=${File(placeDir, "place_index.db").absolutePath}",
            )
            CorridorSkeletonBackground.ensureAfterPlaceIndex(pbfDir, rid)
        }
        return placeReport.contains("PASS")
    }

    /**
     * Range-extract Protomaps basemap for [geofabrikPath]. Returns false on
     * queue/run failure. Skips the network extract when the file already exists.
     */
    private fun downloadBasemapPmtiles(
        context: Context,
        dataDir: File,
        geofabrikPath: String,
    ): Boolean {
        val path = geofabrikPath.trim().trim('/')
        if (path.isEmpty()) return false
        if (PackRegionAvailability.localPmtilesReady(dataDir, path)) {
            val key = PackRegionAvailability.geofabrikPathToRegionKey(path)
            MapHudPrefs.rememberDownloadedPmtilesRegion(context, key)
            Log.i(TAG, "basemap already present for $path ($key)")
            return true
        }
        setStatus(appStr(context, R.string.download_basemap_pmtiles))
        Log.i(TAG, "starting PMTiles extract for $path")
        val job =
            runCatching {
                pmtilesQueueRegion(dataDir.absolutePath, path, null)
            }.getOrElse { t ->
                Log.e(TAG, "pmtilesQueueRegion failed", t)
                return false
            }
        if (job.id.isBlank() || job.status.startsWith("failed")) {
            Log.e(TAG, "pmtiles queue failed: ${job.status}")
            return false
        }
        val done =
            runCatching {
                pmtilesRunJob(dataDir.absolutePath, job.id)
            }.getOrElse { t ->
                Log.e(TAG, "pmtilesRunJob crashed", t)
                return false
            }
        if (done.status != "completed") {
            Log.e(TAG, "pmtiles job not completed: ${done.status} path=${done.localPath}")
            return false
        }
        val key =
            done.regionKey.ifBlank {
                PackRegionAvailability.geofabrikPathToRegionKey(path)
            }
        MapHudPrefs.rememberDownloadedPmtilesRegion(context, key)
        Log.i(TAG, "basemap ready region_key=$key path=${done.localPath}")
        return true
    }
}
