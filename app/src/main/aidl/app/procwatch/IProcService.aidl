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
}
