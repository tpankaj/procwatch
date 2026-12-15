package app.procwatch.core

import app.procwatch.core.parse.ProcStartParser
import app.procwatch.core.parse.StartReasons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProcStartParserTest {
    private val log = """
        --------- beginning of events
        1734260000.123  1523  1600 I am_proc_start: [0,12345,10234,com.example.app,broadcast,{com.example.app/com.google.firebase.iid.FirebaseInstanceIdReceiver}]
        1734260100.5  1523  1601 I am_proc_start: [0,12400,10234,com.example.app:sync,service,{com.example.app/.sync.SyncService}]
        1734260200.250  1523  1602 I am_proc_start: [0,12500,10300,com.other,content provider,{com.other/com.other.data.Provider}]
        1734260300.000  1523  1602 I am_kill: [0,12500,com.other,900,empty for 1800s]
        1734260400.000  1523  1602 I am_proc_start: [0,12600,10301,com.music,service,{com.music/com.music.playback.MusicService}]
        12-14 10:00:00.000  1523  1602 I am_proc_start: [12700,10302,com.old,activity,{com.old/.Main}]
        1734260500.000  1523  1602 I am_proc_start: garbage
    """.trimIndent()

    @Test fun parsesStartsAndSkipsOtherLines() {
        val starts = ProcStartParser.parse(log)
        assertEquals(5, starts.size)
        val first = starts[0]
        assertEquals(1_734_260_000_123L, first.timeMs)
        assertEquals(12345, first.pid)
        assertEquals(10234, first.uid)
        assertEquals("com.example.app", first.processName)
        assertEquals("broadcast", first.hostingType)
        assertEquals("com.google.firebase.iid.FirebaseInstanceIdReceiver", first.componentClass)

        assertEquals(1_734_260_100_500L, starts[1].timeMs)
        assertEquals("com.example.app", starts[1].packageName)
        assertEquals("com.example.app.sync.SyncService", starts[1].componentClass)
        assertEquals("content provider", starts[2].hostingType)
    }

    @Test fun olderFiveFieldFormatWithoutEpoch() {
        val s = ProcStartParser.parse(log).last()
        assertNull(s.timeMs)
        assertEquals(12700, s.pid)
        assertEquals("com.old", s.processName)
        assertEquals("activity", s.hostingType)
    }

    @Test fun explainsLikelyCauses() {
        val starts = ProcStartParser.parse(log)
        assertEquals("push message", StartReasons.explain(starts[0]).likely)
        assertEquals("to receive a broadcast", StartReasons.explain(starts[0]).reason)
        assertEquals("account sync", StartReasons.explain(starts[1]).likely)
        assertNull(StartReasons.explain(starts[2]).likely)
        assertEquals("because something read its data (content provider)", StartReasons.summaryKey(starts[2]))
        assertEquals("media controls (resume playback)", StartReasons.explain(starts[3]).likely)
    }
}
