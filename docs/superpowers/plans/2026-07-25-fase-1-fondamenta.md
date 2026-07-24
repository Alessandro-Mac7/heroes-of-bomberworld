# Fase 1 — Fondamenta: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Sostituire il progetto Eclipse del 2017 con uno scheletro Gradle multi-modulo su JDK 25, ripulire il repository dai 174 MB di artefatti committati, e de-rischiare in anticipo i due punti tecnici che possono far saltare le fasi successive (JPMS + LWJGL su macOS, encoding audio).

**Architecture:** Sei moduli Gradle con JPMS reale (`core`, `render`, `audio`, `app`, `editor`, `tools`). Il codice del 2017 si sposta in `legacy/`, fuori dal build, come materiale di riferimento — non viene portato su JDK 25 perché verrà riscritto. Gradle gira sul JDK 21 già installato e provvisiona il toolchain 25 via foojay, così l'aggiornamento del JDK non dipende dalla versione di Gradle installata localmente.

**Tech Stack:** JDK 25 (toolchain), Gradle 9.1+ con Kotlin DSL, JPMS, LWJGL 3.3.6 (GLFW/OpenGL/STB/OpenAL), JUnit 5, GitHub Actions, ffmpeg (solo build-time).

## Global Constraints

- Group id: `dev.macri.bomberworld` — segnaposto approvato in fase di design, sostituibile con un sed su tutto l'albero.
- Toolchain Java: **25**. Gradle stesso gira su JDK 21 (già presente: Microsoft OpenJDK 21.0.11).
- Target OpenGL: **3.3 core profile**. Non alzare: macOS è fermo a 4.1 e lo ha deprecato.
- Su macOS ogni processo che apre una finestra GLFW richiede `-XstartOnFirstThread`.
- `core` non deve dipendere da nulla. Nessun modulo può introdurre una dipendenza da `core` verso l'esterno.
- Javadoc: solo dove aggiunge informazione che la firma non dà già. Niente `@param x the x`.
- Il codice in `legacy/` non si compila, non si corregge, non si converte di encoding. È sola lettura.
- Nessun force-push senza conferma esplicita dell'utente (il remote è pubblico).

## File Structure

| Percorso | Responsabilità |
|---|---|
| `settings.gradle.kts` | dichiarazione dei 6 moduli, foojay resolver |
| `build.gradle.kts` | configurazione comune: toolchain 25, JUnit 5, encoding UTF-8 |
| `gradle/libs.versions.toml` | version catalog: LWJGL, JUnit, versioni centralizzate |
| `core/build.gradle.kts` + `core/src/main/java/module-info.java` | modulo simulazione, zero dipendenze |
| `render/` | modulo rendering, dipende da `core` + LWJGL |
| `audio/` | modulo audio, dipende da `core` + LWJGL OpenAL/STB |
| `app/` | entry point, dipende da tutti |
| `editor/` | editor + solver, dipende da `core` e `render` |
| `tools/` | pipeline asset, eseguibile standalone, nessuna dipendenza dal gioco |
| `legacy/` | `src/` ed `editor/` del 2017, esclusi dal build |
| `.github/workflows/ci.yml` | build matrix Linux/macOS/Windows |
| `.gitignore` | artefatti build, file Eclipse, natives |

**Nota su `resources/`:** resta dov'è in questa fase. La riorganizzazione degli asset appartiene alla fase 4, e spostarli ora romperebbe i riferimenti in `legacy/` che servono da documentazione del formato.

## Parallelizzazione

Le Task 1→2→3 sono sequenziali: tutto il resto dipende dallo scheletro Gradle.
Dopo la Task 3, le **Task 4, 5, 6, 7 sono indipendenti** e vanno dispatchate in parallelo.

```
Task 1 ─→ Task 2 ─→ Task 3 ─┬─→ Task 4 (legacy/)
                            ├─→ Task 5 (CI)
                            ├─→ Task 6 (spike LWJGL)
                            └─→ Task 7 (tools: audio)
```

---

### Task 1: Branch `main`, `.gitignore`, untracking degli artefatti

Rimuove `bin/` e i jar dall'indice di git e rinomina il branch. Non tocca la history: quello è Task 2.

