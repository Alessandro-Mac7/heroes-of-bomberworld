# Spike LWJGL — esito

Data: 2026-07-25 · OS di prova: macOS 26.5.2 (Darwin 25.5.0), Apple Silicon (arm64, Apple M1) ·
JDK di esecuzione: Temurin 25.0.3+9 (toolchain Gradle, JDK 25)

## JPMS

LWJGL risolto come modulo nominato o automatico: **nominato reale**, non automatico. Gli jar
LWJGL 3.3.6 (`lwjgl`, `lwjgl-glfw`, `lwjgl-opengl`, `lwjgl-stb`) contengono un vero
`module-info.class` (multi-release, in `META-INF/versions/11/`), quindi compaiono sul module
path come moduli con nome esplicito (`org.lwjgl`, `org.lwjgl.glfw`, `org.lwjgl.opengl`,
`org.lwjgl.stb`) — non come moduli automatici derivati dal nome del jar. La compilazione di
`render` (che dichiara `requires org.lwjgl;`, ecc.) e di `app` è passata senza warning
`requires-automatic`.

`./gradlew build` con `modularity.inferModulePath = true`: **passa**, nessun errore. Vedi però
sotto: la prima esecuzione di `:app:run` **falliva a runtime**, non in compilazione — un
problema diverso da "LWJGL non si mette d'accordo con JPMS in compilazione".

**Scoperta non prevista dal brief — i jar "natives" sono moduli JPMS separati.** Ogni jar
classifier (`lwjgl-*-natives-macos-arm64.jar` ecc.) contiene anch'esso un vero
`module-info.class`, ma dichiara un **modulo distinto** da quello base:

```
module org.lwjgl.natives@3.3.6+1 {
    requires java.base;
    requires transitive org.lwjgl;
    opens macos.arm64.org.lwjgl;
}
module org.lwjgl.glfw.natives@3.3.6+1 {
    requires java.base;
    requires transitive org.lwjgl.glfw;
    opens macos.arm64.org.lwjgl.glfw;
}
```

(analogamente `org.lwjgl.opengl.natives`, `org.lwjgl.stb.natives`.) Nessun `module-info.java`
del progetto dichiara `requires` verso questi moduli natives (e non potrebbe farlo in modo
statico: sono `runtimeOnly`, assenti dal module path di compilazione). Di conseguenza JPMS non
li risolve nel grafo dei moduli avviato da `--module dev.macri.bomberworld.app/...`, anche se
sono fisicamente presenti su `--module-path`: **il grafo dei moduli si costruisce per
raggiungibilità da `requires`, non per presenza sul path.** Risultato osservato alla prima
esecuzione:

```
[LWJGL] Failed to load a library. Possible solutions:
	a) Add the directory that contains the shared library to -Djava.library.path or -Dorg.lwjgl.librarypath.
	b) Add the JAR that contains the shared library to the classpath.
Exception in thread "main" java.lang.UnsatisfiedLinkError: Failed to locate library: liblwjgl.dylib
	at org.lwjgl@3.3.6+1/org.lwjgl.system.Library.loadSystem(Library.java:174)
	...
	at dev.macri.bomberworld.render/dev.macri.bomberworld.render.Window.<init>(Window.java:22)
```

**Fix applicato** (in `app/build.gradle.kts`, task `run`): aggiunta esplicita alla root set dei
moduli via `--add-modules`:

```kotlin
tasks.named<JavaExec>("run") {
    jvmArgs(
        "--add-modules",
        "org.lwjgl.natives,org.lwjgl.glfw.natives,org.lwjgl.opengl.natives,org.lwjgl.stb.natives",
    )
}
```

Con questo flag `:app:run` funziona in modo pulito: nessun `UnsatisfiedLinkError`, finestra
aperta, `GL_VERSION`/`GL_RENDERER` letti correttamente. I nomi dei moduli natives non
contengono l'OS/arch (quello sta solo nel nome del jar/classifier), quindi la lista sopra
dovrebbe restare identica su Linux e Windows — **verificato solo su macOS arm64**, da
confermare quando la CI multi-OS sarà disponibile (Task successive).

Va replicato anche in fase 8: un'immagine runtime `jlink` personalizzata o l'invocazione
`jpackage` che confeziona l'app dovranno includere la stessa root set `--add-modules` (o
l'equivalente in fase di `jlink`), altrimenti si ripresenta lo stesso `UnsatisfiedLinkError` —
non è un problema legato solo a `:app:run` in sviluppo.

**Se JPMS in compilazione fosse fallito** (non è il caso qui): il modulo `render` sarebbe
passato a classpath togliendo il suo `module-info.java` e impostando
`modularity.inferModulePath = false` solo per quel modulo. `core` resta modulare — è l'unico
dove JPMS serve davvero, perché è ciò che ne garantisce l'isolamento. Il fallback **non è stato
necessario**: il problema era a runtime (grafo dei moduli), risolvibile con `--add-modules`
senza uscire dal module path.

