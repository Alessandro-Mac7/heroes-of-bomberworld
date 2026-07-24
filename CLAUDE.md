# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

A 2D Bomberman-style arcade game written in plain Java + Swing/AWT (university project). Two separate
applications share one codebase:

- **Game** — `launcher.Launcher` (`src/`)
- **Level editor** — `editor.Editor` (`editor/`)

Code, comments and all in-game/dialog strings are in Italian. There is no build tool (no Maven/Gradle),
no dependency manager, and no test suite — it's an Eclipse project (`.classpath` / `.project`) targeting
Java 8, with `bin/` as the Eclipse output folder (committed to git, along with three prebuilt `.jar`s).

## Build & run

Two non-obvious constraints govern every command below:

1. **Sources are ISO-8859-1, not UTF-8.** Italian accented characters in comments/strings are Latin-1 bytes.
   On any modern JDK (default `-encoding UTF-8`) compilation *fails* with `unmappable character` errors.
   Always pass `-encoding ISO-8859-1`.
2. **`src/` and `editor/` are mutually dependent** — `src/loader/FileManager.java` imports `editor.MyFileFilter`,
   and `editor/system/AssetsEditor.java` imports `loader.ImageLoader`. The `system` package is even *split*
   across both roots (`src/system/GameConfig.java` vs `editor/system/ControlEditor.java`). Neither root
   compiles alone; always compile both together.

```bash
# Compile everything (verified working on JDK 21)
javac -encoding ISO-8859-1 -d bin $(find src editor -name "*.java")

# Run the game
java -cp bin launcher.Launcher

# Run the level editor
java -cp bin editor.Editor
```

**Always run from the repository root.** Every asset, level, save and score path is a *relative* `File` path
resolved against the CWD (`resources/...`, `score/score.txt`, `saved/...`) — see `graphics.Assets.loadImage`,
`loader.FileManager`, `system.ControlEditor.getName`. Launching from any other directory silently produces
null images (`ImageLoader` catches and prints the exception, then returns `null`) and a black/broken window.

Packaging matches the committed jars: `Main-Class: launcher.Launcher`, `Class-Path: .`, so the jar must sit
next to the `resources/`, `score/` and `saved/` directories to find its assets at runtime.

## Architecture

### Frame loop

`Launcher` loads all assets eagerly (`GameConfig.initLevels` → `initScore` → `Assets.loadAssets`), then
`graphics.Display` builds the `JFrame` and hands it a `launcher.Game` (a `JPanel implements Runnable, KeyListener`).
`Game.run()` is a hand-rolled fixed-timestep loop at 60 FPS calling `update()` then `repaint()`; both delegate
straight to `GameStateManager`. `Game` overrides `paint(Graphics)` (not `paintComponent`) and calls `g.dispose()`
itself. The loop flag is the oddly-named `goal` field.

### State machine

`manager.GameStateManager` holds an `AbstractGameState[]` indexed by the `*_STATE` constants in `GameConfig`
(MENU, SCORE, SETTINGS, CHOOSE, LEVELCHOOSE, CUSTOM, LEVEL, NEXTLEVEL). `setCurrentState(int)` **destroys and
recreates** the target state — state objects are not reused, so per-state fields reset on every transition,
and cross-state data must live in `GameConfig` statics.

`PauseState` is deliberately *not* an `AbstractGameState`: it's owned by `LevelState` and gated by
`pause.getInPause()` inside `LevelState.update()`/`draw()`.

> **Debugging gotcha:** `GameStateManager.update()`, `draw()` and `keyPressedEvent()` wrap their delegation in
> `try { ... } catch (Exception e) {}`. Any exception thrown by a game state — NPE, index out of bounds,
> `ConcurrentModificationException` — is swallowed silently and the frame simply renders nothing. When a state
> "does nothing", temporarily add `e.printStackTrace()` there before hunting elsewhere.

### World model

`GameConfig` is the global singleton-by-static: display size (640×640), `SIZE_MAP = 20`, `GAMEOBJECT_SIZE = 32`,
map character constants, score arrays, current/unlocked level, chosen `player_type`, current `theme`, lives.
Nearly everything mutable in the game is a public static here.