**Files:**
- Create: `.gitignore`
- Delete (dall'indice, non dal disco): `bin/`, `Heroes of BomberWorld.jar`, `Heroes of BomberWorld 1.0.jar`, `Heroes of BomberWorld Editor.jar`, `.classpath`, `.project`, `.settings/`

**Interfaces:**
- Consumes: niente
- Produces: branch `main` sul remote; working tree senza artefatti tracciati

- [ ] **Step 1: Creare il branch di sicurezza**

Prima di qualsiasi operazione distruttiva, un punto di ritorno che resta sul remote.

```bash
git branch backup-master-2026-07-25
git push -u origin backup-master-2026-07-25
```

- [ ] **Step 2: Verificare che il backup sia sul remote**

Run: `git ls-remote --heads origin backup-master-2026-07-25`
Expected: una riga con lo SHA del commit `71c4c3a`. Se l'output è vuoto, **fermarsi**: senza backup non si procede.

- [ ] **Step 3: Scrivere `.gitignore`**

```gitignore
# Build output
build/
bin/
out/
.gradle/

# Artefatti distribuibili
*.jar
!gradle/wrapper/gradle-wrapper.jar

# Eclipse (progetto originale del 2017)
.classpath
.project
.settings/

# IDE
.idea/
*.iml
.vscode/

# OS
.DS_Store

# Asset generati dalla pipeline (fase 4)
assets/generated/
```

- [ ] **Step 4: Togliere gli artefatti dall'indice**

I file restano sul disco: `--cached` agisce solo sull'indice.

```bash
git rm -r --cached bin .settings
git rm --cached .classpath .project
git rm --cached "Heroes of BomberWorld.jar" "Heroes of BomberWorld 1.0.jar" "Heroes of BomberWorld Editor.jar"
```

- [ ] **Step 5: Verificare cosa resta tracciato**

Run: `git ls-files | grep -cE '^bin/|\.jar$|^\.classpath$|^\.project$'`
Expected: `0`

- [ ] **Step 6: Rinominare il branch e pubblicarlo**

```bash
git branch -m master main
git push -u origin main
gh repo edit --default-branch main
git push origin --delete master
```

- [ ] **Step 7: Verificare il default branch**

Run: `gh repo view --json defaultBranchRef -q .defaultBranchRef.name`
Expected: `main`

- [ ] **Step 8: Commit**

```bash
git add .gitignore
git commit -m "chore: passa a main, ignora artefatti di build e file Eclipse"
git push
```

---

### Task 2: Purge della history (174 MB) — RICHIEDE CONFERMA UTENTE

**⚠️ Questo task riscrive la history di un repository pubblico e richiede un force-push. Chiunque abbia clonato il repo dovrà ri-clonare. Non eseguire senza conferma esplicita dell'utente in questa sessione.**

I tre jar da 58 MB e `bin/menu/menu.wav` da 10 MB sono nei commit, quindi rimuoverli dall'indice (Task 1) non riduce `.git`, che resta a 128 MB.

**Files:** nessun file sorgente — riscrive gli oggetti git.

**Interfaces:**
- Consumes: branch `main` dalla Task 1
- Produces: `.git` sotto i 20 MB

- [ ] **Step 1: Chiedere conferma esplicita all'utente**

Mostrare all'utente: il remote è pubblico, la history verrà riscritta, serve force-push, i jar resteranno recuperabili solo dal branch `backup-master-2026-07-25`. **Attendere risposta.** Se l'utente rifiuta, saltare l'intero task e proseguire con Task 3 — il resto del piano non ne dipende.

- [ ] **Step 2: Installare git-filter-repo**

Non è presente sulla macchina (verificato).

```bash
brew install git-filter-repo
```

Run: `git filter-repo --version`
Expected: un numero di versione, es. `2.47.0`

- [ ] **Step 3: Misurare la dimensione di partenza**

```bash
du -sh .git
```
Expected: circa `128M`. Annotare il valore per il confronto finale.

- [ ] **Step 4: Rimuovere i blob dalla history**

`git filter-repo` rimuove il remote per sicurezza: va riaggiunto dopo.

```bash
git filter-repo --force \
  --path bin --path .settings --path .classpath --path .project \
  --path "Heroes of BomberWorld.jar" \
  --path "Heroes of BomberWorld 1.0.jar" \
  --path "Heroes of BomberWorld Editor.jar" \
  --invert-paths
```

- [ ] **Step 5: Verificare che i blob grandi siano spariti**

```bash
git rev-list --objects --all \
  | git cat-file --batch-check='%(objecttype) %(objectname) %(objectsize) %(rest)' \
  | awk '$1=="blob" && $3>10000000 {print $3, $4}' | sort -rn
```
Expected: output vuoto.

- [ ] **Step 6: Compattare e misurare**

```bash
git reflog expire --expire=now --all
git gc --prune=now --aggressive
du -sh .git
```
Expected: sotto i 20 MB.

- [ ] **Step 7: Riagganciare il remote e force-pushare**

```bash
git remote add origin https://github.com/Alessandro-Mac7/heroes-of-bomberworld.git
git push --force -u origin main
```

- [ ] **Step 8: Verificare che il backup sia ancora sul remote**

Run: `git ls-remote --heads origin backup-master-2026-07-25`
Expected: una riga. È l'unico posto da cui i jar originali restano recuperabili.

---

### Task 3: Scheletro Gradle multi-modulo con JPMS

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`
- Create: `{core,render,audio,app,editor,tools}/build.gradle.kts`
- Create: `{core,render,audio,app,editor,tools}/src/main/java/module-info.java`
- Create: `core/src/main/java/dev/macri/bomberworld/core/Units.java`
- Test: `core/src/test/java/dev/macri/bomberworld/core/UnitsTest.java`

**Interfaces:**
- Consumes: repository pulito dalla Task 1
- Produces: `./gradlew build` verde; costanti `Units.UNITS_PER_TILE` (int, 256), `Units.UNITS_PER_PIXEL` (int, 8), `Units.toPixels(int)` → `int`, `Units.fromPixels(int)` → `int`. I moduli JPMS `dev.macri.bomberworld.core`, `.render`, `.audio`, `.app`, `.editor`, `.tools`.

- [ ] **Step 1: Generare il Gradle wrapper**

Gradle non è installato. Serve una volta sola per generare il wrapper, che poi viene committato e rende l'installazione locale irrilevante.

```bash
brew install gradle
gradle wrapper --gradle-version 9.1.0
```

Run: `./gradlew --version`
Expected: `Gradle 9.1.0` e `JVM: 21.0.11`

- [ ] **Step 2: Scrivere il version catalog**

`gradle/libs.versions.toml`:

```toml
[versions]
lwjgl = "3.3.6"

[libraries]
lwjgl-bom    = { module = "org.lwjgl:lwjgl-bom",      version.ref = "lwjgl" }
lwjgl-core   = { module = "org.lwjgl:lwjgl" }
lwjgl-glfw   = { module = "org.lwjgl:lwjgl-glfw" }
lwjgl-opengl = { module = "org.lwjgl:lwjgl-opengl" }
lwjgl-stb    = { module = "org.lwjgl:lwjgl-stb" }
lwjgl-openal = { module = "org.lwjgl:lwjgl-openal" }
```

I moduli senza versione la ereditano dal BOM. JUnit non è nel catalog: è configurato una volta sola
nel `build.gradle.kts` radice, dove il catalog non è accessibile (vedi Step 4).

**Natives.** Il BOM non aggiunge da solo i binari nativi: servono dipendenze `runtimeOnly` con
classifier per OS. Sono già incluse nei build file di `render` e `audio` allo Step 6.

- [ ] **Step 3: Scrivere `settings.gradle.kts`**

Il plugin foojay permette a Gradle di scaricare il JDK 25 da solo, così il build non dipende da cosa è installato sulla macchina.

```kotlin
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "heroes-of-bomberworld"

include("core", "render", "audio", "app", "editor", "tools")
```

**Nota sulla versione:** `0.9.0` referenzia `JvmVendorSpec.IBM_SEMERU`, un campo che Gradle ha
rimosso nella serie 9.x — con Gradle 9.1.0 qualunque task che debba provisionare davvero un JDK
fallisce con `Class ... JvmVendorSpec does not have member field ... IBM_SEMERU`. `1.0.0` è la
prima versione compatibile con Gradle 9.

- [ ] **Step 4: Scrivere il `build.gradle.kts` radice**

Il version catalog **non** si referenzia da qui. L'accessor `libs` non è disponibile in un blocco
`subprojects {}` del file radice senza passare da `buildSrc`, quindi qui si usano le coordinate
esplicite e il catalog resta a disposizione dei singoli moduli, dove l'accessor funziona nativamente.

```kotlin
subprojects {
    apply(plugin = "java-library")

    repositories { mavenCentral() }

    extensions.configure<JavaPluginExtension> {
        toolchain { languageVersion = JavaLanguageVersion.of(25) }
        modularity.inferModulePath = true
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        // LWJGL è pubblicato come modulo automatico: `requires org.lwjgl` produce un warning
        // che con -Werror diventerebbe un errore di build. Si escludono le due lint relative,
        // non -Werror, che serve a tenere pulito tutto il resto.
        options.compilerArgs.addAll(
            listOf("-Xlint:all,-requires-automatic,-requires-transitive-automatic", "-Werror")
        )
    }

    dependencies {
        "testImplementation"("org.junit.jupiter:junit-jupiter:5.11.4")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }

    tasks.withType<Test>().configureEach { useJUnitPlatform() }
}
```

- [ ] **Step 5: Verificare che Gradle scarichi il JDK 25**

Run: `./gradlew javaToolchains`
Expected: nell'elenco compare un `Eclipse Temurin JDK 25` (o equivalente). Il primo run lo scarica: può metterci qualche minuto.

- [ ] **Step 6: Creare i moduli**

`core/build.gradle.kts` — vuoto di proposito: `core` non ha dipendenze, ed è un vincolo, non una dimenticanza.

```kotlin
// core non dipende da nulla: è ciò che lo rende eseguibile
// migliaia di volte al secondo dentro i test e dentro il solver dell'editor.
```

`core/src/main/java/module-info.java`:

```java
module dev.macri.bomberworld.core {
    exports dev.macri.bomberworld.core;
}
```

`render/build.gradle.kts` — i `runtimeOnly` con classifier sono i binari nativi: senza, lo spike della
Task 6 compila ma esplode a runtime con `UnsatisfiedLinkError`.

```kotlin
val lwjglNatives = when {
    org.gradle.internal.os.OperatingSystem.current().isMacOsX ->
        if (System.getProperty("os.arch").startsWith("aarch64")) "natives-macos-arm64" else "natives-macos"
    org.gradle.internal.os.OperatingSystem.current().isWindows -> "natives-windows"
    else -> "natives-linux"
}

dependencies {
    api(project(":core"))
    api(platform(libs.lwjgl.bom))
    api(libs.lwjgl.core)
    api(libs.lwjgl.glfw)
    api(libs.lwjgl.opengl)
    api(libs.lwjgl.stb)

    runtimeOnly(variantOf(libs.lwjgl.core)   { classifier(lwjglNatives) })
    runtimeOnly(variantOf(libs.lwjgl.glfw)   { classifier(lwjglNatives) })
    runtimeOnly(variantOf(libs.lwjgl.opengl) { classifier(lwjglNatives) })
    runtimeOnly(variantOf(libs.lwjgl.stb)    { classifier(lwjglNatives) })
}
```

`render/src/main/java/module-info.java` — niente `exports` qui: il pacchetto
`dev.macri.bomberworld.render` non ha ancora nessuna classe, e un `exports` su un pacchetto vuoto
non compila (`javac` lo rifiuta con "package is empty or does not exist"). L'export arriva nel
task che aggiunge la prima classe del pacchetto (Task 6, con `Window`).

```java
module dev.macri.bomberworld.render {
    requires transitive dev.macri.bomberworld.core;
    requires org.lwjgl;
    requires org.lwjgl.glfw;
    requires org.lwjgl.opengl;
    requires org.lwjgl.stb;
}
```

`audio/build.gradle.kts`:

```kotlin
val lwjglNatives = when {
    org.gradle.internal.os.OperatingSystem.current().isMacOsX ->
        if (System.getProperty("os.arch").startsWith("aarch64")) "natives-macos-arm64" else "natives-macos"
    org.gradle.internal.os.OperatingSystem.current().isWindows -> "natives-windows"
    else -> "natives-linux"
}

dependencies {
    api(project(":core"))
    api(platform(libs.lwjgl.bom))
    api(libs.lwjgl.core)
    api(libs.lwjgl.openal)
    api(libs.lwjgl.stb)

    runtimeOnly(variantOf(libs.lwjgl.core)   { classifier(lwjglNatives) })
    runtimeOnly(variantOf(libs.lwjgl.openal) { classifier(lwjglNatives) })
    runtimeOnly(variantOf(libs.lwjgl.stb)    { classifier(lwjglNatives) })
}
```

`audio/src/main/java/module-info.java` — stesso motivo del `render` qui sopra: nessuna classe
ancora in `dev.macri.bomberworld.audio`, quindi nessun `exports`. Arriverà con la fase 5, quando
il modulo prende il suo primo contenuto reale.

```java
module dev.macri.bomberworld.audio {
    requires transitive dev.macri.bomberworld.core;
    requires org.lwjgl;
    requires org.lwjgl.openal;
    requires org.lwjgl.stb;
}
```

`app/build.gradle.kts`:

```kotlin
dependencies {
    implementation(project(":core"))
    implementation(project(":render"))
    implementation(project(":audio"))
}
```

`app/src/main/java/module-info.java`:

```java
module dev.macri.bomberworld.app {
    requires dev.macri.bomberworld.core;
    requires dev.macri.bomberworld.render;
    requires dev.macri.bomberworld.audio;
}
```

`editor/build.gradle.kts`:

```kotlin
dependencies {
    implementation(project(":core"))
    implementation(project(":render"))
}
```

`editor/src/main/java/module-info.java`:

```java
module dev.macri.bomberworld.editor {
    requires dev.macri.bomberworld.core;
    requires dev.macri.bomberworld.render;
}
```

`tools/build.gradle.kts` — `tools` non dipende dal gioco: è una pipeline offline.

```kotlin
// tools è una pipeline offline sugli asset: non dipende dal gioco
// e non deve mai finire in un artefatto distribuito.
```

`tools/src/main/java/module-info.java` — idem: nessuna classe ancora in
`dev.macri.bomberworld.tools`, quindi nessun `exports`. Arriva alla Task 7, con `AudioConverter`.

```java
module dev.macri.bomberworld.tools {
}
```

- [ ] **Step 7: Scrivere il test che fallisce**

`core/src/test/java/dev/macri/bomberworld/core/UnitsTest.java`:

```java
package dev.macri.bomberworld.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class UnitsTest {

    @Test
    void unTileVale256Unita() {
        assertEquals(256, Units.UNITS_PER_TILE);
    }

    @Test
    void unPixelVale8Unita() {
        assertEquals(8, Units.UNITS_PER_PIXEL);
        assertEquals(Units.UNITS_PER_TILE, Units.UNITS_PER_PIXEL * 32);
    }

    @Test
    void leVelocitaDelGiocoOriginaleSiConvertonoSenzaResto() {
        // ninja 3 px/frame, mage 2, tank 1 — devono mappare esatti su unità/tick
        assertEquals(24, Units.fromPixels(3));
        assertEquals(16, Units.fromPixels(2));
        assertEquals(8, Units.fromPixels(1));
    }

    @Test
    void laConversioneVersoIPixelTroncaVersoIlBasso() {
        assertEquals(0, Units.toPixels(7));
        assertEquals(1, Units.toPixels(8));
        assertEquals(1, Units.toPixels(15));
        assertEquals(32, Units.toPixels(Units.UNITS_PER_TILE));
    }
}
```

- [ ] **Step 8: Eseguire il test e verificare che fallisca**

Run: `./gradlew :core:test`
Expected: FAIL con `cannot find symbol: class Units`

- [ ] **Step 9: Implementare `Units`**

`core/src/main/java/dev/macri/bomberworld/core/Units.java`:

```java
package dev.macri.bomberworld.core;

/**
 * Unità di misura del mondo simulato, in fixed-point.
 *
 * <p>Tutte le posizioni e velocità del core sono interi in queste unità, mai float: il replay
 * bit-esatto fra piattaforme diverse non regge con la virgola mobile, perché JIT e architetture
 * possono divergere sull'ultimo bit.
 */
public final class Units {

    /** Un tile di gioco. Il valore 256 è una potenza di due: le divisioni diventano shift. */
    public static final int UNITS_PER_TILE = 256;

    /** Un pixel alla scala originale del 2017 (tile da 32 px). */
    public static final int UNITS_PER_PIXEL = UNITS_PER_TILE / 32;

    private Units() {}

    /** Tronca verso il basso, incluso per valori negativi. */
    public static int toPixels(int units) {
        return Math.floorDiv(units, UNITS_PER_PIXEL);
    }

    public static int fromPixels(int pixels) {
        return pixels * UNITS_PER_PIXEL;
    }
}
```

- [ ] **Step 10: Eseguire il test e verificare che passi**

Run: `./gradlew :core:test`
Expected: PASS, 4 test

- [ ] **Step 11: Build completa**

Run: `./gradlew build`
Expected: `BUILD SUCCESSFUL`, tutti e 6 i moduli compilati. Se un `module-info.java` non risolve una dipendenza LWJGL, è il segnale atteso dalla Task 6: annotarlo e proseguire, la Task 6 lo indaga.

- [ ] **Step 12: Commit**

```bash
git add settings.gradle.kts build.gradle.kts gradle/ gradlew gradlew.bat core render audio app editor tools
git commit -m "build: scheletro Gradle multi-modulo su JDK 25 con JPMS"
```

---

### Task 4: Spostare il codice del 2017 in `legacy/`

Il codice originale non viene portato su JDK 25 — verrà riscritto. Resta come riferimento sul formato dei livelli e sulle regole di gioco, fuori dal build.

**Files:**
- Move: `src/` → `legacy/src/`, `editor/` → `legacy/editor/`
- Create: `legacy/README.md`

**Interfaces:**
- Consumes: scheletro Gradle dalla Task 3
- Produces: `legacy/` escluso dal build; radice del repo senza `src/` ed `editor/` legacy

**Attenzione:** la Task 3 ha creato un modulo Gradle che si chiama `editor`. Lo spostamento del vecchio `editor/` va fatto **dopo** che il modulo nuovo esiste, e le due directory non devono mai coesistere.

- [ ] **Step 1: Verificare lo stato di partenza**

Run: `ls editor/`
Expected: contiene `build.gradle.kts` e `src/` (il modulo nuovo). Se contiene `editor/` e `system/`, la Task 3 non è stata eseguita: **fermarsi**.

Il vecchio editor è ancora tracciato sotto i suoi path originali — verificarlo:

Run: `git ls-files editor/ | head -5`
Expected: percorsi tipo `editor/editor/Editor.java`, `editor/system/ControlEditor.java`

- [ ] **Step 2: Spostare i sorgenti legacy**

```bash
mkdir -p legacy
git mv src legacy/src
mkdir -p legacy/editor
for f in $(git ls-files editor/ | grep -v '^editor/build.gradle.kts' | grep -v '^editor/src/'); do
  mkdir -p "legacy/$(dirname "$f")"
  git mv "$f" "legacy/$f"
done
```

- [ ] **Step 3: Verificare che il nuovo modulo `editor` sia intatto**

Run: `ls editor/`
Expected: solo `build.gradle.kts` e `src`

Run: `ls legacy/editor/editor/`
Expected: `Editor.java`, `EditorPanel.java`, `MyMenu.java`, `MyButton.java`, `MyFileFilter.java`, `ObjectPanel.java`, `TilePoint.java`

- [ ] **Step 4: Scrivere `legacy/README.md`**

```markdown
# Codice originale (2017)

Il progetto Eclipse/Swing da cui parte la riscrittura. **Non è nel build e non va modificato.**

Serve come riferimento su ciò che non è documentato altrove:

- `legacy/src/system/GameConfig.java` — legenda dei caratteri della mappa e costanti di gioco
- `legacy/src/manager/LevelState.java` — regole: leva → botola, punteggi, condizioni di vittoria
- `legacy/src/world/object/Bomb.java` — propagazione dell'esplosione
- `legacy/src/world/object/Player.java` — statistiche dei 3 personaggi (velocità, bombe, vite)
- `legacy/editor/editor/MyMenu.java` — formato di salvataggio dei livelli custom

I sorgenti sono in ISO-8859-1 e targettano Java 8. Entrambe le cose sono volutamente lasciate
com'erano: convertirli sarebbe lavoro su codice destinato a sparire.
```

- [ ] **Step 5: Verificare che il build ignori `legacy/`**

`legacy/` non è in `settings.gradle.kts`, quindi Gradle non lo vede.

Run: `./gradlew build`
Expected: `BUILD SUCCESSFUL`, nessun riferimento a `legacy` nell'output

- [ ] **Step 6: Commit**

```bash
git add -A legacy src editor
git commit -m "refactor: sposta il codice del 2017 in legacy/, fuori dal build"
```

---

### Task 5: CI su tre sistemi operativi

**Files:**
- Create: `.github/workflows/ci.yml`

**Interfaces:**
- Consumes: `./gradlew build` funzionante dalla Task 3
- Produces: build verde su ubuntu/macos/windows a ogni push

- [ ] **Step 1: Scrivere il workflow**

`.github/workflows/ci.yml`:

```yaml
name: CI

on:
  push:
    branches: [main]
  pull_request:
    branches: [main]

jobs:
  build:
    strategy:
      fail-fast: false
      matrix:
        os: [ubuntu-latest, macos-latest, windows-latest]
    runs-on: ${{ matrix.os }}

    steps:
      - uses: actions/checkout@v4

      - name: Setup JDK 25
        uses: actions/setup-java@v4
        with:
          java-version: '25'
          distribution: 'temurin'

      - name: Setup Gradle
        uses: gradle/actions/setup-gradle@v4

      - name: Build
        run: ./gradlew build --stacktrace

      - name: Upload test reports
        if: failure()
        uses: actions/upload-artifact@v4
        with:
          name: test-reports-${{ matrix.os }}
          path: '**/build/reports/tests/'
```

- [ ] **Step 2: Rendere eseguibile il wrapper**

Su Windows il runner usa `gradlew.bat`, ma su Linux e macOS il bit di esecuzione deve essere nell'indice git.

```bash
git update-index --chmod=+x gradlew
```

Run: `git ls-files -s gradlew`
Expected: la riga inizia con `100755`

- [ ] **Step 3: Commit e push**

```bash
git add .github/workflows/ci.yml gradlew
git commit -m "ci: build su ubuntu, macos e windows con JDK 25"
git push
```

- [ ] **Step 4: Verificare che la CI passi**

Run: `gh run watch`
Expected: tutti e tre i job verdi. Se macOS fallisce con un errore GLFW, non è un problema di CI: nessun test di questa fase apre finestre. Se succede, è la Task 6 che deve indagare.

---

### Task 6: Spike LWJGL — finestra GL 3.3 e verifica JPMS

Questo task esiste per far emergere adesso, e non fra sei settimane, i due rischi tecnici della fase 3: se LWJGL convive con JPMS, e se `-XstartOnFirstThread` si può gestire in modo pulito su macOS.

**Files:**
- Create: `render/src/main/java/dev/macri/bomberworld/render/Window.java`
- Modify: `render/src/main/java/module-info.java` (aggiunge `exports dev.macri.bomberworld.render;`)
- Create: `app/src/main/java/dev/macri/bomberworld/app/SpikeMain.java`
- Modify: `app/build.gradle.kts`
- Create: `docs/superpowers/notes/2026-07-25-spike-lwjgl.md`

**Interfaces:**
- Consumes: modulo `render` con dipendenze LWJGL dalla Task 3
- Produces: `Window(int width, int height, String title)`; metodi `long handle()`, `boolean shouldClose()`, `void swapBuffers()`, `void pollEvents()`, `void close()`

- [ ] **Step 1: Scrivere `Window`**

`render/src/main/java/dev/macri/bomberworld/render/Window.java`:

```java
package dev.macri.bomberworld.render;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.system.MemoryUtil.NULL;

import org.lwjgl.opengl.GL;

/**
 * Finestra GLFW con contesto OpenGL 3.3 core.
 *
 * <p>3.3 non è conservatorismo: macOS si ferma a 4.1 e ha deprecato OpenGL, quindi è il massimo
 * che dà portabilità sui tre OS senza un backend Metal separato.
 *
 * <p>Su macOS il costruttore va invocato dal thread principale, con la JVM avviata con
 * {@code -XstartOnFirstThread}.
 */
public final class Window implements AutoCloseable {

    private final long handle;

    public Window(int width, int height, String title) {
        if (!glfwInit()) {
            throw new IllegalStateException("glfwInit fallita");
        }

        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE); // richiesto da macOS
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);

        handle = glfwCreateWindow(width, height, title, NULL, NULL);
        if (handle == NULL) {
            glfwTerminate();
            throw new IllegalStateException("creazione finestra GLFW fallita");
        }

        glfwMakeContextCurrent(handle);
        GL.createCapabilities();
        glfwSwapInterval(1);
        glfwShowWindow(handle);
    }

    public long handle() {
        return handle;
    }

    public boolean shouldClose() {
        return glfwWindowShouldClose(handle);
    }

    public void swapBuffers() {
        glfwSwapBuffers(handle);
    }

    public void pollEvents() {
        glfwPollEvents();
    }

    @Override
    public void close() {
        glfwDestroyWindow(handle);
        glfwTerminate();
    }
}
```

- [ ] **Step 2: Aggiungere l'export al modulo `render`**

La Task 3 ha lasciato `render/src/main/java/module-info.java` senza `exports`: un modulo non può
esportare un pacchetto vuoto, e fino a questo step `dev.macri.bomberworld.render` non conteneva
nessuna classe. `Window` (Step 1) è la prima, quindi l'export arriva ora.

`render/src/main/java/module-info.java`:

```java
module dev.macri.bomberworld.render {
    requires transitive dev.macri.bomberworld.core;
    requires org.lwjgl;
    requires org.lwjgl.glfw;
    requires org.lwjgl.opengl;
    requires org.lwjgl.stb;
    exports dev.macri.bomberworld.render;
}
```

Run: `grep -n "exports" render/src/main/java/module-info.java`
Expected: `exports dev.macri.bomberworld.render;`

- [ ] **Step 3: Scrivere lo spike**

`app/src/main/java/dev/macri/bomberworld/app/SpikeMain.java`:

```java
package dev.macri.bomberworld.app;

