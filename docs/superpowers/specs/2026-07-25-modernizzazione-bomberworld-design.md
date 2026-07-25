# Modernizzazione Heroes of BomberWorld — Design

**Data:** 2026-07-25
**Stato:** in revisione

## Obiettivo

Portare un progetto universitario Java/Swing del 2017 agli standard correnti: JDK 25, architettura
rifatta, performance massime, overhaul grafico su GPU, e una capacità che il progetto originale non
ha mai avuto — la simulazione deterministica con replay e verifica di risolvibilità dei livelli.

## Punto di partenza

| | |
|---|---|
| Codice | 6.068 LOC, 50 file Java |
| Asset | 212 PNG (11 MB), 31 WAV non compressi (50 MB) |
| Repo | `.git` da 128 MB — 3 jar da 58 MB e `bin/` committati |
| Build | nessuno: progetto Eclipse, sorgenti ISO-8859-1, target Java 8 |
| Test | nessuno |

Problemi strutturali che il design deve risolvere:

- **Dipendenza circolare fra sorgenti.** `src/loader/FileManager` importa `editor.MyFileFilter`;
  `editor/system/AssetsEditor` importa `loader.ImageLoader`. I due sorgenti non compilano separatamente.
- **Stato globale mutabile.** `GameConfig` è un contenitore di static pubblici: vite, punteggio, livello,
  tema, tipo personaggio. Ogni transizione di stato ci passa attraverso.
- **Logica intrecciata alla presentazione.** `Player.checkEnemy()` chiama `Assets.hurt.play()` dentro il
  controllo di collisione. `LevelState` è insieme regole, rendering, input e audio.
- **Eccezioni ingoiate.** `GameStateManager.update()/draw()/keyPressedEvent()` avvolgono tutto in
  `catch (Exception e) {}`. Ogni errore di stato è invisibile.
- **Mutazione durante iterazione.** `LevelState.update()` itera `ArrayList` con for-each chiamando
  `remove()` — `ConcurrentModificationException` latente, oggi mascherata dal punto precedente.
- **Mondo misurato in pixel.** Finestra 640×640 hard-coded, tile 32px, mappa 20×20: l'area di gioco *è*
  la finestra. Nessuna indipendenza dalla risoluzione, nessun supporto HiDPI.
- **Tempo dall'orologio di sistema.** `Animation` e `Player.countdown()` usano
  `System.currentTimeMillis()`; ogni `Enemy` istanzia un proprio `new Random()`.

## Decisioni

### Renderer: LWJGL 3 diretto (non libGDX)

libGDX imporrebbe idiomi Java pre-record e gerarchie di ereditarietà, in conflitto con l'obiettivo
"ultimi standard". LWJGL 3 è un binding sottile su OpenGL/GLFW: il renderer è codice nostro, in Java 25.

**Target OpenGL 3.3 core profile.** macOS è fermo a OpenGL 4.1 e lo ha deprecato: 3.3 è il massimo che
dà portabilità reale sui tre OS senza scrivere un backend Metal separato. Su macOS serve
`-XstartOnFirstThread`, da gestire nel launcher e nel packaging.

Nota di onestà tecnica: per un Bomberman 20×20 a 640×640, Java2D regge già 60fps. La GPU si sceglie per
l'ambizione grafica, non per i frame. I guadagni di performance reali vengono dall'eliminazione delle
allocazioni nel loop, dal modello dati cache-friendly e dalle feature JDK 25 (compact object headers
JEP 519, ZGC generazionale, AOT cache JEP 514/515).

### Asset: strategia ibrida

Upscale algoritmico di tutti i 212 PNG come base; rifacimento a mano dei ~20 che si vedono di più
(3 personaggi, boss, nemico, esplosione, 3 tileset). Menu e HUD restano upscalati. Normal map generate
proceduralmente dagli sprite per l'illuminazione dinamica.

### Modello dati: struct-of-arrays e fixed-point

**Struct-of-arrays al posto dell'ereditarietà.** `AbstractObject → Enemy → Boss` diventa uno store
colonnare con indici stabili: cache-friendly, zero allocazioni per entità nel loop. `record` e `sealed`
restano dove servono davvero — eventi, comandi, descrittori di livello.

