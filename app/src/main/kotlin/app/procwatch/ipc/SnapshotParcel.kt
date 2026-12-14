package app.procwatch.ipc

import android.os.Parcel
import android.os.Parcelable
import app.procwatch.core.model.RawProcess
import app.procwatch.core.model.RawSnapshot
import app.procwatch.core.model.SystemStats

/**
 * Carries a [RawSnapshot] across the binder. Processes are written as parallel arrays to keep
 * the parcel compact (~1,000 processes per sample on a Pixel).
 */
class SnapshotParcel(val snapshot: RawSnapshot) : Parcelable {

    override fun describeContents() = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        val s = snapshot.system
        dest.writeLongArray(
            longArrayOf(s.totalTicks, s.idleTicks, s.cpuCount.toLong(), s.memTotalKb, s.memAvailableKb, s.swapTotalKb, s.swapFreeKb),
        )
        val ps = snapshot.processes
        dest.writeInt(ps.size)
        dest.writeIntArray(IntArray(ps.size) { ps[it].pid })
        dest.writeIntArray(IntArray(ps.size) { ps[it].ppid })
        dest.writeIntArray(IntArray(ps.size) { ps[it].uid })
        dest.writeLongArray(LongArray(ps.size) { ps[it].startTime })
        dest.writeLongArray(LongArray(ps.size) { ps[it].cpuTicks })
        dest.writeLongArray(LongArray(ps.size) { ps[it].rssKb })
        dest.writeLongArray(LongArray(ps.size) { ps[it].swapKb })
        dest.writeBooleanArray(BooleanArray(ps.size) { ps[it].isKernelThread })
        dest.writeIntArray(IntArray(ps.size) { ps[it].oomAdj })
        dest.writeStringArray(Array(ps.size) { ps[it].name })
    }

    companion object {
        @JvmField
        val CREATOR = object : Parcelable.Creator<SnapshotParcel> {
            override fun createFromParcel(src: Parcel): SnapshotParcel {
                val sys = src.createLongArray()!!
                val system = SystemStats(sys[0], sys[1], sys[2].toInt(), sys[3], sys[4], sys[5], sys[6])
                val n = src.readInt()
                val pid = src.createIntArray()!!
                val ppid = src.createIntArray()!!
                val uid = src.createIntArray()!!
                val start = src.createLongArray()!!
                val ticks = src.createLongArray()!!
                val rss = src.createLongArray()!!
                val swap = src.createLongArray()!!
                val kthread = src.createBooleanArray()!!
                val adj = src.createIntArray()!!
                val names = src.createStringArray()!!
                val processes = List(n) {
                    RawProcess(pid[it], ppid[it], uid[it], names[it], start[it], ticks[it], rss[it], swap[it], kthread[it], adj[it])
                }
                return SnapshotParcel(RawSnapshot(system, processes))
            }

            override fun newArray(size: Int) = arrayOfNulls<SnapshotParcel>(size)
        }
    }
}
