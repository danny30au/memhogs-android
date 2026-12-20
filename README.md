# memhogs for Android

The Android companion to [memhogs](https://github.com/cicerothoma/memhogs):
open it and see which apps are using your phone's memory, largest first,
with every helper process rolled up into the app that owns it. Chrome's
sandboxed renderers count toward Chrome, not toward twelve rows of
`sandboxed_process` noise.

<p>
  <img src="docs/screenshot-list.png" width="270" alt="memhogs showing apps ranked by memory with proportional bars" />
  <img src="docs/screenshot-expanded.png" width="270" alt="an expanded app after reclaiming 120.7 MiB from Google" />
  <img src="docs/screenshot-setup.png" width="270" alt="the terminal-style setup screen shown before root access is granted" />
</p>

## Why it needs root

Android does not let a normal app see other apps' memory. That is why
every "RAM monitor" on the Play Store shows one total and nothing else.
memhogs runs `dumpsys meminfo` through a persistent superuser shell
powered by [topjohnwu/libsu](https://github.com/topjohnwu/libsu):

1. Use a rooted device (Magisk, KernelSU, or APatch).
2. Open memhogs and grant superuser access when prompted.

Without root access, memhogs still shows the device-wide used/total bar
from public APIs and explains how to unlock per-app rankings.

## What the numbers mean

Memory is PSS (proportional set size), read from `dumpsys meminfo`. A
page shared by N processes counts 1/N toward each, so summing all apps
never counts the same physical memory twice. This is the same fair-share
metric the memhogs CLI uses on Linux, and the same one Android itself
uses to decide which app to kill under pressure.

- Amber numbers are memory, cyan names are installed apps, green names
  are system daemons that do not resolve to an installed package.
- An app using 15% or more of RAM gets its share flagged in red.
- Tap a row to expand its member processes with their PIDs.
- The filter field narrows the list by name, and the live toggle
  refreshes every five seconds, like the CLI's `--watch`.

## Reclaiming memory

Expanding an app offers a reclaim button. It runs `cmd activity kill`
through the root shell, which kills the app's background processes only: the
same reclaim Android itself performs under memory pressure, so nothing
in the foreground and no active service is touched. memhogs re-measures
afterward and reports exactly how much came back. Apps the system
considers busy may return "nothing to reclaim right now", which is the
safety working as intended. System daemons never offer the button.

## Install

Grab the APK from the
[releases page](https://github.com/cicerothoma/memhogs-android/releases)
and sideload it. The
[memhogs website](https://cicerothoma.github.io/memhogs/#android) has a
step-by-step walkthrough including the Shizuku setup. Store listings
(F-Droid, Play) may come later; the releases page is the canonical
source either way, and the repo carries ready-to-submit F-Droid
metadata in `fdroid/` for when that day comes.

Requires Android 8.0 or newer and root access (Magisk, KernelSU, or APatch).

## Building

```sh
./gradlew assembleDebug   # APK in app/build/outputs/apk/debug/
./gradlew test            # unit tests
```

Needs JDK 24 or newer. See [CONTRIBUTING.md](CONTRIBUTING.md) for the full
check CI runs and the code standards, and [ARCHITECTURE.md](ARCHITECTURE.md)
for how the pieces fit.

Kotlin and Jetpack Compose, with `topjohnwu/libsu` as the only non-AndroidX
dependency.

## License

MIT