**Fixed-point al posto dei float.** Il replay bit-esatto fra macchine diverse non regge con i float: JIT
e piattaforme possono divergere. Unità: 1 tile = 256 unità (1 px = 8). Le velocità attuali 1/2/3 px/frame
diventano 8/16/24 unità/tick — conversione esatta, nessun arrotondamento arbitrario.

## Architettura

### Principio portante

**La simulazione non sa che esiste uno schermo.** Il core è headless, puro, senza tempo di sistema e
senza RNG globale. Render, audio, input ed editor lo osservano dall'esterno.

Non è estetica architetturale: è il prerequisito del replay. Non puoi rieseguire una partita se
rieseguirla significa ridisegnarla.

### Moduli

Gradle multi-progetto con JPMS reale (`module-info.java`), non solo cartelle.

| Modulo | Contenuto | Dipende da |
|---|---|---|
| `core` | simulazione, regole, entità, livelli, RNG con seed | **niente** |
| `render` | LWJGL3, OpenGL, shader, sprite batch, effetti | `core` |
| `audio` | mixer OGG, voci sovrapponibili | `core` |
| `app` | entry point, game loop, wiring, input | tutti |
| `editor` | editor livelli + solver di risolvibilità | `core`, `render` |
| `tools` | pipeline asset: upscale, atlas packing, WAV→OGG | — |

`core` senza dipendenze è ciò che permette di eseguirlo migliaia di volte al secondo dentro un test o
dentro il solver dell'editor.

### Package

Group id `dev.macri.bomberworld` — segnaposto, da confermare.

```
dev.macri.bomberworld
├── core.sim        Simulation, World, Tick, InputFrame
├── core.entity     EntityStore (struct-of-arrays), Kind, componenti
├── core.rules      esplosioni, collisioni, punteggio, power-up
├── core.level      Level, LevelCodec, Theme
├── core.event      sealed interface GameEvent + varianti
├── render.gl       Shader, Texture, SpriteBatch, Framebuffer
├── render.scene    LevelRenderer, HudRenderer, MenuRenderer
├── render.effect   particellare, luci, post-processing
├── app             Main, GameLoop, InputMapper, SceneStack
└── editor          EditorApp, Canvas, Palette, Solver
```

### Core: la simulazione

`Simulation.step(InputFrame)` è una funzione pura: stesso seed più stessa sequenza di input produce lo
stesso stato finale, bit per bit, su qualsiasi macchina.

- **Il tempo è il tick.** Sim a 60 tick/s fissi. Nessun accesso all'orologio di sistema nel core.
- **Render disaccoppiato**, libero di girare a refresh rate arbitrario con interpolazione fra tick.
- **RNG con seed esplicito**, iniettato nel costruttore.
- **Una partita = seed + sequenza di `InputFrame`**: qualche KB per livello. Si salva quello, non lo stato.
- **`sealed interface GameEvent`** (`BombPlaced`, `BombExploded`, `PlayerHit`, `PowerUpTaken`, …): la sim
  li emette, render e audio li consumano. È il meccanismo che toglie `Assets.hurt.play()` dalla logica
  di collisione.

### Renderer

Sprite batch istanziato su atlas singolo (un draw call per layer) → render su framebuffer a risoluzione
logica → post-processing → upscale integer-ratio. Sopra: luci additive per esplosione, ombre proiettate,
particellare su GPU, bloom, screen shake, palette shift per i 3 temi.

### Editor e solver

Siccome il core è headless, il solver **è** la simulazione: BFS su stato astratto (posizione player,
bitset dei blocchi distrutti, leva presa). Verdetto di risolvibilità live mentre si disegna il livello.

La stessa proprietà abilita i **golden replay test**: si registra una partita, la si riesegue in CI e si
confronta l'hash dello stato finale. Test di gameplay veri, oggi impossibili.

## Formati dati

I livelli restano a griglia di caratteri (20×20 + riga tema) per compatibilità con i livelli esistenti e
con i custom level già salvati. `LevelCodec` isola il parsing; l'evoluzione del formato resta possibile
senza toccare le regole.

Nuovo: file di replay (seed + input compressi) e file di progresso in sostituzione di
`saved/savedlevel*.txt`.

## Testing

- **Unit test** su regole pure: propagazione esplosione, collisioni, punteggio, power-up.
- **Golden replay test**: replay registrati, rieseguiti in CI, confronto hash dello stato finale.
- **Property test** sul solver: ogni livello in `resources/level/` deve risultare risolvibile.
- **Test di determinismo cross-platform**: stesso replay su Linux/macOS/Windows in CI, stesso hash.

