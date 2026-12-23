package no.navi.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VehicleLimitsSidecarTest {
    @Test
    fun norwaySwedenGermanySidecarsExposeDifferentLimitMixes() {
        val norway = coverage("Norway_Hedmark.navi-sidecar.v1.zst")
        val sweden = coverage("Sweden_Sodra_Gotaland.navi-sidecar.v1.zst")
        val germany = coverage("Germany_Wesel.navi-sidecar.v1.zst")
        assertTrue(norway.matchRate >= 0.90)
        assertTrue(sweden.matchRate >= 0.90)
        assertTrue(germany.matchRate >= 0.90)
        assertEquals("261213", norway.mapRelease)
        assertEquals("261213", sweden.mapRelease)
        assertEquals("261213", germany.mapRelease)
        assertTrue(norway.taggedWays > 0)
        assertTrue(sweden.taggedWays > 0)
        assertTrue(germany.taggedWays > 0)
    }

    @Test
    fun sidecarFallbackFillsMissingCatalogCoverage() {
        val root = File(System.getProperty("java.io.tmpdir"), "vl-coverage-" + System.nanoTime())
        root.mkdirs()
        File(root, "mwm").mkdirs()
        File(root, "mwm/active.json").writeText("""{"version":"261213"}""")
        val release = File(root, "mwm/releases/261213").apply { mkdirs() }
        File(release, "catalog.json").writeText(
            """{"version":"261213","leaves":[{"id":"Norway_Hedmark"},{"id":"Sweden_Sodra Gotaland"},{"id":"Germany_Wesel"}]}""",
        )
        val sidecars = File(release, "sidecars").apply { mkdirs() }
        File(sidecars, "Norway_Hedmark.navi-sidecar.v1.zst")
            .writeBytes(res("Norway_Hedmark.navi-sidecar.v1.zst"))
        File(sidecars, "Sweden_Sodra Gotaland.navi-sidecar.v1.zst")
            .writeBytes(res("Sweden_Sodra_Gotaland.navi-sidecar.v1.zst"))
        File(sidecars, "Germany_Wesel.navi-sidecar.v1.zst")
            .writeBytes(res("Germany_Wesel.navi-sidecar.v1.zst"))

        val norway = VehicleLimitsCoverageStore.leafCoverage(root, "Norway_Hedmark")
        val sweden = VehicleLimitsCoverageStore.leafCoverage(root, "Sweden_Sodra Gotaland")
        val germany = VehicleLimitsCoverageStore.leafCoverage(root, "Germany_Wesel")
        assertNotNull(norway?.matchRate)
        assertNotNull(sweden?.matchRate)
        assertNotNull(germany?.matchRate)
        assertTrue(norway!!.matchRate!! >= 0.90)
        assertTrue(sweden!!.matchRate!! >= 0.90)
        assertTrue(germany!!.matchRate!! >= 0.90)
    }

    private fun coverage(name: String): VehicleLimitsSidecar.Coverage {
        val parsed = VehicleLimitsSidecar.coverageFromFile(writeTemp(name))
        assertNotNull(parsed)
        return parsed!!
    }

    private fun writeTemp(name: String): File {
        val file = File.createTempFile("vl-", ".zst")
        file.writeBytes(res(name))
        file.deleteOnExit()
        return file
    }

    private fun res(name: String): ByteArray {
        val stream =
            checkNotNull(javaClass.classLoader).getResourceAsStream("vehicle-limits/$name")
                ?: error("missing fixture $name")
        return stream.use { it.readBytes() }
    }
}
