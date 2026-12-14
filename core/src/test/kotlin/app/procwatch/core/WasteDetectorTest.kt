package app.procwatch.core

import app.procwatch.core.aggregate.GroupKind
import app.procwatch.core.aggregate.UsageGroup
import app.procwatch.core.calc.ProcessUsage
import app.procwatch.core.history.HistoryBuffer
import app.procwatch.core.kill.StopOutcome
import app.procwatch.core.kill.StopAction
import app.procwatch.core.kill.StopRecord
import app.procwatch.core.model.RawProcess
import app.procwatch.core.model.SystemStats
import app.procwatch.core.waste.WasteDetector
import app.procwatch.core.waste.WasteReason
import app.procwatch.core.waste.WasteThresholds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WasteDetectorTest {
    private val t = WasteThresholds()
    private fun group(key: String, adj: Int, rssKb: Long = 100_000) = UsageGroup(
        key, GroupKind.APP, key.removePrefix("pkg:"), key,
        listOf(ProcessUsage(RawProcess(1, 1, 10100, key, 1, 1, rssKb, 0, false, adj), 0.0)),
    )
    private val okMemory = SystemStats(0, 0, 8, 16_000_000, 8_000_000, 0, 0)
    private val lowMemory = okMemory.copy(memAvailableKb = 1_000_000)

    private fun history(key: String, cpu: Double, seconds: Int): HistoryBuffer {
        val h = HistoryBuffer()
        for (s in 0..seconds step 2) h.add(s * 1000L, 0.0, 0, mapOf(key to (cpu to 0L)))
        return h
    }

    private fun detect(g: UsageGroup, h: HistoryBuffer, sys: SystemStats = okMemory, stops: Map<String, StopRecord> = emptyMap(), now: Long = 120_000) =
        WasteDetector.detect(listOf(g), { it.rssKb }, h, stops, sys, now, t)[g.key]

    @Test fun sustainedBackgroundCpuIsFlagged() {
        val r = detect(group("pkg:a", adj = 500), history("pkg:a", 8.0, 120))!!
        assertTrue(r.single() is WasteReason.BackgroundCpu)
    }

    @Test fun onScreenOrBriefOrLowCpuIsNot() {
        assertNull(detect(group("pkg:a", adj = 0), history("pkg:a", 30.0, 120)))
        assertNull(detect(group("pkg:a", adj = 500), history("pkg:a", 30.0, 20), now = 20_000))
        assertNull(detect(group("pkg:a", adj = 500), history("pkg:a", 1.0, 120)))
    }

    @Test fun bigMemoryOnlyCountsUnderPressure() {
        val big = group("pkg:a", adj = 950, rssKb = 800_000)
        assertNull(detect(big, HistoryBuffer(), okMemory))
        assertTrue(detect(big, HistoryBuffer(), lowMemory)!!.single() is WasteReason.MemoryHog)
    }

    @Test fun restartChurn() {
        val rec = StopRecord("a", StopAction.FORCE_STOP, 0, 3, 2, StopOutcome.Restarted(3), emptySet())
        val r = detect(group("pkg:a", adj = 950), HistoryBuffer(), stops = mapOf("a" to rec))!!
        assertEquals(WasteReason.RestartChurn(2), r.single())
    }

    @Test fun historyPrunesOldPoints() {
        val h = HistoryBuffer(keepMs = 10_000)
        h.add(0, 1.0, 1, mapOf("k" to (1.0 to 1L)))
        h.add(20_000, 2.0, 2, mapOf("k" to (2.0 to 2L)))
        assertEquals(1, h.series("k").size)
        assertEquals(1, h.device().size)
    }
}
