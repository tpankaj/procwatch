package app.procwatch.core

import app.procwatch.core.parse.BatteryStatsParser
import app.procwatch.core.parse.MeminfoParser
import app.procwatch.core.parse.ProcStatsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DumpsysParsersTest {
    private fun fixture(name: String) = javaClass.getResource("/fixtures/$name")!!.readText()

    @Test fun meminfoPssByProcessSkipsRssSection() {
        val m = MeminfoParser.parsePssByProcess(fixture("meminfo.txt"))
        assertEquals(4, m.size)
        assertEquals(425_520L, m[1523])
        assertEquals(198_331L, m[2011])
        assertEquals(12_345L, m[789])
    }

    @Test fun meminfoRamSummary() {
        val r = MeminfoParser.parseRamSummary(fixture("meminfo.txt"))!!
        assertEquals(15_509_220L, r.totalKb)
        assertEquals(2_328_236L, r.cachedPssKb)
        assertEquals(645_152L, r.cachedKernelKb)
        assertEquals(241_516L, r.freeKb)
        assertEquals(9_147_844L, r.usedPssKb)
        assertEquals(1_719_080L, r.kernelKb)
        assertEquals(1_063_812L, r.lostKb)
        assertEquals(1_104_820L, r.zramPhysicalKb)
        assertEquals(512_876L, r.gpuKb)
    }

    @Test fun meminfoRamSummaryOlderFormatWithoutGpu() {
        val text = """
            Total RAM: 3,500,000K (status moderate)
             Free RAM: 1,000,000K (500,000K cached pss + 300,000K cached kernel + 200,000K free)
             Used RAM: 2,000,000K (1,600,000K used pss + 400,000K kernel)
             Lost RAM: -12,000K
                 ZRAM: 50,000K physical used for 150,000K in swap (1,000,000K total swap)
        """.trimIndent()
        val r = MeminfoParser.parseRamSummary(text)!!
        assertEquals(500_000L, r.cachedPssKb)
        assertEquals(400_000L, r.kernelKb)
        assertEquals(0L, r.lostKb)
        assertNull(r.gpuKb)
        assertNull(MeminfoParser.parseRamSummary("nothing here"))
    }

    @Test fun meminfoAppSummary() {
        val b = MeminfoParser.parseAppSummary(fixture("meminfo_pid.txt"))!!
        assertEquals(32_000L, b.javaHeapKb)
        assertEquals(44_900L, b.nativeHeapKb)
        assertEquals(40_000L, b.codeKb)
        assertEquals(1_500L, b.stackKb)
        assertEquals(25_000L, b.graphicsKb)
        assertEquals(8_000L, b.privateOtherKb)
        assertEquals(28_600L, b.systemKb)
        assertEquals(180_000L, b.totalPssKb)
        assertEquals(500L, b.totalSwapPssKb)
        assertNull(MeminfoParser.parseAppSummary("No process found for: 99999"))
    }

    @Test fun batteryStatsCpuSinceCharge() {
        val r = BatteryStatsParser.parse(fixture("batterystats.txt"))
        assertEquals(1_707_000_000_000L, r.sinceEpochMs)
        assertEquals(150_000L, r.perUid[10123]!!.totalMs) // "u" (since unplugged) row is ignored
        assertEquals(5_400_000L, r.perUid[1000]!!.totalMs)
        assertEquals(listOf("android", "com.android.settings"), r.uidPackages[1000])
        assertEquals(3, r.perUid.size)
    }

    @Test fun procStatsPerPackage() {
        val r = ProcStatsParser.parse(fixture("procstats.txt"))
        assertEquals(24, r.hours)
        val byPkg = r.apps.associateBy { it.packageName }
        assertEquals(setOf("com.google.android.gms", "com.instagram.android", "com.android.settings"), byPkg.keys)

        val gms = byPkg.getValue("com.google.android.gms")
        assertEquals(2, gms.processes.size) // the service entry is not a process
        assertEquals(100.0, gms.runPercent, 0.0)
        assertEquals(1.5, gms.topPercent, 0.0)
        // 110 MB * 100% + 60 MB * 50%
        assertEquals((110 + 30) * 1024L, gms.avgPssKb)
        assertEquals((131 + 80) * 1024L, gms.peakPssKb)

        val ig = byPkg.getValue("com.instagram.android")
        assertEquals(40.0, ig.runPercent, 0.0)
        assertEquals(3.0, ig.topPercent, 0.0)
        assertEquals((220 * 1024 * 0.085).toLong(), ig.avgPssKb) // mqtt process has no memory samples
        assertTrue(ig.processes.any { it.processName == "com.instagram.android:mqtt" && it.pssAvgKb == null })

        val settings = byPkg.getValue("com.android.settings")
        assertEquals((1.5 * 1024 * 1024).toLong(), settings.peakPssKb)
    }

    @Test fun sizeUnits() {
        assertEquals(1L, ProcStatsParser.toKb("1KB"))
        assertEquals(1536L, ProcStatsParser.toKb("1.5MB"))
        assertEquals(2L * 1024 * 1024, ProcStatsParser.toKb("2GB"))
        assertEquals(0L, ProcStatsParser.toKb("512B"))
    }
}
