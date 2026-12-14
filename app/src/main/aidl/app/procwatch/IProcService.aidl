package app.procwatch;

import app.procwatch.ipc.SnapshotParcel;

// Runs inside Shizuku's process with the shell identity. See ProcService.
interface IProcService {
    // Called by Shizuku when the service is unbound. The transaction code is fixed by Shizuku.
    void destroy() = 16777114;

    SnapshotParcel snapshot() = 1;

    int serviceUid() = 2;
}
