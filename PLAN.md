# ProcWatch — Android per-process CPU/RAM monitor & killer

## 1. Goal

An Android app that shows CPU and memory usage on the phone, broken down by app and by system process, and can stop wasteful processes that are **not** essential to the system.

## 2. The constraint that shapes everything

Since Android 7–8, a normal app **cannot see other apps' processes**:

| What we need | Normal app (no privileges) | Why |
|---|---|---|
| List all processes | ❌ own process only | `/proc` is mounted with `hidepid`; `getRunningAppProcesses()` returns only the caller (API 26+) |
| Per-process CPU | ❌ | `/proc/<pid>/stat` of other apps is hidden; `/proc/stat` is blocked by SELinux (API 26+) |
| Per-process memory | ❌ | `getProcessMemoryInfo()` returns only the caller's uid (API 29+) |
| Kill other apps | ❌ | `killBackgroundProcesses()` only affects the caller's own app (API 34+); `forceStopPackage` is a system-only API |
| System-wide RAM | ✅ | `ActivityManager.MemoryInfo`, `/proc/meminfo` |

**So the app needs elevated access.** The plan is to use **[Shizuku](https://shizuku.rikka.app/)**, which runs a helper with the `shell` (adb) identity:

- **No root needed (target phone is not rooted).** On Android 11+ Shizuku starts itself over Wireless Debugging, with no PC. On older phones it starts once from a PC with `adb`. Root mode is out of scope.
- The `shell` uid is in the `readproc` group, so it can read `/proc/<pid>/{stat,status,cmdline}` for every process. It also holds `DUMP` (`dumpsys meminfo`) and can run `am force-stop` / `am kill`.
- Our code runs inside Shizuku's process as a **UserService** (an AIDL-bound service), so we read `/proc` directly instead of parsing shell output.

**Limitation:** after every reboot, Shizuku has to be started again (Wireless Debugging → Shizuku → Start; Wi-Fi must be on). The app will detect this and show a "Start Shizuku" prompt with a shortcut that opens Shizuku.

**Fallback mode (no Shizuku):** show system-wide RAM, this app's own usage, and per-app "recently active" time from `UsageStatsManager`, plus a banner that explains how to unlock full mode. This mode cannot kill anything.

This is a personal, sideloaded app, so Play Store policy doesn't apply.

## 3. Tech stack

- Kotlin, Jetpack Compose, Material 3
- Target device: **Pixel 9 Pro** (64-bit only, Tensor G4, stock Android, ships Android 14 and gets current releases)
- minSdk 34, targetSdk 36: built for this one phone, so no compatibility branches for older Android
- Coroutines + `StateFlow`; simple MVVM (ViewModel → Repository → data source)
- Shizuku: `dev.rikka.shizuku:api` + `dev.rikka.shizuku:provider`
- Short-term history (last 15 min of samples per app, for charts) kept in memory while the app is open; no database, since nothing is sampled in the background
- Charts: a small custom Compose `Canvas` sparkline (no heavy chart library)
- Gradle Kotlin DSL with a version catalog

## 4. Architecture

```
┌─────────────────────────── app process (uid = our app) ───────────────────────────┐
│  UI (Compose)  ←  ViewModels  ←  ProcessRepository  ←  PrivilegedBackend (AIDL)   │
│                                        │                     ▲                     │
│                         PackageManager lookups               │ binder              │
│                         (labels, icons, flags)               │                     │
│                         EssentialClassifier                  │                     │
└──────────────────────────────────────────────────────────────┼─────────────────────┘
┌──────────────────── Shizuku UserService (uid = shell)        ┼────────────────────┐
│  ProcService : IProcService.Stub                                                    │
│    • snapshot(): reads /proc/stat, /proc/meminfo, /proc/<pid>/{stat,status,cmdline} │
│    • detailedMemory(): runs `dumpsys meminfo` (PSS), called rarely                  │
│    • forceStop(pkg) / killBackground(pkg)                                           │
└────────────────────────────────────────────────────────────────────────────────────┘
```

### 4.1 Modules / packages
- `:app`: UI, ViewModels, DI (manual or Hilt), settings (SharedPreferences)
- `:core`: models (`ProcSample`, `AppUsage`, `SystemUsage`), CPU/memory math, `/proc` parsers (pure Kotlin, unit-testable)
- `:privileged`: AIDL interface + `ProcService` (runs in the Shizuku process: **no Android Context**, plain JVM and `/proc` I/O only)

### 4.2 Data collection
- **Fast sample (every 2 s by default, adjustable 1–10 s):**
  - `/proc/stat` → total and per-state CPU jiffies
  - For each numeric dir in `/proc`: `stat` (utime, stime, starttime, ppid), `status` (Uid, VmRSS, VmSwap), `cmdline` (process name)
  - `/proc/meminfo` → MemTotal, MemAvailable, Cached, SwapTotal/Free (zRAM)
  - The whole sample goes back as one parcelable list in a single binder call
- **CPU %** = Δ(utime+stime) of the process ÷ Δ(total jiffies across all cores) × 100. The UI can show "% of whole device" (default) or "% of one core", like `top`. Cache by `(pid, starttime)` so PID reuse doesn't produce bogus deltas.
- **Memory:** the fast path shows **RSS** from `status` (cheap but over-counts shared pages). The slow path gets **PSS** from `dumpsys meminfo` every ~30 s and on the detail screen, and shows that when it's available. The UI labels which one it is.
- **Process → app mapping:** uid from `status` → `PackageManager.getPackagesForUid()`. For shared uids, match the `cmdline` prefix (`com.foo:remote` → `com.foo`). uid < 10000 or no package → "System process" (native daemons, `system_server`, `surfaceflinger`, …). Isolated/sandbox uids (99000–99999, e.g. Chrome renderers) map to the parent app by `cmdline`.
- **Aggregation:** an app's row = the sum of its processes, expandable to show each process.
- Sampling runs only while the UI is visible (lifecycle-aware `Flow`), so the monitor doesn't drain the battery itself. There is **no background monitoring**: the app does nothing when it isn't open.

### 4.3 Usage history (what each app *actually used*, without running in the background)

Android already records per-app usage itself; the app reads those records on demand through the shell:

| Question | Source | What you get |
|---|---|---|
| CPU time each app has used | `dumpsys batterystats --checkin` (per-uid `cpu` lines) | Total CPU time (user + system ms) per app **since the last full charge**, including apps that have since exited |
| CPU time of what's running now | `/proc/<pid>/stat` utime+stime | Total CPU time of each live process **since it started** |
| RAM each app has used over time | `dumpsys procstats --hours N` (N = 3, 12 or 24) | Per app/process **average and max PSS**, plus the % of time it was running in each state (foreground, background, cached) |
| RAM right now | `/proc/<pid>/status` RSS, `dumpsys meminfo` PSS | Current memory (see §4.2) |

- History is read when you open the History tab, not sampled continuously.
- Battery stats reset at every full charge, and procstats keeps about the last 24 h; the UI shows each window's start time ("since 08:12 today").
- `dumpsys` text formats aren't a stable API. → Parse the `--checkin` and procstats outputs (the more stable forms) and cover them with fixture tests from the Pixel.

## 5. Classifying "essential" processes (kill protection)

Every app or process gets a tier, which decides what the UI allows:

| Tier | Rule (first match wins) | Kill allowed? |
|---|---|---|
| 🔒 **Protected** | uid < 10000 (core system / native daemons); `ApplicationInfo.FLAG_PERSISTENT`; hard-coded list (`android`, `com.android.systemui`, `com.android.phone`, `com.android.networkstack*`, `com.android.bluetooth`, `com.android.providers.*`, `com.android.se`, `com.android.nfc`, Shizuku, this app; Pixel/Google system pieces: `com.google.android.as` (Android System Intelligence), `com.google.android.as.oss` (Private Compute Services), `com.google.android.euicc` (eSIM), `com.google.android.permissioncontroller`, `com.google.android.ext.services`, `com.google.android.networkstack*`, `com.google.android.cellbroadcast*`); current default **launcher, keyboard, dialer, SMS app**; active **accessibility services**; active **device admins**; current **wallpaper** service | ❌ Hidden kill button, with an explanation |
| ⚠️ **Caution** | Other `FLAG_SYSTEM` / updated-system apps (e.g. Google Play services, Play Store, Carrier Services `com.google.android.ims`, Digital Wellbeing); any app currently **in the foreground**, playing **media**, or running a **foreground service** (navigation, calls, music) | ✅ after a confirmation dialog that says what will break |
| ✅ **Killable** | User-installed apps not matched above | ✅ one tap (with undo-free confirm toggle in settings) |

- Users can add their own "never kill" apps (allowlist) in Settings. They cannot downgrade a Protected app.
- The classifier is pure logic over a `PackageFacts` object, so it's fully unit-tested.

## 6. Kill actions

| Action | Mechanism | Effect |
|---|---|---|
| **Stop background** (default) | `am kill <pkg>` (via Shizuku → IActivityManager) | Kills the app's processes that are safe to kill; it can restart normally |
| **Force stop** | `am force-stop <pkg>` | Kills everything and cancels alarms/jobs/notifications until the user opens the app again; same as Settings → Force stop |

After an action, the app re-samples and shows whether the app **came back** (e.g. "Restarted after 4 s"). That's useful feedback, because killing apps that immediately relaunch wastes battery.

## 7. What counts as "wasteful" (highlighting)

Android caches idle apps on purpose, and killing cached apps usually *costs* battery when they relaunch. So high RAM alone isn't flagged. The app flags:

- **Background CPU hog:** not in the foreground and averaging more than X% CPU (default 5%) over the last 2 min
- **Restart churn:** came back more than N times after being stopped during this session
- **Memory hog** (informational only): PSS > Y MB while not visible and the system is under memory pressure (MemAvailable < 10%)

## 8. Screens

1. **Onboarding / Setup:** explains why Shizuku is needed, links to install it, checks its state (not installed / not running / permission not granted / ready), requests permission.
2. **Overview:** device CPU % (with a sparkline), RAM used/available/zRAM bar, the top 5 apps by CPU and by RAM, and a "wasteful" callout cards.
3. **Processes (main list):**
   - Rows: icon, label, tier badge, CPU %, RAM; system processes grouped under "System" with a gear icon
   - Sort by CPU / RAM / name; filters: All · User apps · System; search
   - Expand a row → its individual processes (name, pid, CPU, RAM)
   - Swipe or long-press → Stop / Force stop (respecting the tier)
4. **History:** a ranked list of apps by **CPU time since last charge** or by **average / max RAM over the last 3/12/24 h**, each with % of time running in the background.
5. **App detail:** CPU and RAM charts (while the app is open), CPU time since last charge, average/max RAM over 24 h, process list, PSS breakdown (Java heap, native, graphics, code), state (foreground / foreground service / cached), buttons for Stop / Force stop / Open system App info.
6. **Settings:** refresh interval, CPU % mode (device vs. core), RSS/PSS preference, never-kill list, confirm-before-kill, "wasteful" thresholds, theme.

## 9. Project layout

```
procwatch/
├── settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml
├── core/src/main/kotlin/.../core/
│   ├── model/        ProcSample, AppUsage, SystemUsage, Tier
│   ├── parse/        ProcStatParser, ProcPidStatParser, StatusParser, MeminfoParser, DumpsysMeminfoParser
│   ├── calc/         CpuCalculator (delta tracking), Aggregator
│   └── classify/     EssentialClassifier, WasteDetector
├── privileged/src/main/
│   ├── aidl/.../IProcService.aidl, ProcSampleParcel.aidl
│   └── kotlin/.../ProcService.kt
└── app/src/main/kotlin/.../
    ├── backend/      ShizukuBackend (bind/unbind UserService, state flow), FallbackBackend
    ├── data/         ProcessRepository, PackageInfoCache, HistoryDao (Room), SettingsStore
    └── ui/           overview/, processes/, detail/, setup/, settings/, components/
```

## 10. Milestones

| Phase | Deliverable | Done when |
|---|---|---|
| **0. Skeleton** ✅ | Gradle project, Compose nav, theme, CI (`./gradlew test lint assembleDebug`) | Empty app runs on an emulator |
| **1. Read-only monitor** ✅ | Shizuku setup flow, `ProcService`, parsers, CPU math, app aggregation, Processes screen | Live per-app/per-process CPU & RSS list matches `adb shell top` within ~2 percentage points |
| **2. Kill** ✅ (+ process-state labels and "Hide idle", moved up from Phase 3) | `EssentialClassifier`, Stop / Force stop, confirmation dialogs, "came back" detection, never-kill list | Protected apps can't be killed; killable ones stop and the result is shown |
| **3. Detail & history** ✅ | PSS via dumpsys, batterystats CPU time, procstats RAM history, History screen, charts, Overview screen, wasteful highlighting | History tab ranks apps by CPU time since charge and avg/max RAM over 24 h; values match `dumpsys` on the phone |
| **4. Polish** ✅ | Settings, fallback mode, Pixel protected-list check on the device | Works without Shizuku (degraded) |

## 11. Testing

- **Unit tests (`:core`):** parsers against captured `/proc`, `dumpsys meminfo`, `batterystats --checkin` and `procstats` fixtures from real devices (captured from your Pixel 9 Pro and from an emulator); CPU delta math incl. PID reuse and counter resets; classifier rule table; waste detector windows.
- **Screenshot test (done):** Robolectric renders every screen with fake data to `app/build/screenshots` (`./gradlew :app:testDebugUnitTest`).
- **Instrumented:** an emulator (API 35/36, Pixel 9 Pro system image) with Shizuku started via `adb`; check that the list contains `system_server`, `surfaceflinger` and a test app; kill the test app and verify it's gone.
- **Manual on your phone:** compare against `adb shell top -m 20` and `dumpsys meminfo`; check that the protected list matches your launcher/keyboard/dialer.

## 12. Risks & open questions

- **Pixel package list may drift** with Android updates. → In Phase 4, dump `pm list packages -s` and `dumpsys activity processes` on your phone, and check that every persistent/system process lands in the right tier.
- **Shizuku stops on reboot** (phone is not rooted). → Clear setup state in the UI and a one-tap shortcut to restart it. Single-process kills aren't possible (the shell user can't signal other apps), so kills are always per app.
- **Hidden-API changes** in future Android versions for `IActivityManager`. → Fall back to running `am` commands through the Shizuku shell.
- **Battery cost of monitoring itself.** → Sample only while visible; the target is < 1% CPU at a 2 s interval.

**Status (Dec 2026):** all phases are implemented and pass unit and screenshot tests, but nothing has run on a real phone yet. The dumpsys parsers are built from AOSP's output formats; use Settings → Save diagnostics on the Pixel to check them against real output.

**Decisions:**
1. ~~Root?~~ Decided: phone is **not rooted** → Shizuku via Wireless Debugging.
2. ~~Phone?~~ Decided: **Pixel 9 Pro** (stock Android, Shizuku can start without a PC).
3. ~~Background watchdog?~~ Decided: **no**. The app only checks usage while it's open.

No open decisions. Next step: Phase 0–1.
