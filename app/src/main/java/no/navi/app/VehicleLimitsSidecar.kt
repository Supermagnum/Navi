package no.navi.app

import com.github.luben.zstd.ZstdInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Reads the VL01 coverage header from `{leaf}.navi-sidecar.v1.zst`.
 *
 * Catalog snapshots may omit `vehicle_limits_coverage` even when the sidecar
 * already carries a match rate. The planner uses this fallback so a leaf with
 * a usable sidecar is not reported as partly covered.
 */
object VehicleLimitsSidecar {
    private const val MAGIC = "NVSC"
    private const val FORMAT_VERSION = 1
    private const val SECTION = "vehicle_limits"
    private const val VL01 = "VL01"
    private const val MAX_LOGICAL_BYTES = 64L * 1024L * 1024L
    const val FILE_SUFFIX = ".navi-sidecar.v1.zst"

    data class Coverage(
        val matchRate: Double,
        val mapRelease: String?,
        val taggedWays: Int,
        val matchedWays: Int,
    )

    fun coverageFromFile(sidecar: File): Coverage? {
        if (!sidecar.isFile) return null
        val logical = zstdDecompress(sidecar.readBytes()) ?: return null
        return coverageFromLogical(logical)
    }

    internal fun coverageFromLogical(logical: ByteArray): Coverage? {
        if (logical.size < 8 || logical.decodeAscii(0, 4) != MAGIC) return null
        val version = u32(logical, 4) ?: return null
        if (version != FORMAT_VERSION) return null
        var off = 8
        off = skipU16String(logical, off) ?: return null
        off = skipU16String(logical, off) ?: return null
        if (off + 32 + 8 + 4 > logical.size) return null
        off += 32 + 8
        val sectionCount = u32(logical, off) ?: return null
        off += 4
        if (sectionCount < 0 || sectionCount > 256) return null

        data class Section(
            val name: String,
            val uncompressed: Long,
            val compressed: Long,
            val sha256: ByteArray,
            val offset: Long,
        )
        val sections = ArrayList<Section>(sectionCount)
        repeat(sectionCount) {
            val nameLen = u16(logical, off) ?: return null
            off += 2
            if (off + nameLen + 8 + 8 + 32 + 8 > logical.size) return null
            val name =
                runCatching {
                    String(logical, off, nameLen, StandardCharsets.UTF_8)
                }.getOrElse {
                    return null
                }
            off += nameLen
            val uncompressed = u64(logical, off) ?: return null
            off += 8
            val compressed = u64(logical, off) ?: return null
            off += 8
            val sha = logical.copyOfRange(off, off + 32)
            off += 32
            val payloadOff = u64(logical, off) ?: return null
            off += 8
            sections.add(Section(name, uncompressed, compressed, sha, payloadOff))
        }
        val section = sections.find { it.name == SECTION } ?: return null
        val body =
            sectionBody(
                logical,
                off,
                section.offset,
                section.compressed,
                section.uncompressed,
                section.sha256,
            ) ?: return null
        return parseVl01(body)
    }

    internal fun parseVl01(body: ByteArray): Coverage? {
        if (body.size < 24 || body.decodeAscii(0, 4) != VL01) return null
        val tagged = u32(body, 4) ?: return null
        val matched = u32(body, 8) ?: return null
        val milli = u32(body, 12) ?: return null
        var off = 24
        val dateLen = u16(body, off) ?: return null
        off += 2 + dateLen
        if (off > body.size) return null
        val releaseLen = u16(body, off) ?: return null
        off += 2
        if (off + releaseLen > body.size) return null
        val release =
            if (releaseLen == 0) {
                null
            } else {
                String(body, off, releaseLen, StandardCharsets.UTF_8).ifBlank { null }
            }
        return Coverage(
            matchRate = milli / 1000.0,
            mapRelease = release,
            taggedWays = tagged,
            matchedWays = matched,
        )
    }

    private fun sectionBody(
        logical: ByteArray,
        payloadStart: Int,
        offset: Long,
        compressed: Long,
        uncompressed: Long,
        sha256: ByteArray,
    ): ByteArray? {
        if (offset < 0 || compressed < 0 || uncompressed < 0) return null
        if (compressed > MAX_LOGICAL_BYTES || uncompressed > MAX_LOGICAL_BYTES) return null
        val start = payloadStart.toLong() + offset
        val end = start + compressed
        if (start > logical.size || end > logical.size || start > Int.MAX_VALUE || end > Int.MAX_VALUE) {
            return null
        }
        val frame = logical.copyOfRange(start.toInt(), end.toInt())
        val raw = zstdDecompress(frame) ?: return null
        if (raw.size.toLong() != uncompressed) return null
        val got = MessageDigest.getInstance("SHA-256").digest(raw)
        if (!got.contentEquals(sha256)) return null
        return raw
    }

    private fun zstdDecompress(src: ByteArray): ByteArray? {
        if (src.isEmpty()) return null
        return try {
            ByteArrayInputStream(src).use { raw ->
                ZstdInputStream(raw).use { zin ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = zin.read(buf)
                        if (n < 0) break
                        if (out.size() + n > MAX_LOGICAL_BYTES) return null
                        if (n > 0) out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun skipU16String(
        b: ByteArray,
        off: Int,
    ): Int? {
        val n = u16(b, off) ?: return null
        val next = off + 2 + n
        return if (next <= b.size) next else null
    }

    private fun u16(
        b: ByteArray,
        off: Int,
    ): Int? {
        if (off + 2 > b.size) return null
        return (b[off].toInt() and 0xff) or ((b[off + 1].toInt() and 0xff) shl 8)
    }

    private fun u32(
        b: ByteArray,
        off: Int,
    ): Int? {
        if (off + 4 > b.size) return null
        return (b[off].toInt() and 0xff) or
            ((b[off + 1].toInt() and 0xff) shl 8) or
            ((b[off + 2].toInt() and 0xff) shl 16) or
            ((b[off + 3].toInt() and 0xff) shl 24)
    }

    private fun u64(
        b: ByteArray,
        off: Int,
    ): Long? {
        if (off + 8 > b.size) return null
        var v = 0L
        for (s in 0 until 8) {
            v = v or ((b[off + s].toLong() and 0xff) shl (8 * s))
        }
        return v
    }

    private fun ByteArray.decodeAscii(
        off: Int,
        len: Int,
    ): String? {
        if (off + len > size) return null
        return String(this, off, len, StandardCharsets.US_ASCII)
    }
}