import dev.macri.bomberworld.render.Window;
import org.lwjgl.opengl.GL11;

/** Spike: verifica che GLFW, OpenGL 3.3 e JPMS convivano sui tre OS. Rimosso in fase 3. */
public final class SpikeMain {

    public static void main(String[] args) {
        try (Window window = new Window(640, 640, "Spike LWJGL")) {
            System.out.println("GL_VERSION  = " + GL11.glGetString(GL11.GL_VERSION));
            System.out.println("GL_RENDERER = " + GL11.glGetString(GL11.GL_RENDERER));

            long deadline = System.nanoTime() + 3_000_000_000L;
            while (!window.shouldClose() && System.nanoTime() < deadline) {
                GL11.glClearColor(0.1f, 0.1f, 0.15f, 1.0f);
                GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
                window.swapBuffers();
                window.pollEvents();
            }
        }
    }
}
```

- [ ] **Step 4: Configurare il run task con il flag macOS**

Aggiungere in coda a `app/build.gradle.kts`:

```kotlin
plugins { application }

application {
    mainModule = "dev.macri.bomberworld.app"
    mainClass = "dev.macri.bomberworld.app.SpikeMain"
}

// GLFW su macOS deve girare sul thread principale del processo.
if (System.getProperty("os.name").startsWith("Mac")) {
    tasks.named<JavaExec>("run") {
        jvmArgs("-XstartOnFirstThread")
    }
}
```

- [ ] **Step 5: Eseguire lo spike**

Run: `./gradlew :app:run`
Expected: si apre una finestra 640×640 blu scuro per 3 secondi. In console:
`GL_VERSION  = 3.3 ...` — su macOS tipicamente `3.3 Metal - ...`

- [ ] **Step 6: Registrare l'esito, incluso il fallback**

`docs/superpowers/notes/2026-07-25-spike-lwjgl.md` — compilare con i valori **realmente osservati**, non attesi:

```markdown
# Spike LWJGL — esito

