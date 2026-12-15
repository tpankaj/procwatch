package app.procwatch;

import app.procwatch.ipc.SnapshotParcel;

// Runs inside Shizuku's process with the shell identity. See ProcService.
interface IProcService {
    // Called by Shizuku when the service is unbound. The transaction code is fixed by Shizuku.
    void destroy() = 16777114;

    SnapshotParcel snapshot() = 1;

    int serviceUid() = 2;

    // Runs `am <verb> --user <userId> <packageName>`; verb is "force-stop" or "kill".
    // Returns null on success, otherwise the error output.
    String am(String verb, String packageName, int userId) = 3;

    // Streams the output of `dumpsys <args>`; args[0] must be meminfo, batterystats or procstats.
    // A pipe is used because these reports can be larger than a binder transaction allows.
    ParcelFileDescriptor dumpsys(in String[] args) = 4;

    // Streams the am_proc_start lines of Android's event log (`logcat -b events -d`): when each
    // process was started and why. Read-only; nothing else from the log is returned.
    ParcelFileDescriptor procStartLog() = 5;
}
