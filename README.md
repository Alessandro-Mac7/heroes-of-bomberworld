# Heroes of BomberWorld

A 2D Bomberman-style arcade game, originally built in 2017 as a university project in Java and
Swing. This repository now hosts a ground-up modernization: JDK 25, a Gradle multi-module build,
a deterministic headless core, and an LWJGL 3 / OpenGL renderer, replacing the original Swing
game loop and Eclipse project.

The 2017 sources are preserved read-only under `legacy/` as reference for the game's rules and
level format. See `docs/superpowers/specs/` for the modernization design and `docs/superpowers/plans/`
for the phased rollout.

## Status

Phase 1 (repository and build foundations) is complete. The game itself does not run yet — that
begins with the deterministic core in phase 2, followed by the renderer, asset pipeline, audio,
AI, editor, and packaging in later phases.

## Building

Requires nothing but the Gradle wrapper; it provisions JDK 25 automatically.

```bash
./gradlew build
./gradlew :app:run   # currently launches the LWJGL/OpenGL spike, not the game
```