## OpenGL

GL_VERSION: `4.1 Metal - 90.5`
GL_RENDERER: `Apple M1`

Il contesto è stato richiesto come 3.3 core (`GLFW_CONTEXT_VERSION_MAJOR/MINOR = 3.3`,
`GLFW_OPENGL_CORE_PROFILE`, `GLFW_OPENGL_FORWARD_COMPAT`). La stringa restituita è 4.1, non 3.3:
è il comportamento noto di macOS/GLFW — quando si richiede un core profile ≥ 3.2, il driver
(qui via Metal) concede il massimo core profile supportato dall'hardware invece del minimo
richiesto. Confermato dal `GL_RENDERER = Apple M1` e dal renderer "Metal", coerente con quanto
atteso ("GL_RENDERER menzionerà probabilmente Metal — è normale").

**Il rischio per la fase 3 non è la disponibilità del floor 3.3** — core 3.3 è pressoché
universale su desktop/laptop dal 2010 in poi, non è quello il punto debole. Il rischio reale è
l'opposto: su questa macchina `GL.createCapabilities()` espone i **veri** function pointer di
GL 4.0/4.1 (oltre a quelli 3.3), perché il contesto ottenuto è davvero 4.1. Codice della fase 3
che chiama API post-3.3 — tessellation shader, `glProgramUniform*` e simili — **compila e gira
senza errori su questo Mac**, dando un falso senso di sicurezza, e poi fallisce a runtime (query
di funzione nulla o `UnsupportedOperationException` da LWJGL) su un driver Linux o Windows che
espone realmente solo 3.3 core. La disciplina da tenere in fase 3: scrivere solo contro la
superficie API 3.3 core, anche se il contesto locale ne offre di più, e trattare qualunque uso
di simboli post-3.3 come una scelta esplicita da verificare su un secondo OS, non come qualcosa
che "funziona quindi va bene".

## macOS

`-XstartOnFirstThread` necessario: **sì**. Senza il flag, l'esecuzione (stesso module path,
stesso `--add-modules`) fallisce subito con:

```
Exception in thread "main" java.lang.IllegalStateException: GLFW may only be used on the main
thread and that thread must be the first thread in the process. Please run the JVM with
-XstartOnFirstThread. This check may be disabled with Configuration.GLFW_CHECK_THREAD0.
	at org.lwjgl.glfw@3.3.6+1/org.lwjgl.glfw.EventLoop.check(EventLoop.java:33)
	at org.lwjgl.glfw@3.3.6+1/org.lwjgl.glfw.GLFW.glfwInit(GLFW.java:1108)
```

Con il flag presente (`jvmArgs("-XstartOnFirstThread")` condizionale su `os.name` che inizia
per "Mac", come da brief) l'esecuzione è pulita. Va replicato in `jpackage` alla fase 8 come
opzione della JVM.

## Natives

LWJGL BOM ha risolto i classifier corretti per l'OS: **sì**. Il blocco in
`render/build.gradle.kts` (`lwjglNatives` derivato da `OperatingSystem.current()` +
`os.arch`) ha prodotto `natives-macos-arm64` per questa macchina, e Gradle ha effettivamente
scaricato/risolto `lwjgl-3.3.6-natives-macos-arm64.jar` (e le controparti per glfw/opengl/stb)
in `runtimeClasspath`, verificato sia nella cache Gradle sia nel `--module-path` effettivo del
processo lanciato da `:app:run` (catturato con `--info`).

Per la CI e per il packaging cross-OS serviranno i classifier espliciti
(`natives-macos-arm64`, `natives-linux`, `natives-windows`): **da fare** — la logica attuale
seleziona automaticamente il classifier della macchina che esegue la build (build "locale per
sé stessa"), che va bene per lo sviluppo ma non per produrre pacchetti multi-OS da un'unica CI;
questo richiederà una configurazione a task/variant separati nella fase di packaging (fase 8).

## Altre osservazioni

- `app/src/main/java/module-info.java` necessitava di `requires org.lwjgl.opengl;` esplicito:
  `SpikeMain` usa `GL11` direttamente, e `render` richiede `org.lwjgl.opengl` in modo non
  transitive, quindi `app` non ne eredita la leggibilità. Senza questa riga la compilazione
  falliva con `package org.lwjgl.opengl is not visible ... module dev.macri.bomberworld.app
  does not read it`. Non era nella lista file del brief; aggiunta necessaria trovata durante
  l'esecuzione dello spike.
- Warning JVM osservati e considerati non bloccanti per uno spike (da tenere presenti per la
  fase 3): `System::loadLibrary`/`System::load` come restricted method
  (`--enable-native-access=org.lwjgl[,...]` consigliato per silenziarli, altrimenti verranno
  bloccati in una futura release JDK), e `sun.misc.Unsafe::objectFieldOffset` deprecato usato
  da `MemoryUtil`.