Data: 2026-07-25 · OS di prova: <compilare>

## JPMS

LWJGL risolto come modulo nominato o automatico: <compilare>
`./gradlew build` con `modularity.inferModulePath = true`: <passa / fallisce, con errore>

**Se fallisce:** il modulo `render` passa a classpath togliendo il suo `module-info.java` e
impostando `modularity.inferModulePath = false` solo per quel modulo. `core` resta modulare —
è l'unico dove JPMS serve davvero, perché è ciò che ne garantisce l'isolamento.

## OpenGL

GL_VERSION: <compilare>
GL_RENDERER: <compilare>

## macOS

`-XstartOnFirstThread` necessario: <sì / no>
Va replicato in `jpackage` alla fase 8 come opzione della JVM.

## Natives

LWJGL BOM ha risolto i classifier corretti per l'OS: <sì / no>
Per la CI e per il packaging cross-OS serviranno i classifier espliciti
(`natives-macos-arm64`, `natives-linux`, `natives-windows`): <verificato / da fare>
```

- [ ] **Step 7: Commit**

```bash
git add render/src/main/java/dev/macri/bomberworld/render/Window.java \
        app/src/main/java/dev/macri/bomberworld/app/SpikeMain.java \
        app/build.gradle.kts docs/superpowers/notes/