## Gestione errori

I `catch (Exception e) {}` di `GameStateManager` spariscono. Il core non cattura: un'invariante violata
è un bug, non un frame perso. Il layer applicativo cattura al confine, logga e mostra un errore
comprensibile. Il caricamento asset fallisce forte all'avvio invece di restituire `null` silenziosi come
fa oggi `ImageLoader`.

## Fasi ed effort

| Fase | Contenuto | gg |
|---|---|---|
| 1 | Repo (`main`, `.gitignore`, purge 174 MB di jar dalla history), Gradle multi-modulo, JPMS, CI, compile JDK 25 | 2–3 |
| 2 | Core deterministico: sim, fixed-point, `EntityStore`, eventi, replay | 8–10 |
| 3 | Renderer LWJGL: GL 3.3, batch, framebuffer, effetti, interpolazione | 12–15 |
| 4 | Pipeline asset + arte ibrida | 6–9 |
| 5 | Audio: mixer OGG, voci sovrapponibili | 2 |
| 6 | AI: A* + mappa di pericolo (il campo `aiDifficult` esiste già, mai usato) | 3–4 |
| 7 | Editor + solver | 5–7 |
| 8 | Golden replay test + `jlink`/`jpackage` per i tre OS | 5–6 |
| | **Totale** | **43–56 gg ≈ 9–11 settimane** |

**Milestone giocabile e visivamente completa: fine fase 4 (~5–6 settimane).** Le fasi 5–8 sono ciò che
distingue un progetto serio da una demo.

## Rischi

| Rischio | Impatto | Mitigazione |
|---|---|---|
| **LWJGL 3.3.6 usa API in via di rimozione** | **Alto** | Emerso in fase 1 eseguendo lo spike. LWJGL 3.3.6 chiama `sun.misc.Unsafe::objectFieldOffset`, che la JVM segnala come *terminally deprecated* e *will be removed in a future release*: un JDK futuro romperebbe l'intero renderer. Serve inoltre `--enable-native-access` per i moduli LWJGL, altrimenti un JDK futuro **bloccherà** i metodi ristretti (oggi solo warning). In fase 3 va valutata LWJGL 3.4+, che migra a FFM/Panama. Contraddice l'obiettivo "ultimi standard" se ignorato. |
| **Conversione audio che distrugge i mono** | **Alto** | Emerso in fase 1. L'`ffmpeg` di questa macchina non ha `libvorbis`, solo l'encoder nativo `vorbis`, che costringe a `-ac 2`: i 7 file mono diventerebbero stereo. OpenAL applica la spazializzazione 3D **solo alle sorgenti mono**, quindi convertirli precluderebbe il posizionamento per esplosioni e colpi in fase 5 — e i WAV originali verrebbero cancellati. Prima della conversione di massa in fase 4 serve sia un ffmpeg con `libvorbis` vero, sia modificare `AudioConverter.convert` (`tools`), che oggi hardcoda `-ac 2 -c:a vorbis -strict -2` senza selezione dell'encoder: cambiare solo l'ambiente non basta, il comando è cablato nel codice. |
| Qualità dell'upscale insufficiente | Medio | Verifica a campione in fase 4 prima di processare tutti i 212 asset |
| Determinismo fixed-point non verificato early | Alto | Test cross-platform in CI già dalla fase 2, non alla fine |
| `-XstartOnFirstThread` e packaging macOS | Medio | Affrontato in fase 1 con uno spike, non rimandato alla fase 8 |
| Purge della history git | Medio | Backup del repo prima; i jar restano scaricabili dai tag esistenti |
| `.git` resta grande dopo la fase 4 | Medio | Sostituire i WAV con gli OGG in fase 4 non riduce `.git` (resta a ~58 MB): i WAV originali restano nella history. Ridurlo dopo richiederebbe una **seconda** riscrittura della history e un secondo force-push su un remote pubblico. Decidere prima della fase 4 se includere anche i WAV in un'unica purge, non dopo. |
| Vector API ancora incubator in JDK 25 | Basso | Opzionale: usato solo se il particellare CPU diventa un collo di bottiglia misurato |

## Fuori scope

- Multiplayer di rete (il core deterministico lo renderebbe possibile in futuro, non ora)
- Export web/mobile
- Generazione procedurale di livelli
- Backend Metal/Vulkan
