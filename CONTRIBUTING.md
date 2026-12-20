# Contributing to memhogs for Android

Thanks for helping. Read [ARCHITECTURE.md](ARCHITECTURE.md) first. It
explains where code belongs and why the app works the way it does.

## Setup

- JDK 24 or newer (CI uses JDK 25).
- Android SDK 37. Gradle installs it on first build once the SDK licenses are accepted.
- To test the full app, use a rooted device or emulator (Magisk, KernelSU,
  or APatch) and grant superuser access when prompted.

## The check

A change is ready when this passes. CI runs the same command on every pull
request:

```sh
./gradlew ktlintCheck lintDebug testDebugUnitTest assembleDebug
```

`./gradlew ktlintFormat` fixes most formatting failures on its own.

## Code standards

**Layers.** Put code where [ARCHITECTURE.md](ARCHITECTURE.md#packages) says
it belongs, and keep dependencies pointing inward. `mem/` stays pure Kotlin.
Composables receive state and emit events. Anything that talks to Android
services goes in the ViewModel or `shell/`.

**Naming and size.** Use descriptive names and keep functions small, each
doing one thing. Match the idioms in the surrounding code. Formatting is
ktlint's job (see `.editorconfig`).

**The code is the documentation.** Wanting to write a comment is a sign the
code needs refactoring. Give the idea a name instead: extract a function,
name a constant, spell out an abbreviation, or write a test that shows the
case. Reasons that span the whole design go in
[ARCHITECTURE.md](ARCHITECTURE.md). Comments are only for facts code cannot
express: why an R8 keep rule exists and notes for translators in `strings.xml`.

**Errors.** Handle every failure explicitly. Catch the narrowest type that
works. Rethrow `CancellationException`. Show failures to the user through
`LoadError`, never through a silent `runCatching`. Unrecoverable
teardown failures get a `Log.w`.

**Privileged shell.** `RootShell` runs commands through `topjohnwu/libsu`'s
persistent root shell. Every package name passed to a command must be
validated with `PackageName.parse()` before building the command string.

**User-facing text.** All user-facing text lives in
`res/values/strings.xml`, and counts use `<plurals>`. Literal shell commands
(`$ memhogs`) and box-drawing glyphs stay in code. Terminal transcript
strings are typed out line by line, so keep each `\n`-separated line under
42 characters.

**Motion.** Gate every animation on the `motion` flag, which follows the
system's "remove animations" setting.

**Palette.** Colors carry meaning shared with the CLI: amber for memory,
cyan for installed apps, green for system daemons, red for anything past
`HOT_GROUP_SHARE_OF_RAM` or `HOT_DEVICE_USED_FRACTION`. Use `Palette` tokens, never raw colors.

**Dependencies.** AndroidX, Kotlin, and `topjohnwu/libsu` are the whole dependency
list. Open an issue before adding a library. The app ships without the
`INTERNET` permission, and that is permanent.

## Tests

Pure logic gets a JVM unit test in `app/src/test`: parsing, grouping,
mapping, formatting, validation. Parser changes come with a fixture copied
from real `dumpsys meminfo` output. Note the Android version it came from in
the test name or fixture. UI and root shell changes need a manual check on a
device. Describe what you checked in the pull request.

## Commits and pull requests

- Keep each commit to one logical change. Subject line: imperative and
  under 72 characters. The body explains why.
- Link the issue the pull request addresses. For UI changes, include
  before and after screenshots.
- Bug reports and feature requests use the templates in
  `.github/ISSUE_TEMPLATE`.

## Releases

Maintainers cut releases following [RELEASING.md](RELEASING.md).