git commit -m "spike: finestra GLFW con contesto OpenGL 3.3 core"
```

---

### Task 7: Modulo `tools` — conversione audio WAV → OGG

I 31 WAV non compressi pesano 50 MB su 62 MB totali di asset. In OGG scendono a circa 4 MB. La decodifica a runtime sarà `stb_vorbis` di LWJGL, già dichiarato come dipendenza nei moduli `audio` e `render`.

**Files:**
- Create: `tools/src/main/java/dev/macri/bomberworld/tools/AudioConverter.java`
- Test: `tools/src/test/java/dev/macri/bomberworld/tools/AudioConverterTest.java`
- Modify: `tools/src/main/java/module-info.java` (aggiunge `exports dev.macri.bomberworld.tools;`)

**Interfaces:**
- Consumes: modulo `tools` dalla Task 3
- Produces: `AudioConverter.convert(Path wav, Path ogg, int qualityLevel)` → `void`, lancia `IOException`; `AudioConverter.isFfmpegAvailable()` → `boolean`

**Nota sulla scelta:** codificare Vorbis in Java puro non ha implementazioni mature. `ffmpeg` è già installato sulla macchina, è un requisito solo di build (non di runtime) e la conversione si esegue una volta sola. La decodifica a runtime resta pura JVM via stb_vorbis.

- [ ] **Step 1: Scrivere il test che fallisce**

`tools/src/test/java/dev/macri/bomberworld/tools/AudioConverterTest.java`:

```java
package dev.macri.bomberworld.tools;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AudioConverterTest {

    @TempDir
    Path tmp;

    @Test
    void convertePcmWavInOggPiuPiccolo() throws IOException, InterruptedException {
        assumeTrue(AudioConverter.isFfmpegAvailable(), "ffmpeg non disponibile");

        Path wav = tmp.resolve("tono.wav");
        generaTonoWav(wav);
        Path ogg = tmp.resolve("tono.ogg");

        AudioConverter.convert(wav, ogg, 4);

        assertTrue(Files.exists(ogg), "l'ogg non è stato prodotto");
        assertTrue(Files.size(ogg) > 0, "l'ogg è vuoto");
        assertTrue(Files.size(ogg) < Files.size(wav), "l'ogg non è più piccolo del wav");
    }

    @Test
    void fallisceSeIlSorgenteNonEsiste() {
        assumeTrue(AudioConverter.isFfmpegAvailable(), "ffmpeg non disponibile");

        Path assente = tmp.resolve("non-esiste.wav");
        assertThrows(IOException.class,
                () -> AudioConverter.convert(assente, tmp.resolve("out.ogg"), 4));
    }

    @Test
    void rilevaLaPresenzaDiFfmpegSenzaLanciare() {
        assertDoesNotThrow(AudioConverter::isFfmpegAvailable);
    }

    /** Genera 2 secondi di sinusoide a 440 Hz come WAV PCM 16 bit mono, senza dipendenze. */
    private static void generaTonoWav(Path dest) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(
                        "ffmpeg", "-y", "-f", "lavfi", "-i", "sine=frequency=440:duration=2",
                        "-c:a", "pcm_s16le", dest.toString())
                .redirectErrorStream(true)
                .start();
        if (p.waitFor() != 0) {
            throw new IOException("generazione del wav di prova fallita");
        }
    }
}
```

- [ ] **Step 2: Eseguire il test e verificare che fallisca**

Run: `./gradlew :tools:test`
Expected: FAIL con `cannot find symbol: class AudioConverter`

- [ ] **Step 3: Implementare `AudioConverter`**

`tools/src/main/java/dev/macri/bomberworld/tools/AudioConverter.java`:

```java
package dev.macri.bomberworld.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Conversione WAV → OGG Vorbis, eseguita una volta sola in fase di build.
 *
 * <p>Delega a ffmpeg perché in Java non esistono encoder Vorbis maturi. È una dipendenza di build,
 * non di runtime: il gioco decodifica con stb_vorbis di LWJGL.
 */