`world.Map` holds two parallel 20×20 grids: `char[][] char_map` (the file representation) and
`AbstractObject[][] map`. In practice `LevelState` reads `char_map` once in `init()` and from then on works
with typed `ArrayList`s (`walls`, `blocks`, `enemies`, `bombs`, `traps`, `powerUps`) rather than the object grid.

All entities extend `world.object.AbstractObject`, which stores both grid coords (`row`, `col`) and pixel
coords (`x`, `y`, derived as `row * 32`) plus an AWT `Rectangle` for collision; movers additionally implement
`IMoveable` (`move(int code)`, `collide(Rectangle)`). Entities recompute `row`/`col` from their pixel centre
each `update()`. Collision is rectangle-intersection against the relevant lists, which `LevelState.init()`
injects into `Player` and each `Enemy` via setters — a new entity type generally needs wiring in three places:
the `switch` in `LevelState.init()`, the list injection right after it, and the `update()`/`draw()` loops.

`Boss extends Enemy` and enables chase AI (`directionIA()`, activates within `minDistance = 96` px) and periodic
bomb dropping; plain enemies just change direction on a timer.

Character classes are chosen in `ChooseState` and stored as the string `GameConfig.player_type`
(`"ninja"` / `"tank"` / `"mage"`); `Player`'s constructor switches on it to set speed, bomb count and lives.

### Graphics & audio

`graphics.Assets` is a static field bag loaded once at startup — `SpriteSheet.crop()` slices 32×32 frames out
of the player/enemy/bomb/explosion sheets, everything else is an individual PNG. `graphics.Animation` advances
a frame array on wall-clock milliseconds (`System.currentTimeMillis`), independent of the 60 FPS loop.
`audio.MediaPlayer` wraps a `javax.sound.sampled.Clip` per sound, all preloaded (WAV only).

Three visual themes (`N` ninja / `M` mage / `T` tank) swap the background and wall/block textures; the theme is
stored per level as the 21st line of the level file and read into `GameConfig.theme`.

## Data formats

**Level files** — `resources/level/level_0.txt` … `level_9.txt` (`NUM_LEVELS = 10`) and
`resources/custom_level/customlevel<timestamp>.txt`. Exactly 20 lines of 20 characters, optionally followed by
a single theme character. Legend (`GameConfig` / `ControlEditor`, kept duplicated in both):

| char | meaning | char | meaning |
|------|---------|------|---------|
| `w` | unbreakable wall | `t` | trap (spikes) |
| `b` | breakable block | `k` | lever/key (opens the manhole) |
| `e` | empty | `m` | manhole (level exit) |
| `p` | player spawn | `l` `u` `s` `v` | power-ups: life, max-bomb, star/invincible, velocity |
| `n` | enemy | `h` | boss |

The editor refuses to save unless the map has at least one `p`, one `k` and one `m`, and writes a `.png`
screenshot alongside the `.txt` — `CustomLevelState` uses that PNG as the level preview thumbnail, so the two
files must stay paired and same-named.

**Saves** — `saved/savedlevel<timestamp>.txt`: two lines only, current level index and `player_type`
(`FileManager.saveGame` / `loadGame`, loaded through a `JFileChooser`).

**Scores** — `score/score.txt`, one `<name> <points>` line appended per run.

Note `ControlEditor` writes custom levels to `resources/custom_level/` while `GameConfig.getName()` writes saves
to `saved/` — the editor's and game's path helpers are separate copies of near-identical code.

## Working in this repo

- `bin/` is committed and contains stale `.class` files *and* copies of the resources/levels/saves (Eclipse
  copies source-folder contents to the output folder). Editing files under `bin/` has no effect on the source;
  edit `src/`, `editor/`, `resources/`, `score/`, `saved/` instead.
- When editing a `.java` file, preserve ISO-8859-1: don't "fix" the accented characters into UTF-8 unless the
  whole tree and the build command are converted together.
- Several `update()` loops iterate an `ArrayList` with a for-each while calling `remove()` on it (bombs in
  `LevelState.update()`, power-ups on pickup). This is latent `ConcurrentModificationException` territory that
  is currently masked by the swallowed exceptions in `GameStateManager` — be aware when touching those loops.
- `DiagramHeroesOfBomberworld.ucls` and `editor/DiagramEditor.ucls` are ObjectAid UML class diagrams for Eclipse;
  `DiagramHeroesOfBomberworld.png` is the rendered version.
