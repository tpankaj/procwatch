package app.procwatch.core

import app.procwatch.core.calc.CpuTracker
import app.procwatch.core.parse.ProcFsReader
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Runs the reader against the real /proc of a Linux test machine (same kernel format as Android). */
class RealProcSmokeTest {
    @Test fun readsLiveProcAndFindsThisJvm() {
        assumeTrue(File("/proc/self/stat").exists())
        val reader = ProcFsReader()
        val tracker = CpuTracker()
        tracker.update(reader.read())
        // Burn a little CPU so this process has a measurable delta.
        var x = 0L
        val until = System.nanoTime() + 300_000_000
        while (System.nanoTime() < until) x += x xor System.nanoTime()
        val sample = tracker.update(reader.read())

        assertTrue(sample.system.memTotalKb > 0)
        assertTrue(sample.system.cpuCount >= 1)
        assertNotNull(sample.deviceCpuPercent)
        val me = sample.processes.firstOrNull { it.process.pid == ProcessHandle.current().pid().toInt() }
        assertNotNull("this JVM should be listed", me)
        assertTrue("this JVM used CPU: ${me!!.cpuPercent}", me.cpuPercent > 0.0)
        assertTrue(me.process.rssKb > 0)
        println("procs=${sample.processes.size} deviceCpu=${sample.deviceCpuPercent} me=${me.process.name.take(40)} cpu=${me.cpuPercent} rss=${me.process.rssKb}kB")
    }
}