public final class AudioConverter {

    private AudioConverter() {}

    public static boolean isFfmpegAvailable() {
        try {
            Process p = new ProcessBuilder("ffmpeg", "-version")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            return p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** @param qualityLevel scala Vorbis di ffmpeg, da -1 a 10. Per effetti sonori 4 è abbondante. */
    public static void convert(Path wav, Path ogg, int qualityLevel) throws IOException {
        if (!Files.isRegularFile(wav)) {
            throw new IOException("sorgente non trovato: " + wav);
        }
        if (qualityLevel < -1 || qualityLevel > 10) {
            throw new IllegalArgumentException("qualityLevel fuori dall'intervallo -1..10: " + qualityLevel);
        }

        Path parent = ogg.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        List<String> cmd = List.of(
                "ffmpeg", "-y", "-i", wav.toString(),
                "-c:a", "libvorbis", "-q:a", Integer.toString(qualityLevel),
                ogg.toString());

        try {
            Process p = new ProcessBuilder(cmd)
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!p.waitFor(120, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IOException("ffmpeg in timeout su " + wav);
            }
            if (p.exitValue() != 0) {
                throw new IOException("ffmpeg uscito con codice " + p.exitValue() + " su " + wav);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("conversione interrotta: " + wav, e);
        }
    }
}
```

- [ ] **Step 4: Aggiungere l'export al modulo `tools`**

La Task 3 ha lasciato `tools/src/main/java/module-info.java` senza `exports`: nessuna classe
esisteva ancora in `dev.macri.bomberworld.tools`. `AudioConverter` (Step 3) è la prima, e senza
l'export il modulo non compila — va aggiunto prima di eseguire il test.

`tools/src/main/java/module-info.java`:

```java
module dev.macri.bomberworld.tools {
    exports dev.macri.bomberworld.tools;
}
```

- [ ] **Step 5: Eseguire il test e verificare che passi**

Run: `./gradlew :tools:test`
Expected: PASS, 3 test

- [ ] **Step 6: Misurare il guadagno reale sugli asset veri**

Non è un test automatico: è la verifica che il numero nello spec regge.

```bash
./gradlew :tools:build
find resources -name '*.wav' | while read -r f; do
  ffmpeg -y -loglevel error -i "$f" -c:a libvorbis -q:a 4 "/tmp/$(basename "${f%.wav}").ogg"
done
echo -n "WAV: "; find resources -name '*.wav' -exec du -ch {} + | tail -1
echo -n "OGG: "; du -ch /tmp/*.ogg | tail -1
```

Expected: WAV circa 50 MB, OGG sotto i 6 MB. Se il rapporto è molto peggiore, annotarlo: la fase 4 dovrà rivedere il livello di qualità.

- [ ] **Step 7: Commit**

```bash
git add tools/
git commit -m "feat(tools): conversione WAV verso OGG Vorbis per la pipeline asset"
```

---

## Definition of done — Fase 1

- [ ] `main` è il branch di default sul remote; `backup-master-2026-07-25` esiste sul remote
- [ ] `git ls-files` non contiene `bin/`, jar, o file di progetto Eclipse
- [ ] `.git` sotto i 20 MB (**oppure** Task 2 saltata su decisione esplicita dell'utente)
- [ ] `./gradlew build` verde in locale e sui tre OS in CI
- [ ] Il codice del 2017 è in `legacy/`, fuori dal build, con un README che dice a cosa serve
- [ ] `./gradlew :app:run` apre una finestra OpenGL 3.3
- [ ] L'esito dello spike è scritto in `docs/superpowers/notes/`, con il fallback documentato se JPMS + LWJGL non convivono
- [ ] La conversione audio ha un numero misurato, non stimato

## Piani successivi

| Piano | Contenuto | gg |
|---|---|---|
| Fase 2 | Core deterministico: `Simulation`, `EntityStore`, eventi, replay | 8–10 |
| Fase 3 | Renderer LWJGL: batch, framebuffer, effetti, interpolazione | 12–15 |
| Fase 4 | Pipeline asset + arte ibrida | 6–9 |
| Fase 5 | Audio: mixer OpenAL, voci sovrapponibili | 2 |
| Fase 6 | AI: A* + mappa di pericolo | 3–4 |
| Fase 7 | Editor + solver di risolvibilità | 5–7 |
| Fase 8 | Golden replay test + `jlink`/`jpackage` | 5–6 |

Ogni fase avrà il suo piano, scritto quando la precedente è chiusa: scriverli tutti adesso significherebbe pianificare la fase 8 sulla base di assunzioni che lo spike della fase 1 potrebbe smentire.
