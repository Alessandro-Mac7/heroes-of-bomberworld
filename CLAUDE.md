# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

A 2D Bomberman-style arcade game, originally a 2017 Java/Swing university project, now mid-rewrite to
JDK 25 + LWJGL 3. Phase 1 replaced the Eclipse project with a Gradle multi-module JPMS build and
de-risked the two things that could have blocked later phases (JPMS+LWJGL interop, WAV→OGG encoding) —
it does not run the game yet; that starts in phase 2. See `docs/superpowers/specs/` for the full design
and `docs/superpowers/plans/` for what each phase does. The 2017 code lives read-only in `legacy/`
(below); everything under `core/`, `render/`, `audio/`, `app/`, `editor/`, `tools/` is the rewrite.

Group id `dev.macri.bomberworld` (design placeholder, renameable with a tree-wide sed). Toolchain Java
is **25**, provisioned automatically by Gradle's foojay resolver — Gradle itself runs on whatever JDK is
on the host (verified on 21), so don't assume the host `java -version` is what compiles the code.

## Modules

| Module | Purpose | Depends on |
|---|---|---|
| `core` | deterministic simulation: entities, rules, levels, seeded RNG | **nothing** |
| `render` | LWJGL3/OpenGL: window, shaders, sprite batch | `core` |
| `audio` | OpenAL/STB mixer | `core` |
| `app` | entry point, game loop wiring | `core`, `render`, `audio` |
| `editor` | level editor + level-solvability solver | `core`, `render` |
| `tools` | offline asset pipeline (WAV→OGG today) | nothing; never ships in a game artifact |

`core`'s zero dependencies is enforced by javac, not by review discipline: `core/src/main/java/module-info.java`
declares no `requires` at all, so anything outside `java.base` fails to compile. Adding a dependency to
`core/build.gradle.kts` alone changes nothing — breaking the invariant takes a deliberate, visible
`requires` edit. It's what lets the simulation run headless, thousands of times a
second: inside JUnit (`./gradlew :core:test` needs no window, no audio device) and inside the editor's
future solvability solver, a BFS over game state that *is* the simulation run without a screen. Neither
works if `core` needs a clock, a random seed it didn't choose, or an AWT/LWJGL import. Concretely: no
`System.currentTimeMillis()`, no unseeded `new Random()`, no windowing/audio import, ever, in `core`.

Current content, so you don't go looking for more: `core` has one class (`Units` — fixed-point
pixel↔unit conversion, 256 units/tile, `Math.floorDiv` so it floors toward negative infinity for signed
velocities). `render` has one class (`Window` — GLFW+GL 3.3 spike scaffolding, replaced in phase 3).
`app` has one class (`SpikeMain`, the thing `Window` proves out). `tools` has one class
(`AudioConverter`, WAV→OGG via an ffmpeg subprocess). `audio` and `editor` are empty modules
(`build.gradle.kts` + `module-info.java` only), waiting for phase 5 / phase 7 respectively.

## Build, test, run

```bash
./gradlew build       # compile + test all 6 modules, -Xlint:all -Werror everywhere
./gradlew :core:test   # core alone — no window, no audio device, no natives involved
./gradlew :app:run     # runs SpikeMain today: opens a GLFW/OpenGL window for ~3s, not the game
```

The root `-Werror` gate has no suppressions: a prior version blanket-suppressed
`-requires-automatic`/`-requires-transitive-automatic` on the (wrong) assumption that LWJGL ships as an
automatic module. It doesn't — LWJGL 3.3.6 has real `module-info.class` entries, confirmed by the spike —
so the suppression was silencing warnings that never fired while blinding `-Werror` to a real one if some
future dependency *is* automatic. If you hit that warning for a new dependency, fix it at the point it's
added (named module wrapper, or an explicit per-module `-Xlint` exclusion), not with a repo-wide blanket.

## LWJGL / native-library gotchas

