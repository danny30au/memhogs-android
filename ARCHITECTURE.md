# Architecture

memhogs reads `dumpsys meminfo` through a persistent root shell
(`topjohnwu/libsu`), rolls processes up into the apps that own them, and
renders the result in Compose. There is one Gradle module (`app`) and one
screen.

## Data flow

```
Root shell (topjohnwu/libsu main shell)
  ├─ RootShell.meminfo()            shell/   runs `dumpsys meminfo`, compacted
  └─ RootShell.activityProcesses()  shell/   runs `dumpsys activity lru`
       │  raw text
       ▼
MeminfoParser.parse()               mem/     text → Snapshot of ProcessSample (Kibibytes)
ActivityLruParser                   mem/     text → isolated pid → host app uid
groupByOwner()                      mem/     ProcessSample → AppGroup
       │
       ▼
toUiSnapshot()                      ui/      AppGroup → display-ready UiSnapshot
MemhogsViewModel                    root     owns MemhogsUiState (StateFlow)
       │
       ▼
MemhogsApp and its composables      ui/      stateless; render state, emit events
```

Reclaim runs the other way: `MemhogsViewModel.reclaimBackgroundMemory()` →
`RootShell.killBackgroundProcesses()` → `cmd activity kill <pkg>`, once for
each selected package. The ViewModel then measures again and turns the
before/after difference, summed across the packages, into a `ReclaimResult`
through `PendingReclaim`.

## Packages

| Package | Owns | May depend on |
|---|---|---|
| `mem/` | Parsing `dumpsys` output, grouping processes by owner package, `Kibibytes`/`Bytes` value classes | Kotlin stdlib only |
| `shell/` | The privileged `RootShell` wrapper (`libsu`), `RootAccess` enum, package-name validation | Android, `libsu` |
| `ui/` | UI state types, mapping to them, formatting, composables, palette | `mem/`, `RootAccess` enum, Compose |
| root | `MainActivity`, `MemhogsViewModel` (orchestration) | everything |

Dependencies point inward. `ui/` takes only the `RootAccess` enum from
`shell/` and calls no Android services. `mem/` imports nothing Android. That is what lets `mem/` and the mapping
in `ui/` run as plain JVM unit tests.

## Decisions

**PSS as the metric.** Proportional set size charges a page shared by N
processes 1/N to each, so group sums never double-count. It matches the
memhogs CLI and Android's own low-memory killer.

**Grouping by process name, not process tree.** Every Android app forks from
zygote, so the tree carries no ownership. An app's extra processes are
named `<package>:<suffix>`, or sometimes `<package>.<suffix>` (Play
services). `groupByOwner` strips the colon suffix, then walks dotted
prefixes looking for an installed package. It never accepts a prefix
without a dot, which keeps `android.hardware.*` daemons out of the
`android` framework package.

**Isolated processes follow their host.** An app that embeds a WebView runs
its renderer as an isolated process named after the WebView package. Only
`dumpsys activity lru` records the real owner (`u0a364i961` means isolated
on behalf of app uid 10364). The ViewModel turns that uid into a package,
and `groupByOwner` uses it before looking at the name.

**Root shell (`topjohnwu/libsu`).** Normal apps cannot read other apps'
memory. `RootShell` uses `libsu`'s persistent main `su` shell so commands run
without respawning `su` on every refresh. Every command that accepts a package
name validates it through `PackageName.parse()` before building the command.
`meminfo()` strips unused OOM and category sections right after reading stdout.

**Reclaim is `cmd activity kill`.** It kills background processes only, which
is what the system does under memory pressure. It never touches foreground
apps or running services. The app never offers it for system daemons or for
itself.

**Force stop is separate and confirmed.** `cmd activity force-stop` also closes
open apps and turns off their alarms, jobs, and notifications until the user
opens them again. It sits behind a dialog that says so and names the app,
or the count when several are selected. It is never offered for persistent
apps such as System UI, which the system would only restart, and a
selection skips them.

**State lives in the ViewModel.** `MemhogsViewModel` holds a single
`MemhogsUiState`, so state survives rotation. Errors and reclaim outcomes are
typed (`LoadError`, `ReclaimResult`). The UI picks the wording from
`strings.xml`.

**Permissions.** The app needs `QUERY_ALL_PACKAGES` to turn every package
name into an app label, and lint's warning about it is suppressed on
purpose. A Play Store submission will need a policy declaration for it.
There is no `INTERNET` permission, so memory data never leaves the device.

## Release and distribution

Signing, versioning, and F-Droid metadata are covered in
[RELEASING.md](RELEASING.md).
