package app.procwatch.core

import app.procwatch.core.parse.ProcParsers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcParsersTest {

    @Test fun procStat_sumsFirstEightFieldsAndCountsCores() {
        val text = """
            cpu  100 10 50 1000 20 5 5 0 7 0
            cpu0 50 5 25 500 10 2 3 0 0 0
            cpu1 50 5 25 500 10 3 2 0 0 0
            intr 12345
        """.trimIndent()
        val t = ProcParsers.parseProcStat(text)
        assertEquals(100L + 10 + 50 + 1000 + 20 + 5 + 5 + 0, t.totalTicks)
        assertEquals(1020L, t.idleTicks)
        assertEquals(2, t.cpuCount)
    }

    @Test fun meminfo_readsKilobytes() {
        val m = ProcParsers.parseMeminfo("MemTotal:       15728640 kB\nMemAvailable:    7340032 kB\nSwapFree:              0 kB\n")
        assertEquals(15728640L, m["MemTotal"])
        assertEquals(7340032L, m["MemAvailable"])
        assertEquals(0L, m["SwapFree"])
    }

    @Test fun pidStat_handlesSpacesAndParensInName() {
        // Real line shape from Android, with a comm that contains ") (" to test lastIndexOf(')').
        val line = "1234 (Binder:12 ) (x) S 567 567 0 0 -1 1077936448 9000 0 3 0 250 75 0 0 20 0 60 0 98765 0 0"
        val s = ProcParsers.parsePidStat(line)!!
        assertEquals(1234, s.pid)
        assertEquals("Binder:12 ) (x", s.comm)
        assertEquals(567, s.ppid)
        assertEquals(325L, s.cpuTicks)
        assertEquals(98765L, s.startTime)
        assertFalse(s.isKernelThread)
    }

    @Test fun pidStat_detectsKernelThread() {
        val line = "45 (kswapd0) S 2 0 0 0 -1 2129984 0 0 0 0 900 1200 0 0 20 0 1 0 30 0 0"
        val s = ProcParsers.parsePidStat(line)!!
        assertTrue(s.isKernelThread)
        assertEquals(2100L, s.cpuTicks)
    }

    @Test fun pidStat_rejectsGarbage() {
        assertNull(ProcParsers.parsePidStat("not a stat line"))
    }

    @Test fun pidStatus_readsRealUidAndMemory() {
        val text = "Name:\tcom.foo\nUid:\t10123\t10123\t10123\t10123\nVmRSS:\t  204800 kB\nVmSwap:\t    1024 kB\n"
        val s = ProcParsers.parsePidStatus(text)!!
        assertEquals(10123, s.uid)
        assertEquals(204800L, s.rssKb)
        assertEquals(1024L, s.swapKb)
    }

    @Test fun cmdline_takesFirstArgument() {
        assertEquals("com.foo:remote", ProcParsers.parseCmdline("com.foo:remote\u0000--flag\u0000".toByteArray()))
        assertNull(ProcParsers.parseCmdline(ByteArray(0)))
    }
}
