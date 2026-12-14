package app.procwatch.core

import app.procwatch.core.parse.ProcFsReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProcFsReaderTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun readsSystemAndProcessesSkippingBrokenOnes() {
        val root = tmp.root
        File(root, "stat").writeText("cpu  10 0 10 80 0 0 0 0 0 0\ncpu0 10 0 10 80 0 0 0 0 0 0\n")
        File(root, "meminfo").writeText("MemTotal: 1000 kB\nMemAvailable: 400 kB\nSwapTotal: 200 kB\nSwapFree: 50 kB\n")
        File(root, "self").mkdir() // non-numeric entries are ignored

        File(root, "100").apply {
            mkdir()
            File(this, "stat").writeText("100 (oo.app) S 1 1 0 0 -1 0 0 0 0 0 7 3 0 0 20 0 1 0 555 0 0")
            File(this, "status").writeText("Uid:\t10200\t10200\t10200\t10200\nVmRSS:\t 4096 kB\n")
            File(this, "cmdline").writeBytes("com.foo.app\u0000".toByteArray())
        }
        File(root, "2").apply {
            mkdir()
            File(this, "stat").writeText("2 (kthreadd) S 0 0 0 0 -1 2129984 0 0 0 0 1 1 0 0 20 0 1 0 1 0 0")
        }
        File(root, "300").mkdir() // process that exited mid-read: no files

        val snap = ProcFsReader(root).read()
        assertEquals(100L, snap.system.totalTicks)
        assertEquals(400L, snap.system.memAvailableKb)
        assertEquals(2, snap.processes.size)
        val app = snap.processes.first { it.pid == 100 }
        assertEquals("com.foo.app", app.name)
        assertEquals(10200, app.uid)
        assertEquals(4096L, app.rssKb)
        assertEquals(10L, app.cpuTicks)
        assertTrue(snap.processes.first { it.pid == 2 }.isKernelThread)
    }
}
