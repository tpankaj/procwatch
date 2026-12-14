# ProcWatch

See CPU and memory use on your Android phone, broken down by app and system process.
Personal, sideloaded app for a Pixel 9 Pro (Android 14+). Design and roadmap: [PLAN.md](PLAN.md).

## Status

Phase 0–1 (read-only monitor) is done:
- Live CPU % and memory (RSS) per app, with each app's processes, system daemons and kernel threads
- Device CPU, RAM and zRAM totals
- Sort by CPU / memory / name, filter apps vs. system, search
- Total CPU time of each running process since it started
- Samples every 2 s, only while the app is on screen

Phase 2 (stopping apps) is done:
- Each app shows what Android is doing with it (on screen, active in background, background service,
  recently used, cached/idle), read from each process's `oom_score_adj`
- "Hide idle" (on by default) hides cached apps and system processes that use no CPU
- Tap an app → **Stop** (`am kill`) or **Force stop** (`am force-stop`), with a confirmation that says what
  will happen; afterwards the app reports whether it really went away or started again on its own
- Kill protection: core system processes, persistent apps, your launcher, keyboard, dialer, SMS app,
  accessibility services, device admins, live wallpaper, Shizuku and a list of Pixel system pieces can't
  be stopped; Google Play services, other system apps and anything on screen or playing need a confirmation
- Your own "Never kill" list

Phase 3 (detail and history) is done:
- **Overview** tab: CPU and RAM charts (last 15 min while open), apps that need attention, top CPU and
  memory users
- **Wasteful apps** are flagged: ≥5% CPU on average in the background over 2 minutes, starting again by
  themselves after being stopped twice, or holding ≥500 MB while the phone is low on memory
- **History** tab: CPU time per app since the last full charge (`dumpsys batterystats -c`) and average /
  peak memory over the last 3, 12 or 24 h (`dumpsys procstats`), including apps that aren't running
- **App detail** screen: live numbers and charts, what Android recorded about the app, a PSS memory
  breakdown (`dumpsys meminfo <pid>`), Stop / Force stop, its processes, and a link to Android's App info

## Install on the phone

1. Install **Shizuku** from Google Play.
2. Install the APK: copy `app-debug.apk` to the phone and open it (allow "Install unknown apps"
   for your file manager), or run `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
3. Start Shizuku: Settings → System → Developer options → turn on **Wireless debugging**. In Shizuku,
   tap **Pairing** the first time, then **Start**. (Developer options: Settings → About phone → tap
   *Build number* 7 times.) Shizuku has to be started again after every reboot.
4. Open ProcWatch and tap **Allow access**.

## Build

Needs JDK 17+ and the Android SDK (platform 36, build-tools 36.0.0).

```sh
./gradlew :core:test          # unit tests (parsers, CPU math, grouping, live /proc smoke test)
./gradlew assembleDebug       # -> app/build/outputs/apk/debug/app-debug.apk
```

## How it works

Android hides other apps' processes from normal apps, so ProcWatch runs a small service
(`app/.../ipc/ProcService.kt`) inside Shizuku with the shell (adb) identity. That service reads
`/proc/<pid>/{stat,status,cmdline}`, `/proc/stat` and `/proc/meminfo` for every process and sends
the raw counters back over binder. The app turns tick deltas into CPU % (`core/.../calc/CpuTracker.kt`)
and groups processes by app (`core/.../aggregate/Aggregator.kt`).

CPU % is the share of the **whole device** (all 8 cores), so 12.5% = one core fully busy.
Memory is RSS, which counts shared pages in every process that maps them, so per-app values
add up to more than the RAM in use. PSS (shared pages split fairly) comes in Phase 3.
