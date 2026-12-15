# ProcWatch

See CPU and memory use on your Android phone, broken down by app and system process, find apps
that waste resources in the background, and stop them, without stopping anything the phone needs.
Personal, sideloaded app for a Pixel 9 Pro (Android 14+). Design and roadmap: [PLAN.md](PLAN.md).

> **Not yet tested on a real phone.** Everything builds and passes unit and screenshot tests, but
> the app has only run in a JVM test environment. If numbers look wrong, use **Settings → Save
> diagnostics** and compare the raw output.

| Overview | Processes | App detail | History |
|---|---|---|---|
| ![](docs/screenshots/02-overview.png) | ![](docs/screenshots/03-processes.png) | ![](docs/screenshots/04-detail.png) | ![](docs/screenshots/05-history-cpu.png) |

| Where your RAM is | Free up RAM |
|---|---|
| ![](docs/screenshots/11-ram-breakdown.png) | ![](docs/screenshots/12-bulk-stop.png) |

(Rendered from test data by the screenshot test.)

## Features

**Live monitor** (refreshes every 2 s, only while the app is on screen; nothing runs in the background)
- CPU % and memory per app, with each app's processes, system daemons and kernel threads
- What Android is doing with each app: on screen, active in background (music, navigation),
  background service, recently used, or cached (idle). **Hide idle** (on by default) hides the
  cached ones, which use no CPU and are kept only so they reopen fast
- Device CPU, RAM and zRAM, with charts of the last 15 minutes while open
- **Where your RAM is**: Android's own breakdown, including memory no app owns: apps in use,
  cached apps, kernel, GPU/drivers/untracked, compressed swap, RAM reserved at boot, file cache, free
- **Why it started** (app detail): when Android started the app's processes in the last hours and
  why (push message, account sync, another app reading its data, ...), from Android's own log
- **Free up RAM**: pick cached apps to stop from a checklist (only apps of 200 MB or more start
  ticked; system apps, Play services, protected and never-kill apps are never offered)
- Sort by CPU / memory / name, filter apps vs. system, search

**Wasteful apps** are flagged on the Overview and in the list:
- ≥5% CPU on average in the background over 2 minutes
- starts again by itself after being stopped twice
- holds ≥500 MB while the phone is low on memory

**Stopping apps**
- **Stop** (`am kill`: ends background processes) or **Force stop** (`am force-stop`: also cancels
  alarms, jobs and notifications until you reopen the app), with a confirmation that says what happens
- Afterwards, ProcWatch reports whether the app really went away or started again on its own
- **Protected, never stoppable:** core system processes and kernel threads, persistent apps, apps
  running as a system user, your launcher, keyboards, dialer, SMS app, accessibility services,
  device admins, live wallpaper, Shizuku, ProcWatch, and Pixel system pieces (Android System
  Intelligence, Private Compute Services, eSIM, permission controller, network stack, emergency alerts…)
- **Ask first:** Google Play services, Play Store, Carrier Services, other pre-installed apps, and
  anything on screen or playing
- Your own **never-kill** list; **Settings → Check protection rules** shows how every installed app is treated

**History** (recorded by Android itself, read on demand)
- CPU time per app since the last full charge (`dumpsys batterystats -c`), including closed apps
- Average and peak memory per app over the last 3, 12 or 24 h (`dumpsys procstats`)

**App detail:** live numbers and charts, what Android recorded about the app, a PSS memory breakdown
(Java heap, native heap, code, graphics…) from `dumpsys meminfo <pid>`, actions, and its processes.

**Settings:** refresh interval, CPU % per core (like `top`) vs. share of the phone, accurate memory
(PSS) mode, wasteful-app thresholds, confirmations, never-kill list, theme, diagnostics export.

**Limited mode** (without Shizuku): total RAM and per-app screen time only.

## Install on the phone

1. Install **Shizuku** from Google Play.
2. Install the APK: copy it to the phone and open it (allow "Install unknown apps" for your file
   manager), or run `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
3. Start Shizuku: Settings → System → Developer options → turn on **Wireless debugging**. In Shizuku,
   tap **Pairing** the first time, then **Start**. (Developer options: Settings → About phone → tap
   *Build number* 7 times.) Shizuku has to be started again after every reboot.
4. Open ProcWatch and tap **Allow access**.

## Build and test

Needs JDK 17+ and the Android SDK (platform 36, build-tools 36.0.0).

```sh
./gradlew :core:test                # parsers, CPU math, grouping, protection rules, stop tracking, waste detection
./gradlew :app:testDebugUnitTest    # renders every screen with fake data -> app/build/screenshots/
./gradlew assembleDebug             # -> app/build/outputs/apk/debug/app-debug.apk
```

## How it works

Android hides other apps' processes from normal apps, so ProcWatch runs a small service
(`app/.../ipc/ProcService.kt`) inside Shizuku with the shell (adb) identity. That service reads
`/proc/<pid>/{stat,status,cmdline,oom_score_adj}`, `/proc/stat` and `/proc/meminfo` for every
process, runs `am kill` / `am force-stop`, and streams `dumpsys` output back through a pipe. All
parsing and logic lives in the plain-Kotlin `:core` module, which is unit-tested:

| Module | What |
|---|---|
| `core/.../parse` | `/proc` reader, `dumpsys meminfo` / `batterystats` / `procstats` parsers |
| `core/.../calc` | CPU % from tick deltas (`CpuTracker`) |
| `core/.../aggregate` | processes → apps (`Aggregator`), process state from `oom_score_adj` |
| `core/.../classify` | kill protection tiers (`EssentialClassifier`) |
| `core/.../kill` | what happened after a stop (`KillTracker`) |
| `core/.../waste`, `history` | wasteful-app rules, 15-minute history buffer |
| `app/` | Shizuku connection, Compose UI, settings |

CPU % is the share of the **whole phone** (all 8 cores) unless "CPU % per core" is on, so by
default 12.5% = one core fully busy. Memory is RSS by default (shared pages counted in every app
that maps them, so totals add up to more than the RAM in use); turn on PSS in Settings for numbers
that split shared memory fairly.

## License

MIT. See [LICENSE](LICENSE).