Hit during the phase-1 spike (`docs/superpowers/notes/2026-07-25-spike-lwjgl.md`); they resurface the
moment `render`/`audio` gain real content or a new run/packaging task is added:

- **LWJGL's native binaries live in their own JPMS modules** — `org.lwjgl.natives`,
  `org.lwjgl.glfw.natives`, `org.lwjgl.opengl.natives`, `org.lwjgl.stb.natives`,
  `org.lwjgl.openal.natives` — separate from `org.lwjgl`/`org.lwjgl.glfw`/etc. Nothing `requires` them
  (they're `runtimeOnly`, absent from the compile-time module path), so the module graph never reaches
  them by default: JPMS resolves by reachability from `requires`, not by presence on the module path.
  Without adding them, native loading fails with `UnsatisfiedLinkError: Failed to locate library`.
  `app/build.gradle.kts`'s `run` task adds all five via `--add-modules`. Any new entry point — a future
  `jlink`/`jpackage` step in phase 8, a test that opens a window — needs the same flag or the same
  failure recurs.
- **`-XstartOnFirstThread` is mandatory on macOS** for any process touching GLFW, or it fails fast with
  `GLFW may only be used on the main thread`. Wired conditionally on `os.name` in `app/build.gradle.kts`;
  replicate wherever else a window gets created.
- **`--enable-native-access`** is set for `org.lwjgl,org.lwjgl.glfw,org.lwjgl.opengl,org.lwjgl.openal,
  org.lwjgl.stb` in the same `run` task. Without it, LWJGL's restricted-method calls print a warning
  today (`Restricted methods will be blocked in a future release`) and will hard-fail on a future JDK.
- **OpenGL 3.3 core is the ceiling, not a floor to build up from.** macOS caps at 4.1 (deprecated) and,
  when you request core ≥3.2, grants whatever profile the driver actually supports — so a Mac silently
  exposes 4.x function pointers and lets post-3.3 GL calls compile and run locally, then fail at runtime
  on Linux/Windows drivers that expose only 3.3. Any GL symbol newer than 3.3 needs verification on a
  second OS before it's trusted, not "it works here so it's fine."

## `legacy/`

`legacy/src/` and `legacy/editor/` are the unmodified 2017 project — read-only, outside the Gradle
build, never compiled or encoding-converted (still ISO-8859-1 targeting Java 8). It documents what
nothing else does:

- `legacy/src/system/GameConfig.java` — map character legend and game constants (legend below)
- `legacy/src/manager/LevelState.java` — rules: lever → manhole, scoring, win conditions
- `legacy/src/world/object/Bomb.java` — explosion propagation
- `legacy/src/world/object/Player.java` — the 3 characters' stats (speed, bomb count, lives)
- `legacy/editor/editor/MyMenu.java` — custom level save format

### Level file format

`resources/level/level_0.txt` … `level_9.txt` and `resources/custom_level/customlevel<timestamp>.txt`:
exactly 20 lines of 20 characters, optionally followed by a single theme character (`N`/`M`/`T`).
`resources/` itself still holds these files as-is in phase 1 — reorganizing them belongs to phase 4;
moving them now would break the paths `legacy/` uses as documentation.

| char | meaning | char | meaning |
|------|---------|------|---------|
| `w` | unbreakable wall | `t` | trap (spikes) |
| `b` | breakable block | `k` | lever/key (opens the manhole) |
| `e` | empty | `m` | manhole (level exit) |
| `p` | player spawn | `l` `u` `s` `v` | power-ups: life, max-bomb, star/invincible, velocity |
| `n` | enemy | `h` | boss |

A valid level needs at least one `p`, one `k` and one `m`.

## Conventions

- Javadoc only where it adds information the signature doesn't already give — no `@param x the x`.
- The remote is public and has been history-rewritten once already (see the git-size risk row in the
  spec). Never force-push without explicit user confirmation in the session.
